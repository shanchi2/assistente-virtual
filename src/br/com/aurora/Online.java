package br.com.aurora;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.HttpsURLConnection;

final class Online {
    private static final Pattern WEATHER = Pattern.compile(
        "^(?:vai chover|chove|vai ter chuva|previs[aã]o do tempo|qual [ée] a previs[aã]o do tempo)(?: hoje)? (?:em|na cidade de|de|no|na) (.+?)(?: hoje)?[?.!]*$",
        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final String METEO = "https://open-meteo.com/";
    private static final String[] STATES = {
        "acre", "alagoas", "amapa", "amazonas", "bahia", "ceara", "distrito federal",
        "espirito santo", "goias", "maranhao", "mato grosso", "mato grosso do sul",
        "minas gerais", "para", "paraiba", "parana", "pernambuco", "piaui", "rio de janeiro",
        "rio grande do norte", "rio grande do sul", "rondonia", "roraima", "santa catarina",
        "sao paulo", "sergipe", "tocantins"
    };
    private static final String[] UF = {
        "ac", "al", "ap", "am", "ba", "ce", "df", "es", "go", "ma", "mt", "ms",
        "mg", "pa", "pb", "pr", "pe", "pi", "rj", "rn", "rs", "ro", "rr", "sc", "sp", "se", "to"
    };

    static final class Answer {
        final String text;
        final JSONArray sources;

        Answer(String text, JSONArray sources) {
            this.text = text;
            this.sources = sources;
        }

        Answer(String text) { this(text, new JSONArray()); }
    }

    private final SharedPreferences settings;
    private final ArrayList<JSONObject> conversation = new ArrayList<>();
    private String conversationServer;
    private String conversationToken;

    Online(Context context) { settings = preferences(context); }

    static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("aurora_online", Context.MODE_PRIVATE);
    }

    Answer ask(String question) throws Exception {
        Matcher weather = WEATHER.matcher(question.trim());
        if (weather.matches()) {
            Answer forecast = forecast(weather.group(1));
            if (forecast != null) return forecast;
        }
        String server = settings.getString("url", "");
        String token = settings.getString("token", "");
        if (server.isEmpty() || token.isEmpty()) {
            return new Answer("Para perguntas gerais e preços atuais, configure a IA no aplicativo.");
        }

        if (!server.equals(conversationServer) || !token.equals(conversationToken)) {
            conversation.clear();
            conversationServer = server;
            conversationToken = token;
        }
        JSONArray messages = new JSONArray(conversation);
        messages.put(message("user", question));
        JSONObject data = request(server, token, new JSONObject().put("messages", messages));
        String answer = data.getString("answer").trim();
        if (answer.isEmpty()) throw new IOException("Resposta vazia");
        conversation.add(message("user", question));
        conversation.add(message("assistant", answer));
        if (conversation.size() > 6) conversation.subList(0, 2).clear();
        JSONArray sources = data.optJSONArray("sources");
        return new Answer(answer, sources == null ? new JSONArray() : sources);
    }

    private static JSONObject message(String role, String text) throws Exception {
        return new JSONObject().put("role", role).put("content", text);
    }

    static boolean isHttps(String address) {
        try {
            URL url = new URL(address);
            return "https".equals(url.getProtocol()) && !url.getHost().isEmpty()
                && url.getUserInfo() == null && url.getRef() == null;
        } catch (IOException invalid) {
            return false;
        }
    }

    private Answer forecast(String query) throws Exception {
        String city = query.trim();
        String state = "";
        String normalized = normalize(city);
        // Match the longest state names first so Mato Grosso do Sul stays intact.
        int stateLength = 0;
        for (int index = 0; index < STATES.length; index++) {
            for (String suffix : new String[]{STATES[index], UF[index]}) {
                if (suffix.length() <= stateLength) continue;
                Matcher ending = Pattern.compile("(?:,\\s*|\\s+(?:no |na |em )?)"
                    + Pattern.quote(suffix) + "$").matcher(normalized);
                if (ending.find() && ending.start() > 0) {
                    state = STATES[index];
                    stateLength = suffix.length();
                    city = query.substring(0, ending.start()).trim();
                }
            }
        }
        String search = "https://geocoding-api.open-meteo.com/v1/search?count=30&language=pt&countryCode=BR&name="
            + URLEncoder.encode(city, "UTF-8");
        JSONArray results = request(search, null, null).optJSONArray("results");
        ArrayList<JSONObject> places = new ArrayList<>();
        for (int index = 0; results != null && index < results.length(); index++) {
            JSONObject place = results.getJSONObject(index);
            if (cityKey(place.getString("name")).equals(cityKey(city))
                    && (state.isEmpty() || normalize(place.optString("admin1")).equals(state))) {
                places.add(place);
            }
        }

        if (places.isEmpty()) {
            if (settings.getString("url", "").isEmpty()) {
                return new Answer("Não encontrei essa cidade. Tente repetir o nome e o estado ou digitar a pergunta no app.");
            }
            return null;
        }
        if (places.size() > 1) {
            return new Answer("Encontrei mais de um lugar chamado " + city
                + ". Repita a pergunta incluindo o estado.");
        }
        JSONObject place = places.get(0);
        String weatherUrl = "https://api.open-meteo.com/v1/forecast?daily=precipitation_probability_max"
            + "&timezone=auto&forecast_days=1&latitude=" + place.getDouble("latitude")
            + "&longitude=" + place.getDouble("longitude");
        JSONObject daily = request(weatherUrl, null, null).getJSONObject("daily");
        JSONArray probabilities = daily.getJSONArray("precipitation_probability_max");
        if (probabilities.isNull(0)) return new Answer("A previsão de chuva está indisponível para essa cidade.");
        int chance = probabilities.getInt(0);
        String location = place.getString("name") + ", " + place.optString("admin1");
        return new Answer("Em " + location + ", a previsão de hoje indica chance de chuva de até "
            + chance + " por cento. Fonte: Open-Meteo.",
            new JSONArray().put(new JSONObject().put("title", "Open-Meteo").put("url", METEO)));
    }

    private static String normalize(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
            .toLowerCase(Locale.ROOT);
    }

    private static String cityKey(String value) { return normalize(value).replaceAll("\\s+", ""); }

    private static JSONObject request(String address, String token, JSONObject body) throws Exception {
        if (!isHttps(address)) throw new IOException("Use um endereço HTTPS");
        HttpsURLConnection connection = (HttpsURLConnection) new URL(address).openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(7000);
            connection.setReadTimeout(body == null ? 7000 : 45000);
            connection.setRequestProperty("Accept", "application/json");
            if (body != null) {
                byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
                connection.setRequestMethod("POST");
                connection.setRequestProperty("Authorization", "Bearer " + token);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                connection.setFixedLengthStreamingMode(payload.length);
                connection.setDoOutput(true);
                try (java.io.OutputStream output = connection.getOutputStream()) { output.write(payload); }
            }
            int status = connection.getResponseCode();
            if (status == 401 || status == 403) throw new SecurityException("Token recusado");
            if (status != 200) throw new IOException("Falha HTTP " + status);
            try (InputStream input = connection.getInputStream()) {
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                byte[] buffer = new byte[4096];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (output.size() + count > 262144) throw new IOException("Resposta grande demais");
                    output.write(buffer, 0, count);
                }
                return new JSONObject(output.toString("UTF-8"));
            }
        } finally {
            connection.disconnect();
        }
    }
}
