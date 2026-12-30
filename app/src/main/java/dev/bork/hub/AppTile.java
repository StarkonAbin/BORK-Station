package dev.bork.hub;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;

/** One app on the phone, in the same shape as on the monitor. Pinned ones have a mint frame. */
final class AppTile extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private final Matrix matrix = new Matrix();
    private final Plastic plastic = new Plastic();
    private final boolean named;
    private AppList.App app;

    AppTile(Context c, boolean named) {
        super(c);
        this.named = named;
        text.setTypeface(Plastic.font(c));
        text.setTextAlign(Paint.Align.CENTER);
        text.setColor(Plastic.TEXT);
    }

    void show(AppList.App a) {
        app = a;
        setVisibility(a == null ? INVISIBLE : VISIBLE);
        if (a != null) setContentDescription(a.label + (a.pinned ? ", pinned" : ""));
        invalidate();
    }

    @Override protected void onMeasure(int w, int h) {
        int width = MeasureSpec.getSize(w);
        setMeasuredDimension(width, width + (named ? Ui.dp(getContext(), 24) : 0));
    }

    @Override protected void drawableStateChanged() {
        super.drawableStateChanged();
        animate().scaleX(isPressed() ? .95f : 1).scaleY(isPressed() ? .95f : 1).setDuration(120);
    }

    @Override protected void onDraw(Canvas c) {
        if (app == null) return;
        // Leave room for the shadow.
        float edge = getWidth() * .03f, w = getWidth() - 2 * edge, radius = w * .19f, border = w * .042f;
        box.set(edge, edge * .4f, edge + w, edge * .4f + w);
        plastic.slab(c, box, radius, app.pinned ? Plastic.MINT : Plastic.WHITE, w * .02f, true);
        int size = Math.max(1, Math.round(w - 2 * border));
        Bitmap art = Art.cached(app, size);
        box.inset(border, border);
        float inner = radius - border;
        if (art == null) {
            paint.setColor(Plastic.LAVENDER.light);
            c.drawRoundRect(box, inner, inner, paint);
            AppList.App wanted = app;
            Art.cover(getContext(), app, size, b -> {
                if (app == wanted) invalidate();
            });
        } else {
            BitmapShader s = new BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            matrix.setTranslate(box.left, box.top);
            s.setLocalMatrix(matrix);
            paint.setColor(0xFFFFFFFF);
            paint.setShader(s);
            c.drawRoundRect(box, inner, inner, paint);
            paint.setShader(null);
        }
        if (!named) return;
        // A long name gets a little smaller before it is cut off.
        float normal = Ui.dp(getContext(), 11.4f * (Ui.scale(getResources().getConfiguration()) > 1 ? Ui.TABLET_TEXT : 1)), least = Ui.dp(getContext(), 9.6f);
        text.setTextSize(normal);
        text.setTextSize(Math.max(least, Math.min(normal, normal * getWidth() / Math.max(1, text.measureText(app.label)))));
        String label = TextUtils.ellipsize(app.label, text, getWidth(), TextUtils.TruncateAt.END).toString();
        c.drawText(label, getWidth() / 2f, getWidth() + Ui.dp(getContext(), 14), text);
    }
}
