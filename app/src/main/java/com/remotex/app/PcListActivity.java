package com.remotex.app;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONObject;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

@SuppressLint("SetTextI18n")
public class PcListActivity extends AppCompatActivity {

    private static final int GREEN = 0xFF4ADE80;
    private static final int RED = 0xFFF87171;

    private final OkHttpClient client = new OkHttpClient.Builder()
            .callTimeout(3, TimeUnit.SECONDS)
            .build();

    private TokenStore store;
    private LinearLayout list;
    private int generation = 0;     // ignores answers that arrive after the list was redrawn

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_pc_list);

        store = new TokenStore(this);
        list = findViewById(R.id.pcList);

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnAddPc).setOnClickListener(v ->
                startActivity(new Intent(this, PairingActivity.class)));
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
    }

    private void render() {
        List<TokenStore.Pc> all = store.getAll();
        if (all.isEmpty()) {
            openScreen(PairingActivity.class);
            return;
        }

        list.removeAllViews();
        generation++;
        final int gen = generation;
        TokenStore.Pc active = store.getActive();

        for (TokenStore.Pc pc : all) {
            View row = getLayoutInflater().inflate(R.layout.item_pc, list, false);
            TextView dot = row.findViewById(R.id.tvPcDot);
            TextView name = row.findViewById(R.id.tvPcName);
            TextView address = row.findViewById(R.id.tvPcAddress);
            TextView state = row.findViewById(R.id.tvPcState);

            boolean isActive = active != null && pc.id.equals(active.id);
            address.setText(pc.server);
            state.setText(isActive ? "Active" : "Tap to switch");
            state.setTextColor(isActive ? GREEN : 0xFF94A3B8);

            row.setOnClickListener(v -> {
                store.setActive(pc.id);
                openScreen(DashboardActivity.class);
            });
            row.findViewById(R.id.tvPcRemove).setOnClickListener(v -> confirmRemove(pc, isActive));

            list.addView(row);
            checkOnline(pc, dot, name, gen);
        }
    }

    private void checkOnline(TokenStore.Pc pc, TextView dot, TextView name, int gen) {
        Request request;
        try {
            request = new Request.Builder().url(pc.server + "/health").build();
        } catch (IllegalArgumentException e) {
            name.setText("Invalid address");
            dot.setTextColor(RED);
            return;
        }

        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                runOnUiThread(() -> {
                    if (gen != generation || isFinishing()) {
                        return;
                    }
                    name.setText("PC offline");
                    dot.setTextColor(RED);
                });
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException {
                String device = "PC";
                try (Response r = response) {
                    if (r.body() != null) {
                        device = new JSONObject(r.body().string()).optString("device", "PC");
                    }
                } catch (Exception ignored) {
                    // keep the default name
                }
                final String shownName = device;
                runOnUiThread(() -> {
                    if (gen != generation || isFinishing()) {
                        return;
                    }
                    name.setText(shownName);
                    dot.setTextColor(GREEN);
                });
            }
        });
    }

    private void confirmRemove(TokenStore.Pc pc, boolean wasActive) {
        new AlertDialog.Builder(this)
                .setTitle("Remove this PC?")
                .setMessage(pc.server + "\n\nIt is removed from this phone only. You can pair it again later.")
                .setPositiveButton("Remove", (d, w) -> {
                    store.remove(pc.id);
                    if (!store.isPaired()) {
                        openScreen(PairingActivity.class);
                    } else if (wasActive) {
                        openScreen(DashboardActivity.class);   // restart on the new active PC
                    } else {
                        render();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void openScreen(Class<?> target) {
        Intent intent = new Intent(this, target);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }
}