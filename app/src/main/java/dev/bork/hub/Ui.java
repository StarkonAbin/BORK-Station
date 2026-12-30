package dev.bork.hub;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.TextView;

/** The phone's building blocks: BORK's font, plastic buttons and cases. */
final class Ui {
    static final int INK = Plastic.INK;
    static final int TEXT = Plastic.TEXT, SOFT = Plastic.SOFT;

    private Ui() {}

    /** How much bigger everything is on a tablet, which is held or stands further away than a phone. */
    private static final float TABLET = 1.4f;
    /** Text grows a little more than what is around it, which has room to spare. */
    static final float TABLET_TEXT = 1.1f;
    /** The smallest width that still has room for the layout, in dp. */
    private static final float PHONE_DP = 411;

    static float scale(android.content.res.Configuration c) {
        return c.smallestScreenWidthDp < 600 ? 1 : Math.min(TABLET, c.smallestScreenWidthDp / PHONE_DP);
    }

    /** Call it from attachBaseContext. All sizes come from the density, so this scales the whole page and its pop-ups. */
    static void enlarge(android.app.Activity a, Context base) {
        android.content.res.Configuration now = base.getResources().getConfiguration();
        float scale = scale(now);
        if (scale == 1) return;
        android.content.res.Configuration bigger = new android.content.res.Configuration();
        // On top of the user's own text size.
        bigger.fontScale = now.fontScale * TABLET_TEXT;
        bigger.densityDpi = Math.round(now.densityDpi * scale);
        a.applyOverrideConfiguration(bigger);
    }

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    /** Hides the phone's top bar in landscape, where height is short. A swipe from the top still shows it for a moment. */
    static void hideTopBar(Window w) {
        WindowInsetsController bars = w.getInsetsController();
        if (bars == null || w.getContext().getResources().getConfiguration().orientation
                != Configuration.ORIENTATION_LANDSCAPE) return;
        bars.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        bars.hide(WindowInsets.Type.statusBars());
    }

    static TextView text(Context c, String s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp * Plastic.FIT);
        t.setLineSpacing(dp(c, 2), 1);
        t.setPadding(0, dp(c, 2), 0, 0);
        t.setTextColor(color);
        t.setTypeface(Plastic.font(c));
        return t;
    }

    static TextView title(Context c, String s, float sp) {
        TextView t = text(c, s, sp, TEXT);
        t.setTypeface(Plastic.titleFont(c));
        // Raster Forge is wide for its size.
        t.setTextSize(sp * .92f);
        t.setPadding(0, 0, 0, 0);
        return t;
    }

    static Button button(Context c, String s, Plastic.Tone tone, View.OnClickListener click) {
        Button b = new Button(c, null, 0);
        b.setText(s);
        b.setTextSize(11.5f * Plastic.FIT);
        b.setLineSpacing(dp(c, 1), 1);
        b.setAllCaps(false);
        b.setGravity(android.view.Gravity.CENTER);
        b.setTypeface(Plastic.font(c));
        b.setTextColor(tone == Plastic.CARNATION ? 0xFFFFFFFF : INK);
        b.setMinHeight(dp(c, 52));
        b.setPadding(dp(c, 5), 0, dp(c, 5), dp(c, 2));
        b.setClickable(true);
        b.setFocusable(true);
        b.setBackground(new Moulded(c, tone));
        b.setOnClickListener(click);
        return b;
    }

    private static final String[] POWER = {
            ".........###.........",
            ".........###.........",
            ".........###.........",
            ".....#...###...#.....",
            "....##...###...##....",
            "...####..###..####...",
            "..####...###...####..",
            ".####....###....####.",
            ".###.....###.....###.",
            "###......###......###",
            "###......###......###",
            "##.................##",
            "##.................##",
            "##.................##",
            "##.................##",
            "###...............###",
            ".##...............##.",
            ".###.............###.",
            "..###...........###..",
            "..####.........####..",
            "...#####.....#####...",
            ".....###########.....",
            ".......#######......."};

    /** A square plastic button with the power sign in pixels. */
    static View power(Context c, String description, View.OnClickListener click) {
        View v = new View(c) {
            @Override protected void onDraw(Canvas canvas) {
                float down = isPressed() ? dp(c, 1.5f) : 0;
                Plastic.pixels(canvas, POWER, getWidth() / 2f, getHeight() / 2f - dp(c, 1.5f) + down, getHeight() * .5f, 0xFFFFFFFF);
            }
        };
        v.setBackground(new Moulded(c, Plastic.CARNATION));
        v.setContentDescription(description);
        v.setTooltipText(description);
        v.setOnClickListener(click);
        return v;
    }

    /** A button's plastic. It loses its shadow and sinks when pressed. */
    private static final class Moulded extends Drawable {
        private final Plastic plastic = new Plastic();
        private final Plastic.Tone tone;
        private final float unit;
        private boolean pressed;

        Moulded(Context c, Plastic.Tone tone) {
            this.tone = tone;
            unit = dp(c, 1);
        }

        @Override public boolean isStateful() { return true; }

        @Override protected boolean onStateChange(int[] state) {
            boolean now = false;
            for (int s : state) now |= s == android.R.attr.state_pressed;
            if (now == pressed) return false;
            pressed = now;
            invalidateSelf();
            return true;
        }

        @Override public void draw(Canvas c) {
            RectF r = new RectF(getBounds());
            r.inset(unit, unit);
            r.bottom -= 3 * unit;
            if (pressed) r.offset(0, 1.5f * unit);
            plastic.slab(c, r, 15 * unit, pressed ? Plastic.mix(tone, new Plastic.Tone(tone.dark, tone.dark, tone.mid), .4f)
                    : tone, 2.6f * unit, !pressed);
        }

        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter f) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    static GradientDrawable round(Context c, int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radius));
        return g;
    }

    static ColorStateList checked(int on, int off) {
        return new ColorStateList(new int[][] {{android.R.attr.state_checked}, {}}, new int[] {on, off});
    }

    /** A plastic case with a dark display, for whatever is on the view. */
    static final class Case extends Drawable {
        private final Plastic plastic = new Plastic();
        private final Plastic.Tone tone;
        private final float unit;

        Case(Context c, Plastic.Tone tone) {
            this.tone = tone;
            unit = dp(c, 1);
        }

        @Override public void draw(Canvas c) { plastic.casing(c, new RectF(getBounds()), unit, tone); }
        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter f) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    static final class Pixels extends Drawable {
        private final String[] rows;
        private final int color;

        Pixels(String[] rows, int color) {
            this.rows = rows;
            this.color = color;
        }

        @Override public void draw(Canvas c) {
            android.graphics.Rect r = getBounds();
            Plastic.pixels(c, rows, r.exactCenterX(), r.exactCenterY(), r.height() * .6f, color);
        }
        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter f) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** The round button that closes things, as on the gamepad. */
    static View close(Context c, View.OnClickListener click) {
        Plastic plastic = new Plastic();
        View v = new View(c) {
            @Override protected void drawableStateChanged() {
                super.drawableStateChanged();
                invalidate();
            }

            @Override protected void onDraw(Canvas canvas) {
                float w = getWidth(), h = getHeight();
                boolean down = isPressed();
                plastic.dome(canvas, w / 2, h / 2, h * .47f, down ? Plastic.MINT : Plastic.WHITE, down);
                Plastic.close(canvas, w / 2, h / 2 - (down ? 0 : h * .02f), h * .18f);
            }
        };
        v.setContentDescription("Close");
        v.setOnClickListener(click);
        return v;
    }

    /** Shows its one child whole: if there isn't enough height, everything in it gets smaller. */
    static final class Fit extends android.view.ViewGroup {
        Fit(Context c, View child) {
            super(c);
            setClipChildren(false);
            setClipToPadding(false);
            addView(child);
        }

        @Override protected void onMeasure(int w, int h) {
            int width = MeasureSpec.getSize(w), height = MeasureSpec.getSize(h);
            getChildAt(0).measure(MeasureSpec.makeMeasureSpec(width - getPaddingLeft() - getPaddingRight(), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            setMeasuredDimension(width, height);
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            View v = getChildAt(0);
            int left = getPaddingLeft(), top = getPaddingTop(), room = b - t - top - getPaddingBottom();
            float scale = Math.min(1, room / (float) Math.max(1, v.getMeasuredHeight()));
            v.setPivotX(v.getMeasuredWidth() / 2f);
            v.setPivotY(0);
            v.setScaleX(scale);
            v.setScaleY(scale);
            top += Math.round((room - v.getMeasuredHeight() * scale) / 2);
            v.layout(left, top, left + v.getMeasuredWidth(), top + v.getMeasuredHeight());
        }
    }

    /** The black, lavender and red gradient. */
    static final class Backdrop extends View {
        private Bitmap scene;

        Backdrop(Context c) { super(c); }

        @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            if (w > 0 && h > 0) scene = Plastic.scene(w, h);
        }

        @Override protected void onDraw(Canvas c) {
            if (scene != null) c.drawBitmap(scene, 0, 0, null);
        }
    }
}
