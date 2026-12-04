package br.com.aurora;

import android.graphics.Typeface;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

final class MediaPanel {
    private final MainActivity activity;

    MediaPanel(MainActivity activity, LinearLayout card) {
        this.activity = activity;
        TextView title = activity.label("Mídia", 21, MainActivity.TEXT);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        card.addView(title);
        card.addView(activity.label("Controle a reprodução ativa no Android", 14, MainActivity.MUTED));

        LinearLayout shortcuts = activity.row();
        addButton(shortcuts, "Spotify", "Abrir Spotify",
            view -> open(new MediaAccess.Launch(MediaAccess.SPOTIFY, "")), false);
        addButton(shortcuts, "Rádio Ao Vivo", "Abrir Rádio Ao Vivo",
            view -> open(new MediaAccess.Launch(MediaAccess.RADIO, "")), false);
        addButton(shortcuts, "YouTube", "Abrir YouTube",
            view -> open(new MediaAccess.Launch(MediaAccess.YOUTUBE, "")), false);
        card.addView(shortcuts, activity.spaced(-1));

        LinearLayout playback = activity.row();
        addControl(playback, "⏮︎", "Faixa anterior", MediaAccess.Command.PREVIOUS);
        addControl(playback, "▶︎", "Reproduzir", MediaAccess.Command.PLAY);
        addControl(playback, "Ⅱ", "Pausar", MediaAccess.Command.PAUSE);
        addControl(playback, "⏭︎", "Próxima faixa", MediaAccess.Command.NEXT);
        card.addView(playback, activity.spaced(-1));

        LinearLayout volume = activity.row();
        addControl(volume, "−", "Diminuir volume", MediaAccess.Command.QUIETER);
        addControl(volume, "+", "Aumentar volume", MediaAccess.Command.LOUDER);
        card.addView(volume, activity.spaced(-1));
    }

    private void addControl(LinearLayout group, String text, String label, MediaAccess.Command command) {
        addButton(group, text, label, view -> MediaAccess.control(activity, command), true);
    }

    private void addButton(LinearLayout row, String text, String label,
                           View.OnClickListener action, boolean compact) {
        Button button = activity.button(text, false, action);
        button.setContentDescription(label);
        if (compact) {
            button.setTextSize(19);
            button.setPadding(0, 0, 0, 0);
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        if (row.getChildCount() > 0) params.leftMargin = activity.dp(6);
        row.addView(button, params);
    }

    void open(MediaAccess.Launch launch) {
        String error = MediaAccess.open(activity, launch);
        if (error != null) Toast.makeText(activity, error, Toast.LENGTH_SHORT).show();
    }
}
