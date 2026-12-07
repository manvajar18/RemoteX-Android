package com.remotex.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

import java.util.ArrayDeque;

/** A small smooth wave chart of the last readings. New values enter from the right. */
public class Sparkline extends View {

    private static final int MAX_POINTS = 30;

    private final ArrayDeque<Float> data = new ArrayDeque<>();
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path linePath = new Path();
    private final Path fillPath = new Path();
    private int color = 0xFF3B82F6;
    private boolean autoRange = false;       // false: the scale is 0 to 100 (percent)

    public Sparkline(Context context) {
        this(context, null);
    }

    public Sparkline(Context context, AttributeSet attrs) {
        super(context, attrs);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(2f * getResources().getDisplayMetrics().density);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
        fill.setStyle(Paint.Style.FILL);
        line.setColor(color);
    }

    public void setColor(int newColor) {
        color = newColor;
        line.setColor(color);
        buildFill();
        invalidate();
    }

    /** true for values like network speed, where there is no fixed maximum. */
    public void setAutoRange(boolean auto) {
        autoRange = auto;
    }

    public void add(float value) {
        data.addLast(value);
        while (data.size() > MAX_POINTS) {
            data.removeFirst();
        }
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        buildFill();
    }

    private void buildFill() {
        if (getHeight() == 0) {
            return;
        }
        int top = (color & 0x00FFFFFF) | (110 << 24);
        int bottom = color & 0x00FFFFFF;
        fill.setShader(new LinearGradient(0, 0, 0, getHeight(), top, bottom, Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int n = data.size();
        if (n < 2) {
            return;
        }
        float w = getWidth();
        float h = getHeight();
        float density = getResources().getDisplayMetrics().density;
        float padTop = 3f * density;
        float usable = h - padTop - 2f * density;

        float[] v = new float[n];
        float max = autoRange ? 1f : 100f;
        int i = 0;
        for (float f : data) {
            v[i++] = f;
            if (autoRange && f > max) {
                max = f;
            }
        }

        float step = w / (MAX_POINTS - 1);
        float[] x = new float[n];
        float[] y = new float[n];
        for (int k = 0; k < n; k++) {
            x[k] = w - (n - 1 - k) * step;                       // newest point on the right
            y[k] = padTop + (1f - Math.min(v[k], max) / max) * usable;
        }

        linePath.reset();
        linePath.moveTo(x[0], y[0]);
        for (int k = 1; k < n; k++) {
            float mid = (x[k - 1] + x[k]) / 2f;
            linePath.cubicTo(mid, y[k - 1], mid, y[k], x[k], y[k]);   // smooth curve
        }
        fillPath.set(linePath);
        fillPath.lineTo(x[n - 1], h);
        fillPath.lineTo(x[0], h);
        fillPath.close();

        canvas.drawPath(fillPath, fill);
        canvas.drawPath(linePath, line);
    }
}