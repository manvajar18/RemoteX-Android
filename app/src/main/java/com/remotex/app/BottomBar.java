package com.remotex.app;

import android.app.Activity;
import android.content.Intent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

/** Adds the Health / Remote / Assistant bar under a screen. Call attach() right after setContentView(). */
public final class BottomBar {

    public static final int HEALTH = 0;
    public static final int REMOTE = 1;
    public static final int ASSISTANT = 2;

    private static final int ACTIVE = 0xFF4ADE80;   // green
    private static final int IDLE = 0xFF94A3B8;     // grey
    private static final int BACKGROUND = 0xFF0B1220;

    private BottomBar() {
    }

    public static void attach(Activity activity, int selected) {
        ViewGroup root = activity.findViewById(android.R.id.content);
        if (root.getChildCount() != 1) {
            return;
        }
        View content = root.getChildAt(0);
        root.removeView(content);

        LinearLayout wrapper = new LinearLayout(activity);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        wrapper.setBackgroundColor(BACKGROUND);

        View bar = LayoutInflater.from(activity).inflate(R.layout.view_bottom_bar, wrapper, false);
        wrapper.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        wrapper.addView(bar);
        root.addView(wrapper, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        ViewCompat.setOnApplyWindowInsetsListener(wrapper, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
            boolean keyboardOpen = ime.bottom > 0;
            v.setPadding(bars.left, bars.top, bars.right, keyboardOpen ? ime.bottom : 0);
            bar.setPadding(0, 0, 0, bars.bottom);
            bar.setVisibility(keyboardOpen ? View.GONE : View.VISIBLE);   // hide the bar while typing
            return WindowInsetsCompat.CONSUMED;
        });
        ViewCompat.requestApplyInsets(wrapper);

        style(bar, R.id.iconHealth, R.id.labelHealth, selected == HEALTH);
        style(bar, R.id.iconRemote, R.id.labelRemote, selected == REMOTE);
        style(bar, R.id.iconAssistant, R.id.labelAssistant, selected == ASSISTANT);

        bar.findViewById(R.id.tabHealth).setOnClickListener(v -> {
            if (selected != HEALTH) {
                Intent intent = new Intent(activity, DashboardActivity.class);
                // go back to the Dashboard that is already below us in the stack
                intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                activity.startActivity(intent);
            }
        });
        bar.findViewById(R.id.tabRemote).setOnClickListener(v -> {
            if (selected != REMOTE) {
                openTab(activity, RemoteActivity.class);
            }
        });
        bar.findViewById(R.id.tabAssistant).setOnClickListener(v -> {
            if (selected != ASSISTANT) {
                openTab(activity, AssistantActivity.class);
            }
        });
    }

    private static void openTab(Activity activity, Class<?> target) {
        Intent intent = new Intent(activity, target);
        intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);   // reuse the screen if it already exists
        activity.startActivity(intent);
    }

    private static void style(View bar, int iconId, int labelId, boolean active) {
        int color = active ? ACTIVE : IDLE;
        ((ImageView) bar.findViewById(iconId)).setColorFilter(color);
        TextView label = bar.findViewById(labelId);
        label.setTextColor(color);
    }
}