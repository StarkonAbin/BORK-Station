package dev.bork.hub;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/** BORK's one kind of dialog: a plastic case at the bottom of the phone. */
final class Sheet {
    private static final String[] ARROW = {
            "#.......#", "##.....##", ".##...##.", "..##.##..", "...###...", "....#...."};
    private static final String[] SIGN = {
            ".......#.......",
            "......###......",
            "......###......",
            ".....#####.....",
            ".....##.##.....",
            "....###.###....",
            "....###.###....",
            "...####.####...",
            "...####.####...",
            "..#####.#####..",
            "..###########..",
            ".######.######.",
            ".#############."};

    private final Context context;
    private final Dialog dialog;
    private final LinearLayout head, body;
    private final List<View> lists = new ArrayList<>();
    private final ScrollView scroll;
    private Plastic.Tone tone = Plastic.LAVENDER;

    Sheet(Context c, String title) {
        context = c;
        dialog = new Dialog(c, R.style.Sheet);
        head = new LinearLayout(c);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Ui.title(c, title, 19), new LinearLayout.LayoutParams(0, -2, 1));
        scroll = new ScrollView(c);
        body = new LinearLayout(c);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, 0, 0, Ui.dp(c, 4));
    }

    /** Puts the app's own tile beside its name. */
    Sheet art(AppList.App a) {
        AppTile tile = new AppTile(context, false);
        tile.show(a);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.dp(context, 72), -2);
        p.rightMargin = Ui.dp(context, 16);
        head.addView(tile, 0, p);
        return this;
    }

    /** For a sheet without a button that means no. */
    Sheet closable() {
        int size = Ui.dp(context, 42);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(size, size);
        p.leftMargin = Ui.dp(context, 12);
        head.addView(Ui.close(context, v -> dialog.dismiss()), p);
        return this;
    }

    /** Red plastic with yellow lettering. */
    Sheet warning() {
        tone = Plastic.CARNATION;
        ((TextView) head.getChildAt(0)).setTextColor(Plastic.TOPAZ.mid);
        View sign = new View(context) {
            @Override protected void onDraw(Canvas c) {
                Plastic.pixels(c, SIGN, getWidth() / 2f, getHeight() / 2f, getHeight(), Plastic.TOPAZ.mid);
            }
        };
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.dp(context, 40), Ui.dp(context, 36));
        p.rightMargin = Ui.dp(context, 14);
        head.addView(sign, 0, p);
        return this;
    }

    void clear() {
        body.removeAllViews();
        lists.clear();
    }

    /** Shows what is chosen, and opens downwards to change it. Only one is open at a time. */
    Sheet dropDown(String name, List<String> options, int columns, int chosen, IntConsumer pick) {
        TextView title = Ui.text(context, name, 11.5f, Ui.SOFT);
        title.setPadding(0, Ui.dp(context, 14), 0, Ui.dp(context, 6));
        body.addView(title);
        LinearLayout list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setVisibility(View.GONE);
        Button current = Ui.button(context, options.get(chosen), Plastic.LAVENDER, v -> {
            boolean open = list.getVisibility() != View.VISIBLE;
            for (View other : lists) other.setVisibility(View.GONE);
            list.setVisibility(open ? View.VISIBLE : View.GONE);
            if (open) scroll.post(() -> scroll.smoothScrollTo(0, title.getTop()));
        });
        current.setContentDescription(name + ", " + options.get(chosen));
        current.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        current.setPadding(Ui.dp(context, 18), 0, Ui.dp(context, 18), Ui.dp(context, 2));
        int size = Ui.dp(context, 14);
        Drawable arrow = new Ui.Pixels(ARROW, Plastic.INK);
        arrow.setBounds(0, 0, size, size);
        current.setCompoundDrawables(null, null, arrow, null);
        body.addView(current, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout line = null;
        for (int i = 0; i < options.size(); i++) {
            int n = i;
            if (i % columns == 0) {
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, Ui.dp(context, 46));
                p.topMargin = Ui.dp(context, 8);
                line = new LinearLayout(context);
                list.addView(line, p);
            }
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1);
            if (i % columns > 0) p.leftMargin = Ui.dp(context, 8);
            line.addView(Ui.button(context, options.get(i), i == chosen ? Plastic.MINT : Plastic.WHITE, v -> {
                if (n == chosen) list.setVisibility(View.GONE);
                else pick.accept(n);
            }), p);
        }
        // Keeps the last row's buttons as wide as the others.
        for (int i = options.size(); i % columns != 0; i++) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1);
            p.leftMargin = Ui.dp(context, 8);
            line.addView(new View(context), p);
        }
        lists.add(list);
        body.addView(list);
        return this;
    }

    Sheet message(String s) {
        TextView t = Ui.text(context, s, 12, tone == Plastic.CARNATION ? Plastic.TOPAZ.light : Ui.SOFT);
        t.setPadding(0, Ui.dp(context, 10), 0, 0);
        body.addView(t);
        return this;
    }

    Sheet button(String label, Plastic.Tone tone, Runnable action) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = Ui.dp(context, body.getChildCount() < 2 ? 16 : 10);
        body.addView(Ui.button(context, label, tone, v -> {
            dialog.dismiss();
            if (action != null) action.run();
        }), p);
        return this;
    }

    Dialog show() {
        // The title and the close button stay while a long list scrolls.
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(body);
        LinearLayout all = new LinearLayout(context);
        all.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(context, 24);
        all.setPadding(pad, pad, pad, Ui.dp(context, 20));
        all.setBackground(new Ui.Case(context, tone));
        all.addView(head);
        all.addView(scroll);
        dialog.setContentView(all);
        Window w = dialog.getWindow();
        int margin = Ui.dp(context, 12);
        android.util.DisplayMetrics screen = context.getResources().getDisplayMetrics();
        w.setGravity(Gravity.BOTTOM);
        w.setLayout(Math.min(screen.widthPixels - 2 * margin, Ui.dp(context, 440)), WindowManager.LayoutParams.WRAP_CONTENT);
        WindowManager.LayoutParams p = w.getAttributes();
        p.y = margin;
        w.setAttributes(p);
        // Keeps a tall menu off the top edge.
        w.getDecorView().setPadding(0, margin, 0, 0);
        // The window in front decides whether the top bar shows.
        Ui.hideTopBar(w);
        dialog.show();
        return dialog;
    }
}
