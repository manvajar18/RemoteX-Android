package com.remotex.app;

import android.annotation.SuppressLint;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.speech.RecognizerIntent;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

@SuppressLint("SetTextI18n")
public class AssistantActivity extends AppCompatActivity {

    // Language of the speech dialog. Change it (for example "en-US") if your voice is not understood well.
    private static final String SPEECH_LANGUAGE = "en-IN";

    private static final int USER = 0;
    private static final int ASSISTANT = 1;
    private static final int PROBLEM = 2;
    private static final int GREEN = 0xFF4ADE80;
    private static final int AMBER = 0xFFFBBF24;
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");

    private final OkHttpClient client = new OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)      // the first answer can be slow while the model loads
            .callTimeout(130, TimeUnit.SECONDS)
            .build();

    private TokenStore store;
    private String server;
    private String token;
    private boolean ready = false;
    private boolean assistantReady = false;
    private boolean busy = false;

    private TextView statusText;
    private TextView stateText;
    private EditText textInput;
    private View micButton;
    private LinearLayout chatList;
    private ScrollView chatScroll;

    private final ActivityResultLauncher<Intent> speechLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() != RESULT_OK || result.getData() == null) {
                    return;
                }
                ArrayList<String> heard =
                        result.getData().getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
                if (heard != null && !heard.isEmpty()) {
                    sendCommand(heard.get(0));
                }
            });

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

        setContentView(R.layout.activity_assistant);
        BottomBar.attach(this, BottomBar.ASSISTANT);

        statusText = findViewById(R.id.tvStatus);
        stateText = findViewById(R.id.tvState);
        textInput = findViewById(R.id.textInput);
        micButton = findViewById(R.id.btnMic);
        chatList = findViewById(R.id.chatList);
        chatScroll = findViewById(R.id.chatScroll);

        micButton.setOnClickListener(v -> startListening());
        findViewById(R.id.btnSendText).setOnClickListener(v -> sendTyped());

        addMessage("Hi! Tell me an app, file or folder to open.\n"
                + "Try: open notepad, open file manager, open my resume.", ASSISTANT);
        ready = true;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (ready) {
            checkStatus();
        }
    }

    // ------------------------------------------------------------ input

    private void startListening() {
        if (!canUseAssistant()) {
            return;
        }
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, SPEECH_LANGUAGE);
        intent.putExtra(RecognizerIntent.EXTRA_PROMPT, "Say a command, for example: open notepad");
        try {
            speechLauncher.launch(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "No speech service on this phone. Type the command instead.",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void sendTyped() {
        String text = textInput.getText().toString().trim();
        if (text.isEmpty() || !canUseAssistant()) {
            return;
        }
        textInput.setText("");
        sendCommand(text);
    }

    private boolean canUseAssistant() {
        if (busy) {
            return false;
        }
        if (!assistantReady) {
            Toast.makeText(this, statusText.getText(), Toast.LENGTH_LONG).show();
            return false;
        }
        return true;
    }

    // ------------------------------------------------------------ network

    private Request.Builder builder(String path) {
        return new Request.Builder()
                .url(server + path)
                .header("Authorization", "Bearer " + token);
    }

    private void checkStatus() {
        Request request;
        try {
            request = builder("/assistant/status").get().build();
        } catch (IllegalArgumentException e) {
            setAssistantReady(false, "Invalid saved server address");
            return;
        }
        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                runOnUiThread(() -> setAssistantReady(false, "Cannot reach the laptop"));
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException {
                final int code = response.code();
                final String body = response.body() != null ? response.body().string() : "";
                response.close();
                runOnUiThread(() -> handleStatus(code, body));
            }
        });
    }

    private void handleStatus(int code, String body) {
        if (isFinishing()) {
            return;
        }
        if (code == 401) {
            onRejected();
            return;
        }
        if (code != 200) {
            setAssistantReady(false, "Server error: " + code);
            return;
        }
        try {
            JSONObject o = new JSONObject(body);
            if (o.optBoolean("ready")) {
                setAssistantReady(true, "Ready");
            } else if (!o.optBoolean("enabled")) {
                setAssistantReady(false, "AI assistant is not installed on this PC");
            } else if (!o.optBoolean("ollama_running")) {
                setAssistantReady(false, "Ollama is not running on the laptop");
            } else {
                setAssistantReady(false, "The AI model is missing on the laptop");
            }
        } catch (JSONException e) {
            setAssistantReady(false, "Unexpected data from server");
        }
    }

    private void setAssistantReady(boolean ok, String message) {
        assistantReady = ok;
        statusText.setText(message);
        statusText.setTextColor(ok ? GREEN : AMBER);
        micButton.setAlpha(ok ? 1f : 0.4f);
    }

    private void sendCommand(String text) {
        if (busy) {
            return;
        }
        Request request;
        try {
            JSONObject json = new JSONObject();
            json.put("text", text);
            request = builder("/assistant/command").post(RequestBody.create(json.toString(), JSON)).build();
        } catch (JSONException | IllegalArgumentException e) {
            addMessage("Could not send that command.", PROBLEM);
            return;
        }

        addMessage(text, USER);
        setBusy(true);
        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                runOnUiThread(() -> {
                    setBusy(false);
                    addMessage("Cannot reach the laptop.", PROBLEM);
                });
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException {
                final int code = response.code();
                final String body = response.body() != null ? response.body().string() : "";
                response.close();
                runOnUiThread(() -> handleCommand(code, body));
            }
        });
    }

    private void handleCommand(int code, String body) {
        if (isFinishing()) {
            return;
        }
        setBusy(false);

        if (code == 401) {
            onRejected();
            return;
        }
        if (code == 423) {
            addMessage("Remote control is switched off on the laptop.", PROBLEM);
            return;
        }
        if (code == 503) {
            addMessage("The AI assistant is not available on the laptop.", PROBLEM);
            checkStatus();
            return;
        }
        if (code != 200) {
            addMessage("Server error: " + code, PROBLEM);
            return;
        }
        try {
            JSONObject o = new JSONObject(body);
            String status = o.optString("status");
            String reply = o.optString("reply", "Done.");
            addMessage(reply, "done".equals(status) ? ASSISTANT : PROBLEM);
        } catch (JSONException e) {
            addMessage("Unexpected data from server.", PROBLEM);
        }
    }

    // ------------------------------------------------------------ screen helpers

    private void setBusy(boolean value) {
        busy = value;
        stateText.setText(value ? "Thinking..." : "Tap the mic and speak");
        micButton.setAlpha(value || !assistantReady ? 0.4f : 1f);
    }

    private void addMessage(String text, int role) {
        TextView bubble = (TextView) LayoutInflater.from(this).inflate(R.layout.item_chat, chatList, false);
        bubble.setText(text);
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) bubble.getLayoutParams();
        int color;
        if (role == USER) {
            lp.gravity = Gravity.END;
            color = 0xFF2563EB;
        } else if (role == ASSISTANT) {
            lp.gravity = Gravity.START;
            color = 0xFF14224A;
        } else {
            lp.gravity = Gravity.START;
            color = 0xFF5B2A2A;
        }
        bubble.setLayoutParams(lp);
        bubble.setBackgroundTintList(ColorStateList.valueOf(color));
        chatList.addView(bubble);
        chatScroll.post(() -> chatScroll.fullScroll(View.FOCUS_DOWN));
    }

    private void onRejected() {
        store.clear();
        goToPairing("This device was revoked or its token is no longer valid. Pair again.");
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
}