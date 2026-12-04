package br.com.aurora;

import android.Manifest;
import android.content.ContentUris;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.provider.CalendarContract.Instances;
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

    static boolean asked(String question) {
        return RadioStations.normalized(question).matches(
            "(?:minha agenda|agenda de hoje|(?:como esta|o que tem|tem algo) na minha agenda(?: hoje)?|"
            + "(?:quais sao )?(?:meus )?compromissos (?:de )?hoje|(?:meu )?proximo compromisso)");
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
