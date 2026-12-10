package com.remotex.app;

import android.app.Activity;
import android.content.Intent;
import android.util.DisplayMetrics;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

/**
 * Adds the Health / Remote / Assistant bar under a screen.
 * Call attach() once, right after setContentView().
 * The bar stays fixed. Only the page above it slides.
 */
public final class BottomBar {

    public static final int HEALTH = 0;
    public static final int REMOTE = 1;
    public static final int ASSISTANT = 2;

    private static final String EXTRA_FROM = "bottom_bar_from";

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

        // A vertical box: the old screen on top (takes all free space), the bar at the bottom
        LinearLayout wrapper = new LinearLayout(activity);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        wrapper.setBackgroundColor(BACKGROUND);

        View bar = LayoutInflater.from(activity).inflate(R.layout.view_bottom_bar, wrapper, false);
        wrapper.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        wrapper.addView(bar);
        root.addView(wrapper, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Keep everything clear of the status bar, the navigation bar and the keyboard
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
                go(activity, intent, selected);
            }
        });
        bar.findViewById(R.id.tabRemote).setOnClickListener(v -> {
            if (selected != REMOTE) {
                go(activity, new Intent(activity, RemoteActivity.class), selected);
            }
        });
        bar.findViewById(R.id.tabAssistant).setOnClickListener(v -> {
            if (selected != ASSISTANT) {
                go(activity, new Intent(activity, AssistantActivity.class), selected);
            }
        });

        // Slide this page in (the bar stays where it is)
        slideIn(activity, activity.getIntent(), selected);
    }

    /**
     * Slides the page content in from the left or the right. The bar does not move.
     * attach() calls this by itself. A screen that is reused (like the Dashboard)
     * must call it from onNewIntent().
     */
    public static void slideIn(Activity activity, Intent intent, int selected) {
        if (intent == null) {
            return;
        }
        int from = intent.getIntExtra(EXTRA_FROM, -1);
        intent.removeExtra(EXTRA_FROM);   // play only once
        if (from < 0 || from == selected) {
            return;
        }
        ViewGroup root = activity.findViewById(android.R.id.content);
        if (root.getChildCount() == 0 || !(root.getChildAt(0) instanceof ViewGroup)) {
            return;
        }
        ViewGroup wrapper = (ViewGroup) root.getChildAt(0);
        View content = wrapper.getChildAt(0);
        if (content == null) {
            return;
        }

        DisplayMetrics dm = activity.getResources().getDisplayMetrics();
        float start = selected > from ? dm.widthPixels : -dm.widthPixels;

        content.animate().cancel();
        content.setTranslationX(start);
        content.animate()
                .translationX(0f)
                .setDuration(250)
                .setInterpolator(new DecelerateInterpolator())
                .start();
    }

    private static void go(Activity activity, Intent intent, int selected) {
        intent.putExtra(EXTRA_FROM, selected);
        intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);   // no window slide, so the bar stays still
        activity.startActivity(intent);
    }

    private static void style(View bar, int iconId, int labelId, boolean active) {
        int color = active ? ACTIVE : IDLE;
        ((ImageView) bar.findViewById(iconId)).setColorFilter(color);
        TextView label = bar.findViewById(labelId);
        label.setTextColor(color);
    }
}