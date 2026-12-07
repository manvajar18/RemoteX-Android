package com.remotex.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.util.AttributeSet;
import android.view.View;

/** A 270-degree ring that fills from 0 to 100 percent. */
public class CircularGauge extends View {

    private static final float START = 135f;   // ring starts at the bottom left
    private static final float SWEEP = 270f;   // and ends at the bottom right

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private float value = 0f;
    private int[] colors = {0xFF4ADE80, 0xFF22D3EE, 0xFF3B82F6};

    public CircularGauge(Context context) {
        this(context, null);
    }

    public CircularGauge(Context context, AttributeSet attrs) {
        super(context, attrs);
        float stroke = 12f * getResources().getDisplayMetrics().density;
        for (Paint p : new Paint[]{track, arc}) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(stroke);
            p.setStrokeCap(Paint.Cap.ROUND);
        }
        track.setColor(0xFF1B2B52);
    }

    /** 0 to 100 */
    public void setValue(float percent) {
        value = Math.max(0f, Math.min(100f, percent));
        invalidate();
    }

    /** One colour = solid ring. Several colours = gradient along the ring. */
    public void setColors(int... newColors) {
        colors = newColors;
        buildShader();
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        float pad = arc.getStrokeWidth() / 2f + 2f;
        box.set(pad, pad, w - pad, h - pad);
        buildShader();
    }

    private void buildShader() {
        if (getWidth() == 0) {
            return;
        }
        if (colors.length == 1) {
            arc.setShader(null);
            arc.setColor(colors[0]);
            return;
        }
        int n = colors.length;
        int[] c = new int[n + 1];
        float[] pos = new float[n + 1];
        for (int i = 0; i < n; i++) {
            c[i] = colors[i];
            pos[i] = i * 0.75f / (n - 1);          // the ring covers 75% of a full circle
        }
        c[n] = colors[n - 1];
        pos[n] = 1f;
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        SweepGradient shader = new SweepGradient(cx, cy, c, pos);
        Matrix m = new Matrix();
        m.setRotate(START, cx, cy);                 // turn the gradient to the ring start
        shader.setLocalMatrix(m);
        arc.setShader(shader);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        canvas.drawArc(box, START, SWEEP, false, track);
        if (value > 0f) {
            canvas.drawArc(box, START, SWEEP * value / 100f, false, arc);
        }
    }
}