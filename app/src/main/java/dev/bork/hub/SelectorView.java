package dev.bork.hub;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * The game selector on the monitor: one row, the selected game large on the left with its name above it.
 * All sizes are for a 1080-line screen and scale with the monitor.
 */
final class SelectorView extends View {
    interface Launcher { void launch(AppList.App game); }

    private static final float LEFT = 62, BOTTOM = 848, BIG = 530, SMALL = 250, GAP = 15;
    private static final float DRIFT = .12f;
    private static final int AWAKE_MS = 1000;

    private final Launcher launcher;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final android.graphics.Typeface small, large;
    private final RectF box = new RectF();
    private final Plastic plastic = new Plastic();
    private final Matrix matrix = new Matrix();
    private final StatusIcons status;

    private List<AppList.App> games = new ArrayList<>();
    private boolean loaded;
    private int selected;
    private float position, press;
    private long lastFrame;
    private boolean armed;
    private Bitmap scene;
    private final Runnable stayAwake = this::stayAwake;

    SelectorView(Context c, StatusIcons status, Launcher launcher) {
        super(c);
        this.launcher = launcher;
        this.status = status;
        setFocusable(true);
        setFocusableInTouchMode(true);
        setDefaultFocusHighlightEnabled(false);
        small = Plastic.font(c);
        large = Plastic.titleFont(c);
        text.setTypeface(small);
    }

    /** Keeps the same game selected when the library changes. */
    void show(List<AppList.App> list, String lastPlayed) {
        String keep = games.isEmpty() ? lastPlayed : games.get(selected).component.flattenToString();
        games = list;
        loaded = true;
        selected = 0;
        for (int i = 0; i < list.size(); i++) if (list.get(i).component.flattenToString().equals(keep)) selected = i;
        position = selected;
        selectionChanged();
        invalidate();
    }

    private void select(int i) {
        i = Math.max(0, Math.min(games.size() - 1, i));
        if (games.isEmpty() || i == selected) return;
        selected = i;
        selectionChanged();
        invalidate();
    }

    private void selectionChanged() {
        if (games.isEmpty()) return;
        AppList.App a = games.get(selected);
        setContentDescription(a.label);
        // Have the next tiles ready before they scroll in.
        int pixels = Math.round(504 * getHeight() / 1080f);
        for (int i = Math.max(0, selected - 7); pixels > 0 && i < Math.min(games.size(), selected + 13); i++) {
            Art.cover(getContext(), games.get(i), pixels, b -> {});
        }
    }

    /** Lets go of the backdrop while a game covers this screen. */
    void rest() {
        scene = null;
        removeCallbacks(stayAwake);
    }

    /**
     * When nothing has moved for a while, the phone's screen slows down to save power, and the monitor follows its
     * rhythm. The next scroll would then start with a stutter, so this never lets it get that far.
     */
    private void stayAwake() {
        invalidate();
        postDelayed(stayAwake, AWAKE_MS);
    }

    void wake() {
        int w = getWidth(), h = getHeight();
        // A little wider than the screen, because it slides along with the row.
        if (scene == null && w > 0 && h > 0) scene = Plastic.scene(w + Math.round(h * DRIFT), h);
        removeCallbacks(stayAwake);
        postDelayed(stayAwake, AWAKE_MS);
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        scene = null;
        wake();
        selectionChanged();
    }

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT: select(selected - 1); return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT: select(selected + 1); return true;
            case KeyEvent.KEYCODE_BUTTON_L1: select(selected - 5); return true;
            case KeyEvent.KEYCODE_BUTTON_R1: select(selected + 5); return true;
            case KeyEvent.KEYCODE_DPAD_UP: case KeyEvent.KEYCODE_DPAD_DOWN: return true;
            default:
        }
        if (!isConfirm(code)) return super.onKeyDown(code, e);
        armed = true;
        invalidate();
        return true;
    }

    /** Starts on release, so the game doesn't get half of a button press. */
    @Override public boolean onKeyUp(int code, KeyEvent e) {
        if (!isConfirm(code)) return super.onKeyUp(code, e);
        if (armed && !games.isEmpty()) launcher.launch(games.get(selected));
        armed = false;
        invalidate();
        return true;
    }

    private static boolean isConfirm(int code) {
        return code == KeyEvent.KEYCODE_BUTTON_A || code == KeyEvent.KEYCODE_DPAD_CENTER
                || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_BUTTON_START;
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        armed = false;
        invalidate();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() != MotionEvent.ACTION_UP) return true;
        float s = getHeight() / 1080f;
        for (int i = 0; i < games.size(); i++) {
            place(i);
            if (!box.contains(e.getX() / s, e.getY() / s)) continue;
            if (i == selected) launcher.launch(games.get(i));
            else select(i);
            return performClick();
        }
        return true;
    }

    @Override public boolean performClick() { return super.performClick(); }

    /** Sets {@link #box} to a tile's outer edge and returns how much it is the selected one, 0 to 1. */
    private float place(int i) {
        int first = (int) Math.floor(position);
        float t = position - first, step = SMALL + GAP;
        float x = LEFT - t * step;
        if (i < first) x -= (first - i) * step;
        if (i > first) x += size(1 - t) + GAP;
        if (i > first + 1) x += size(t) + GAP + (i - first - 2) * step;
        float big = i == first ? 1 - t : i == first + 1 ? t : 0;
        float w = size(big);
        box.set(x, BOTTOM - w, x + w, BOTTOM);
        return big;
    }

    private static float size(float big) { return SMALL + (BIG - SMALL) * big; }

    @Override protected void onDraw(Canvas canvas) {
        long now = SystemClock.uptimeMillis();
        float dt = Math.min(.05f, (now - lastFrame) / 1000f);
        lastFrame = now;
        position = ease(position, selected, dt * 13);
        press = ease(press, armed ? 1 : 0, dt * 22);
        if (scene == null) return;
        float s = getHeight() / 1080f, width = getWidth() / s;
        float drift = games.size() < 2 ? 0 : position / (games.size() - 1) * (scene.getWidth() - getWidth());
        canvas.drawBitmap(scene, -drift, 0, null);

        List<RectF> panes = status.panes(width);
        canvas.save();
        canvas.scale(s, s);
        for (RectF p : panes) plate(canvas, p, Plastic.WHITE);
        status.draw(canvas, panes);
        if (games.isEmpty()) {
            if (loaded) drawEmpty(canvas, width);
        } else {
            for (int i = 0; i < games.size(); i++) {
                float big = place(i);
                if (box.right > -20 && box.left < width + 20) drawTile(canvas, games.get(i), big, s);
            }
            drawName(canvas);
            drawHints(canvas);
        }
        canvas.restore();
        if (position != selected || press != (armed ? 1 : 0)) postInvalidateOnAnimation();
        else lastFrame = 0;
    }

    /** A name plate, like the gamepad's buttons. */
    private void plate(Canvas c, RectF r, Plastic.Tone tone) {
        plastic.slab(c, r, r.height() * .42f, tone, r.height() * .075f, true);
    }

    private static float ease(float from, float to, float amount) {
        float v = to + (from - to) * (float) Math.exp(-amount);
        return Math.abs(v - to) < .002f ? to : v;
    }

    private void drawTile(Canvas canvas, AppList.App a, float big, float s) {
        if (big > .5f && press > 0) box.inset(box.width() * .015f * press, box.width() * .015f * press);
        float outer = 46 + 16 * big, border = 9 + 5 * big;
        // Mint marks a pinned game, red the selected one. A selected pinned game shows both.
        Plastic.Tone frame = a.pinned ? Plastic.MINT : Plastic.WHITE;
        plastic.slab(canvas, box, outer, Plastic.mix(frame, Plastic.CARNATION, big), 5 + 2 * big, true);
        if (big > 0) {
            RectF gap = new RectF(box);
            gap.inset(9 * big, 9 * big);
            paint.setColor(frame.mid);
            paint.setAlpha((int) (255 * Math.min(1, big * 2)));
            canvas.drawRoundRect(gap, outer - 9 * big, outer - 9 * big, paint);
            paint.setAlpha(255);
        }
        int pixels = Math.round(504 * s);
        Bitmap art = Art.cached(a, pixels);
        RectF inner = new RectF(box);
        inner.inset(border, border);
        float radius = outer - border + 1;
        if (art == null) {
            paint.setColor(Plastic.LAVENDER.light);
            canvas.drawRoundRect(inner, radius, radius, paint);
            Art.cover(getContext(), a, pixels, b -> invalidate());
            return;
        }
        BitmapShader shader = new BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        matrix.setScale(inner.width() / art.getWidth(), inner.height() / art.getHeight());
        matrix.postTranslate(inner.left, inner.top);
        shader.setLocalMatrix(matrix);
        paint.setColor(0xFFFFFFFF);
        paint.setShader(shader);
        canvas.drawRoundRect(inner, radius, radius, paint);
        paint.setShader(null);
    }

    private float nameShown() { return Math.max(0, 1 - Math.abs(position - selected) * 3); }

    private String name() {
        text.setTypeface(large);
        text.setTextSize(34);
        return TextUtils.ellipsize(games.get(selected).label, text, 1100, TextUtils.TruncateAt.END).toString();
    }

    private RectF nameBox() {
        String name = name();
        RectF r = new RectF(LEFT, 216, LEFT + 72 + text.measureText(name), 292);
        text.setTypeface(small);
        return r;
    }

    /** The name fades out while the row moves, because it belongs to the tile that is arriving. */
    private void drawName(Canvas canvas) {
        float shown = nameShown();
        if (shown == 0) return;
        String name = name();
        RectF r = nameBox();
        int layer = canvas.saveLayerAlpha(r.left - 30, r.top - 30, r.right + 30, r.bottom + 40, (int) (255 * shown));
        plate(canvas, r, Plastic.WHITE);
        text.setTypeface(large);
        text.setTextSize(34);
        text.setColor(Plastic.INK);
        canvas.drawText(name, r.left + 36, r.centerY() + 10, text);
        text.setTypeface(small);
        canvas.restoreToCount(layer);
    }

    private static final String[] HINTS = {"Move", "Play", "Jump"};
    private static final float[] HINT_ICONS = {56, 48, 124};

    private RectF hintBox() {
        text.setTextSize(26 * Plastic.FIT);
        float w = 26 + 30;
        for (int i = 0; i < HINTS.length; i++) w += HINT_ICONS[i] + 14 + text.measureText(HINTS[i]) + (i > 0 ? 40 : 0);
        return new RectF(LEFT, 930, LEFT + w, 1006);
    }

    private void drawHints(Canvas canvas) {
        RectF r = hintBox();
        plate(canvas, r, Plastic.DARK);
        float x = r.left + 26, y = r.centerY();
        for (int i = 0; i < HINTS.length; i++) {
            if (i == 0) {
                Plastic.cross(canvas, plastic, x + 28, y, 25, 0, 0, true);
            } else if (i == 1) {
                plastic.dome(canvas, x + 24, y, 24, Plastic.LAVENDER, armed);
                plastic.label(canvas, large, "A", x + 24, y - (armed ? 0 : 1), 25, Plastic.INK);
            } else {
                for (int k = 0; k < 2; k++) {
                    box.set(x + k * 64, y - 20, x + k * 64 + 60, y + 20);
                    plastic.slab(canvas, box, 14, Plastic.WHITE, 3, true);
                    plastic.label(canvas, large, k == 0 ? "LB" : "RB", box.centerX(), y, 20, Plastic.INK);
                }
            }
            x += HINT_ICONS[i] + 14;
            text.setTextSize(26 * Plastic.FIT);
            text.setColor(Plastic.TEXT);
            canvas.drawText(HINTS[i], x, y + 10, text);
            x += text.measureText(HINTS[i]) + 40;
        }
    }

    private void drawEmpty(Canvas canvas, float width) {
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(large);
        text.setTextSize(31);
        text.setColor(Plastic.TEXT);
        canvas.drawText("No games yet", width / 2, 530, text);
        text.setTypeface(small);
        text.setTextSize(22 * Plastic.FIT);
        text.setAlpha(170);
        canvas.drawText("On your phone, hold an app in BORK to add it here.", width / 2, 582, text);
        text.setTextAlign(Paint.Align.LEFT);
    }
}
