package br.com.aurora;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.net.Uri;
import android.text.InputType;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.Toast;
import org.json.JSONObject;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class MainActivity extends Activity {
    private TextView status;
    private LinearLayout resultPanel;
    private Online.Answer rendered;
    private String renderedQuestion = "";
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            status.setText(VoiceService.status);
            if (rendered != VoiceService.lastAnswer || !renderedQuestion.equals(VoiceService.lastQuestion)) {
                rendered = VoiceService.lastAnswer;
                renderedQuestion = VoiceService.lastQuestion;
                showResult();
            }
            status.postDelayed(this, 400);
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        int padding = (int) (32 * getResources().getDisplayMetrics().density);
        panel.setPadding(padding, padding * 2, padding, padding);

        TextView title = new TextView(this);
        title.setText("Clô");
        title.setTextSize(36);
        panel.addView(title);
        TextView role = new TextView(this);
        role.setText("Atendente virtual da CoisaPet");
        role.setTextSize(16);
        panel.addView(role);

        TextView instructions = new TextView(this);
        instructions.setText("Diga “Oi, Clô” após ativar a escuta. Depois do bip, faça sua pergunta.");
        instructions.setTextSize(17);
        panel.addView(instructions);
        status = new TextView(this);
        status.setTextSize(17);
        status.setPadding(0, padding, 0, padding);
        panel.addView(status);
        addButton(panel, "Ativar escuta", view -> activate());
        addButton(panel, "Desativar escuta", view -> stopService(new Intent(this, VoiceService.class)));
        EditText question = new EditText(this);
        question.setHint("Digite uma pergunta");
        question.setSingleLine(true);
        panel.addView(question);
        addButton(panel, "Perguntar", view -> {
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
        });
        addButton(panel, "Configurar IA", view -> configure());
        resultPanel = new LinearLayout(this);
        resultPanel.setOrientation(LinearLayout.VERTICAL);
        panel.addView(resultPanel);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(panel);
        setContentView(scroll);
    }

    private void showResult() {
        resultPanel.removeAllViews();
        if (renderedQuestion.isEmpty()) return;
        TextView result = new TextView(this);
        result.setText(rendered == null ? renderedQuestion : renderedQuestion + "\n\n" + rendered.text);
        result.setTextSize(17);
        result.setTextIsSelectable(true);
        resultPanel.addView(result);
        if (rendered == null) return;
        for (int index = 0; index < rendered.sources.length(); index++) {
            JSONObject source = rendered.sources.optJSONObject(index);
            if (source == null) continue;
            String url = source.optString("url");
            if (!Online.isHttps(url)) continue;
            addButton(resultPanel, source.optString("title", url), view -> {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                } catch (android.content.ActivityNotFoundException ignored) {
                    Toast.makeText(this, "Nenhum navegador disponível.", Toast.LENGTH_SHORT).show();
                }
            });
        }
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

    private void addButton(LinearLayout panel, String label, View.OnClickListener action) {
        Button button = new Button(this);
        button.setText(label);
        button.setOnClickListener(action);
        panel.addView(button);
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
        refresh.run();
    }

    @Override protected void onStop() {
        status.removeCallbacks(refresh);
        super.onStop();
    }
}
