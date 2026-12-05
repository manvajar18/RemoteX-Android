package com.remotex.app;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

public class DashboardActivity extends AppCompatActivity {

    private static final long REFRESH_MS = 3000;

    private final OkHttpClient client = new OkHttpClient.Builder()
            .callTimeout(5, TimeUnit.SECONDS)
            .build();
    private final Handler handler = new Handler(Looper.getMainLooper());

    private String server, token;
    private TextView tvServer, tvStatus, tvCpu, tvRam, tvDisk, tvBattery;
    private ProgressBar pbCpu, pbRam, pbDisk, pbBattery;

    private final Runnable poller = new Runnable() {
        @Override
        public void run() {
            fetchStats();
            handler.postDelayed(this, REFRESH_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_dashboard);

        server = getIntent().getStringExtra("server");
        token = getIntent().getStringExtra("token");

        tvServer = findViewById(R.id.tvServer);
        tvStatus = findViewById(R.id.tvStatus);
        tvCpu = findViewById(R.id.tvCpu);
        tvRam = findViewById(R.id.tvRam);
        tvDisk = findViewById(R.id.tvDisk);
        tvBattery = findViewById(R.id.tvBattery);
        pbCpu = findViewById(R.id.pbCpu);
        pbRam = findViewById(R.id.pbRam);
        pbDisk = findViewById(R.id.pbDisk);
        pbBattery = findViewById(R.id.pbBattery);

        tvServer.setText("Connected to " + server);
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(poller);          // start refreshing
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(poller); // stop when screen is not visible
    }

    private void fetchStats() {
        Request request = new Request.Builder()
                .url(server + "/system/stats")
                .header("Authorization", "Bearer " + token)
                .build();

        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                runOnUiThread(() -> {
                    if (!isFinishing()) {
                        tvStatus.setText("Connection lost, retrying...");
                    }
                });
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException {
                final int code = response.code();
                final String body = response.body() != null ? response.body().string() : "";
                response.close();
                runOnUiThread(() -> handleResponse(code, body));
            }
        });
    }

    private void handleResponse(int code, String body) {
        if (isFinishing()) return;

        if (code == 401) {
            handler.removeCallbacks(poller);
            tvStatus.setText("Token rejected (401). Go back and log in again.");
            return;
        }
        if (code != 200) {
            tvStatus.setText("Server error: " + code);
            return;
        }

        try {
            JSONObject json = new JSONObject(body);

            double cpu = json.getDouble("cpu_percent");
            double ram = json.getDouble("ram_percent");
            double disk = json.getDouble("disk_percent");

            show(tvCpu, pbCpu, "CPU", cpu);
            show(tvRam, pbRam, "RAM", ram);
            show(tvDisk, pbDisk, "Disk (C:)", disk);

            if (json.isNull("battery_percent")) {
                tvBattery.setText("Battery: not available");
                pbBattery.setProgress(0);
            } else {
                double battery = json.getDouble("battery_percent");
                boolean charging = json.optBoolean("charging", false);
                String label = "Battery" + (charging ? " (charging)" : "");
                show(tvBattery, pbBattery, label, battery);
                // for battery, LOW is bad, so reverse the colour
                pbBattery.setProgressTintList(ColorStateList.valueOf(
                        battery < 20 ? Color.parseColor("#F87171")
                                : battery < 50 ? Color.parseColor("#FBBF24")
                                : Color.parseColor("#4ADE80")));
            }

            tvStatus.setText("Live, refreshing every 3 seconds");
        } catch (JSONException e) {
            tvStatus.setText("Unexpected data from server");
        }
    }

    private void show(TextView label, ProgressBar bar, String name, double percent) {
        label.setText(name + ": " + Math.round(percent) + "%");
        bar.setProgress((int) Math.round(percent));
        bar.setProgressTintList(ColorStateList.valueOf(
                percent >= 85 ? Color.parseColor("#F87171")
                        : percent >= 60 ? Color.parseColor("#FBBF24")
                        : Color.parseColor("#4ADE80")));
    }
}