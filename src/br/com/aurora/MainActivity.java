package br.com.aurora;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class MainActivity extends Activity {
    private TextView status;
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            status.setText(VoiceService.status);
            status.postDelayed(this, 400);
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        int padding = (int) (32 * getResources().getDisplayMetrics().density);
        panel.setPadding(padding, padding * 2, padding, padding);

        TextView title = new TextView(this);
        title.setText("Aurora");
        title.setTextSize(36);
        panel.addView(title);

        TextView instructions = new TextView(this);
        instructions.setText("Ative a escuta e diga “Oi, Aurora”. Após o bip, pergunte “Que horas são?” ou “Qual é a data de hoje?”.");
        instructions.setTextSize(17);
        panel.addView(instructions);
        status = new TextView(this);
        status.setTextSize(17);
        status.setPadding(0, padding, 0, padding);
        panel.addView(status);
        addButton(panel, "Ativar escuta", view -> activate());
        addButton(panel, "Desativar escuta", view -> stopService(new Intent(this, VoiceService.class)));
        setContentView(panel);
    }

    private void addButton(LinearLayout panel, String label, View.OnClickListener action) {
        Button button = new Button(this);
        button.setText(label);
        button.setOnClickListener(action);
        panel.addView(button);
    }

    private void activate() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
        } else if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
                !getPreferences(0).getBoolean("asked_notifications", false)) {
            getPreferences(0).edit().putBoolean("asked_notifications", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2);
        } else {
            startForegroundService(new Intent(this, VoiceService.class));
        }
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(request, permissions, grants);
        if (request == 2 || (request == 1 && grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED)) {
            getWindow().getDecorView().post(this::activate);
        } else if (request == 1) {
            VoiceService.status = "Autorize o microfone para ativar a escuta.";
        }
    }

    @Override protected void onStart() {
        super.onStart();
        refresh.run();
    }

    @Override protected void onStop() {
        status.removeCallbacks(refresh);
        super.onStop();
    }
}
