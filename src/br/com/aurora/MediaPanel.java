package br.com.aurora;

import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

final class MediaPanel {
    private final MainActivity activity;
    private final ImageView artwork;
    private final TextView title, subtitle;
    private final Button previous, toggle, next, allowMedia;
    private long nextUpdate;
    private String artKey = "";

    MediaPanel(MainActivity activity, LinearLayout card) {
        this.activity = activity;
        LinearLayout head = activity.row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        artwork = new ImageView(activity);
        artwork.setScaleType(ImageView.ScaleType.CENTER_CROP);
        artwork.setBackground(activity.surface(0xFF3A3358, 12));
        artwork.setClipToOutline(true);
        LinearLayout.LayoutParams art = new LinearLayout.LayoutParams(activity.dp(54), activity.dp(54));
        art.rightMargin = activity.dp(12);
        head.addView(artwork, art);
        LinearLayout metadata = activity.column();
        title = activity.label("Mídia", 21, MainActivity.TEXT);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        subtitle = activity.label("Spotify e Rádio Ao Vivo", 14, MainActivity.MUTED);
        subtitle.setSingleLine(true);
        subtitle.setEllipsize(TextUtils.TruncateAt.END);
        metadata.addView(title);
        metadata.addView(subtitle);
        head.addView(metadata, new LinearLayout.LayoutParams(0, -2, 1));
        card.addView(head);

        LinearLayout shortcuts = activity.row();
        addButton(shortcuts, "Spotify", "Abrir Spotify", v -> open(new MediaAccess.Launch(MediaAccess.SPOTIFY, "")), false);
        addButton(shortcuts, "Rádio Ao Vivo", "Abrir Rádio Ao Vivo", v -> open(new MediaAccess.Launch(MediaAccess.RADIO, "")), false);
        card.addView(shortcuts, activity.spaced(-1));

        LinearLayout playback = activity.row();
        previous = addButton(playback, "⏮︎", "Faixa anterior", v -> send(MediaAccess.Command.PREVIOUS), true);
        toggle = addButton(playback, "▶︎", "Reproduzir", v -> send((MediaAccess.Command) v.getTag()), true);
        next = addButton(playback, "⏭︎", "Próxima faixa", v -> send(MediaAccess.Command.NEXT), true);
        addButton(playback, "−", "Diminuir volume", v -> send(MediaAccess.Command.QUIETER), true);
        addButton(playback, "+", "Aumentar volume", v -> send(MediaAccess.Command.LOUDER), true);
        card.addView(playback, activity.spaced(-1));

        allowMedia = activity.button("Habilitar controles de mídia", false, v -> new AlertDialog.Builder(activity)
            .setTitle("Acesso aos controles de mídia")
            .setMessage("Autorize a Clô na lista de acesso a notificações do Android. A Clô usa a permissão para consultar as sessões do Spotify e do Rádio Ao Vivo.")
            .setPositiveButton("Abrir configurações", (dialog, which) ->
                activity.startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)))
            .setNegativeButton("Cancelar", null).show());
        card.addView(allowMedia, activity.spaced(-1));
        refresh();
    }

    private Button addButton(LinearLayout row, String text, String accessibility,
                             View.OnClickListener action, boolean compact) {
        Button button = activity.button(text, false, action);
        button.setContentDescription(accessibility);
        if (compact) {
            button.setTextSize(19);
            button.setPadding(0, 0, 0, 0);
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        if (row.getChildCount() > 0) params.leftMargin = activity.dp(6);
        row.addView(button, params);
        return button;
    }

    void open(MediaAccess.Launch launch) {
        showError(MediaAccess.open(activity, launch));
    }

    private void send(MediaAccess.Command command) {
        showError(MediaAccess.control(activity, command));
        invalidateState();
    }

    private void showError(String error) {
        if (error != null && !error.isEmpty()) Toast.makeText(activity, error, Toast.LENGTH_SHORT).show();
    }

    void invalidateState() { nextUpdate = 0; }

    private static void enabled(Button button, boolean value) {
        button.setEnabled(value);
        button.setAlpha(value ? 1f : .42f);
    }

    void refresh() {
        long now = SystemClock.elapsedRealtime();
        if (now < nextUpdate) return;
        nextUpdate = now + 1000;
        allowMedia.setVisibility(MediaAccess.allowed(activity) ? View.GONE : View.VISIBLE);
        MediaController controller = MediaAccess.current(activity);
        PlaybackState state = controller == null ? null : controller.getPlaybackState();
        boolean playing = state != null && (state.getState() == PlaybackState.STATE_PLAYING
            || state.getState() == PlaybackState.STATE_BUFFERING);
        long toggleActions = PlaybackState.ACTION_PLAY_PAUSE | (playing
            ? PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_STOP : PlaybackState.ACTION_PLAY);
        enabled(toggle, MediaAccess.supports(state, toggleActions));
        enabled(previous, MediaAccess.supports(state, PlaybackState.ACTION_SKIP_TO_PREVIOUS));
        enabled(next, MediaAccess.supports(state, PlaybackState.ACTION_SKIP_TO_NEXT));
        toggle.setTag(playing ? MediaAccess.Command.PAUSE : MediaAccess.Command.PLAY);
        toggle.setText(playing ? "Ⅱ" : "▶︎");
        toggle.setContentDescription(playing ? "Pausar" : "Reproduzir");
        String name = controller == null ? "Mídia" : MediaAccess.title(controller);
        String description = controller == null ? "Spotify e Rádio Ao Vivo" : MediaAccess.subtitle(controller);
        title.setText(name);
        subtitle.setText(description);
        String key = controller == null ? "" : controller.getPackageName() + '|' + name + '|' + description;
        if (!key.equals(artKey) || controller == null) {
            artKey = key;
            MediaMetadata metadata = controller == null ? null : controller.getMetadata();
            Bitmap bitmap = metadata == null ? null : metadata.getDescription().getIconBitmap();
            artwork.setImageBitmap(bitmap);
            artwork.setVisibility(bitmap == null ? View.GONE : View.VISIBLE);
        }
    }
}
