package br.com.aurora;

import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class SpotifyPanel {
    private final MainActivity activity;
    private final Spotify spotify;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final LinearLayout tracks;
    private final LinearLayout controls;
    private final TextView status;
    private final android.widget.Button connect;
    private boolean loading;

    SpotifyPanel(MainActivity activity, LinearLayout card) {
        this.activity = activity;
        spotify = new Spotify(activity);
        LinearLayout head = activity.row();
        head.addView(activity.label("Spotify", 21, MainActivity.TEXT), new LinearLayout.LayoutParams(0, -2, 1));
        connect = activity.button("Conectar", false, view -> configure());
        head.addView(connect);
        card.addView(head);
        status = activity.label("", 14, MainActivity.MUTED);
        card.addView(status);
        tracks = activity.column();
        card.addView(tracks);
        controls = activity.row();
        addControl("⏮︎", "Faixa anterior no Spotify", MediaAccess.Command.PREVIOUS);
        addControl("▶︎", "Reproduzir no Spotify", MediaAccess.Command.PLAY);
        addControl("Ⅱ", "Pausar Spotify", MediaAccess.Command.PAUSE);
        addControl("⏭︎", "Próxima faixa no Spotify", MediaAccess.Command.NEXT);
        addControl("−", "Diminuir volume do Spotify", MediaAccess.Command.QUIETER);
        addControl("+", "Aumentar volume do Spotify", MediaAccess.Command.LOUDER);
        card.addView(controls, activity.spaced(-1));
        updateConnection();
    }

    private void addControl(String text, String accessibility, MediaAccess.Command command) {
        View view = activity.button(text, false, ignored -> run(() -> spotify.control(command)));
        view.setPadding(0, 0, 0, 0);
        view.setContentDescription(accessibility);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        if (controls.getChildCount() > 0) params.leftMargin = activity.dp(4);
        controls.addView(view, params);
    }

    private void updateConnection() {
        boolean connected = spotify.connected();
        controls.setVisibility(connected ? View.VISIBLE : View.GONE);
        connect.setText(connected ? "Conta" : "Conectar");
        if (!connected) {
            tracks.removeAllViews();
            status.setText("Conecte sua conta para ver as últimas faixas.");
        }
    }

    private void configure() {
        if (spotify.connected()) {
            new AlertDialog.Builder(activity).setTitle("Conta do Spotify")
                .setItems(new String[]{"Atualizar últimas faixas", "Desconectar"}, (dialog, option) -> {
                    if (option == 0) refresh();
                    else run(spotify::disconnect);
                }).show();
            return;
        }
        EditText input = new EditText(activity);
        input.setSingleLine(true);
        input.setHint("Client ID do Spotify");
        input.setText(spotify.clientId());
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle("Conectar Spotify")
            .setMessage("Cadastre br.com.aurora.spotify://callback como Redirect URI no Spotify for Developers. Copie apenas o Client ID aqui.")
            .setView(input).setPositiveButton("Autorizar", null).setNegativeButton("Cancelar", null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            try {
                Uri url = spotify.authorize(input.getText().toString().trim());
                activity.startActivity(new Intent(Intent.ACTION_VIEW, url));
                dialog.dismiss();
            } catch (Exception invalid) {
                input.setError("Confira o Client ID e se há um navegador disponível.");
            }
        });
    }

    void accept(Uri redirect) {
        run(() -> spotify.complete(redirect));
    }

    void refresh() {
        if (!spotify.connected() || loading) return;
        loading = true;
        status.setText("Buscando últimas faixas…");
        worker.execute(() -> {
            try {
                List<Spotify.Track> latest = spotify.recent();
                activity.runOnUiThread(() -> {
                    if (activity.isDestroyed()) return;
                    loading = false;
                    updateConnection();
                    if (!spotify.connected()) return;
                    render(latest);
                });
            } catch (Exception failure) {
                activity.runOnUiThread(() -> {
                    if (activity.isDestroyed()) return;
                    loading = false;
                    status.setText(Spotify.message(failure));
                });
            }
        });
    }

    private void render(List<Spotify.Track> latest) {
        tracks.removeAllViews();
        status.setText(latest.isEmpty() ? "Nenhuma faixa recente encontrada." : "Últimas reproduzidas");
        for (Spotify.Track track : latest) {
            String label = track.title + (track.artist.isEmpty() ? "" : " · " + track.artist);
            android.widget.Button button = activity.button(label, false, view -> run(() -> spotify.play(track)));
            button.setGravity(android.view.Gravity.CENTER_VERTICAL | android.view.Gravity.START);
            button.setMaxLines(1);
            button.setEllipsize(android.text.TextUtils.TruncateAt.END);
            tracks.addView(button, activity.spaced(-1));
        }
    }

    private void run(Action action) {
        worker.execute(() -> {
            try {
                action.perform();
                activity.runOnUiThread(() -> {
                    if (activity.isDestroyed()) return;
                    updateConnection();
                    refresh();
                });
            } catch (Exception failure) {
                activity.runOnUiThread(() -> {
                    if (!activity.isDestroyed()) status.setText(Spotify.message(failure));
                });
            }
        });
    }

    void close() { worker.shutdownNow(); }

    private interface Action { void perform() throws Exception; }
}
