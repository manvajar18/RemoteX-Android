package com.remotex.app;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

@SuppressLint("SetTextI18n")
public class PairingActivity extends AppCompatActivity {

    private static final MediaType JSON_TYPE =
            MediaType.get("application/json; charset=utf-8");

    private final OkHttpClient client = new OkHttpClient.Builder()
            .callTimeout(8, TimeUnit.SECONDS)
            .build();

    private EditText serverInput;
    private EditText codeInput;
    private EditText nameInput;
    private Button pairButton;
    private TextView statusText;
    private TokenStore store;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_pairing);

        store = new TokenStore(this);

        serverInput = findViewById(R.id.serverField);
        codeInput = findViewById(R.id.codeField);
        nameInput = findViewById(R.id.nameField);
        pairButton = findViewById(R.id.btnPair);
        statusText = findViewById(R.id.tvStatus);

        nameInput.setText(Build.MODEL);

        String message = getIntent().getStringExtra("message");
        if (message != null) {
            statusText.setText(message);
        }

        pairButton.setOnClickListener(v -> pair());
    }

    private void pair() {
        String server = serverInput.getText().toString().trim();
        String code = codeInput.getText().toString().trim();
        String name = nameInput.getText().toString().trim();

        if (server.isEmpty()) {
            statusText.setText("Enter the server address");
            return;
        }
        if (code.length() != 6) {
            statusText.setText("Enter the 6-digit code");
            return;
        }
        if (name.isEmpty()) {
            name = "Android phone";
        }

        HttpUrl parsed = HttpUrl.parse(server.contains("://") ? server : "http://" + server);
        if (parsed == null) {
            statusText.setText("Invalid server address");
            return;
        }
        final String baseUrl = parsed.scheme() + "://" + parsed.host() + ":" + parsed.port();

        Request request;
        try {
            JSONObject json = new JSONObject();
            json.put("code", code);
            json.put("device_name", name);

            RequestBody body = RequestBody.create(json.toString(), JSON_TYPE);
            request = new Request.Builder()
                    .url(baseUrl + "/pair")
                    .post(body)
                    .build();
        } catch (JSONException e) {
            statusText.setText("Could not build the request");
            return;
        } catch (IllegalArgumentException e) {
            statusText.setText("Invalid server address");
            return;
        }

        statusText.setText("Pairing...");
        pairButton.setEnabled(false);

        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                runOnUiThread(() -> {
                    statusText.setText("Cannot reach PC: " + e.getMessage());
                    pairButton.setEnabled(true);
                });
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException {
                final int httpCode = response.code();
                final String responseBody =
                        response.body() != null ? response.body().string() : "";
                response.close();
                runOnUiThread(() -> handleResult(httpCode, responseBody, baseUrl));
            }
        });
    }

    private void handleResult(int httpCode, String responseBody, String baseUrl) {
        pairButton.setEnabled(true);

        if (httpCode == 200) {
            try {
                JSONObject json = new JSONObject(responseBody);
                String token = json.getString("device_token");
                String deviceName = json.optString("device_name", "This phone");

                store.save(baseUrl, token, deviceName);

                Intent intent = new Intent(this, DashboardActivity.class);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                startActivity(intent);
                finish();
            } catch (JSONException e) {
                statusText.setText("Unexpected answer from the server");
            }
        } else if (httpCode == 400) {
            statusText.setText("Code expired or already used. Generate a new code on the laptop.");
        } else if (httpCode == 401) {
            statusText.setText("Wrong code. Check the digits on the laptop.");
        } else if (httpCode == 422) {
            statusText.setText("The code must be exactly 6 digits.");
        } else if (httpCode == 429) {
            statusText.setText("Too many wrong attempts. Generate a new code on the laptop.");
        } else {
            statusText.setText("Server error: " + httpCode);
        }
    }
}