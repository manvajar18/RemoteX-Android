package com.remotex.app;

import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;

import java.io.IOException;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

public class LoginActivity extends AppCompatActivity {

    private final OkHttpClient client = new OkHttpClient();
    private EditText etServer, etToken;
    private Button btnConnect;
    private TextView tvStatus;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_login);

        etServer = findViewById(R.id.etServer);
        etToken = findViewById(R.id.etToken);
        btnConnect = findViewById(R.id.btnConnect);
        tvStatus = findViewById(R.id.tvStatus);

        btnConnect.setOnClickListener(v -> connect());
    }

    private void connect() {
        String server = etServer.getText().toString().trim();
        final String token = etToken.getText().toString().trim();

        if (server.isEmpty() || token.isEmpty()) {
            tvStatus.setText("Enter server address and token");
            return;
        }
        if (server.endsWith("/")) {
            server = server.substring(0, server.length() - 1);
        }
        final String baseUrl = server;

        tvStatus.setText("Connecting...");
        btnConnect.setEnabled(false);

        Request request;
        try {
            request = new Request.Builder()
                    .url(baseUrl + "/secure")
                    .header("Authorization", "Bearer " + token)
                    .build();
        } catch (IllegalArgumentException e) {
            tvStatus.setText("Invalid server address");
            btnConnect.setEnabled(true);
            return;
        }

        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                runOnUiThread(() -> {
                    tvStatus.setText("Cannot reach PC: " + e.getMessage());
                    btnConnect.setEnabled(true);
                });
            }

            @Override
            public void onResponse(Call call, Response response) {
                final int code = response.code();
                response.close();
                runOnUiThread(() -> {
                    btnConnect.setEnabled(true);
                    if (code == 200) {
                        Intent i = new Intent(LoginActivity.this, DashboardActivity.class);
                        i.putExtra("server", baseUrl);
                        i.putExtra("token", token);
                        startActivity(i);
                    } else if (code == 401) {
                        tvStatus.setText("Wrong token (401)");
                    } else {
                        tvStatus.setText("Server error: " + code);
                    }
                });
            }
        });
    }
}