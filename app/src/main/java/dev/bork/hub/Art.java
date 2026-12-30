package dev.bork.hub;

import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.RectF;
import android.graphics.Paint;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Turns app icons into square cover art without the launcher's own icon shape. */
final class Art {
    private static final ExecutorService WORK = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(64 << 20) {
        @Override protected int sizeOf(String key, Bitmap b) { return b.getByteCount(); }
    };

    private Art() {}

    static Bitmap cached(AppList.App a, int size) { return CACHE.get(key(a, size)); }

    static void cover(Context c, AppList.App a, int size, Consumer<Bitmap> done) {
        load(key(a, size), () -> draw(c.getApplicationContext(), a, size), done);
    }

    private static String key(AppList.App a, int size) { return a.component.flattenToString() + "@" + size; }

    /** While a game runs, it needs the memory more. What was used last stays, and the rest is drawn again when needed. */
    static void trim() { CACHE.trimToSize(24 << 20); }

    private interface Maker { Bitmap make(); }

    private static void load(String key, Maker maker, Consumer<Bitmap> done) {
        Bitmap b = CACHE.get(key);
        if (b != null) {
            done.accept(b);
            return;
        }
        WORK.execute(() -> {
            Bitmap ready = CACHE.get(key);
            if (ready == null) CACHE.put(key, ready = maker.make());
            Bitmap result = ready;
            MAIN.post(() -> done.accept(result));
        });
    }

    private static Bitmap draw(Context c, AppList.App a, int size) {
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Drawable icon = original(c, a);
        if (icon instanceof AdaptiveIconDrawable) {
            AdaptiveIconDrawable adaptive = (AdaptiveIconDrawable) icon;
            canvas.drawColor(0xFFFFFFFF);
            // Only the middle 72 of a layer's 108 units are meant to be seen.
            int extra = size / 4;
            for (Drawable layer : new Drawable[] {adaptive.getBackground(), adaptive.getForeground()}) {
                if (layer == null) continue;
                layer.setBounds(-extra, -extra, size + extra, size + extra);
                layer.draw(canvas);
            }
            return out;
        }
        icon.setBounds(0, 0, size, size);
        icon.draw(canvas);
        int edge = size / 40;
        boolean full = Color.alpha(out.getPixel(edge, edge)) > 250
                && Color.alpha(out.getPixel(size - 1 - edge, size - 1 - edge)) > 250;
        if (full) return out;
        // An old icon with its own shape: set it on its own average colour.
        Bitmap framed = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas f = new Canvas(framed);
        f.drawColor(average(out));
        float inset = size * .09f;
        f.drawBitmap(out, null, new RectF(inset, inset, size - inset, size - inset), new Paint(Paint.FILTER_BITMAP_FLAG));
        return framed;
    }

    /** The app's own icon file, because the phone's icon theme hands out icons already cut to shape. */
    @SuppressWarnings("deprecation")
    private static Drawable original(Context c, AppList.App a) {
        PackageManager pm = c.getPackageManager();
        try {
            ActivityInfo info = pm.getActivityInfo(a.component, 0);
            Drawable d = pm.getResourcesForApplication(info.applicationInfo)
                    .getDrawableForDensity(info.getIconResource(), 640, null);
            if (d != null) return d;
        } catch (PackageManager.NameNotFoundException | RuntimeException ignored) {
            // Fall back to what the phone shows.
        }
        try {
            return pm.getActivityIcon(a.component).mutate();
        } catch (PackageManager.NameNotFoundException e) {
            // It was just uninstalled.
            return pm.getDefaultActivityIcon();
        }
    }

    private static int average(Bitmap b) {
        long r = 0, g = 0, bl = 0, n = 1;
        int step = Math.max(1, b.getWidth() / 32);
        for (int y = 0; y < b.getHeight(); y += step) {
            for (int x = 0; x < b.getWidth(); x += step) {
                int p = b.getPixel(x, y);
                if (Color.alpha(p) < 200) continue;
                r += Color.red(p);
                g += Color.green(p);
                bl += Color.blue(p);
                n++;
            }
        }
        return Color.rgb((int) (r / n), (int) (g / n), (int) (bl / n));
    }
}
