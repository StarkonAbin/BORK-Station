package dev.bork.hub;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;

/** The logo's material: matte, softly bevelled plastic in four colours, on black. */
final class Plastic {
    static final int NIGHT = 0xFF08070C;
    /** Ink is for lettering on the plastic, TEXT for anything on the backdrop or on a display. */
    static final int INK = 0xFF38325A, TEXT = 0xFFF6F3FC, SOFT = 0xFFB9B1CF;

    static final class Tone {
        final int light, mid, dark;

        Tone(int light, int mid, int dark) {
            this.light = light;
            this.mid = mid;
            this.dark = dark;
        }
    }

    static final Tone LAVENDER = new Tone(0xFFCDBBEF, 0xFFB297DE, 0xFF9274C6);
    static final Tone CARNATION = new Tone(0xFFF7868F, 0xFFEA525F, 0xFFC53A49);
    static final Tone MINT = new Tone(0xFFB5F0D6, 0xFF7FDDB4, 0xFF4FB98C);
    static final Tone TOPAZ = new Tone(0xFFFFE9B0, 0xFFFFD174, 0xFFE0A645);
    static final Tone DARK = new Tone(0xFF5D5684, 0xFF413A62, 0xFF292445);
    static final Tone WHITE = new Tone(0xFFFFFFFF, 0xFFF6F4F0, 0xFFD9D4DF);

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bounds = new RectF();
    private final Path shape = new Path();

    /** A raised piece with a lit upper edge and a shaded lower one. */
    void slab(Canvas c, Path p, Tone t, float bevel, boolean shadow) {
        p.computeBounds(bounds, true);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(t.mid);
        if (shadow) paint.setShadowLayer(bevel * 1.7f, 0, bevel * .9f, 0x73000000);
        c.drawPath(p, paint);
        paint.clearShadowLayer();
        paint.setShader(new LinearGradient(bounds.left, bounds.top, bounds.right, bounds.bottom,
                mix(t.mid, t.light, .35f), mix(t.mid, t.dark, .12f), Shader.TileMode.CLAMP));
        c.drawPath(p, paint);
        c.save();
        c.clipPath(p);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(bevel * 2);
        paint.setShader(new LinearGradient(0, bounds.top, 0, bounds.bottom,
                new int[] {t.light, t.light, t.dark, t.dark}, new float[] {0, .12f, .88f, 1}, Shader.TileMode.CLAMP));
        c.drawPath(p, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        c.restore();
    }

    void slab(Canvas c, RectF r, float radius, Tone t, float bevel, boolean shadow) {
        shape.reset();
        shape.addRoundRect(r, radius, radius, Path.Direction.CW);
        slab(c, shape, t, bevel, shadow);
    }

    /** A round button that bulges. Pressed, it sinks into its collar. */
    void dome(Canvas c, float x, float y, float r, Tone t, boolean pressed) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(t.dark);
        if (!pressed) paint.setShadowLayer(r * .22f, 0, r * .13f, 0x80000000);
        c.drawCircle(x, y, r, paint);
        paint.clearShadowLayer();
        float top = pressed ? r * .93f : r * .95f, lift = pressed ? r * .02f : -r * .05f;
        paint.setShader(new RadialGradient(x - r * .25f, y - r * .45f, r * 1.5f,
                pressed ? new int[] {t.mid, t.mid, t.dark} : new int[] {t.light, t.mid, t.mid},
                new float[] {0, .6f, 1}, Shader.TileMode.CLAMP));
        c.drawCircle(x, y + lift, top, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(r * .07f);
        paint.setShader(new LinearGradient(0, y - r, 0, y + r, pressed ? t.dark : t.light, t.mid, Shader.TileMode.CLAMP));
        c.drawCircle(x, y + lift, top - r * .035f, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
    }

    /** A hollow that buttons sit in: dark above, light on its lower lip. */
    void well(Canvas c, float x, float y, float r, Tone body) {
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(new LinearGradient(0, y - r, 0, y + r, body.dark, body.light, Shader.TileMode.CLAMP));
        c.drawCircle(x, y, r, paint);
        paint.setShader(null);
        paint.setColor(mix(body.mid, body.dark, .45f));
        c.drawCircle(x, y, r * .955f, paint);
    }

    /** The logo's D-pad. The pressed arm, given as -1, 0 or 1 each way, lights up. */
    static void cross(Canvas c, Plastic p, float x, float y, float r, int dx, int dy, boolean onlySideways) {
        float arm = r * .36f, round = r * .16f;
        Path cross = new Path(), flat = new Path();
        cross.addRoundRect(x - arm, y - r, x + arm, y + r, round, round, Path.Direction.CW);
        flat.addRoundRect(x - r, y - arm, x + r, y + arm, round, round, Path.Direction.CW);
        cross.op(flat, Path.Op.UNION);
        p.slab(c, cross, onlySideways ? WHITE : DARK, r * .07f, true);
        for (int[] d : new int[][] {{0, -1}, {1, 0}, {0, 1}, {-1, 0}}) {
            if (onlySideways && d[0] == 0) continue;
            boolean lit = d[0] != 0 && d[0] == dx || d[1] != 0 && d[1] == dy;
            float ax = x + d[0] * r * .68f, ay = y + d[1] * r * .68f, s = r * .16f;
            p.paint.setColor(lit ? MINT.mid : onlySideways ? INK : 0x59FFFFFF);
            c.drawPath(polygon(ax + d[0] * s, ay + d[1] * s, ax - d[0] * s * .7f - d[1] * s, ay - d[1] * s * .7f - d[0] * s,
                    ax - d[0] * s * .7f + d[1] * s, ay - d[1] * s * .7f + d[0] * s), p.paint);
        }
    }

    void label(Canvas c, android.graphics.Typeface font, String s, float x, float y, float size, int color) {
        paint.setTypeface(font);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(size * FIT);
        paint.setColor(color);
        // Capitals and digits are .625 of the size in this font, so centre on those.
        c.drawText(s, x + size * .03f, y + size * FIT * .3125f, paint);
    }

    static int mix(int a, int b, float t) {
        int out = 0;
        for (int shift = 0; shift < 32; shift += 8) {
            int x = a >>> shift & 255, y = b >>> shift & 255;
            out |= Math.round(x + (y - x) * t) << shift;
        }
        return out;
    }

    static Tone mix(Tone a, Tone b, float t) {
        return new Tone(mix(a.light, b.light, t), mix(a.mid, b.mid, t), mix(a.dark, b.dark, t));
    }

    /** The backdrop: black, with a soft lavender glow from the top left and a red one from the bottom right. */
    static Bitmap scene(int width, int height) {
        long size = (long) width << 32 | height;
        java.lang.ref.WeakReference<Bitmap> known = SCENES.get(size);
        Bitmap out = known == null ? null : known.get();
        if (out == null) SCENES.put(size, new java.lang.ref.WeakReference<>(out = draw(width, height)));
        return out;
    }

    /** A screenful takes up to 20 MB, so screens of the same size share one. Only for the main thread. */
    private static final java.util.Map<Long, java.lang.ref.WeakReference<Bitmap>> SCENES = new java.util.HashMap<>();

    private static Bitmap draw(int width, int height) {
        Bitmap out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.drawColor(NIGHT);
        float reach = (float) Math.hypot(width, height) * .62f;
        glow(c, width * .06f, -height * .06f, reach, LAVENDER.dark, .62f);
        glow(c, width * .98f, height * 1.05f, reach, CARNATION.mid, .56f);
        return out;
    }

    /** Fades like a bell curve, so no edge shows, and dithers, so no bands do. */
    private static void glow(Canvas c, float x, float y, float r, int color, float strength) {
        int[] colors = new int[17];
        float[] stops = new float[17];
        for (int i = 0; i < 17; i++) {
            stops[i] = i / 16f;
            double fade = (Math.exp(-4.5 * stops[i] * stops[i]) - Math.exp(-4.5)) / (1 - Math.exp(-4.5));
            colors[i] = (int) Math.round(255 * strength * fade) << 24 | color & 0xFFFFFF;
        }
        Paint p = new Paint();
        p.setDither(true);
        p.setShader(new RadialGradient(x, y, r, colors, stops, Shader.TileMode.CLAMP));
        c.drawPaint(p);
    }

    /** A plastic case with a dark display in it. Leaves the box at the display's edge. */
    void casing(Canvas c, RectF box, float dp, Tone t) {
        box.set(box.left + dp, box.top + dp, box.right - dp, box.bottom - 3 * dp);
        slab(c, box, 24 * dp, t, 3 * dp, true);
        box.inset(9 * dp, 9 * dp);
        screen(c, box, 16 * dp, false);
    }

    /** A dark display set into plastic, or a glowing one. */
    void screen(Canvas c, RectF r, float radius, boolean lit) {
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(new LinearGradient(r.left, r.top, r.right, r.bottom,
                lit ? MINT.dark : 0xFF332D52, lit ? 0xFF2F6B58 : 0xFF241F3D, Shader.TileMode.CLAMP));
        c.drawRoundRect(r, radius, radius, paint);
        paint.setShader(null);
    }

    /** The sign on a close button. */
    static void close(Canvas c, float x, float y, float s) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(INK);
        p.setStrokeWidth(s * .36f);
        p.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(x - s * .8f, y - s * .8f, x + s * .8f, y + s * .8f, p);
        c.drawLine(x - s * .8f, y + s * .8f, x + s * .8f, y - s * .8f, p);
    }

    /** Draws pixel art, one string per row, centred. */
    static void pixels(Canvas c, String[] rows, float x, float y, float size, int color) {
        Paint p = new Paint();
        p.setColor(color);
        float unit = Math.max(1, Math.round(size / rows.length));
        float left = Math.round(x - unit * rows[0].length() / 2), top = Math.round(y - unit * rows.length / 2);
        for (int r = 0; r < rows.length; r++) {
            for (int i = 0; i < rows[r].length(); i++) {
                if (rows[r].charAt(i) != '#') continue;
                c.drawRect(left + i * unit, top + r * unit, left + (i + 1) * unit, top + (r + 1) * unit, p);
            }
        }
    }

    static Path polygon(float... xy) {
        Path p = new Path();
        p.moveTo(xy[0], xy[1]);
        for (int i = 2; i < xy.length; i += 2) p.lineTo(xy[i], xy[i + 1]);
        p.close();
        return p;
    }

    /** Not Jam Mono Clean, for everything but titles and big numbers. */
    static android.graphics.Typeface font(Context c) { return c.getResources().getFont(R.font.not_jam_mono); }

    /** Raster Forge, for titles and big numbers. It has capitals only. */
    static android.graphics.Typeface titleFont(Context c) { return c.getResources().getFont(R.font.raster_forge); }

    /** Not Jam Mono is small for its size, so it is set a little larger than asked for. */
    static final float FIT = 1.1f;
}
