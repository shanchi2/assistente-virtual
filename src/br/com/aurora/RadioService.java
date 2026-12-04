package br.com.aurora;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import java.util.List;

public final class RadioService extends Service {
    static final class Display {
        final String name, detail, address;
        final int volume;
        final boolean playing;
        Display(String name, String detail, String address, int volume, boolean playing) {
            this.name = name;
            this.detail = detail;
            this.address = address;
            this.volume = volume;
            this.playing = playing;
        }
    }

    static volatile Display display = new Display("Rádio", "Escolha uma estação", "", 70, false);
    private static RadioService live;
    private static boolean ducked;
    private final Handler main = new Handler(Looper.getMainLooper());
    private RadioStations.Station station;
    private MediaPlayer player;
    private AudioFocusRequest focus;
    private int volume;
    private boolean playing;

    static boolean play(Context context, RadioStations.Station station) {
        if (station == null) return false;
        if (live != null) {
            live.tune(station);
            return true;
        }
        Intent intent = new Intent(context, RadioService.class).putExtra("name", station.name)
            .putExtra("address", station.address);
        try {
            context.startForegroundService(intent);
            return true;
        } catch (IllegalStateException | SecurityException blocked) {
            return false;
        }
    }

    static void duck(boolean shouldDuck) {
        ducked = shouldDuck;
        if (live != null) live.applyVolume();
    }

    static String command(Context context, RadioStations.Command command) {
        List<RadioStations.Station> stations = RadioStations.saved(context);
        switch (command.action) {
            case DEMO:
                return play(context, RadioStations.demo()) ? "" : "Abra a Clô para reproduzir o teste de som.";
            case TUNE:
                RadioStations.Station requested = RadioStations.find(stations, command.station);
                if (requested == null && command.station == null) {
                    return play(context, RadioStations.demo())
                        ? "" : "Abra a Clô para ligar o rádio.";
                }
                if (requested == null) return "Não encontrei essa estação. Veja os nomes salvos no cartão Rádio.";
                return play(context, requested) ? "" : "Abra o painel da Clô para ligar a rádio.";
            case NEXT:
            case PREVIOUS:
                RadioStations.Station adjacent = RadioStations.adjacent(stations, display.address,
                    command.action == RadioStations.Action.NEXT ? 1 : -1);
                if (adjacent == null) return "Adicione uma estação no cartão Rádio.";
                return play(context, adjacent) ? "" : "Abra o painel da Clô para ligar a rádio.";
            case PAUSE:
                if (live != null) live.pause();
                return "";
            case RESUME:
                if (!display.address.isEmpty()) {
                    return play(context, new RadioStations.Station(display.name, display.address)) ? ""
                        : "Abra o painel da Clô para retomar a rádio.";
                }
                return "Escolha uma estação no cartão Rádio.";
            case LOUDER:
            case QUIETER:
                int change = command.action == RadioStations.Action.LOUDER ? 10 : -10;
                if (live != null) live.setVolume(live.volume + change);
                else context.getSystemService(AudioManager.class).adjustStreamVolume(AudioManager.STREAM_MUSIC,
                    change > 0 ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI);
                return "";
            default: return "";
        }
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        live = this;
        volume = getSharedPreferences("clo_radio", MODE_PRIVATE).getInt("volume", 70);
        getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel("radio", "Rádio", NotificationManager.IMPORTANCE_LOW));
    }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (intent == null || "pause".equals(intent.getAction())) {
            pause();
            return START_NOT_STICKY;
        }
        String address = intent.getStringExtra("address");
        if (address != null && (RadioStations.valid(address) || RadioStations.DEMO.equals(address))) {
            startForeground(2, notification("Conectando…"));
            tune(new RadioStations.Station(intent.getStringExtra("name"), address));
        } else stopSelf();
        return START_NOT_STICKY;
    }

    private void tune(RadioStations.Station selected) {
        releasePlayer();
        station = selected;
        update("Conectando…", false);
        try {
            AudioAttributes attributes = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
            focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attributes).setOnAudioFocusChangeListener(change -> {
                    if (change == AudioManager.AUDIOFOCUS_LOSS
                        || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT && !ducked) pause();
                    else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) duck(true);
                    else if (change == AudioManager.AUDIOFOCUS_GAIN) duck(false);
                }, main).build();
            if (getSystemService(AudioManager.class).requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                fail("O áudio está ocupado.");
                return;
            }
            player = new MediaPlayer();
            player.setAudioAttributes(attributes);
            if (RadioStations.DEMO.equals(selected.address)) {
                try (AssetFileDescriptor sample = getAssets().openFd("clo-demo.wav")) {
                    player.setDataSource(sample.getFileDescriptor(), sample.getStartOffset(), sample.getLength());
                }
            } else player.setDataSource(selected.address);
            player.setOnPreparedListener(media -> {
                if (media != player) return;
                try {
                    applyVolume();
                    media.start();
                    update("Tocando agora", true);
                } catch (IllegalStateException failure) { fail("Não consegui iniciar o áudio."); }
            });
            player.setOnErrorListener((media, what, extra) -> {
                if (media == player) fail("O áudio está indisponível.");
                return true;
            });
            player.setOnCompletionListener(media -> { if (media == player) pause(); });
            MediaPlayer preparing = player;
            main.postDelayed(() -> {
                if (player == preparing && !playing) fail("A estação demorou para responder.");
            }, 12000);
            player.prepareAsync();
        } catch (Exception failure) { fail("Não consegui abrir esse áudio."); }
    }

    private Notification notification(String detail) {
        PendingIntent open = PendingIntent.getActivity(this, 30, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 31, new Intent(this, RadioService.class).setAction("pause"),
            PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, "radio").setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(station == null ? "Rádio da Clô" : station.name).setContentText(detail)
            .setContentIntent(open).setOngoing(true)
            .addAction(new Notification.Action.Builder(null, "Parar", stop).build()).build();
    }

    private void update(String detail, boolean nowPlaying) {
        playing = nowPlaying;
        display = new Display(station == null ? "Rádio" : station.name, detail,
            station == null ? "" : station.address, volume, playing);
        if (player != null || "Conectando…".equals(detail)) {
            getSystemService(NotificationManager.class).notify(2, notification(detail));
        }
    }

    private void setVolume(int value) {
        volume = Math.max(0, Math.min(100, value));
        getSharedPreferences("clo_radio", MODE_PRIVATE).edit().putInt("volume", volume).apply();
        applyVolume();
        update(display.detail, playing);
    }

    private void applyVolume() {
        if (player == null) return;
        float gain = (volume / 100f) * (ducked ? 0.13f : 1f);
        player.setVolume(gain, gain);
    }

    private void pause() {
        releasePlayer();
        update("Pausado", false);
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private void fail(String detail) {
        releasePlayer();
        update(detail, false);
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private void releasePlayer() {
        if (player != null) {
            player.release();
            player = null;
        }
        if (focus != null) {
            getSystemService(AudioManager.class).abandonAudioFocusRequest(focus);
            focus = null;
        }
    }

    @Override public void onDestroy() {
        main.removeCallbacksAndMessages(null);
        releasePlayer();
        if (live == this) live = null;
        if (playing) update("Pausado", false);
        super.onDestroy();
    }
}
