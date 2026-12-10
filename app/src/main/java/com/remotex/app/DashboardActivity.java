package com.remotex.app;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

@SuppressLint("SetTextI18n")
public class DashboardActivity extends AppCompatActivity {

    private static final long REFRESH_MS = 3000;

    private static final int GREEN = 0xFF4ADE80;
    private static final int CYAN = 0xFF22D3EE;
    private static final int BLUE = 0xFF3B82F6;
    private static final int PURPLE = 0xFFA78BFA;
    private static final int ORANGE = 0xFFFB923C;
    private static final int AMBER = 0xFFFBBF24;
    private static final int RED = 0xFFF87171;
    private static final int TRACK = 0xFF1B2B52;
    private static final int[] LETTER_COLORS = {BLUE, PURPLE, GREEN, ORANGE, CYAN, RED};

    private final OkHttpClient client = new OkHttpClient.Builder()
            .callTimeout(5, TimeUnit.SECONDS)
            .build();
    private final Handler handler = new Handler(Looper.getMainLooper());

    private TokenStore store;
    private String server;
    private String token;
    private boolean ready = false;
    private boolean showAll = false;
    private JSONArray lastAlerts = new JSONArray();

    private TextView statusText, healthText, pillText, pillDescription;
    private TextView downText, upText, liveText, viewAllText;
    private View alertDot, pill;
    private CircularGauge gauge;
    private Sparkline sparkHealth, sparkDown, sparkUp;
    private android.widget.LinearLayout processList;
    private Metric cpu, ram, disk, temp;

    /**
     * One small card: icon, name, big value, bar, sub text and wave chart.
     */
    private static class Metric {
        final TextView value, sub;
        final ProgressBar bar;
        final Sparkline spark;
        final int accent;

        Metric(View card, int icon, String label, int accent) {
            this.accent = accent;
            ImageView iconView = card.findViewById(R.id.metricIcon);
            iconView.setImageResource(icon);
            iconView.setColorFilter(accent);
            ((TextView) card.findViewById(R.id.metricLabel)).setText(label);
            value = card.findViewById(R.id.metricValue);
            sub = card.findViewById(R.id.metricSub);
            bar = card.findViewById(R.id.metricBar);
            spark = card.findViewById(R.id.metricSpark);
            spark.setColor(accent);
            bar.setProgressBackgroundTintList(ColorStateList.valueOf(TRACK));
            bar.setProgressTintList(ColorStateList.valueOf(accent));
        }

        void show(String valueText, String subText, double percent) {
            value.setText(valueText);
            sub.setText(subText);
            bar.setProgress((int) Math.round(percent));
            int color = percent >= 90 ? RED : accent;          // turns red when nearly full
            bar.setProgressTintList(ColorStateList.valueOf(color));
        }
    }

    private final Runnable poller = new Runnable() {
        @Override
        public void run() {
            refresh();
            handler.postDelayed(this, REFRESH_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        store = new TokenStore(this);
        if (!store.isPaired()) {
            goToPairing(null);
            return;
        }
        server = store.getServer();
        token = store.getToken();

        setContentView(R.layout.activity_dashboard);
        BottomBar.attach(this, BottomBar.HEALTH);

        statusText = findViewById(R.id.tvStatus);
        healthText = findViewById(R.id.tvHealth);
        pill = findViewById(R.id.tvPill);
        pillText = findViewById(R.id.tvPill);
        pillDescription = findViewById(R.id.tvPillText);
        gauge = findViewById(R.id.gauge);
        sparkHealth = findViewById(R.id.sparkHealth);
        alertDot = findViewById(R.id.alertDot);
        downText = findViewById(R.id.tvDown);
        upText = findViewById(R.id.tvUp);
        liveText = findViewById(R.id.tvLive);
        sparkDown = findViewById(R.id.sparkDown);
        sparkUp = findViewById(R.id.sparkUp);
        viewAllText = findViewById(R.id.tvViewAll);
        processList = findViewById(R.id.processList);

        cpu = new Metric(findViewById(R.id.cardCpu), R.drawable.ic_cpu, "CPU Usage", GREEN);
        ram = new Metric(findViewById(R.id.cardRam), R.drawable.ic_ram, "RAM Usage", BLUE);
        disk = new Metric(findViewById(R.id.cardDisk), R.drawable.ic_storage, "Storage", PURPLE);
        temp = new Metric(findViewById(R.id.cardTemp), R.drawable.ic_thermo, "Temperature", ORANGE);

        sparkHealth.setColor(BLUE);
        sparkDown.setColor(0xFF38BDF8);
        sparkUp.setColor(PURPLE);
        sparkDown.setAutoRange(true);       // network speed has no fixed maximum
        sparkUp.setAutoRange(true);

        findViewById(R.id.btnAlerts).setOnClickListener(v -> showAlerts());
        findViewById(R.id.btnSettings).setOnClickListener(v -> showSettings());
        findViewById(R.id.btnPcs).setOnClickListener(v ->
                startActivity(new Intent(this, PcListActivity.class)));
        viewAllText.setOnClickListener(v -> {
            showAll = !showAll;
            viewAllText.setText(showAll ? "Show less" : "View All →");
            fetchProcesses();
        });

        ready = true;
    }

    @Override
    protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        BottomBar.slideIn(this, intent, BottomBar.HEALTH);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (ready) {
            handler.post(poller);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(poller);
    }

    // ------------------------------------------------------------ data

    private void refresh() {
        get("/pc/overview", this::showOverview);
        get("/pc/network", this::showNetwork);
        fetchProcesses();
    }

    private void fetchProcesses() {
        int limit = showAll ? 15 : 5;
        get("/pc/processes?sort=cpu&limit=" + limit, this::showProcesses);
    }

    private interface Parser {
        void accept(JSONObject json) throws JSONException;
    }

    private void get(String path, Parser parser) {
        Request request;
        try {
            request = new Request.Builder()
                    .url(server + path)
                    .header("Authorization", "Bearer " + token)
                    .build();
        } catch (IllegalArgumentException e) {
            statusText.setText("Invalid saved server address");
            return;
        }

        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                runOnUiThread(() -> {
                    if (!isFinishing()) {
                        statusText.setText("Connection lost, retrying...");
                    }
                });
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException {
                final int code = response.code();
                final String body = response.body() != null ? response.body().string() : "";
                response.close();
                runOnUiThread(() -> handle(code, body, parser));
            }
        });
    }

    private void handle(int code, String body, Parser parser) {
        if (isFinishing()) {
            return;
        }
        if (code == 401) {
            handler.removeCallbacks(poller);
            store.clear();
            goToPairing("This device was revoked or its token is no longer valid. Pair again.");
            return;
        }
        if (code != 200) {
            statusText.setText("Server error: " + code);
            return;
        }
        try {
            parser.accept(new JSONObject(body));
            statusText.setText("Live, every 3 s  |  " + linkLabel());
        } catch (JSONException e) {
            statusText.setText("Unexpected data from server");
        }
    }

    // ------------------------------------------------------------ screens parts

    private void showOverview(JSONObject o) throws JSONException {
        double cpuPercent = o.getJSONObject("cpu").getDouble("percent");
        JSONObject mem = o.getJSONObject("memory");
        double ramPercent = mem.getDouble("percent");

        cpu.show(Math.round(cpuPercent) + "%", "", cpuPercent);
        cpu.spark.add((float) cpuPercent);

        ram.show(Math.round(ramPercent) + "%",
                String.format(Locale.US, "%.1f GB / %.1f GB",
                        mem.getDouble("used_gb"), mem.getDouble("total_gb")),
                ramPercent);
        ram.spark.add((float) ramPercent);

        JSONObject d = pickDisk(o.getJSONArray("disks"));
        double diskPercent = 0;
        if (d != null) {
            diskPercent = d.getDouble("percent");
            String name = d.getString("mountpoint").replace("\\", "").replace("/", "");
            disk.show(Math.round(diskPercent) + "%",
                    String.format(Locale.US, "%s: %.0f GB / %.0f GB",
                            name.isEmpty() ? "Disk" : name,
                            d.getDouble("used_gb"), d.getDouble("total_gb")),
                    diskPercent);
            disk.spark.add((float) diskPercent);
        }

        if (o.isNull("temperature_c")) {
            temp.show("N/A", "Not available on Windows", 0);
        } else {
            double t = o.getDouble("temperature_c");
            temp.show(Math.round(t) + "°C", "", Math.min(100, t));
            temp.spark.add((float) t);
        }

        lastAlerts = o.getJSONArray("alerts");
        alertDot.setVisibility(lastAlerts.length() > 0 ? View.VISIBLE : View.GONE);

        showHealth(cpuPercent, ramPercent, diskPercent);
    }

    /**
     * Prefers the C drive, otherwise the first disk.
     */
    private JSONObject pickDisk(JSONArray disks) throws JSONException {
        for (int i = 0; i < disks.length(); i++) {
            JSONObject d = disks.getJSONObject(i);
            if (d.getString("mountpoint").toUpperCase(Locale.US).startsWith("C")) {
                return d;
            }
        }
        return disks.length() > 0 ? disks.getJSONObject(0) : null;
    }

    /**
     * Starts at 100 and loses points when CPU or RAM is above 50% or the disk above 70%.
     */
    private void showHealth(double cpuP, double ramP, double diskP) {
        double penalty = Math.max(0, cpuP - 50) * 0.5
                + Math.max(0, ramP - 50) * 0.5
                + Math.max(0, diskP - 70) * 0.5;
        int score = (int) Math.round(Math.max(0, 100 - penalty));

        healthText.setText(score + "%");
        gauge.setValue(score);
        sparkHealth.add(score);

        int color;
        String title;
        String text;
        if (score >= 80) {
            color = GREEN;
            title = "✔  PC is Healthy!";
            text = "Your system is running smoothly.";
            gauge.setColors(GREEN, CYAN, BLUE);
        } else if (score >= 60) {
            color = AMBER;
            title = "!  Needs attention";
            text = "Some parts are working hard.";
            gauge.setColors(AMBER);
        } else {
            color = RED;
            title = "!  Heavy load";
            text = "Close some apps to free resources.";
            gauge.setColors(RED);
        }
        pillText.setText(title);
        pillText.setTextColor(color);
        pill.setBackgroundTintList(ColorStateList.valueOf((color & 0x00FFFFFF) | 0x33000000));
        pillDescription.setText(text);
    }

    private void showNetwork(JSONObject o) throws JSONException {
        if (!o.getBoolean("speeds_ready")) {
            downText.setText("--");
            upText.setText("--");
            return;
        }
        double down = o.getDouble("down_bytes_per_s");
        double up = o.getDouble("up_bytes_per_s");
        downText.setText(speed(down));
        upText.setText(speed(up));
        sparkDown.add((float) down);
        sparkUp.add((float) up);
    }

    private static String speed(double bytesPerSecond) {
        if (bytesPerSecond >= 1024 * 1024) {
            return String.format(Locale.US, "%.2f MB/s", bytesPerSecond / (1024 * 1024));
        }
        if (bytesPerSecond >= 1024) {
            return String.format(Locale.US, "%.1f KB/s", bytesPerSecond / 1024);
        }
        return Math.round(bytesPerSecond) + " B/s";
    }

    private void showProcesses(JSONObject o) throws JSONException {
        JSONArray list = o.getJSONArray("processes");
        processList.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(this);
        for (int i = 0; i < list.length(); i++) {
            JSONObject p = list.getJSONObject(i);
            String name = p.getString("name");
            View row = inflater.inflate(R.layout.item_process, processList, false);

            TextView letter = row.findViewById(R.id.procLetter);
            letter.setText(name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase(Locale.US));
            int color = LETTER_COLORS[Math.abs(name.toLowerCase(Locale.US).hashCode()) % LETTER_COLORS.length];
            letter.setBackgroundTintList(ColorStateList.valueOf(color));

            ((TextView) row.findViewById(R.id.procName)).setText(name);
            ((TextView) row.findViewById(R.id.procCpu)).setText(
                    String.format(Locale.US, "%.1f%% CPU", p.getDouble("cpu_percent")));
            ((TextView) row.findViewById(R.id.procMem)).setText(
                    Math.round(p.getDouble("memory_mb")) + " MB");
            processList.addView(row);
        }
    }

    // ------------------------------------------------------------ dialogs

    private void showAlerts() {
        String message;
        if (lastAlerts.length() == 0) {
            message = "No alerts. Everything looks fine.";
        } else {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < lastAlerts.length(); i++) {
                JSONObject a = lastAlerts.optJSONObject(i);
                if (a != null) {
                    sb.append("• ").append(a.optString("message")).append("\n");
                }
            }
            message = sb.toString().trim();
        }
        new AlertDialog.Builder(this)
                .setTitle("Alerts")
                .setMessage(message)
                .setPositiveButton("OK", null)
                .show();
    }

    private void showSettings() {
        new AlertDialog.Builder(this)
                .setTitle("Settings")
                .setMessage("Paired as " + store.getName() + "\n" + server + "\n" + linkLabel())
                .setPositiveButton("My PCs", (dialog, which) ->
                        startActivity(new Intent(this, PcListActivity.class)))
                .setNeutralButton("Remove this PC", (dialog, which) -> {
                    handler.removeCallbacks(poller);
                    store.clear();
                    goToPairing("PC removed. Pair again to reconnect.");
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private String linkLabel() {
        return server != null && server.startsWith("https://")
                ? "Secure (HTTPS)" : "Not secure (HTTP)";
    }

    private void goToPairing(String message) {
        // If another PC is still saved, go to its dashboard instead of the pairing screen
        Class<?> next = store.isPaired() ? DashboardActivity.class : PairingActivity.class;
        Intent intent = new Intent(this, next);
        if (message != null && next == PairingActivity.class) {
            intent.putExtra("message", message);
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }
}