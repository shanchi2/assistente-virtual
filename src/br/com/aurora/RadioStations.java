package br.com.aurora;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.net.URL;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class RadioStations {
    static final String DEMO = "asset:clo-demo.wav";
    private static final Pattern DEMO_COMMAND = Pattern.compile("^(?:(?:toque|toca|tocar|faca|faz) (?:o |um )?)?(?:o )?teste (?:de )?(?:som|audio|sol)$");
    private static final Pattern TUNE = Pattern.compile(
        "^(?:toque|toca|tocar|coloque|coloca|sintonize|sintoniza|abra|abre|troque para|mude para)(?: (?:a|na|o))? radio(?: (.+))?$");

    enum Action { DEMO, TUNE, NEXT, PREVIOUS, PAUSE, RESUME, LOUDER, QUIETER }

    static final class Station {
        final String name, address;
        Station(String name, String address) { this.name = name; this.address = address; }
    }

    static final class Command {
        final Action action;
        final String station;
        Command(Action action, String station) { this.action = action; this.station = station; }
    }

    static String normalized(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
            .toLowerCase(Locale.ROOT).replaceAll("[?.!]+$", "").trim().replaceAll("\\s+", " ");
    }

    static Command parse(String value) {
        String text = normalized(value).replaceFirst("^por favor ", "").replaceFirst(" por favor$", "");
        if (DEMO_COMMAND.matcher(text).matches()) return new Command(Action.DEMO, null);
        if (text.matches("(?:(?:ligue|liga|ligar|bota|bote|poe) )?(?:a )?radio(?: ao vivo)?")) return new Command(Action.TUNE, null);
        Matcher tune = TUNE.matcher(text);
        if (tune.matches()) {
            String station = tune.group(1);
            return new Command(Action.TUNE, "ao vivo".equals(station) ? null : station);
        }
        switch (text) {
            case "pausa": case "pause": case "pause a radio": case "pausa a radio": case "pare a radio":
            case "para a radio": case "pare de tocar": return new Command(Action.PAUSE, null);
            case "continue": case "continue tocando": case "volta a tocar": case "retome a radio":
                return new Command(Action.RESUME, null);
            case "proxima radio": case "proxima estacao": case "troque de radio": case "troca de radio":
                return new Command(Action.NEXT, null);
            case "radio anterior": case "estacao anterior": return new Command(Action.PREVIOUS, null);
            case "aumente o volume": case "aumenta o volume": case "aumentar o volume": case "sobe o volume":
            case "mais alto": return new Command(Action.LOUDER, null);
            case "abaixe o volume": case "abaixa o volume": case "abaixar o volume": case "baixa o volume":
            case "diminua o volume": case "mais baixo": return new Command(Action.QUIETER, null);
            default: return null;
        }
    }

    static Station demo() { return new Station("Teste de som da Clô", DEMO); }

    static boolean valid(String address) {
        try {
            URL url = new URL(address);
            return "https".equals(url.getProtocol()) && !url.getHost().isEmpty()
                && url.getUserInfo() == null && url.getRef() == null;
        } catch (Exception invalid) { return false; }
    }

    static List<Station> saved(Context context) {
        List<Station> result = new ArrayList<>();
        try {
            JSONArray values = new JSONArray(context.getSharedPreferences("clo_radio", Context.MODE_PRIVATE)
                .getString("stations", "[]"));
            for (int i = 0; i < values.length(); i++) {
                JSONObject station = values.optJSONObject(i);
                if (station == null) continue;
                String name = station.optString("name");
                String address = station.optString("address");
                if (!name.isEmpty() && valid(address)) result.add(new Station(name, address));
            }
        } catch (org.json.JSONException ignored) {}
        return result;
    }

    static void store(Context context, List<Station> stations) {
        JSONArray values = new JSONArray();
        for (Station station : stations) {
            try {
                values.put(new JSONObject().put("name", station.name).put("address", station.address));
            } catch (org.json.JSONException invalid) {
                throw new IllegalArgumentException(invalid);
            }
        }
        context.getSharedPreferences("clo_radio", Context.MODE_PRIVATE).edit()
            .putString("stations", values.toString()).apply();
    }

    static Station find(List<Station> stations, String requested) {
        if (requested == null || requested.isEmpty()) return stations.isEmpty() ? null : stations.get(0);
        String key = normalized(requested);
        Station match = null;
        for (Station station : stations) {
            String name = normalized(station.name).replaceFirst("^radio ", "");
            if (key.equals(name)) return station;
            if (name.startsWith(key + " ")) {
                if (match != null) return null;
                match = station;
            }
        }
        return match;
    }

    static Station adjacent(List<Station> stations, String current, int step) {
        if (stations.isEmpty()) return null;
        for (int i = 0; i < stations.size(); i++) {
            if (stations.get(i).address.equals(current)) {
                return stations.get(Math.floorMod(i + step, stations.size()));
            }
        }
        return stations.get(step < 0 ? stations.size() - 1 : 0);
    }
}
