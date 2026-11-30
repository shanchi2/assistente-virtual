package br.com.aurora;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.VolumeProvider;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class MediaAccess extends NotificationListenerService {
    static final String SPOTIFY = "com.spotify.music";
    static final String RADIO = "com.appmind.radios.br";
    private static final Pattern SPOTIFY_SEARCH =
        Pattern.compile("(?iu)^(?:busque|busca|buscar|procure|procura|procurar|pesquise|pesquisa|pesquisar|toque|toca|coloque|coloca) (.+?) no spotif[yi][?.!]*$");

    static final class Launch {
        final String application;
        final String query;
        Launch(String application, String query) {
            this.application = application;
            this.query = query;
        }
    }

    enum Command {
        PLAY, PAUSE, NEXT, PREVIOUS, LOUDER, QUIETER
    }

    static boolean allowed(Context context) {
        ComponentName component = new ComponentName(context, MediaAccess.class);
        if (Build.VERSION.SDK_INT >= 27) {
            return context.getSystemService(NotificationManager.class).isNotificationListenerAccessGranted(component);
        }
        String listeners = Settings.Secure.getString(context.getContentResolver(), "enabled_notification_listeners");
        if (listeners == null) return false;
        for (String listener : listeners.split(":")) {
            if (component.equals(ComponentName.unflattenFromString(listener))) return true;
        }
        return false;
    }

    static MediaController current(Context context) {
        if (!allowed(context)) return null;
        MediaSessionManager sessions = context.getSystemService(MediaSessionManager.class);
        MediaController idle = null;
        try {
            for (MediaController controller : sessions.getActiveSessions(new ComponentName(context, MediaAccess.class))) {
                String name = controller.getPackageName();
                if (!SPOTIFY.equals(name) && !RADIO.equals(name)) continue;
                PlaybackState state = controller.getPlaybackState();
                if (state == null) continue;
                if (state.getState() == PlaybackState.STATE_PLAYING
                    || state.getState() == PlaybackState.STATE_BUFFERING) return controller;
                if (idle == null) idle = controller;
            }
        } catch (SecurityException ignored) {
            return null;
        }
        return idle;
    }

    static String title(MediaController controller) {
        MediaMetadata metadata = controller.getMetadata();
        CharSequence title = metadata == null ? null : metadata.getDescription().getTitle();
        return title == null || title.length() == 0 ? name(controller.getPackageName()) : title.toString();
    }

    static String subtitle(MediaController controller) {
        MediaMetadata metadata = controller.getMetadata();
        CharSequence subtitle = metadata == null ? null : metadata.getDescription().getSubtitle();
        return subtitle == null || subtitle.length() == 0
            ? name(controller.getPackageName()) : subtitle + " · " + name(controller.getPackageName());
    }

    static String name(String app) { return SPOTIFY.equals(app) ? "Spotify" : "Rádio Ao Vivo"; }

    static Command command(String normalized) {
        switch (normalized) {
            case "pausar":
            case "pause":
            case "pausa":
            case "pause a musica":
            case "pausa a musica":
            case "pause o spotify":
            case "pausa o spotify":
            case "pause a radio":
            case "pausa a radio":
            case "pare a musica":
            case "parar a radio":
            case "pare a radio":
                return Command.PAUSE;
            case "retome":
            case "retoma":
            case "continuar":
            case "continue tocando":
            case "retome a musica":
            case "retome o spotify":
            case "retome a radio":
                return Command.PLAY;
            case "proxima":
            case "proxima musica":
            case "proxima faixa":
            case "pule a faixa":
            case "pula a faixa":
            case "pule a musica":
            case "pular faixa":
            case "pular musica":
                return Command.NEXT;
            case "anterior":
            case "faixa anterior":
            case "musica anterior":
            case "volte a faixa":
            case "volta a faixa":
                return Command.PREVIOUS;
            case "aumente o volume":
            case "aumenta o volume":
            case "aumentar volume":
            case "aumentar o volume":
            case "subir o volume":
            case "sobe o volume":
            case "mais alto":
                return Command.LOUDER;
            case "abaixe o volume":
            case "abaixa o volume":
            case "abaixar volume":
            case "abaixar o volume":
            case "baixar o volume":
            case "diminua o volume":
            case "diminui o volume":
            case "mais baixo":
                return Command.QUIETER;
            default:
                return null;
        }
    }

    static String normalize(String phrase) {
        return Normalizer.normalize(phrase, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
            .toLowerCase(Locale.ROOT).replaceAll("[?.!]+$", "").trim().replaceAll("\\s+", " ");
    }

    static Launch launchFor(String phrase, String normalized) {
        if (normalized.matches("(?:abre|abra|abrir)(?: o)? spotif[yi]")) return new Launch(SPOTIFY, "");
        if (normalized.matches("(?:abre|abra|abrir|toca|toque)(?: (?:o|a))? radio(?: ao vivo)?")) {
            return new Launch(RADIO, "");
        }
        Matcher match = SPOTIFY_SEARCH.matcher(phrase.trim());
        return match.matches() ? new Launch(SPOTIFY, match.group(1).trim()) : null;
    }

    static String open(Activity activity, Launch launch) {
        Intent intent;
        if (!launch.query.isEmpty()) {
            intent = new Intent(Intent.ACTION_VIEW, Uri.parse("spotify:search:" + Uri.encode(launch.query)))
                .setPackage(SPOTIFY);
        } else {
            intent = activity.getPackageManager().getLaunchIntentForPackage(launch.application);
        }
        try {
            if (intent != null) {
                activity.startActivity(intent);
                return null;
            }
        } catch (ActivityNotFoundException ignored) {
            // Open the public service if there is no installed app for the action.
        }
        String address = SPOTIFY.equals(launch.application)
            ? "https://open.spotify.com/" + (launch.query.isEmpty() ? "" : "search/" + Uri.encode(launch.query))
            : "https://www.radio-ao-vivo.com/";
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(address)));
            return null;
        } catch (ActivityNotFoundException ignored) {
            return "Nenhum aplicativo disponível para abrir " + name(launch.application) + ".";
        }
    }

    static boolean supports(PlaybackState state, long action) {
        return state != null && (state.getActions() & action) != 0;
    }

    static String control(Context context, Command command) {
        MediaController controller = current(context);
        if (command == Command.LOUDER || command == Command.QUIETER) {
            int step = command == Command.LOUDER ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER;
            MediaController.PlaybackInfo device = controller == null ? null : controller.getPlaybackInfo();
            if (device != null && device.getPlaybackType() == MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE) {
                if (device.getVolumeControl() == VolumeProvider.VOLUME_CONTROL_FIXED) {
                    return "Ajuste o volume no dispositivo que está tocando.";
                }
                controller.adjustVolume(step, AudioManager.FLAG_SHOW_UI);
            } else {
                context.getSystemService(AudioManager.class).adjustStreamVolume(
                    AudioManager.STREAM_MUSIC, step, AudioManager.FLAG_SHOW_UI);
            }
            return "";
        }
        if (!allowed(context)) return "Libere o acesso às notificações da Clô no painel de mídia.";
        if (controller == null) return "Abra o Spotify ou o Rádio Ao Vivo e comece a reprodução.";
        PlaybackState state = controller.getPlaybackState();
        MediaController.TransportControls controls = controller.getTransportControls();
        switch (command) {
            case PLAY:
                if (supports(state, PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PLAY_PAUSE)) {
                    controls.play();
                    return "";
                }
                break;
            case PAUSE:
                if (supports(state, PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE)) {
                    controls.pause();
                    return "";
                }
                if (supports(state, PlaybackState.ACTION_STOP)) {
                    controls.stop();
                    return "";
                }
                break;
            case NEXT:
                if (supports(state, PlaybackState.ACTION_SKIP_TO_NEXT)) {
                    controls.skipToNext();
                    return "";
                }
                break;
            case PREVIOUS:
                if (supports(state, PlaybackState.ACTION_SKIP_TO_PREVIOUS)) {
                    controls.skipToPrevious();
                    return "";
                }
                break;
            default:
                break;
        }
        return "Esse controle não está disponível na reprodução atual.";
    }
}
