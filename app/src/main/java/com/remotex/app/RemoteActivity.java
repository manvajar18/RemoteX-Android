package com.remotex.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;

@SuppressLint({"SetTextI18n", "ClickableViewAccessibility"})
public class RemoteActivity extends AppCompatActivity {

    private static final float SENSITIVITY = 2.0f;        // cursor speed: raise it to move faster
    private static final float SCROLL_STEP_PX = 28f;      // finger travel for one scroll step
    private static final long SEND_INTERVAL_MS = 10;      // one move message every 10 ms
    private static final long PING_EVERY_MS = 2000;       // latency readout
    private static final long RECONNECT_MS = 1500;
    private static final long TAP_MAX_MS = 250;

    private final OkHttpClient client = new OkHttpClient.Builder()
            .pingInterval(5, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build();
    private final Handler handler = new Handler(Looper.getMainLooper());

    private TokenStore store;
    private String server;
    private String token;
    private boolean ready = false;

    private TextView linkText;
    private TextView latencyText;
    private EditText textInput;
    private View touchpad;
    private ImageView screenView;

    private WebSocket socket;          // mouse and keyboard
    private WebSocket screenSocket;    // live screen pictures
    private final AtomicBoolean framePending = new AtomicBoolean(false);

    private volatile boolean screenAuthed = false;
    private int autoLevel = -1;          // -1 = the laptop default until the first measurement
    private int pendingLevel = -1;
    private int pendingCount = 0;
    private static final int[] LEVEL_WIDTH = {1280, 1024, 800};
    private static final int[] LEVEL_JPEG = {70, 60, 45};
    private static final int[] LEVEL_FPS = {12, 10, 8};
    private volatile boolean authed = false;
    private volatile long pingSentAt = 0;
    private boolean active = false;
    private int session = 0;
    private WifiManager.WifiLock wifiLock;

    // touch state (main thread only)
    private float touchSlop;
    private float startX, startY, lastX, lastY, lastMidY;
    private float pendingX, pendingY, scrollAccum;
    private long downTime;
    private boolean moved, scrolled, multi;

    private final Runnable sender = new Runnable() {
        @Override
        public void run() {
            flushMove();
            handler.postDelayed(this, SEND_INTERVAL_MS);
        }
    };

    private final Runnable pinger = new Runnable() {
        @Override
        public void run() {
            if (authed) {
                pingSentAt = System.nanoTime();
                sendRaw("{\"type\":\"ping\"}");
            }
            handler.postDelayed(this, PING_EVERY_MS);
        }
    };

    private final Runnable reconnector = this::connect;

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

        setContentView(R.layout.activity_remote);
        BottomBar.attach(this, BottomBar.REMOTE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        touchSlop = ViewConfiguration.get(this).getScaledTouchSlop();

        linkText = findViewById(R.id.linkText);
        latencyText = findViewById(R.id.latencyText);
        textInput = findViewById(R.id.textInput);
        screenView = findViewById(R.id.screenView);
        touchpad = findViewById(R.id.touchpad);
        touchpad.setOnTouchListener(this::onTouchpad);

        findViewById(R.id.btnLeft).setOnClickListener(v -> sendClick("left"));
        findViewById(R.id.btnRight).setOnClickListener(v -> sendClick("right"));
        findViewById(R.id.btnSend).setOnClickListener(v -> sendTyped());
        findViewById(R.id.btnStop).setOnClickListener(v -> finish());   // onPause closes both sockets

        // single keys (must be in the backend whitelist)
        bindKey(R.id.keyEsc, "esc");
        bindKey(R.id.keyTab, "tab");
        bindKey(R.id.keyEnter, "enter");
        bindKey(R.id.keyDel, "delete");
        bindKey(R.id.keyBackspace, "backspace");
        bindKey(R.id.keyLeft, "left");
        bindKey(R.id.keyUp, "up");
        bindKey(R.id.keyDown, "down");
        bindKey(R.id.keyRight, "right");

        // approved combos (must be in ALLOWED_COMBOS on the backend)
        bindCombo(R.id.keyWin, "win");
        bindCombo(R.id.keyAltTab, "alt+tab");
        bindCombo(R.id.keyCopy, "ctrl+c");
        bindCombo(R.id.keyPaste, "ctrl+v");
        bindCombo(R.id.keyAll, "ctrl+a");
        bindCombo(R.id.keyUndo, "ctrl+z");

        ready = true;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!ready) {
            return;
        }
        active = true;
        acquireWifiLock();
        handler.post(sender);
        handler.post(pinger);
        connect();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (!ready) {
            return;
        }
        active = false;
        handler.removeCallbacks(sender);
        handler.removeCallbacks(pinger);
        disconnect();
        releaseWifiLock();
        pendingX = 0;
        pendingY = 0;
    }

    // ------------------------------------------------------------ touch

    private boolean onTouchpad(View v, MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                startX = e.getX();
                startY = e.getY();
                lastX = startX;
                lastY = startY;
                downTime = e.getEventTime();
                moved = false;
                scrolled = false;
                multi = false;
                scrollAccum = 0;
                return true;

            case MotionEvent.ACTION_POINTER_DOWN:
                if (e.getPointerCount() == 2) {
                    multi = true;
                    lastMidY = (e.getY(0) + e.getY(1)) / 2f;
                }
                return true;

            case MotionEvent.ACTION_MOVE:
                if (multi) {
                    if (e.getPointerCount() >= 2) {
                        float midY = (e.getY(0) + e.getY(1)) / 2f;
                        scrollAccum += midY - lastMidY;
                        lastMidY = midY;
                        int steps = (int) (scrollAccum / SCROLL_STEP_PX);
                        if (steps != 0) {
                            scrollAccum -= steps * SCROLL_STEP_PX;
                            scrolled = true;
                            sendRaw("{\"type\":\"scroll\",\"dy\":" + steps + "}");
                        }
                    }
                    return true;
                }
                float x = e.getX();
                float y = e.getY();
                if (!moved && Math.hypot(x - startX, y - startY) > touchSlop) {
                    moved = true;
                }
                if (moved && authed) {
                    pendingX += (x - lastX) * SENSITIVITY;
                    pendingY += (y - lastY) * SENSITIVITY;
                }
                lastX = x;
                lastY = y;
                return true;

            case MotionEvent.ACTION_UP:
                long duration = e.getEventTime() - downTime;
                if (multi) {
                    if (!scrolled && duration < TAP_MAX_MS + 150) {
                        sendClick("right");
                    }
                } else if (!moved && duration < TAP_MAX_MS) {
                    sendClick("left");
                }
                multi = false;
                scrollAccum = 0;
                v.performClick();
                return true;

            case MotionEvent.ACTION_CANCEL:
                multi = false;
                scrollAccum = 0;
                return true;

            default:
                return true;
        }
    }

    private void flushMove() {
        if (!authed) {
            return;
        }
        int dx = Math.round(pendingX);
        int dy = Math.round(pendingY);
        if (dx == 0 && dy == 0) {
            return;
        }
        pendingX -= dx;
        pendingY -= dy;
        sendRaw("{\"type\":\"move\",\"dx\":" + dx + ",\"dy\":" + dy + "}");
    }

    // ------------------------------------------------------------ actions

    private void sendClick(String button) {
        sendRaw("{\"type\":\"click\",\"button\":\"" + button + "\"}");
        touchpad.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
    }

    private void sendTyped() {
        String text = textInput.getText().toString();
        if (text.isEmpty()) {
            return;
        }
        try {
            JSONObject o = new JSONObject();
            o.put("type", "type");
            o.put("text", text);
            sendRaw(o.toString());
            textInput.setText("");
        } catch (JSONException ignored) {
            // cannot happen with plain strings
        }
    }

    private void bindKey(int viewId, String key) {
        findViewById(viewId).setOnClickListener(
                v -> sendRaw("{\"type\":\"key\",\"key\":\"" + key + "\"}"));
    }

    private void bindCombo(int viewId, String name) {
        findViewById(viewId).setOnClickListener(
                v -> sendRaw("{\"type\":\"combo\",\"name\":\"" + name + "\"}"));
    }

    private void sendRaw(String json) {
        WebSocket s = socket;
        if (s != null && authed) {
            s.send(json);
        }
    }

    // ------------------------------------------------------------ live screen

    private void showFrame(ByteString bytes) {
        // If the last picture is still being drawn, skip this one. The view never falls behind.
        if (!framePending.compareAndSet(false, true)) {
            return;
        }
        Bitmap bmp = BitmapFactory.decodeByteArray(bytes.toByteArray(), 0, bytes.size());
        if (bmp == null) {
            framePending.set(false);
            return;
        }
        runOnUiThread(() -> {
            screenView.setImageBitmap(bmp);
            framePending.set(false);
        });
    }

    /** Chooses a picture quality from the measured ping. Changes only after 3 pings in a row. */
    private void adapt(long ms) {
        int level = ms < 60 ? 0 : ms < 150 ? 1 : 2;
        if (level == autoLevel) {
            pendingLevel = -1;
            pendingCount = 0;
            return;
        }
        if (level != pendingLevel) {
            pendingLevel = level;
            pendingCount = 1;
            return;
        }
        if (++pendingCount >= 3) {
            autoLevel = level;
            pendingLevel = -1;
            pendingCount = 0;
            sendQualityConfig();
        }
    }

    private void sendQualityConfig() {
        WebSocket s = screenSocket;
        if (s == null || !screenAuthed || autoLevel < 0) {
            return;
        }
        s.send("{\"type\":\"config\",\"width\":" + LEVEL_WIDTH[autoLevel]
                + ",\"quality\":" + LEVEL_JPEG[autoLevel]
                + ",\"fps\":" + LEVEL_FPS[autoLevel] + "}");
    }

    // ------------------------------------------------------------ connection

    private void connect() {
        if (!active) {
            return;
        }
        final int mySession = ++session;
        closeSockets();
        authed = false;

        Request request;
        Request screenRequest;
        try {
            request = new Request.Builder().url(server + "/ws/input").build();
            screenRequest = new Request.Builder().url(server + "/ws/screen").build();
        } catch (IllegalArgumentException e) {
            setLink("Invalid saved server address");
            return;
        }
        setLink("Connecting...");

        socket = client.newWebSocket(request, new WebSocketListener() {
            @Override
            public void onOpen(WebSocket ws, Response response) {
                if (mySession != session) {
                    return;
                }
                sendAuth(ws);
            }

            @Override
            public void onMessage(WebSocket ws, String text) {
                if (mySession != session) {
                    return;
                }
                handleMessage(text);
            }

            @Override
            public void onClosing(WebSocket ws, int code, String reason) {
                ws.close(1000, null);
                if (mySession != session) {
                    return;
                }
                authed = false;
                runOnUiThread(() -> {
                    if (code == 1008) {
                        onRejected();
                    } else {
                        setLink("Reconnecting...");
                        scheduleReconnect();
                    }
                });
            }

            @Override
            public void onFailure(WebSocket ws, Throwable t, Response response) {
                if (mySession != session) {
                    return;
                }
                authed = false;
                runOnUiThread(() -> {
                    setLink("Connection lost, retrying...");
                    scheduleReconnect();
                });
            }
        });

        // ===== FIXED: listener for the live screen pictures =====
        screenAuthed = false;
        screenSocket = client.newWebSocket(screenRequest, new WebSocketListener() {
            @Override
            public void onOpen(WebSocket ws, Response response) {
                if (mySession != session) {
                    return;
                }
                sendAuth(ws);
            }

            // Text messages from the laptop (auth_ok, screen_info, errors)
            @Override
            public void onMessage(WebSocket ws, String text) {
                if (mySession != session) {
                    return;
                }
                try {
                    JSONObject o = new JSONObject(text);
                    String type = o.optString("type");
                    if ("auth_ok".equals(type)) {
                        screenAuthed = true;          // NEW: the screen socket is now logged in
                        sendQualityConfig();
                    } else if ("error".equals(type)) {
                        final String detail = o.optString("detail", "error");
                        runOnUiThread(() -> setLink("Laptop says: " + detail));
                    }
                } catch (JSONException ignored) {
                    // ignore malformed messages
                }
            }

            // NEW: the live pictures arrive as BINARY messages. This method was missing,
            // so every picture was thrown away and the screen box stayed empty.
            @Override
            public void onMessage(WebSocket ws, ByteString bytes) {
                if (mySession != session) {
                    return;
                }
                showFrame(bytes);
            }

            @Override
            public void onClosing(WebSocket ws, int code, String reason) {
                ws.close(1000, null);
                if (mySession != session) {
                    return;
                }
                screenAuthed = false;
                if (code == 1008) {
                    return;     // a revoked device is handled by the input socket
                }
                runOnUiThread(RemoteActivity.this::scheduleReconnect);
            }

            @Override
            public void onFailure(WebSocket ws, Throwable t, Response response) {
                if (mySession != session) {
                    return;
                }
                screenAuthed = false;
                runOnUiThread(RemoteActivity.this::scheduleReconnect);
            }
        });
    }

    private void sendAuth(WebSocket ws) {
        try {
            JSONObject o = new JSONObject();
            o.put("type", "auth");
            o.put("token", token);
            ws.send(o.toString());
        } catch (JSONException ignored) {
            // cannot happen with plain strings
        }
    }

    private void handleMessage(String text) {
        try {
            JSONObject o = new JSONObject(text);
            String type = o.optString("type");
            if ("auth_ok".equals(type)) {
                authed = true;
                runOnUiThread(() -> setLink("Live"));
            } else if ("pong".equals(type)) {
                final long ms = (System.nanoTime() - pingSentAt) / 1_000_000L;
                runOnUiThread(() -> {
                    latencyText.setText(ms + " ms");
                    adapt(ms);
                });
            } else if ("error".equals(type)) {
                final String detail = o.optString("detail", "error");
                runOnUiThread(() -> setLink("Laptop says: " + detail));
            }
        } catch (JSONException ignored) {
            // ignore malformed messages
        }
    }

    private void closeSockets() {
        screenAuthed = false;      // NEW
        WebSocket a = socket;
        socket = null;
        if (a != null) {
            a.close(1000, "restart");
        }
        WebSocket b = screenSocket;
        screenSocket = null;
        if (b != null) {
            b.close(1000, "restart");
        }
    }

    private void disconnect() {
        session++;
        authed = false;
        handler.removeCallbacks(reconnector);
        closeSockets();
    }

    private void scheduleReconnect() {
        handler.removeCallbacks(reconnector);
        if (active) {
            handler.postDelayed(reconnector, RECONNECT_MS);
        }
    }

    private void onRejected() {
        disconnect();
        store.clear();
        goToPairing("This device was revoked or its token is no longer valid. Pair again.");
    }

    private void setLink(String text) {
        linkText.setText(text);
    }

    private void goToPairing(String message) {
        Class<?> next = store.isPaired() ? DashboardActivity.class : PairingActivity.class;
        Intent intent = new Intent(this, next);
        if (message != null && next == PairingActivity.class) {
            intent.putExtra("message", message);
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }

    // ------------------------------------------------------------ Wi-Fi lock

    @SuppressWarnings("deprecation")
    private void acquireWifiLock() {
        try {
            WifiManager wm = (WifiManager) getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            if (wm == null) {
                return;
            }
            int mode = Build.VERSION.SDK_INT >= 29
                    ? WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                    : WifiManager.WIFI_MODE_FULL_HIGH_PERF;
            wifiLock = wm.createWifiLock(mode, "RemoteX:touchpad");
            wifiLock.setReferenceCounted(false);
            wifiLock.acquire();
        } catch (Exception ignored) {
            // the lock is only an optimisation
        }
    }

    private void releaseWifiLock() {
        if (wifiLock != null && wifiLock.isHeld()) {
            wifiLock.release();
        }
        wifiLock = null;
    }
}