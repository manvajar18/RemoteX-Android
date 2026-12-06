package com.remotex.app;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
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

@SuppressLint("SetTextI18n")
public class DashboardActivity extends AppCompatActivity {

    private static final long REFRESH_MS = 3000;

    private final OkHttpClient client = new OkHttpClient.Builder()
            .callTimeout(5, TimeUnit.SECONDS)
            .build();
    private final Handler handler = new Handler(Looper.getMainLooper());

    private TokenStore store;
    private String server;
    private String token;
    private boolean ready = false;

    private TextView serverText;
    private TextView statusText;
    private TextView cpuText;
    private TextView ramText;
    private TextView diskText;
    private TextView batteryText;
    private ProgressBar cpuBar;
    private ProgressBar ramBar;
    private ProgressBar diskBar;
    private ProgressBar batteryBar;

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

        store = new TokenStore(this);
        if (!store.isPaired()) {
            goToPairing(null);
            return;
        }
        server = store.getServer();
        token = store.getToken();

        setContentView(R.layout.activity_dashboard);
        BottomBar.attach(this, BottomBar.HEALTH);

        serverText = findViewById(R.id.tvServer);
        statusText = findViewById(R.id.tvStatus);
        cpuText = findViewById(R.id.tvCpu);
        ramText = findViewById(R.id.tvRam);
        diskText = findViewById(R.id.tvDisk);
        batteryText = findViewById(R.id.tvBattery);
        cpuBar = findViewById(R.id.pbCpu);
        ramBar = findViewById(R.id.pbRam);
        diskBar = findViewById(R.id.pbDisk);
        batteryBar = findViewById(R.id.pbBattery);

        serverText.setText("Paired as " + store.getName() + "\n" + server);

        Button remoteButton = findViewById(R.id.btnRemote);
        remoteButton.setOnClickListener(v ->
                startActivity(new Intent(DashboardActivity.this, RemoteActivity.class)));

        Button disconnectButton = findViewById(R.id.btnDisconnect);
        disconnectButton.setOnClickListener(v -> {
            handler.removeCallbacks(poller);
            store.clear();
            goToPairing("Disconnected. Pair again to reconnect.");
        });

        ready = true;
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

    private void goToPairing(String message) {
        Intent intent = new Intent(this, PairingActivity.class);
        if (message != null) {
            intent.putExtra("message", message);
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }

    private void fetchStats() {
        Request request;
        try {
            request = new Request.Builder()
                    .url(server + "/system/stats")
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
                runOnUiThread(() -> handleResponse(code, body));
            }
        });
    }

    private void handleResponse(int code, String body) {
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
            JSONObject json = new JSONObject(body);

            show(cpuText, cpuBar, "CPU", json.getDouble("cpu_percent"));
            show(ramText, ramBar, "RAM", json.getDouble("ram_percent"));
            show(diskText, diskBar, "Disk (C:)", json.getDouble("disk_percent"));

            if (json.isNull("battery_percent")) {
                batteryText.setText("Battery: not available");
                batteryBar.setProgress(0);
            } else {
                double battery = json.getDouble("battery_percent");
                boolean charging = json.optBoolean("charging", false);
                show(batteryText, batteryBar,
                        "Battery" + (charging ? " (charging)" : ""), battery);
                int color = battery < 20 ? Color.parseColor("#F87171")
                        : battery < 50 ? Color.parseColor("#FBBF24")
                        : Color.parseColor("#4ADE80");
                batteryBar.setProgressTintList(ColorStateList.valueOf(color));
            }
            statusText.setText("Live, refreshing every 3 seconds");
        } catch (JSONException e) {
            statusText.setText("Unexpected data from server");
        }
    }

    private void show(TextView label, ProgressBar bar, String name, double percent) {
        label.setText(name + ": " + Math.round(percent) + "%");
        bar.setProgress((int) Math.round(percent));
        int color = percent >= 85 ? Color.parseColor("#F87171")
                : percent >= 60 ? Color.parseColor("#FBBF24")
                : Color.parseColor("#4ADE80");
        bar.setProgressTintList(ColorStateList.valueOf(color));
    }
}