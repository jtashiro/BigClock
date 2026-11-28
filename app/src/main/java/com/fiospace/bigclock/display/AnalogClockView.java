package com.fiospace.bigclock.display;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

import java.util.Calendar;

/**
 * Analog clock face with hour, minute and second hands. The face is a circle, a rounded square, or a rounded rectangle
 * that fills the view (so it follows the tablet's orientation: wide in landscape, tall in portrait). Hour marks are Arabic (1-12)
 * or Roman (I-XII) numerals. Call {@link #invalidate()} each second to move the hands.
 */
public class AnalogClockView extends View {
    private static final String[] ARABIC = {"12", "1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11"};
    private static final String[] ROMAN = {"XII", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X", "XI"};

    /** Gap between the face and the view's content edge, as a fraction of the shorter side. */
    private static final float MARGIN = 0.03f;

    public static final int SHAPE_ROUND = 0;
    public static final int SHAPE_SQUARE = 1;
    public static final int SHAPE_RECT = 2;

    private int shape = SHAPE_ROUND;
    /** Square or rectangle: straight sides with rounded corners. */
    private boolean rectangular;
    private boolean roman;
    private int faceColor = Color.RED;
    private int accentColor = Color.CYAN;

    private final Paint outlinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint secondPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Rect textBounds = new Rect();

    // Geometry of the current frame: face center and half-extents.
    private float cx, cy, halfW, halfH, corner;

    public AnalogClockView(Context context) {
        this(context, null);
    }

    public AnalogClockView(Context context, AttributeSet attrs) {
        super(context, attrs);
        outlinePaint.setStyle(Paint.Style.STROKE);
        tickPaint.setStrokeCap(Paint.Cap.ROUND);
        handPaint.setStrokeCap(Paint.Cap.ROUND);
        secondPaint.setStrokeCap(Paint.Cap.ROUND);
        textPaint.setTextAlign(Paint.Align.CENTER);
    }

    public void configure(int shape, boolean roman, int faceColor, int accentColor) {
        this.shape = shape;
        this.rectangular = shape != SHAPE_ROUND;
        this.roman = roman;
        this.faceColor = faceColor;
        this.accentColor = accentColor;
        invalidate();
    }

    /** Width of the round or square face drawn in a view whose content area (inside padding) is w x h. */
    public static float compactFaceSize(float w, float h) {
        return Math.min(w, h) * (1f - 2f * MARGIN);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth() - getPaddingLeft() - getPaddingRight();
        float h = getHeight() - getPaddingTop() - getPaddingBottom();
        if (w <= 0 || h <= 0) return;

        cx = getPaddingLeft() + w / 2f;
        cy = getPaddingTop() + h / 2f;
        float margin = Math.min(w, h) * MARGIN;
        halfW = w / 2f - margin;
        halfH = h / 2f - margin;
        if (shape != SHAPE_RECT) {
            halfW = halfH = Math.min(halfW, halfH);
        }
        float base = Math.min(halfW, halfH);
        corner = rectangular ? base * 0.12f : 0f;

        // Outline
        float outlineWidth = base * 0.025f;
        outlinePaint.setColor(faceColor);
        outlinePaint.setStrokeWidth(outlineWidth);
        if (rectangular) {
            rect.set(cx - halfW, cy - halfH, cx + halfW, cy + halfH);
            canvas.drawRoundRect(rect, corner, corner, outlinePaint);
        } else {
            canvas.drawCircle(cx, cy, halfW, outlinePaint);
        }

        // Ticks: long at each hour, short at each minute, measured inward from just inside the outline.
        float tickInset = outlineWidth * 2f;
        float hourTick = base * 0.08f;
        float minuteTick = base * 0.035f;
        tickPaint.setColor(faceColor);
        for (int i = 0; i < 60; i++) {
            boolean hour = i % 5 == 0;
            double a = Math.toRadians(i * 6);
            float dx = (float) Math.sin(a), dy = (float) -Math.cos(a);
            float outer = edgeDistance(dx, dy, halfW, halfH, corner) - tickInset;
            float inner = outer - (hour ? hourTick : minuteTick);
            tickPaint.setStrokeWidth(base * (hour ? 0.02f : 0.008f));
            tickPaint.setAlpha(hour ? 255 : 150);
            canvas.drawLine(cx + dx * outer, cy + dy * outer, cx + dx * inner, cy + dy * inner, tickPaint);
        }

        // Numerals, kept inside the hour ticks. Each label's box is fitted to an inset copy of the face.
        String[] labels = roman ? ROMAN : ARABIC;
        textPaint.setColor(faceColor);
        textPaint.setTypeface(roman ? Typeface.create(Typeface.SERIF, Typeface.BOLD)
                : Typeface.create("sans-serif", Typeface.BOLD));
        textPaint.setTextSize(base * (roman ? 0.15f : 0.18f));
        float gap = base * 0.04f;
        for (int i = 0; i < 12; i++) {
            String label = labels[i];
            textPaint.getTextBounds(label, 0, label.length(), textBounds);
            float tw = textPaint.measureText(label) / 2f;
            float th = textBounds.height() / 2f;
            double a = Math.toRadians(i * 30);
            float dx = (float) Math.sin(a), dy = (float) -Math.cos(a);
            float inset = tickInset + hourTick + gap;
            float dist;
            if (rectangular) {
                dist = edgeDistance(dx, dy, halfW - inset - tw, halfH - inset - th, Math.max(0f, corner - inset));
            } else {
                // Distance from the label's center to its box edge, along the ray.
                dist = halfW - inset - (Math.abs(dx) * tw + Math.abs(dy) * th);
            }
            float x = cx + dx * dist;
            float y = cy + dy * dist - textBounds.exactCenterY();
            canvas.drawText(label, x, y, textPaint);
        }

        // Hands
        Calendar now = Calendar.getInstance();
        float sec = now.get(Calendar.SECOND);
        float min = now.get(Calendar.MINUTE) + sec / 60f;
        float hr = now.get(Calendar.HOUR) + min / 60f;

        handPaint.setColor(faceColor);
        // The hour hand keeps a fixed length so it always reads shorter than the minute hand on a wide face.
        drawHand(canvas, hr * 30f, base * 0.52f, base * 0.10f, base * 0.055f, handPaint);
        drawHand(canvas, min * 6f, reach(min * 6f, 0.80f), base * 0.12f, base * 0.035f, handPaint);
        secondPaint.setColor(accentColor);
        drawHand(canvas, sec * 6f, reach(sec * 6f, 0.86f), base * 0.18f, base * 0.012f, secondPaint);

        handPaint.setStyle(Paint.Style.FILL);
        canvas.drawCircle(cx, cy, base * 0.045f, handPaint);
        secondPaint.setStyle(Paint.Style.FILL);
        canvas.drawCircle(cx, cy, base * 0.022f, secondPaint);
    }

    /**
     * Length for a hand pointing at the given angle: a fraction of the distance to the outline in that direction, so
     * on a rectangular face it reaches toward the long sides and corners.
     */
    private float reach(float degrees, float fraction) {
        double a = Math.toRadians(degrees);
        return edgeDistance((float) Math.sin(a), (float) -Math.cos(a), halfW, halfH, corner) * fraction;
    }

    /** Draws a hand at the given clockwise angle from 12, with a short tail behind the center. */
    private void drawHand(Canvas canvas, float degrees, float length, float tail, float width, Paint paint) {
        double a = Math.toRadians(degrees);
        float dx = (float) Math.sin(a), dy = (float) -Math.cos(a);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(width);
        canvas.drawLine(cx - dx * tail, cy - dy * tail, cx + dx * length, cy + dy * length, paint);
    }

    /**
     * Distance from the center to the face outline along unit direction (dx, dy): a circle of radius hw, or a rectangle
     * of half-size hw x hh with corners rounded to radius r.
     */
    private float edgeDistance(float dx, float dy, float hw, float hh, float r) {
        if (!rectangular) return hw;
        float ax = Math.abs(dx), ay = Math.abs(dy);
        float tx = ax < 1e-6f ? Float.MAX_VALUE : hw / ax;
        float ty = ay < 1e-6f ? Float.MAX_VALUE : hh / ay;
        float t = Math.min(tx, ty);
        float ccx = hw - r, ccy = hh - r;
        if (r <= 0 || ax * t <= ccx || ay * t <= ccy) return t;
        // The ray exits through a rounded corner: intersect it with that corner's circle.
        float dot = ax * ccx + ay * ccy;
        float disc = dot * dot - (ccx * ccx + ccy * ccy) + r * r;
        return disc < 0 ? t : dot + (float) Math.sqrt(disc);
    }
}
