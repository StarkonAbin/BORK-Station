package dev.bork.hub;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.TextPaint;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;

import java.util.function.Consumer;

/**
 * A white button that puts the FPS counter on the monitor. It then becomes a coloured slider, and the
 * counter follows it. Let go, it slides to the nearest of three places. Another tap takes the counter away.
 */
final class CounterMover extends View {
    private static final String[] PLACES = {"Top left", "Middle", "Top right"};
    private static final String LABEL = "Show on Monitor";

    private final Plastic plastic = new Plastic();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint text = new TextPaint();
    private final RectF box = new RectF();
    private final Consumer<Float> moved;
    private final Runnable refused;
    private final int slop;
    /** Asked before the counter is switched on. */
    java.util.function.BooleanSupplier possible = () -> true;

    private int chosen;
    /** Where the button is, and how far it has changed from a button to a slider. */
    private float place, open;
    private ValueAnimator sliding, opening;
    private float downX, grabbedAt;
    private boolean onButton, dragging;

    CounterMover(Context c, Consumer<Float> moved, Runnable refused) {
        super(c);
        this.moved = moved;
        this.refused = refused;
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        text.setTypeface(Plastic.font(c));
        setClickable(true);
        setFocusable(true);
        setAccessibilityDelegate(new AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View v, android.view.accessibility.AccessibilityNodeInfo i) {
                super.onInitializeAccessibilityNodeInfo(v, i);
                i.setClassName(android.widget.Button.class.getName());
            }
        });
        chosen = FpsCounter.saved(c);
        place = chosen < 0 ? FpsCounter.MIDDLE : chosen;
        open = chosen < 0 ? 0 : 1;
        describe();
    }

    private boolean isOn() { return chosen >= 0; }

    private void describe() {
        setContentDescription(LABEL);
        setStateDescription(isOn() ? PLACES[chosen] : "Off");
    }

    /** Remembers a place, or OFF. */
    private void choose(int to) {
        chosen = to;
        FpsCounter.save(getContext(), to);
        describe();
    }

    private void open(boolean on) {
        if (opening != null) opening.cancel();
        opening = animate(open, on ? 1 : 0, v -> open = v);
    }

    private void slideTo(float to, boolean tell) {
        if (sliding != null) sliding.cancel();
        sliding = animate(place, to, v -> {
            place = v;
            if (tell) moved.accept(v);
        });
    }

    private ValueAnimator animate(float from, float to, Consumer<Float> step) {
        ValueAnimator a = ValueAnimator.ofFloat(from, to).setDuration(240);
        a.setInterpolator(new DecelerateInterpolator(1.6f));
        a.addUpdateListener(v -> {
            step.accept((Float) v.getAnimatedValue());
            invalidate();
        });
        a.start();
        return a;
    }

    /** Switches the counter on or off. */
    @Override public boolean performClick() {
        super.performClick();
        if (isOn()) {
            choose(FpsCounter.OFF);
            moved.accept((float) FpsCounter.OFF);
            open(false);
            slideTo(FpsCounter.MIDDLE, false);
        } else if (!possible.getAsBoolean()) {
            refused.run();
            return true;
        } else {
            choose(FpsCounter.LEFT);
            moved.accept((float) FpsCounter.LEFT);
            open(true);
            slideTo(FpsCounter.LEFT, false);
        }
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        return true;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                button(box);
                float reach = getHeight() * .3f;
                onButton = x > box.left - reach && x < box.right + reach;
                if (!onButton && !isOn()) return false;
                getParent().requestDisallowInterceptTouchEvent(true);
                downX = x;
                grabbedAt = place;
                dragging = false;
                setPressed(onButton);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!onButton) return true;
                if (!dragging) {
                    if (Math.abs(x - downX) < slop) return true;
                    if (!isOn() && !possible.getAsBoolean()) return true;
                    dragging = true;
                    // Start from here, or the button jumps by the distance that made this a drag.
                    downX = x;
                    if (sliding != null) sliding.cancel();
                    grabbedAt = place;
                    if (!isOn()) {
                        choose(Math.round(place));
                        open(true);
                    }
                }
                place = Math.max(FpsCounter.LEFT, Math.min(FpsCounter.RIGHT, grabbedAt + (x - downX) / Math.max(1, step())));
                moved.accept(place);
                if (Math.round(place) != chosen) {
                    chosen = Math.round(place);
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                }
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
                setPressed(false);
                if (dragging) settle(Math.round(place));
                else if (onButton) performClick();
                else settle(Math.max(FpsCounter.LEFT, Math.min(FpsCounter.RIGHT, (int) (x * 3 / getWidth()))));
                return true;
            case MotionEvent.ACTION_CANCEL:
                setPressed(false);
                if (dragging) settle(Math.round(place));
                return true;
        }
        return super.onTouchEvent(e);
    }

    private void settle(int to) {
        dragging = false;
        choose(to);
        slideTo(to, true);
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
    }

    @Override protected void drawableStateChanged() {
        super.drawableStateChanged();
        invalidate();
    }

    private float edge() { return getHeight() * .11f; }

    private float width(String label) {
        text.setTextSize(getHeight() * .33f * Plastic.FIT);
        return text.measureText(label) + getHeight() * .8f;
    }

    /** How far apart two places are. */
    private float step() { return (getWidth() - 2 * edge() - slider()) / 2; }

    private float slider() { return Math.min(width(PLACES[2]), getWidth() * .45f); }

    private void button(RectF out) {
        float w = Math.min(getWidth() - 2 * edge(), width(LABEL));
        w += (slider() - w) * open;
        float x = getWidth() / 2f + (place - 1) * step() * open;
        out.set(x - w / 2, edge(), x + w / 2, getHeight() - edge() * 1.6f);
    }

    @Override protected void onDraw(Canvas c) {
        float h = getHeight(), w = getWidth();
        if (open > 0) {
            // A groove for the button to slide in, with a mark at each place.
            int alpha = Math.round(255 * open);
            paint.setColor(0x120E22);
            paint.setAlpha(alpha * 200 / 255);
            c.drawRoundRect(0, 0, w, h, h * .44f, h * .44f, paint);
            for (int i = 0; i < 3; i++) {
                paint.setColor(FpsCounter.tone(i).mid);
                paint.setAlpha(alpha * 150 / 255);
                c.drawCircle(w / 2 + (i - 1) * step(), h / 2, h * .08f, paint);
            }
        }
        button(box);
        boolean down = isPressed();
        if (down) box.offset(0, h * .03f);
        Plastic.Tone tone = Plastic.mix(Plastic.WHITE, FpsCounter.tone(place), open);
        plastic.slab(c, box, box.height() * .42f, tone, h * .07f, !down);
        String label = open < .5f ? LABEL : PLACES[Math.round(place)];
        plastic.label(c, Plastic.font(getContext()), label, box.centerX(), box.centerY(), h * .33f, Plastic.INK);
    }
}
