package br.com.aurora;

import android.Manifest;
import android.content.ContentUris;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.provider.CalendarContract.Instances;
import android.provider.CalendarContract.Calendars;
import java.util.regex.Pattern;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class Agenda {
    private static final DateTimeFormatter DISPLAY = DateTimeFormatter.ofPattern("EEE, HH:mm", new Locale("pt", "BR"));

    static final class Entry {
        final String title, time;
        Entry(String title, String time) { this.title = title; this.time = time; }
    }

    static boolean allowed(Context context) {
        return context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED;
    }

    private static final Pattern REQUEST = Pattern.compile(
        "^(?:(?:por favor|clo) )?(?:(?:leia|le|ler|mostre|mostra|abra|abre|consulte|consulta|veja|ve|ver) "
        + "(?:(?:pra mim|para mim) )?(?:(?:a|na) )?)?"
        + "(?:(?:minha |a )?agenda(?: (?:de )?hoje)?|"
        + "(?:(?:como esta|o que (?:eu )?tenho|o que tem|tem algo) (?:hoje )?na (?:minha )?agenda(?: hoje)?)|"
        + "(?:(?:quais sao )?(?:os |meus )?compromissos (?:de )?hoje)|"
        + "(?:(?:qual e )?(?:o )?(?:meu )?proximo compromisso))(?: por favor)?$");

    static boolean asked(String question) { return REQUEST.matcher(RadioStations.normalized(question)).matches(); }

    static boolean hasCalendars(Context context) {
        try (Cursor rows = context.getContentResolver().query(Calendars.CONTENT_URI,
            new String[]{Calendars._ID}, Calendars.VISIBLE + " = 1 AND " + Calendars.SYNC_EVENTS + " = 1",
            null, null)) {
            return rows != null && rows.moveToFirst();
        }
    }

    static String spoken(List<Entry> entries, boolean today, boolean nextOnly) {
        if (entries.isEmpty()) return today ? "Sem compromissos restantes hoje." : "Sem compromissos nos próximos dias.";
        if (nextOnly || entries.size() == 1) {
            Entry first = entries.get(0);
            return "Próximo compromisso: " + first.title + ". " + first.time + ".";
        }
        StringBuilder reply = new StringBuilder(today ? "Hoje, você tem: " : "Seus próximos compromissos são: ");
        for (Entry entry : entries) reply.append(entry.title).append(", ").append(entry.time).append(". ");
        return reply.toString().trim();
    }

    static List<Entry> upcoming(Context context, boolean todayOnly) {
        List<Entry> entries = new ArrayList<>();
        ZoneId zone = ZoneId.systemDefault();
        long now = System.currentTimeMillis();
        long begin = LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli();
        long end = LocalDate.now(zone).plusDays(todayOnly ? 1 : 7).atStartOfDay(zone).toInstant().toEpochMilli();
        Uri.Builder builder = Instances.CONTENT_URI.buildUpon();
        ContentUris.appendId(builder, begin);
        ContentUris.appendId(builder, end);
        try (Cursor rows = context.getContentResolver().query(builder.build(),
                new String[]{Instances.TITLE, Instances.BEGIN, Instances.ALL_DAY},
                Instances.VISIBLE + " = 1 AND " + Instances.END + " > ? AND (" + Instances.STATUS
                    + " IS NULL OR " + Instances.STATUS + " <> ?)",
                new String[]{Long.toString(now), Integer.toString(Instances.STATUS_CANCELED)},
                Instances.BEGIN + " ASC")) {
            if (rows == null) return entries;
            while (entries.size() < 3 && rows.moveToNext()) {
                String title = rows.getString(0);
                String time = rows.getInt(2) == 1 ? "Dia todo"
                    : Instant.ofEpochMilli(rows.getLong(1)).atZone(zone).format(DISPLAY);
                entries.add(new Entry(title == null || title.trim().isEmpty() ? "Compromisso" : title, time));
            }
        }
        return entries;
    }
}
