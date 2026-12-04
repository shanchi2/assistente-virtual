package br.com.aurora;

import android.app.AlertDialog;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.List;

final class RadioPanel {
    private final MainActivity activity;
    private final TextView name, status;
    private final Button play;
    private RadioService.Display rendered;

    RadioPanel(MainActivity activity, LinearLayout card) {
        this.activity = activity;
        LinearLayout head = activity.row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = activity.label("Rádio", 20, MainActivity.TEXT);
        title.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        head.addView(activity.button("Estações", false, view -> stations()));
        card.addView(head);
        name = activity.label("", 16, MainActivity.TEXT);
        name.setMaxLines(activity.compact() ? 1 : 2);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        status = activity.label("", 13, MainActivity.MUTED);
        status.setMaxLines(activity.compact() ? 1 : 2);
        status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        card.addView(name, activity.spaced(-1));
        card.addView(status);

        LinearLayout controls = activity.row();
        action(controls, "⏮", "Estação anterior", RadioStations.Action.PREVIOUS);
        play = action(controls, "▶", "Reproduzir", null);
        action(controls, "⏭", "Próxima estação", RadioStations.Action.NEXT);
        if (activity.compact()) {
            action(controls, "−", "Diminuir o volume", RadioStations.Action.QUIETER);
            action(controls, "+", "Aumentar o volume", RadioStations.Action.LOUDER);
            card.addView(controls, activity.spaced(-1));
        } else {
            card.addView(controls, activity.spaced(-1));
            LinearLayout volume = activity.row();
            action(volume, "−", "Diminuir o volume", RadioStations.Action.QUIETER);
            TextView volumeTitle = activity.label("Volume", 13, MainActivity.MUTED);
            volumeTitle.setGravity(Gravity.CENTER);
            volume.addView(volumeTitle, new LinearLayout.LayoutParams(0, -1, 1));
            action(volume, "+", "Aumentar o volume", RadioStations.Action.LOUDER);
            card.addView(volume, activity.spaced(-1));
        }
        render();
    }

    void render() {
        RadioService.Display state = RadioService.display;
        if (rendered == state) return;
        rendered = state;
        name.setText(state.address.isEmpty() ? "Nenhuma estação em reprodução" : state.name);
        status.setText(state.detail + (state.address.isEmpty() ? "" : " · " + state.volume + "%"));
        boolean active = state.playing || "Conectando…".equals(state.detail);
        play.setText(active ? "Ⅱ" : "▶");
        play.setContentDescription(active ? "Pausar" : "Reproduzir");
    }

    private Button action(LinearLayout row, String glyph, String description, RadioStations.Action action) {
        Button button = activity.button(glyph, false, view -> {
            RadioStations.Action selected = action;
            if (selected == null) {
                RadioService.Display state = RadioService.display;
                if (state.address.isEmpty()) {
                    stations();
                    return;
                }
                selected = state.playing || "Conectando…".equals(state.detail)
                    ? RadioStations.Action.PAUSE : RadioStations.Action.RESUME;
            }
            String hint = RadioService.command(activity, new RadioStations.Command(selected, null));
            if (!hint.isEmpty()) Toast.makeText(activity, hint, Toast.LENGTH_SHORT).show();
        });
        button.setPadding(0, 0, 0, 0);
        button.setTextSize(18);
        button.setContentDescription(description);
        LinearLayout.LayoutParams weights = new LinearLayout.LayoutParams(0, -2, 1);
        if (row.getChildCount() > 0) weights.leftMargin = activity.dp(6);
        row.addView(button, weights);
        return button;
    }

    private void stations() {
        List<RadioStations.Station> stations = RadioStations.saved(activity);
        String[] titles = new String[stations.size() + 1];
        for (int i = 0; i < stations.size(); i++) titles[i] = stations.get(i).name;
        titles[stations.size()] = "Teste de som (Clô)";
        AlertDialog.Builder dialog = new AlertDialog.Builder(activity).setTitle("Estações")
            .setItems(titles, (popup, index) -> {
                RadioStations.Station station = index == stations.size()
                    ? RadioStations.demo() : stations.get(index);
                if (!RadioService.play(activity, station)) Toast.makeText(activity, "Não consegui ligar o player.", Toast.LENGTH_SHORT).show();
            }).setPositiveButton("Adicionar", (popup, which) -> edit(stations))
            .setNegativeButton("Fechar", null);
        if (!stations.isEmpty()) dialog.setNeutralButton("Editar", (popup, which) -> chooseEdit(stations));
        dialog.show();
    }

    private void chooseEdit(List<RadioStations.Station> stations) {
        String[] titles = new String[stations.size()];
        for (int i = 0; i < stations.size(); i++) titles[i] = stations.get(i).name;
        new AlertDialog.Builder(activity).setTitle("Editar estação").setItems(titles, (dialog, i) -> edit(stations, i)).show();
    }

    private void edit(List<RadioStations.Station> stations) { edit(stations, -1); }

    private void edit(List<RadioStations.Station> stations, int index) {
        LinearLayout form = activity.column();
        form.setPadding(activity.dp(24), 0, activity.dp(24), 0);
        EditText label = new EditText(activity);
        label.setHint("Nome da rádio");
        label.setSingleLine(true);
        form.addView(label);
        EditText address = new EditText(activity);
        address.setHint("https://… (endereço direto do áudio)");
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        address.setSingleLine(true);
        form.addView(address);
        if (index >= 0) {
            label.setText(stations.get(index).name);
            address.setText(stations.get(index).address);
        }
        AlertDialog.Builder entry = new AlertDialog.Builder(activity)
            .setTitle(index >= 0 ? "Editar estação" : "Adicionar estação")
            .setMessage("Use o endereço direto de uma transmissão autorizada.")
            .setView(form).setNegativeButton("Cancelar", null).setPositiveButton("Salvar", null);
        if (index >= 0) entry.setNeutralButton("Remover", (dialog, which) -> {
            stations.remove(index);
            RadioStations.store(activity, stations);
        });
        AlertDialog dialog = entry.create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String title = label.getText().toString().trim();
            String link = address.getText().toString().trim();
            if (title.isEmpty() || title.length() > 60) {
                label.setError("Use um nome de até 60 caracteres.");
                return;
            }
            if (!RadioStations.valid(link)) {
                address.setError("Use um endereço HTTPS válido.");
                return;
            }
            RadioStations.Station station = new RadioStations.Station(title, link);
            if (index >= 0) stations.set(index, station);
            else stations.add(station);
            RadioStations.store(activity, stations);
            dialog.dismiss();
            stations();
        });
    }
}
