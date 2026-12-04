package br.com.aurora;

import android.Manifest;
import android.app.Activity;
import android.graphics.BitmapFactory;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.content.res.Configuration;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.Spinner;
import android.widget.ArrayAdapter;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.text.InputType;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.Toast;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class MainActivity extends Activity {
    private static final int BACKGROUND = Color.rgb(15, 17, 28);
    private static final int SURFACE = Color.rgb(28, 31, 48);
    static final int TEXT = Color.rgb(246, 242, 255);
    static final int MUTED = Color.rgb(191, 194, 218);
    private static final int ACCENT = Color.rgb(221, 207, 255);
    private static final Locale PT = new Locale("pt", "BR");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", PT);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("EEEE, d 'de' MMMM", PT);
    private final ExecutorService dashboardNetwork = Executors.newSingleThreadExecutor();
    private TextView status, clock, date, weather, weatherCity;
    private Button listenButton;
    private MediaPanel mediaPanel;
    private SpotifyPanel spotifyPanel;
    private Waveform waveform;
    private View statusDot;
    private long clockMinute = Long.MIN_VALUE;
    private boolean isListening;
    private boolean landscape;
    private int forecastRequest;
    private long nextForecast;
    private LinearLayout resultPanel;
    private Online.Answer rendered;
    private String renderedQuestion = "";
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            MediaAccess.Launch launch = VoiceService.pendingLaunch;
            if (launch != null && VoiceService.panelVisible) {
                VoiceService.pendingLaunch = null;
                mediaPanel.open(launch);
            }
            boolean capturing = VoiceService.listeningToQuestion;
            if (capturing != (waveform.getVisibility() == View.VISIBLE)) {
                waveform.setVisibility(capturing ? View.VISIBLE : View.GONE);
                if (capturing) waveform.invalidate();
            }
            String state = VoiceService.status;
            String statusText = state.length() > 100 ? "Respondendo…" : state;
            if (!android.text.TextUtils.equals(status.getText(), statusText)) status.setText(statusText);
            int signal = capturing ? 0xFF91F1D0 : VoiceService.active ? 0xFFC2A6FF : MUTED;
            if (statusDot.getTag() == null || (int) statusDot.getTag() != signal) {
                statusDot.setTag(signal);
                statusDot.setBackground(surface(signal, 5));
            }
            if (android.os.SystemClock.elapsedRealtime() >= nextForecast) refreshWeather();
            long minute = System.currentTimeMillis() / 60_000;
            if (minute != clockMinute) {
                clockMinute = minute;
                LocalDateTime now = LocalDateTime.now();
                clock.setText(now.format(TIME));
                date.setText(now.format(DATE));
            }
            boolean active = VoiceService.active;
            if (active != isListening) {
                isListening = active;
                listenButton.setText(active ? "Desativar escuta" : "Ativar escuta");
            }
            if (rendered != VoiceService.lastAnswer || !renderedQuestion.equals(VoiceService.lastQuestion)) {
                rendered = VoiceService.lastAnswer;
                renderedQuestion = VoiceService.lastQuestion;
                showResult();
            }
            status.postDelayed(this, 120);
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        landscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        getWindow().setStatusBarColor(BACKGROUND);
        getWindow().setNavigationBarColor(BACKGROUND);
        getWindow().getDecorView().setSystemUiVisibility(0);
        LinearLayout panel = column();
        panel.setBackgroundColor(BACKGROUND);
        panel.setPadding(dp(24), dp(32), dp(24), dp(28));
        panel.setOnApplyWindowInsetsListener((view, insets) -> {
            panel.setPadding(dp(24) + insets.getSystemWindowInsetLeft(),
                dp(12) + insets.getSystemWindowInsetTop(), dp(24) + insets.getSystemWindowInsetRight(),
                dp(16) + insets.getSystemWindowInsetBottom());
            return insets;
        });
        panel.setFocusableInTouchMode(true);

        LinearLayout top = row();
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout brand = column();
        TextView name = label("Clô", 38, TEXT);
        name.setLetterSpacing(-0.035f);
        name.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        brand.addView(name);
        brand.addView(label("Atendente virtual da CoisaPet", 14, MUTED));
        top.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(button("Ajustes", false, view -> settings()));
        panel.addView(top);

        LinearLayout grid = landscape ? row() : column();
        panel.addView(grid);
        LinearLayout glance = column();
        LinearLayout talk = column();
        if (landscape) {
            grid.addView(glance, new LinearLayout.LayoutParams(0, -2, 1.05f));
            LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(0, -2, 1f);
            right.leftMargin = dp(16);
            grid.addView(talk, right);
        } else {
            grid.addView(glance, new LinearLayout.LayoutParams(-1, -2));
            grid.addView(talk, new LinearLayout.LayoutParams(-1, -2));
        }

        boolean tablet = getResources().getConfiguration().smallestScreenWidthDp >= 600;
        FrameLayout clockTile = photoTile("clo-lake.jpg", 0x66091A28, 0xEC111524);
        LinearLayout.LayoutParams clockSize = spaced(-1);
        clockSize.height = dp(landscape && tablet ? 282 : 219);
        glance.addView(clockTile, clockSize);
        LinearLayout timeCard = column();
        timeCard.setGravity(Gravity.BOTTOM);
        timeCard.setPadding(dp(23), dp(24), dp(23), dp(22));
        clockTile.addView(timeCard, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        clock = label("", 96, TEXT);
        clock.setAutoSizeTextTypeUniformWithConfiguration(42, landscape && tablet ? 114 : 96, 2,
            android.util.TypedValue.COMPLEX_UNIT_SP);
        clock.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        clock.setSingleLine(true);
        clock.setLetterSpacing(-0.045f);
        date = label("", 17, ACCENT);
        clock.setIncludeFontPadding(false);
        timeCard.addView(clock, new LinearLayout.LayoutParams(-1, dp(landscape && tablet ? 122 : 101)));
        timeCard.addView(date);

        FrameLayout weatherTile = photoTile("clo-dawn.jpg", 0xBD253554, 0xF0192637);
        LinearLayout.LayoutParams weatherSize = spaced(-1);
        weatherSize.height = dp(112);
        glance.addView(weatherTile, weatherSize);
        LinearLayout weatherCard = column();
        weatherCard.setPadding(dp(19), dp(18), dp(19), dp(18));
        weatherTile.addView(weatherCard, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL));
        LinearLayout weatherRow = row();
        weatherRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout weatherText = column();
        weatherCity = label("Clima de hoje", 15, ACCENT);
        weather = label("", 21, TEXT);
        weatherText.addView(weatherCity);
        weatherText.addView(weather);
        weatherRow.addView(weatherText, new LinearLayout.LayoutParams(0, -2, 1));
        weatherRow.addView(button("Cidade", false, view -> chooseCity()));
        weatherCard.addView(weatherRow);


        LinearLayout controls = card(talk);
        LinearLayout indicator = row();
        indicator.setGravity(Gravity.CENTER_VERTICAL);
        indicator.setPadding(dp(12), dp(8), dp(12), dp(8));
        indicator.setBackground(surface(0xFF27263F, 16));
        statusDot = new View(this);
        LinearLayout.LayoutParams dotSize = new LinearLayout.LayoutParams(dp(8), dp(8));
        dotSize.rightMargin = dp(9);
        indicator.addView(statusDot, dotSize);
        status = label("", 15, ACCENT);
        indicator.addView(status, new LinearLayout.LayoutParams(0, -2, 1));
        controls.addView(indicator);
        waveform = new Waveform(this);
        waveform.setVisibility(View.GONE);
        controls.addView(waveform, new LinearLayout.LayoutParams(-1, dp(60)));
        listenButton = button("Ativar escuta", true, view -> {
            if (VoiceService.active) stopService(new Intent(this, VoiceService.class));
            else activate();
        });
        LinearLayout actions = row();
        actions.addView(listenButton, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams manual = new LinearLayout.LayoutParams(-2, -2);
        manual.leftMargin = dp(8);
        actions.addView(button("Falar agora", false, view -> {
            if (!VoiceService.active) {
                Toast.makeText(this, "Ative a escuta primeiro.", Toast.LENGTH_SHORT).show();
                return;
            }
            startService(new Intent(this, VoiceService.class).setAction("listen_once"));
        }), manual);
        controls.addView(actions, spaced(-1));
        controls.addView(label("Diga “Oi, Clô” e fale depois do bip.", 14, MUTED));
        EditText question = new EditText(this);
        question.setHint("Digite uma pergunta");
        question.setSingleLine(true);
        question.setTextColor(TEXT);
        question.setHintTextColor(MUTED);
        question.setBackgroundTintList(ColorStateList.valueOf(ACCENT));
        LinearLayout composer = row();
        composer.setGravity(Gravity.CENTER_VERTICAL);
        composer.addView(question, new LinearLayout.LayoutParams(0, -2, 1));
        composer.addView(button("Enviar", false, view -> {
            String value = question.getText().toString().trim();
            if (value.isEmpty()) return;
            if (!VoiceService.active) {
                Toast.makeText(this, "Ative a escuta e aguarde a Clô ficar pronta.", Toast.LENGTH_SHORT).show();
                return;
            }
            if (value.length() > 1000) {
                question.setError("Use até 1.000 caracteres.");
                return;
            }
            startService(new Intent(this, VoiceService.class).setAction("ask").putExtra("question", value));
            question.setText("");
            question.clearFocus();
            getSystemService(android.view.inputmethod.InputMethodManager.class)
                .hideSoftInputFromWindow(question.getWindowToken(), 0);
        }));
        controls.addView(composer, spaced(-1));
        resultPanel = card(talk);
        GradientDrawable answerBackground = surface(0xFF201E35, 24);
        answerBackground.setStroke(dp(1), 0x665F5090);
        resultPanel.setBackground(answerBackground);
        resultPanel.setVisibility(View.GONE);
        mediaPanel = new MediaPanel(this, card(talk));
        spotifyPanel = new SpotifyPanel(this, card(talk));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.addView(panel);
        setContentView(scroll);
        applyDeskMode();
        refreshWeather();
        handleSignIn(getIntent());
    }

    private FrameLayout photoTile(String asset, int top, int bottom) {
        FrameLayout tile = new FrameLayout(this);
        tile.setBackground(surface(0xFF253345, 28));
        tile.setClipToOutline(true);
        ImageView image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        try (java.io.InputStream input = getAssets().open(asset)) {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inPreferredConfig = android.graphics.Bitmap.Config.RGB_565;
            image.setImageBitmap(BitmapFactory.decodeStream(input, null, options));
        } catch (java.io.IOException ignored) {
            // The gradient remains readable without a photo.
        }
        tile.addView(image, new FrameLayout.LayoutParams(-1, -1));
        View shade = new View(this);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{top, bottom}));
        tile.addView(shade, new FrameLayout.LayoutParams(-1, -1));
        return tile;
    }

    int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + .5f);
    }

    LinearLayout column() {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }

    LinearLayout row() {
        return new LinearLayout(this);
    }

    TextView label(String content, int size, int color) {
        TextView view = new TextView(this);
        view.setText(content);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    GradientDrawable surface(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    LinearLayout.LayoutParams spaced(int width) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(width, -2);
        params.topMargin = dp(12);
        return params;
    }

    private LinearLayout card(LinearLayout parent) {
        LinearLayout view = column();
        view.setPadding(dp(20), dp(16), dp(20), dp(16));
        GradientDrawable background = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            new int[]{0xFF30364F, SURFACE, 0xFF171C29});
        background.setCornerRadius(dp(27));
        background.setStroke(dp(1), 0x2A9897BF);
        view.setBackground(background);
        parent.addView(view, spaced(-1));
        return view;
    }

    Button button(String title, boolean primary, View.OnClickListener action) {
        Button view = new Button(this);
        view.setText(title);
        view.setAllCaps(false);
        view.setTextSize(14);
        view.setTextColor(primary ? BACKGROUND : TEXT);
        view.setMinimumHeight(dp(48));
        view.setMinWidth(0);
        view.setPadding(dp(14), 0, dp(14), 0);
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(0x449686BF),
            surface(primary ? ACCENT : Color.rgb(51, 51, 77), 16), null));
        view.setOnClickListener(action);
        return view;
    }

    private void applyDeskMode() {
        if (Online.preferences(this).getBoolean("desk", true)) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    private void settings() {
        SharedPreferences prefs = Online.preferences(this);
        new AlertDialog.Builder(this).setTitle("Ajustes da Clô")
            .setItems(new String[]{"Configurar IA", "Voz e reconhecimento", "Tela de mesa", "Cidade do clima"},
                (dialog, index) -> {
                    switch (index) {
                        case 0: configure(); break;
                        case 1: voiceSettings(); break;
                        case 2:
                            new AlertDialog.Builder(this).setTitle("Tela de mesa")
                                .setSingleChoiceItems(new String[]{"Manter a tela ligada", "Respeitar o tempo de tela do Android"},
                                    prefs.getBoolean("desk", true) ? 0 : 1, (mode, choice) -> {
                                        prefs.edit().putBoolean("desk", choice == 0).apply();
                                        applyDeskMode();
                                        mode.dismiss();
                                    }).setNegativeButton("Cancelar", null).show();
                            break;
                        case 3: chooseCity(); break;
                    }
                }).show();
    }

    private void voiceSettings() {
        SharedPreferences prefs = Online.preferences(this);
        LinearLayout form = column();
        form.setPadding(dp(20), 0, dp(20), 0);
        String[] voices = {"Suave", "Natural", "Mais grave"};
        Spinner choice = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, voices);
        choice.setAdapter(adapter);
        choice.setSelection(Math.max(0, Math.min(voices.length - 1, prefs.getInt("voice_style", 0))));
        form.addView(choice);
        CheckBox enhanced = new CheckBox(this);
        enhanced.setText("Melhorar reconhecimento pela IA");
        enhanced.setChecked(prefs.getBoolean("cloud_transcription", false));
        form.addView(enhanced);
        CheckBox neural = new CheckBox(this);
        neural.setText("Usar voz neural da Clô");
        neural.setChecked(prefs.getBoolean("cloud_voice", false));
        form.addView(neural);
        new AlertDialog.Builder(this).setTitle("Voz e reconhecimento")
            .setMessage("As opções de IA precisam da função atualizada. O reconhecimento envia a pergunta gravada após o bip. A voz neural envia o texto da resposta. Essas consultas podem gerar cobrança.")
            .setView(form).setNegativeButton("Cancelar", null).setPositiveButton("Salvar", (dialog, which) ->
                prefs.edit().putInt("voice_style", choice.getSelectedItemPosition())
                    .putBoolean("cloud_transcription", enhanced.isChecked())
                    .putBoolean("cloud_voice", neural.isChecked()).apply()).show();
    }

    private void chooseCity() {
        SharedPreferences prefs = Online.preferences(this);
        EditText field = new EditText(this);
        field.setHint("Ex.: Cafelândia, SP");
        field.setSingleLine(true);
        field.setText(prefs.getString("weather_city", ""));
        new AlertDialog.Builder(this).setTitle("Cidade do clima").setMessage("Inclua a sigla do estado para distinguir cidades com o mesmo nome.")
            .setView(field).setNegativeButton("Cancelar", null).setPositiveButton("Salvar", (dialog, which) -> {
                prefs.edit().putString("weather_city", field.getText().toString().trim()).apply();
                refreshWeather();
            }).show();
    }

    private void refreshWeather() {
        nextForecast = android.os.SystemClock.elapsedRealtime() + 30 * 60 * 1000;
        String city = Online.preferences(this).getString("weather_city", "");
        int request = ++forecastRequest;
        weatherCity.setText(city.isEmpty() ? "Clima de hoje" : city);
        weather.setText(city.isEmpty() ? "Escolha sua cidade" : "Consultando previsão…");
        if (city.isEmpty()) return;
        dashboardNetwork.execute(() -> {
            String forecast;
            try {
                forecast = new Online(this).dashboardForecast(city);
            } catch (Exception failure) {
                forecast = "Previsão indisponível";
            }
            String result = forecast;
            runOnUiThread(() -> {
                if (request == forecastRequest && !isDestroyed()) weather.setText(result);
            });
        });
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleSignIn(intent);
    }

    private void handleSignIn(Intent intent) {
        if (intent == null || intent.getData() == null) return;
        android.net.Uri redirect = intent.getData();
        if ("br.com.aurora.spotify".equals(redirect.getScheme()) && "callback".equals(redirect.getHost())) {
            intent.setData(null);
            spotifyPanel.accept(redirect);
        }
    }

    @Override protected void onDestroy() {
        spotifyPanel.close();
        dashboardNetwork.shutdownNow();
        super.onDestroy();
    }

    private void showResult() {
        resultPanel.removeAllViews();
        resultPanel.setVisibility(renderedQuestion.isEmpty() ? View.GONE : View.VISIBLE);
        if (renderedQuestion.isEmpty()) return;
        resultPanel.addView(label(renderedQuestion, 14, ACCENT));
        TextView result = label(rendered == null ? "Aguarde a resposta…" : rendered.text, 20, TEXT);
        result.setPadding(0, dp(7), 0, 0);
        result.setLineSpacing(dp(3), 1f);
        result.setTextIsSelectable(true);
        resultPanel.addView(result);
    }

    private void configure() {
        SharedPreferences settings = Online.preferences(this);
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        EditText url = new EditText(this);
        url.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        url.setHint("https://servidor/ask");
        url.setText(settings.getString("url", ""));
        form.addView(url);
        EditText token = new EditText(this);
        token.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        token.setHint("Token do servidor");
        token.setText(settings.getString("token", ""));
        form.addView(token);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Configurar IA")
            .setMessage("Perguntas transcritas e o contexto recente são enviados ao servidor escolhido.")
            .setView(form).setNegativeButton("Cancelar", null)
            .setPositiveButton("Salvar", null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String address = url.getText().toString().trim();
            String secret = token.getText().toString().trim();
            if (address.isEmpty() && secret.isEmpty()) {
                settings.edit().remove("url").remove("token").apply();
                dialog.dismiss();
                return;
            }
            if (!Online.isHttps(address)) {
                url.setError("Informe um endereço HTTPS válido.");
                return;
            }
            if (secret.isEmpty()) {
                token.setError("Informe o token do servidor.");
                return;
            }
            settings.edit().putString("url", address).putString("token", secret).apply();
            dialog.dismiss();
        });
    }

    private void activate() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
        } else if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
                !getPreferences(0).getBoolean("asked_notifications", false)) {
            getPreferences(0).edit().putBoolean("asked_notifications", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2);
        } else {
            startForegroundService(new Intent(this, VoiceService.class));
        }
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(request, permissions, grants);
        if (request == 2 || (request == 1 && grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED)) {
            getWindow().getDecorView().post(this::activate);
        } else if (request == 1) {
            VoiceService.status = "Autorize o microfone para ativar a escuta.";
        }
    }

    @Override protected void onStart() {
        super.onStart();
        VoiceService.panelVisible = true;
        spotifyPanel.refresh();
        refresh.run();
    }

    @Override protected void onStop() {
        status.removeCallbacks(refresh);
        VoiceService.panelVisible = false;
        super.onStop();
    }
}
