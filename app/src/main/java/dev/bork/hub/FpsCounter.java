package dev.bork.hub;

import android.animation.ObjectAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.os.Bundle;
import android.text.TextPaint;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The game's frame rate in a pill at the top of the monitor, over whatever is running. Its place goes from
 * 0 (left) to 2 (right), and its colour goes with it. Sizes are for a 1080-line screen.
 */
final class FpsCounter extends View {
    static final int OFF = -1, LEFT = 0, MIDDLE = 1, RIGHT = 2;
    private static final String KEY = "fpsCounter";
    private static final float SIDE = 50, TOP = 41, HEIGHT = 60, PADDING = 26, TEXT = 26, GAP = 12;
    /** Shadows fall outside the pill. */
    private static final float MARGIN = 14;
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();

    private final Plastic plastic = new Plastic();
    private final RectF pill = new RectF();
    private final Runnable next = this::read;
    private final float textWidth;
    private float place = OFF, scale = 1, slidingTo = Float.NaN;
    private String shown = "-";
    private boolean attached;
    private ObjectAnimator slide;

    static int saved(Context c) { return Monitor.prefs(c).getInt(KEY, OFF); }

    static void save(Context c, int place) { Monitor.prefs(c).edit().putInt(KEY, place).apply(); }

    /** Mint on the left, lavender in the middle and yellow on the right, blended in between. */
    static Plastic.Tone tone(float place) {
        return place <= MIDDLE ? Plastic.mix(Plastic.MINT, Plastic.LAVENDER, Math.max(0, place))
                : Plastic.mix(Plastic.LAVENDER, Plastic.TOPAZ, Math.min(1, place - MIDDLE));
    }

    FpsCounter(Context c) {
        super(c);
        TextPaint p = new TextPaint();
        p.setTypeface(Plastic.font(c));
        p.setTextSize(TEXT * Plastic.FIT);
        // Always as wide as three digits, so it doesn't jump.
        textWidth = p.measureText("000 FPS");
        setAlpha(0);
        setVisibility(INVISIBLE);
        setPlace(saved(c));
    }

    /** Anything from 0 to 2, or OFF. */
    void setPlace(float to) {
        boolean show = to >= LEFT, before = place >= LEFT;
        // It fades out where it was.
        if (show) {
            place = Math.min(RIGHT, to);
            align(false);
            invalidate();
        } else {
            place = OFF;
        }
        if (show == before) return;
        animate().cancel();
        if (show) {
            setVisibility(VISIBLE);
            animate().alpha(1).setDuration(160).withEndAction(null);
            if (attached) read();
        } else {
            removeCallbacks(next);
            animate().alpha(0).setDuration(160).withEndAction(() -> setVisibility(INVISIBLE));
        }
    }

    /** On BORK's home, the right side belongs to the Wi-Fi and battery, so it stops next to them. */
    void align(boolean smooth) {
        View parent = (View) getParent();
        if (parent == null || parent.getWidth() == 0 || getWidth() == 0 || place < LEFT) return;
        float room = parent.getWidth() - 2 * SIDE * scale - (getWidth() - 2 * MARGIN * scale);
        float x = (SIDE - MARGIN) * scale + room * place / RIGHT;
        if (TvHomeActivity.resumed) x -= Math.max(0, place - MIDDLE) * (StatusIcons.width + GAP) * scale;
        if (x == slidingTo) return;
        slidingTo = x;
        if (slide != null) slide.cancel();
        if (!smooth) {
            setTranslationX(x);
            return;
        }
        slide = ObjectAnimator.ofFloat(this, TRANSLATION_X, x).setDuration(260);
        slide.setInterpolator(new DecelerateInterpolator());
        slide.start();
    }

    private void read() {
        removeCallbacks(next);
        WORK.execute(() -> {
            Bundle b = Link.stats(false);
            post(() -> {
                if (!attached || place < LEFT) return;
                String now = b == null || !b.containsKey("fps") ? "-" : String.valueOf(Math.min(999, Math.round(b.getFloat("fps"))));
                if (!now.equals(shown)) {
                    shown = now;
                    invalidate();
                }
                align(true);
                removeCallbacks(next);
                postDelayed(next, 1000);
            });
        });
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        if (place >= LEFT) read();
    }

    @Override protected void onDetachedFromWindow() {
        attached = false;
        removeCallbacks(next);
        super.onDetachedFromWindow();
    }

    @Override protected void onMeasure(int w, int h) {
        scale = MeasureSpec.getSize(h) / 1080f;
        setMeasuredDimension(Math.round((textWidth + 2 * (PADDING + MARGIN)) * scale), Math.round((TOP + HEIGHT + MARGIN) * scale));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        slidingTo = Float.NaN;
        align(false);
    }

    @Override protected void onDraw(Canvas c) {
        c.scale(scale, scale);
        pill.set(MARGIN, TOP, getWidth() / scale - MARGIN, TOP + HEIGHT);
        plastic.slab(c, pill, HEIGHT * .42f, tone(place), HEIGHT * .075f, true);
        plastic.label(c, Plastic.font(getContext()), shown + " FPS", pill.centerX(), pill.centerY(), TEXT, Plastic.INK);
    }
}
