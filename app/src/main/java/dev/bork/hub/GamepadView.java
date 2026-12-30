package dev.bork.hub;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/** The controller itself: moulded plastic buttons on the dark backdrop. Sizes are fractions of the screen's height, so it fits any phone. */
final class GamepadView extends View {
    /** The narrowest screen, width to height, that the layout fits at full size. */
    private static final float MIN_RATIO = 2.1f;
    private static final int NONE = -1;
    /** How far a part can be resized. */
    private static final float SMALLEST = .6f, LARGEST = 2;
    private static final float HANDLE = .024f;

    private abstract class Control {
        final RectF area = new RectF();
        /** Where it is before anyone moved or resized it. */
        final RectF start = new RectF();
        int finger = NONE;

        /** Fingers rarely land exactly on a button, so it reacts a little outside its edge too. */
        boolean hit(float x, float y) {
            float m = .015f * unit();
            return x > area.left - m && x < area.right + m && y > area.top - m && y < area.bottom + m;
        }
        abstract void down(float x, float y);
        void move(float x, float y) {}
        abstract void up(boolean cancelled);
        /** The part set into the body. */
        void drawUnder(Canvas c) {}
        abstract void draw(Canvas c);
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Plastic plastic = new Plastic();
    private final android.graphics.Typeface font, buttonFont;
    private android.graphics.Bitmap body;
    /** The first ones, "fixed", stay put and win over a button that was dragged onto them. */
    private final List<Control> controls = new ArrayList<>();
    private final List<Section> sections = new ArrayList<>();
    private int fixed;
    private android.graphics.Bitmap scene;
    private boolean editing;
    private Section dragged;
    private int dragFinger = NONE;
    private float dragX, dragY;
    private boolean resizing, fromLeft, fromTop;
    private final Runnable home, close, keyboard;

    /** What moves and grows as one when the layout is customised. */
    private final class Section {
        private final String key;
        private final List<Control> parts = new ArrayList<>();
        /** Width and height can differ. Only the touchpad, everything else keeps its shape. */
        private final boolean free;
        /** How far its top left corner is from where it started, in pixels. */
        private float dx, dy;
        private float wide = 1, high = 1;

        Section(String key) {
            this.key = "pad." + key;
            free = key.equals("touchpad");
        }

        /** The parts as they were, or as they are now. */
        private RectF around(boolean before) {
            RectF r = new RectF();
            for (Control c : parts) r.union(before ? c.start : c.area);
            return r;
        }

        RectF bounds() {
            RectF r = around(false);
            r.inset(-margin(), -margin());
            return r;
        }

        private void apply() {
            RectF all = around(true);
            for (Control c : parts) {
                c.area.set((c.start.left - all.left) * wide, (c.start.top - all.top) * high,
                        (c.start.right - all.left) * wide, (c.start.bottom - all.top) * high);
                c.area.offset(all.left + dx, all.top + dy);
            }
        }

        /** Moves it, but never past the edge of the screen. */
        void shift(float x, float y) {
            RectF r = bounds();
            dx += Math.max(-r.left, Math.min(getWidth() - r.right, x));
            dy += Math.max(-r.top, Math.min(getHeight() - r.bottom, y));
            apply();
        }

        /** The handle is on the corner that faces the middle of the screen, where there is room to grow. */
        boolean handleLeft() { return bounds().centerX() > getWidth() * .505f; }
        boolean handleTop() { return bounds().centerY() > getHeight() * .505f; }

        /** Puts the corner with the handle here. The opposite one stays where it is. */
        void resize(float x, float y, boolean left, boolean top) {
            RectF now = around(false), all = around(true);
            float fromX = left ? now.right : now.left, fromY = top ? now.bottom : now.top;
            float w = left ? fromX - x : x - fromX, h = top ? fromY - y : y - fromY;
            float roomX = (left ? fromX : getWidth() - fromX) - margin(), roomY = (top ? fromY : getHeight() - fromY) - margin();
            if (free) {
                wide = Math.min(roomX, Math.max(.22f * unit(), w)) / all.width();
                high = Math.min(roomY, Math.max(.16f * unit(), h)) / all.height();
            } else {
                float a = all.width(), b = all.height();
                float scale = Math.max(SMALLEST, Math.min(LARGEST, (w * a + h * b) / (a * a + b * b)));
                wide = high = Math.min(scale, Math.min(roomX / a, roomY / b));
            }
            dx = (left ? fromX - all.width() * wide : fromX) - all.left;
            dy = (top ? fromY - all.height() * high : fromY) - all.top;
            apply();
        }

        void load() {
            android.content.SharedPreferences p = Monitor.prefs(getContext());
            RectF all = around(true);
            // The screen can be smaller than the one it was made on.
            wide = Math.min(p.getFloat(key + ".w", 1), (getWidth() - 2 * margin()) / all.width());
            high = Math.min(p.getFloat(key + ".h", 1), (getHeight() - 2 * margin()) / all.height());
            if (!free) wide = high = Math.min(wide, high);
            dx = p.getFloat(key + ".x", 0) * unit();
            dy = p.getFloat(key + ".y", 0) * unit();
            apply();
            shift(0, 0);
        }

        void save() {
            Monitor.prefs(getContext()).edit().putFloat(key + ".x", dx / unit())
                    .putFloat(key + ".y", dy / unit()).putFloat(key + ".w", wide).putFloat(key + ".h", high).apply();
        }

        boolean overlaps() {
            for (Control other : controls) {
                if (parts.contains(other)) continue;
                for (Control c : parts) if (RectF.intersects(c.area, other.area)) return true;
            }
            return false;
        }
    }

    GamepadView(Context c, Runnable home, Runnable close, Runnable keyboard) {
        super(c);
        this.home = home;
        this.close = close;
        this.keyboard = keyboard;
        font = Plastic.font(c);
        buttonFont = Plastic.titleFont(c);
        setContentDescription("Gamepad");
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        if (w == 0 || h == 0) return;
        build();
        setSystemGestureExclusionRects(java.util.Collections.singletonList(new android.graphics.Rect(0, 0, w, h)));
    }

    private void build() {
        releaseAll();
        controls.clear();
        sections.clear();
        dragged = null;
        float r = getWidth() / unit(), mid = r / 2;
        if (editing) {
            place(new Pill("Reset", Plastic.WHITE, this::askToReset), mid - .115f, .115f, .1f, .05f);
            place(new Pill("Done", Plastic.MINT, () -> setEditing(false)), mid + .115f, .115f, .1f, .05f);
        } else {
            place(new Tap(Tap.CUSTOMIZE, () -> setEditing(true)), mid - .136f, .115f, .05f, .05f);
            place(new Tap(Tap.CLOSE, close), mid, .115f, .05f, .05f);
            place(new Tap(Tap.KEYBOARD, keyboard), mid + .136f, .115f, .05f, .05f);
        }
        fixed = controls.size();
        float low = (getHeight() / unit() - 1) * .8f;

        section("leftStick");
        stick(.36f, low + .47f, VirtualPad.LEFT_X, VirtualPad.LEFT_Y, Plastic.LAVENDER);
        section("dpad");
        place(new Cross(), .70f, low + .77f, .155f, .155f);
        section("lt");
        key("LT", .24f, .115f, VirtualPad.AXIS, VirtualPad.LT, VirtualPad.TRIGGER_MAX);
        section("lb");
        key("LB", .53f, .115f, VirtualPad.KEY, VirtualPad.LB, 1);
        section("l3");
        key("L3", .29f, low + .85f, VirtualPad.KEY, VirtualPad.L3, 1);
        section("touchpad");
        place(new Touchpad(), mid, low + .40f, Math.max(.16f, mid - .85f), .165f);
        section("home");
        round("-", Plastic.WHITE, mid - .1f, low + .665f, .045f, VirtualPad.SELECT);
        round("+", Plastic.WHITE, mid + .1f, low + .665f, .045f, VirtualPad.START);
        place(new Tap(Tap.HOME, home), mid, low + .84f, .066f, .066f);
        section("rightStick");
        stick(r - .70f, low + .77f, VirtualPad.RIGHT_X, VirtualPad.RIGHT_Y, Plastic.CARNATION);
        section("face");
        float fx = r - .36f, fy = low + .45f, d = .125f;
        round("A", Plastic.LAVENDER, fx, fy + d, .072f, VirtualPad.A);
        round("B", Plastic.CARNATION, fx + d, fy, .072f, VirtualPad.B);
        round("X", Plastic.MINT, fx - d, fy, .072f, VirtualPad.X);
        round("Y", Plastic.TOPAZ, fx, fy - d, .072f, VirtualPad.Y);
        section("rb");
        key("RB", r - .53f, .115f, VirtualPad.KEY, VirtualPad.RB, 1);
        section("rt");
        key("RT", r - .24f, .115f, VirtualPad.AXIS, VirtualPad.RT, VirtualPad.TRIGGER_MAX);
        section("r3");
        key("R3", r - .29f, low + .85f, VirtualPad.KEY, VirtualPad.R3, 1);
        for (Section s : sections) s.load();
        scene = Plastic.scene(getWidth(), getHeight());
        body = editing ? null : drawBody(getWidth(), getHeight());
        // It is in the body now.
        if (!editing) scene = null;
        invalidate();
    }

    private void section(String key) { sections.add(new Section(key)); }

    boolean isEditing() { return editing; }

    void setEditing(boolean on) {
        editing = on;
        build();
    }

    private void askToReset() {
        new Sheet(getContext(), "Reset the layout?")
                .message("Every part goes back to its first place and size.")
                .button("Reset", Plastic.CARNATION, () -> {
                    android.content.SharedPreferences.Editor e = Monitor.prefs(getContext()).edit();
                    for (Section s : sections) {
                        e.remove(s.key + ".x").remove(s.key + ".y").remove(s.key + ".w").remove(s.key + ".h");
                    }
                    e.apply();
                    build();
                })
                .button("Cancel", Plastic.WHITE, null)
                .show();
    }

    private void drag(MotionEvent e) {
        int i = e.getActionIndex();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                if (dragged != null) return;
                dragX = e.getX(i);
                dragY = e.getY(i);
                resizing = false;
                float near = .055f * unit();
                for (Section s : sections) {
                    RectF r = s.bounds();
                    r.inset(HANDLE * unit(), HANDLE * unit());
                    float x = s.handleLeft() ? r.left : r.right, y = s.handleTop() ? r.top : r.bottom;
                    float far = (float) Math.hypot(dragX - x, dragY - y);
                    if (far > near) continue;
                    near = far;
                    dragged = s;
                    dragFinger = e.getPointerId(i);
                    resizing = true;
                    fromLeft = s.handleLeft();
                    fromTop = s.handleTop();
                }
                if (resizing) {
                    // From here on, how far the finger is from the parts' own corner.
                    RectF r = dragged.around(false);
                    dragX -= fromLeft ? r.left : r.right;
                    dragY -= fromTop ? r.top : r.bottom;
                    tick();
                    break;
                }
                for (Section s : sections) {
                    if (!s.bounds().contains(e.getX(i), e.getY(i))) continue;
                    dragged = s;
                    dragFinger = e.getPointerId(i);
                }
                if (dragged != null) tick();
                break;
            case MotionEvent.ACTION_MOVE:
                int at = dragged == null ? -1 : e.findPointerIndex(dragFinger);
                if (at < 0) return;
                if (resizing) {
                    dragged.resize(e.getX(at) - dragX, e.getY(at) - dragY, fromLeft, fromTop);
                    break;
                }
                float wasX = dragged.dx, wasY = dragged.dy;
                dragged.shift(e.getX(at) - dragX, e.getY(at) - dragY);
                // Only count what it really moved, so it stays under the finger after hitting an edge.
                dragX += dragged.dx - wasX;
                dragY += dragged.dy - wasY;
                break;
            case MotionEvent.ACTION_POINTER_UP:
                if (e.getPointerId(i) != dragFinger) return;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (dragged != null) dragged.save();
                dragged = null;
                break;
            default:
        }
    }

    /** What sizes are fractions of: the height, or less on a tablet, where the controls would run into each other. */
    private float unit() { return Math.max(1, Math.min(getHeight(), getWidth() / MIN_RATIO)); }

    /** Between a section's parts and its outline. */
    private float margin() { return .018f * unit(); }

    private void place(Control c, float x, float y, float halfW, float halfH) {
        float h = unit();
        c.area.set((x - halfW) * h, (y - halfH) * h, (x + halfW) * h, (y + halfH) * h);
        c.start.set(c.area);
        controls.add(c);
        if (!sections.isEmpty()) sections.get(sections.size() - 1).parts.add(c);
    }

    private void stick(float x, float y, int axisX, int axisY, Plastic.Tone tone) {
        place(new Stick(axisX, axisY, tone), x, y, .17f, .17f);
    }

    private void round(String label, Plastic.Tone tone, float x, float y, float r, int code) {
        place(new Key(label, tone, true, VirtualPad.KEY, code, 1), x, y, r, r);
    }

    private void key(String label, float x, float y, int type, int code, int value) {
        place(new Key(label, Plastic.WHITE, false, type, code, value), x, y, .125f, .058f);
    }

    void releaseAll() {
        for (Control c : controls) {
            if (c.finger != NONE) c.up(true);
            c.finger = NONE;
        }
        invalidate();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int i = e.getActionIndex(), id = e.getPointerId(i);
        if (editing) drag(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                for (Control c : editing ? controls.subList(0, fixed) : controls) {
                    if (c.finger != NONE || !c.hit(e.getX(i), e.getY(i))) continue;
                    c.finger = id;
                    c.down(e.getX(i), e.getY(i));
                    break;
                }
                break;
            case MotionEvent.ACTION_MOVE:
                for (Control c : controls) {
                    int at = c.finger == NONE ? -1 : e.findPointerIndex(c.finger);
                    if (at >= 0) c.move(e.getX(at), e.getY(at));
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                for (Control c : controls) {
                    if (c.finger != id) continue;
                    c.finger = NONE;
                    c.up(false);
                }
                break;
            case MotionEvent.ACTION_CANCEL:
                releaseAll();
                break;
            default:
        }
        invalidate();
        return true;
    }

    private void tick() { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); }

    /** Everything that doesn't move, drawn once: the backdrop and what the buttons sit in. */
    private android.graphics.Bitmap drawBody(int w, int h) {
        android.graphics.Bitmap out = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.drawBitmap(scene, 0, 0, null);
        for (Control control : controls) control.drawUnder(c);
        return out;
    }

    @Override protected void onDraw(Canvas c) {
        if (scene == null && body == null) return;
        if (editing) {
            c.drawBitmap(scene, 0, 0, null);
            for (Control control : controls) control.drawUnder(c);
        } else {
            c.drawBitmap(body, 0, 0, null);
        }
        for (int i = controls.size() - 1; i >= 0; i--) controls.get(i).draw(c);
        if (editing) drawOutlines(c);
    }

    private void drawOutlines(Canvas c) {
        float h = unit();
        paint.setStyle(Paint.Style.STROKE);
        paint.setPathEffect(new android.graphics.DashPathEffect(new float[] {h * .018f, h * .014f}, 0));
        for (Section s : sections) {
            paint.setStrokeWidth(h * (s == dragged ? .007f : .0045f));
            paint.setColor(s.overlaps() ? Plastic.CARNATION.light : s == dragged ? Plastic.MINT.mid : 0x99FFFFFF);
            c.drawRoundRect(s.bounds(), h * .035f, h * .035f, paint);
        }
        paint.setPathEffect(null);
        paint.setStyle(Paint.Style.FILL);
        for (Section s : sections) {
            boolean active = s == dragged && resizing;
            RectF r = s.bounds();
            // Inside its own outline, so that neighbours' handles don't pile up.
            r.inset(HANDLE * h, HANDLE * h);
            float x = (active ? fromLeft : s.handleLeft()) ? r.left : r.right, y = (active ? fromTop : s.handleTop()) ? r.top : r.bottom;
            plastic.dome(c, x, y, h * HANDLE, active ? Plastic.MINT : Plastic.TOPAZ, active);
        }
        plastic.label(c, font, "Drag to move, yellow dot to resize", getWidth() / 2f, h * .035f, h * .028f, Plastic.TEXT);
    }

    private final class Key extends Control {
        private final String label;
        private final Plastic.Tone tone;
        private final boolean round;
        private final int type, code, value;

        Key(String label, Plastic.Tone tone, boolean round, int type, int code, int value) {
            this.label = label;
            this.tone = tone;
            this.round = round;
            this.type = type;
            this.code = code;
            this.value = value;
        }

        @Override void down(float x, float y) {
            tick();
            Link.pad(type, code, value);
        }
        @Override void up(boolean cancelled) { Link.pad(type, code, 0); }
        @Override void drawUnder(Canvas c) {
            if (!round) return;
            plastic.well(c, area.centerX(), area.centerY(), area.width() * .6f, Plastic.DARK);
            plastic.dome(c, area.centerX(), area.centerY(), area.width() * .54f, Plastic.DARK, true);
        }

        @Override void draw(Canvas c) {
            boolean down = finger != NONE;
            float x = area.centerX(), y = area.centerY(), h = area.height();
            if (round) {
                plastic.dome(c, x, y, h * .45f, tone, down);
                plastic.label(c, buttonFont, label, x, y - (down ? 0 : h * .02f), h * .5f, Plastic.INK);
                return;
            }
            RectF r = new RectF(area);
            if (down) r.offset(0, h * .05f);
            plastic.slab(c, r, h * .42f, down ? Plastic.MINT : tone, h * .1f, !down);
            plastic.label(c, buttonFont, label, x, r.centerY(), h * .4f, Plastic.INK);
        }
    }

    private final class Stick extends Control {
        private final int axisX, axisY;
        private final Plastic.Tone tone;
        private float x, y;
        private int sentX, sentY;

        Stick(int axisX, int axisY, Plastic.Tone tone) {
            this.tone = tone;
            this.axisX = axisX;
            this.axisY = axisY;
        }

        @Override void down(float px, float py) { move(px, py); }

        @Override void move(float px, float py) {
            float reach = area.width() * .36f;
            float dx = (px - area.centerX()) / reach, dy = (py - area.centerY()) / reach;
            float length = (float) Math.hypot(dx, dy);
            // A small dead middle, so a resting thumb doesn't drift.
            float want = Math.max(0, Math.min(1, (length - .12f) / .88f));
            x = length == 0 ? 0 : dx / length * want;
            y = length == 0 ? 0 : dy / length * want;
            send();
        }

        private void send() {
            int ix = Math.round(x * VirtualPad.STICK_MAX), iy = Math.round(y * VirtualPad.STICK_MAX);
            if (ix != sentX) Link.pad(VirtualPad.AXIS, axisX, sentX = ix);
            if (iy != sentY) Link.pad(VirtualPad.AXIS, axisY, sentY = iy);
        }

        @Override void up(boolean cancelled) {
            x = y = 0;
            send();
        }

        /** The logo's stick: a raised collar around a dark ring. */
        @Override void drawUnder(Canvas c) {
            float r = area.width() / 2, cx = area.centerX(), cy = area.centerY();
            plastic.dome(c, cx, cy, r, Plastic.mix(tone, Plastic.WHITE, .22f), false);
            plastic.well(c, cx, cy, r * .82f, tone);
            plastic.dome(c, cx, cy, r * .76f, Plastic.DARK, true);
        }

        @Override void draw(Canvas c) {
            float r = area.width() * .25f, cx = area.centerX() + x * area.width() * .15f;
            float cy = area.centerY() + y * area.width() * .15f;
            plastic.dome(c, cx, cy, r, tone, false);
            // The dished top a thumb rests in.
            plastic.dome(c, cx, cy - r * .04f, r * .74f, finger != NONE ? Plastic.MINT : tone, true);
        }
    }

    private final class Cross extends Control {
        private int x, y;

        @Override void down(float px, float py) { move(px, py); }

        @Override void move(float px, float py) {
            float dx = (px - area.centerX()) / area.width(), dy = (py - area.centerY()) / area.height();
            float length = (float) Math.hypot(dx, dy);
            // Eight directions: a side counts once it is more than a third of the pull.
            int nx = length < .08f || Math.abs(dx) < length * .38f ? 0 : dx > 0 ? 1 : -1;
            int ny = length < .08f || Math.abs(dy) < length * .38f ? 0 : dy > 0 ? 1 : -1;
            set(nx, ny);
        }

        private void set(int nx, int ny) {
            if (nx == x && ny == y) return;
            if (nx != 0 || ny != 0) tick();
            if (nx != x) Link.pad(VirtualPad.AXIS, VirtualPad.HAT_X, x = nx);
            if (ny != y) Link.pad(VirtualPad.AXIS, VirtualPad.HAT_Y, y = ny);
        }

        @Override void up(boolean cancelled) { set(0, 0); }

        @Override void drawUnder(Canvas c) {
            plastic.well(c, area.centerX(), area.centerY(), area.width() * .5f, Plastic.LAVENDER);
        }

        @Override void draw(Canvas c) {
            Plastic.cross(c, plastic, area.centerX(), area.centerY(), area.width() * .42f, x, y, false);
        }
    }

    private static final String[] KEYS = {
            "###############",
            "#.............#",
            "#.#.#.#.#.#.#.#",
            "#.............#",
            "#.#.#.#.#.#.#.#",
            "#.............#",
            "#...#######...#",
            "#.............#",
            "###############",
    };

    private final class Tap extends Control {
        static final int HOME = 0, CLOSE = 1, CUSTOMIZE = 2, KEYBOARD = 3;
        private final int icon;
        private final Runnable action;

        Tap(int icon, Runnable action) {
            this.icon = icon;
            this.action = action;
        }

        @Override void down(float x, float y) { tick(); }
        @Override void up(boolean cancelled) { if (!cancelled) post(action); }

        @Override void draw(Canvas c) {
            boolean lit = finger != NONE;
            plastic.dome(c, area.centerX(), area.centerY(), area.width() / 2, lit ? Plastic.MINT : Plastic.WHITE, lit);
            float x = area.centerX(), y = area.centerY() - (lit ? 0 : area.width() * .02f), s = area.width() * .2f;
            paint.setColor(Plastic.INK);
            Path p = new Path();
            if (icon == CLOSE) {
                Plastic.close(c, x, y, s);
                return;
            }
            if (icon == KEYBOARD) {
                Plastic.pixels(c, KEYS, x, y, area.width() * .4f, Plastic.INK);
                return;
            }
            if (icon == CUSTOMIZE) {
                // Three sliders.
                paint.setStrokeWidth(s * .26f);
                paint.setStrokeCap(Paint.Cap.ROUND);
                for (int i = -1; i <= 1; i++) {
                    float at = y + i * s * .78f;
                    c.drawLine(x - s * 1.05f, at, x + s * 1.05f, at, paint);
                    c.drawCircle(x + (i == 0 ? .45f : -.4f) * s, at, s * .33f, paint);
                }
                return;
            }
            p.moveTo(x, y - s * 1.15f);
            p.lineTo(x + s * 1.1f, y - s * .2f);
            p.lineTo(x + s * 1.1f, y + s);
            p.lineTo(x + s * .32f, y + s);
            p.lineTo(x + s * .32f, y + s * .3f);
            p.lineTo(x - s * .32f, y + s * .3f);
            p.lineTo(x - s * .32f, y + s);
            p.lineTo(x - s * 1.1f, y + s);
            p.lineTo(x - s * 1.1f, y - s * .2f);
            p.close();
            c.drawPath(p, paint);
        }
    }

    private final class Pill extends Control {
        private final String label;
        private final Plastic.Tone tone;
        private final Runnable action;

        Pill(String label, Plastic.Tone tone, Runnable action) {
            this.label = label;
            this.tone = tone;
            this.action = action;
        }

        @Override void down(float x, float y) { tick(); }
        @Override void up(boolean cancelled) { if (!cancelled) post(action); }

        @Override void draw(Canvas c) {
            float h = area.height();
            plastic.slab(c, area, h * .42f, tone, h * .1f, finger == NONE);
            plastic.label(c, buttonFont, label, area.centerX(), area.centerY(), h * .36f, Plastic.INK);
        }
    }

    /**
     * For games that only know touch. Slide to move the pointer and tap to press. Hold, then slide, to
     * keep the finger down on the monitor and drag.
     */
    private final class Touchpad extends Control {
        private float lastX, lastY, startX, startY;
        private boolean moved, held;
        private final Runnable hold = () -> {
            held = true;
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            VirtualScreen s = BorkService.screen;
            if (s != null) s.touch(MotionEvent.ACTION_DOWN);
            invalidate();
        };

        @Override void down(float x, float y) {
            startX = lastX = x;
            startY = lastY = y;
            moved = held = false;
            postDelayed(hold, 280);
        }

        @Override void move(float x, float y) {
            float slop = unit() * .018f;
            if (!moved && Math.hypot(x - startX, y - startY) > slop) {
                moved = true;
                removeCallbacks(hold);
                lastX = x;
                lastY = y;
            }
            VirtualScreen s = BorkService.screen;
            if (!moved || s == null) return;
            // Crossing the pad at its first size crosses a little more than the monitor's height. A larger pad reaches further.
            float scale = 1.15f / (.33f * unit());
            s.movePointer((x - lastX) * scale, (y - lastY) * scale);
            if (held) s.touch(MotionEvent.ACTION_MOVE);
            lastX = x;
            lastY = y;
        }

        @Override void up(boolean cancelled) {
            removeCallbacks(hold);
            VirtualScreen s = BorkService.screen;
            if (s == null) return;
            if (held) {
                s.touch(cancelled ? MotionEvent.ACTION_CANCEL : MotionEvent.ACTION_UP);
            } else if (!moved && !cancelled) {
                tick();
                s.touch(MotionEvent.ACTION_DOWN);
                postDelayed(() -> s.touch(MotionEvent.ACTION_UP), 50);
            }
            held = false;
        }

        @Override void draw(Canvas c) {
            float h = unit(), edge = h * .022f;
            plastic.slab(c, area, h * .05f, Plastic.DARK, h * .012f, true);
            RectF screen = new RectF(area);
            screen.inset(edge, edge);
            plastic.screen(c, screen, h * .032f, held);
            plastic.label(c, font, held ? "Dragging" : "Touchpad", area.centerX(), area.centerY(), h * .032f, 0x8CFFFFFF);
        }
    }
}
