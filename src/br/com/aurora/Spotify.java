package br.com.aurora;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Base64;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import javax.net.ssl.HttpsURLConnection;

final class Spotify {
    static final String REDIRECT = "br.com.aurora.spotify://callback";
    private static final String ACCOUNTS = "https://accounts.spotify.com";
    private static final String PLAYER = "https://api.spotify.com/v1/me/player";
    private static final Object SESSION = new Object();
    private final SharedPreferences prefs;

    Spotify(Context context) { prefs = context.getSharedPreferences("clo_spotify", Context.MODE_PRIVATE); }

    static final class Track {
        final String uri, title, artist;
        Track(String uri, String title, String artist) {
            this.uri = uri;
            this.title = title;
            this.artist = artist;
        }
    }

    String clientId() { return prefs.getString("client", ""); }
    boolean connected() { return !prefs.getString("refresh", "").isEmpty(); }

    Uri authorize(String client) throws Exception {
        if (!client.matches("[a-fA-F0-9]{32}")) throw new IOException("Informe o Client ID do Spotify.");
        String verifier = random(48);
        String state = random(24);
        String challenge = base64(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        SharedPreferences.Editor pending = prefs.edit().putString("client", client)
            .putString("state", state).putString("verifier", verifier);
        if (!client.equals(clientId())) pending.remove("refresh").remove("access").remove("expires");
        pending.apply();
        return Uri.parse(ACCOUNTS + "/authorize").buildUpon()
            .appendQueryParameter("client_id", client)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", REDIRECT)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("state", state)
            .appendQueryParameter("scope", "user-read-recently-played user-read-playback-state user-modify-playback-state")
            .build();
    }

    synchronized void complete(Uri redirect) throws Exception {
        String state = prefs.getString("state", "");
        String verifier = prefs.getString("verifier", "");
        if (state.isEmpty() || verifier.isEmpty() || !"br.com.aurora.spotify".equals(redirect.getScheme())
            || !"callback".equals(redirect.getHost()) || !state.equals(redirect.getQueryParameter("state"))) {
            throw new IOException("Autorização do Spotify expirada. Conecte novamente.");
        }
        prefs.edit().remove("state").remove("verifier").apply();
        String code = redirect.getQueryParameter("code");
        if (code == null || code.isEmpty()) throw new IOException("A conexão com o Spotify foi cancelada.");
        saveToken(exchange("grant_type", "authorization_code", "code", code, "client_id", clientId(),
            "redirect_uri", REDIRECT, "code_verifier", verifier));
    }

    synchronized void disconnect() {
        prefs.edit().remove("state").remove("verifier").remove("access").remove("refresh").remove("expires").apply();
    }

    List<Track> recent() throws Exception {
        JSONArray items = api(PLAYER + "/recently-played?limit=5", "GET", null).optJSONArray("items");
        List<Track> tracks = new ArrayList<>();
        for (int index = 0; items != null && index < items.length(); index++) {
            JSONObject item = items.optJSONObject(index);
            JSONObject track = item == null ? null : item.optJSONObject("track");
            if (track == null || !track.optString("uri").matches("spotify:track:[a-zA-Z0-9]+")) continue;
            JSONArray artists = track.optJSONArray("artists");
            JSONObject artist = artists == null ? null : artists.optJSONObject(0);
            tracks.add(new Track(track.getString("uri"), track.optString("name", "Faixa"),
                artist == null ? "" : artist.optString("name")));
        }
        return tracks;
    }

    void play(Track track) throws Exception {
        api(PLAYER + "/play", "PUT", new JSONObject().put("uris", new JSONArray().put(track.uri)).toString());
    }

    void control(MediaAccess.Command command) throws Exception {
        switch (command) {
            case NEXT: api(PLAYER + "/next", "POST", null); break;
            case PREVIOUS: api(PLAYER + "/previous", "POST", null); break;
            case PLAY: api(PLAYER + "/play", "PUT", null); break;
            case PAUSE: api(PLAYER + "/pause", "PUT", null); break;
            case LOUDER:
            case QUIETER:
                JSONObject device = api(PLAYER, "GET", null).optJSONObject("device");
                if (device == null || !device.optBoolean("is_active")) {
                    throw new PlayerError("Comece a tocar no Spotify do dispositivo desejado.");
                }
                if (!device.optBoolean("supports_volume") || device.isNull("volume_percent")) {
                    throw new PlayerError("Este dispositivo não oferece volume pelo Spotify.");
                }
                int current = device.getInt("volume_percent");
                int volume = Math.max(0, Math.min(100, current + (command == MediaAccess.Command.LOUDER ? 10 : -10)));
                api(PLAYER + "/volume?volume_percent=" + volume, "PUT", null);
                break;
        }
    }

    private JSONObject api(String url, String method, String body) throws Exception {
        String token = token(false, "");
        try {
            return request(url, method, token, "application/json", body);
        } catch (HttpError failure) {
            if (failure.code != 401) throw failure;
            return request(url, method, token(true, token), "application/json", body);
        }
    }

    private String token(boolean retry, String rejected) throws Exception {
        synchronized (SESSION) {
            String current = prefs.getString("access", "");
            if (prefs.getLong("expires", 0L) > System.currentTimeMillis() + 30_000
                && !current.isEmpty() && (!retry || !current.equals(rejected))) return current;
            String refresh = prefs.getString("refresh", "");
            if (refresh.isEmpty()) throw new IOException("Conecte sua conta do Spotify.");
            JSONObject data = exchange("grant_type", "refresh_token", "refresh_token", refresh, "client_id", clientId());
            return saveToken(data);
        }
    }

    private String saveToken(JSONObject data) throws Exception {
        String access = data.getString("access_token");
        SharedPreferences.Editor update = prefs.edit().putString("access", access)
            .putLong("expires", System.currentTimeMillis() + 1000L * data.optLong("expires_in", 3600));
        if (data.has("refresh_token")) update.putString("refresh", data.getString("refresh_token"));
        update.apply();
        return access;
    }

    private static JSONObject exchange(String... fields) throws Exception {
        StringBuilder form = new StringBuilder();
        for (int i = 0; i < fields.length; i += 2) {
            if (i > 0) form.append('&');
            form.append(fields[i]).append('=').append(URLEncoder.encode(fields[i + 1], "UTF-8"));
        }
        return request(ACCOUNTS + "/api/token", "POST", null, "application/x-www-form-urlencoded", form.toString());
    }

    private static JSONObject request(String url, String method, String token, String type, String body) throws Exception {
        HttpsURLConnection connection = (HttpsURLConnection) new URL(url).openConnection();
        try {
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(8000);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod(method);
            if (token != null) connection.setRequestProperty("Authorization", "Bearer " + token);
            if (body != null) {
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                connection.setRequestProperty("Content-Type", type);
                connection.setFixedLengthStreamingMode(bytes.length);
                connection.setDoOutput(true);
                try (OutputStream output = connection.getOutputStream()) { output.write(bytes); }
            }
            int code = connection.getResponseCode();
            if (code == 204) return new JSONObject();
            if (code < 200 || code >= 300) throw new HttpError(code);
            try (InputStream input = connection.getInputStream(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] data = new byte[4096];
                int size;
                while ((size = input.read(data)) != -1) {
                    if (output.size() + size > 256_000) throw new IOException("Resposta muito grande");
                    output.write(data, 0, size);
                }
                return output.size() == 0 ? new JSONObject() : new JSONObject(output.toString("UTF-8"));
            }
        } finally {
            connection.disconnect();
        }
    }

    static String message(Exception failure) {
        if (failure instanceof PlayerError) return failure.getMessage();
        if (failure instanceof HttpError) {
            switch (((HttpError) failure).code) {
                case 400: return "Confira o Client ID e o endereço de retorno do Spotify.";
                case 401: return "Sua sessão do Spotify expirou. Conecte novamente.";
                case 403: return "Confira o Premium e o acesso da sua conta no painel do Spotify.";
                case 404: return "Abra o Spotify e inicie uma reprodução nesse dispositivo.";
                case 429: return "O Spotify recebeu muitos pedidos. Tente de novo em instantes.";
                default: break;
            }
        }
        return "Não consegui conectar ao Spotify. Tente novamente.";
    }

    private static final class PlayerError extends IOException {
        PlayerError(String message) { super(message); }
    }

    private static final class HttpError extends IOException {
        final int code;
        HttpError(int code) { this.code = code; }
    }

    private static String random(int size) {
        byte[] bytes = new byte[size];
        new SecureRandom().nextBytes(bytes);
        return base64(bytes);
    }

    private static String base64(byte[] bytes) {
        return Base64.encodeToString(bytes, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }
}
