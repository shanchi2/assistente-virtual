package br.com.aurora;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.net.Uri;
import android.view.KeyEvent;
import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class MediaAccess {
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

    static void control(Context context, Command command) {
        AudioManager audio = context.getSystemService(AudioManager.class);
        if (command == Command.LOUDER || command == Command.QUIETER) {
            int direction = command == Command.LOUDER ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER;
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI);
            return;
        }
        int key;
        switch (command) {
            case PLAY: key = KeyEvent.KEYCODE_MEDIA_PLAY; break;
            case PAUSE: key = KeyEvent.KEYCODE_MEDIA_PAUSE; break;
            case NEXT: key = KeyEvent.KEYCODE_MEDIA_NEXT; break;
            case PREVIOUS: key = KeyEvent.KEYCODE_MEDIA_PREVIOUS; break;
            default: return;
        }
        audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key));
        audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
    }
}
