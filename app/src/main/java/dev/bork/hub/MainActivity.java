package dev.bork.hub;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Insets;
import android.graphics.Point;
import android.graphics.PorterDuff;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Display;
import android.view.View;
import android.view.WindowInsets;
import android.widget.AbsListView;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** The phone side: monitor status, resolution, and the list of apps to send to the monitor. */
public final class MainActivity extends Activity implements DisplayManager.DisplayListener {
    private AppList.Adapter adapter;
    private List<AppList.App> apps = new ArrayList<>();
    private LinearLayout card;
    private Ui.Backdrop backdrop;
    private final Runnable refresh = this::refreshIfChanged;
    private String shownState;
    private int askedFor = Display.INVALID_DISPLAY;
    private android.app.Dialog question;
    static boolean visible;

    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(base);
        Ui.enlarge(this, base);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        boolean wide = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        int gap = Ui.dp(this, 18);

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        LinearLayout head = new LinearLayout(this);
        head.setGravity(android.view.Gravity.CENTER);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.logo);
        logo.setAdjustViewBounds(true);
        LinearLayout.LayoutParams logoSize = new LinearLayout.LayoutParams(Ui.dp(this, wide ? 60 : 78), -2);
        logoSize.rightMargin = Ui.dp(this, 14);
        head.addView(logo, logoSize);
        LinearLayout names = new LinearLayout(this);
        names.setOrientation(LinearLayout.VERTICAL);
        names.addView(Ui.title(this, "BORK", wide ? 24 : 30));
        names.addView(Ui.text(this, "Bored at Work", 11.5f, Ui.SOFT));
        head.addView(names);
        panel.addView(head);
        card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        int inside = Ui.dp(this, 22);
        card.setPadding(inside, inside, inside, Ui.dp(this, wide ? 14 : 20));
        // Shadows fall outside the pieces that cast them.
        card.setClipChildren(false);
        panel.setClipChildren(false);
        panel.setClipToPadding(false);
        card.setBackground(new Ui.Case(this, Plastic.LAVENDER));
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(-1, -2);
        cardParams.topMargin = wide ? Ui.dp(this, 8) : gap;
        panel.addView(card, cardParams);
        TextView hint = Ui.text(this, "Tap an app to play it on the monitor. Hold it to change your game library.", 10.5f, Ui.SOFT);
        if (!wide) {
            hint.setPadding(0, gap, 0, 0);
            panel.addView(hint);
        }

        ListView list = new ListView(this);
        list.setDivider(null);
        list.setClipChildren(false);
        list.setSelector(android.R.color.transparent);
        list.setVerticalScrollBarEnabled(false);
        list.setClipToPadding(false);
        Configuration screen = getResources().getConfiguration();
        int width = Math.round(screen.screenWidthDp / Ui.scale(screen)) - (wide ? 396 : 36);
        adapter = new AppList.Adapter(this, Math.max(3, width / 110), this::play, this::showMenu);

        backdrop = new Ui.Backdrop(this);
        FrameLayout root = new FrameLayout(this);
        root.addView(backdrop);
        LinearLayout content = new LinearLayout(this);
        content.setClipChildren(false);
        content.setClipToPadding(false);
        root.addView(content);
        // Keeps the clock readable while tiles scroll under it.
        View shade = new View(this);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] {0xF508070C, 0xCC08070C, 0x0008070C}));
        shade.setAlpha(0);
        root.addView(shade, new FrameLayout.LayoutParams(-1, 0));
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView v, int state) {}
            @Override public void onScroll(AbsListView v, int first, int count, int total) {
                boolean top = first == 0 && (count == 0 || v.getChildAt(0) == null
                        || v.getChildAt(0).getTop() >= v.getPaddingTop());
                shade.animate().alpha(top ? 0 : 1).setDuration(150);
            }
        });
        Ui.Fit fit;
        if (wide) {
            fit = new Ui.Fit(this, panel);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.dp(this, 360), -1);
            p.rightMargin = gap;
            content.addView(fit, p);
            list.addHeaderView(hint, null, false);
        } else {
            fit = null;
            list.addHeaderView(panel, null, false);
        }
        content.addView(list, new LinearLayout.LayoutParams(0, -1, 1));
        list.setAdapter(adapter);
        // The art runs behind the system bars, and the list scrolls under them.
        getWindow().setDecorFitsSystemWindows(false);
        content.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            content.setPadding(bars.left + gap, 0, bars.right + gap, 0);
            list.setPadding(0, bars.top + gap, 0, bars.bottom + gap);
            shade.getLayoutParams().height = Math.round(bars.top * 1.35f);
            shade.requestLayout();
            if (fit != null) fit.setPadding(0, bars.top + Ui.dp(this, 12), 0, bars.bottom + Ui.dp(this, 6));
            return insets;
        });
        setContentView(root);
        Ui.hideTopBar(getWindow());

        if (state == null) {
            if (Build.VERSION.SDK_INT >= 33) {
                requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1);
            }
            BorkService.start(this);
        }
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) Ui.hideTopBar(getWindow());
    }

    @Override protected void onStart() {
        super.onStart();
        visible = true;
        getSystemService(DisplayManager.class).registerDisplayListener(this, null);
        // Also picks up the overlay permission after a trip to Settings.
        if (BorkService.running) BorkService.start(this);
        showMonitor();
        AppList.load(this, list -> {
            apps = list;
            showApps();
        });
    }

    private void showApps() {
        adapter.show(apps);
    }

    private void play(AppList.App a) {
        Display d = Monitor.find(this);
        if (d != null && !(BorkService.running && BorkService.mayTakeOver(this))) askToTakeOver(d);
        else Monitor.launchApp(this, a);
    }

    private void showMenu(AppList.App a) {
        Sheet s = new Sheet(this, a.label).art(a).closable();
        if (a.pinned) s.button("Unpin from game library", Plastic.MINT, () -> changed(() -> AppList.setPinned(this, a, false)));
        else {
            if (!a.inLibrary) s.button("Add to game library", Plastic.LAVENDER, () -> changed(() -> AppList.setInLibrary(this, a, true)));
            s.button("Pin to game library", Plastic.MINT, () -> changed(() -> AppList.setPinned(this, a, true)));
        }
        if (a.inLibrary) s.button("Remove from game library", Plastic.CARNATION, () -> changed(() -> AppList.setInLibrary(this, a, false)));
        s.show();
    }

    private void changed(Runnable change) {
        change.run();
        AppList.sort(apps);
        showApps();
    }

    @Override protected void onStop() {
        getSystemService(DisplayManager.class).unregisterDisplayListener(this);
        card.removeCallbacks(refresh);
        if (question != null) question.dismiss();
        visible = false;
        super.onStop();
    }

    @Override public void onDisplayAdded(int id) { showMonitor(); }
    @Override public void onDisplayRemoved(int id) { showMonitor(); }
    @Override public void onDisplayChanged(int id) {
        if (id != Display.DEFAULT_DISPLAY) showMonitor();
    }

    /** Redrawing takes a button away from under a finger, so only do it when there is news. */
    private void refreshIfChanged() {
        if (state().equals(shownState)) card.postDelayed(refresh, 1000);
        else showMonitor();
    }

    private String state() {
        Display d = Monitor.find(this);
        return Link.isUp() + " " + BorkService.running + " " + BorkService.startingHelper + " "
                + BorkService.helperResult + " " + BorkService.mayTakeOver(this) + " "
                + (d == null ? "" : d.getDisplayId() + Monitor.current(d).key() + Monitor.canRunApps(this, d));
    }

    private void showMonitor() {
        shownState = state();
        card.removeAllViews();
        Display d = Monitor.find(this);
        if (d == null) {
            card.addView(Ui.title(this, "No monitor connected", 18));
            addText("Plug a USB-C to HDMI adapter into the phone. BORK opens on the monitor by itself.");
        } else {
            ModePicker.Mode now = Monitor.current(d);
            ModePicker.Mode wanted = Monitor.chosen(this, d);
            addHeading(now.label(), Monitor.name(d), d);
            if (BorkService.running && BorkService.mayTakeOver(this) && wanted != null && !wanted.key().equals(now.key())) {
                addText("Asked for " + wanted.label() + ". The phone has not switched to it.");
            }
            Point canvas = new Point();
            d.getRealSize(canvas);
            if (Math.max(canvas.x, canvas.y) != Math.max(now.width, now.height)) {
                addText("Apps are drawn at " + canvas.x + " × " + canvas.y + " and scaled by the phone.");
            }
            card.removeCallbacks(refresh);
            boolean ready = Link.isUp() || Monitor.canRunApps(this, d);
            if (!ready) {
                addText("The phone only mirrors to this monitor. BORK's helper gets around that.");
                card.postDelayed(refresh, 1000);
            }
            LinearLayout row = row();
            addButton(row, "Resolution", Plastic.WHITE, v -> chooseMode());
            addButton(row, "Gamepad", Plastic.LAVENDER, v -> openGamepad());
            row = row();
            boolean on = BorkService.running && BorkService.mayTakeOver(this) && ready;
            addButton(row, on ? "Monitor home" : "Take over", on ? Plastic.MINT : Plastic.CARNATION, v -> takeOver(d));
            addButton(row, "Performance Monitor", Plastic.TOPAZ, v -> openPerformance());
        }
        if (!Link.isUp() && (d == null || !Monitor.canRunApps(this, d))) {
            addText(BorkService.startingHelper ? "Starting the helper…"
                    : BorkService.helperResult == HelperStarter.Result.WIRELESS_DEBUGGING_OFF
                    ? "The helper is off, because Wireless debugging is off. It needs Wi-Fi and Wireless debugging "
                            + "to start, not while you play."
                    : "The helper is off. It runs games on the monitor, and has to start again after a phone restart.");
            if (!BorkService.startingHelper) addButton(row(), "Start helper", Plastic.CARNATION, v -> startHelper());
            card.removeCallbacks(refresh);
            card.postDelayed(refresh, 1000);
        }
        Switch always = new Switch(this);
        always.setText("Take over monitors without asking");
        always.setTextColor(Ui.TEXT);
        always.setTypeface(Plastic.font(this));
        always.setTextSize(11 * Plastic.FIT);
        always.setMinHeight(Ui.dp(this, 44));
        always.setThumbTintList(Ui.checked(0xFFFFFFFF, 0xFFFFFFFF));
        always.setTrackTintList(Ui.checked(Plastic.MINT.mid, 0xFF9C93B8));
        always.setTrackTintMode(PorterDuff.Mode.SRC_IN);
        always.setChecked(Monitor.prefs(this).getBoolean("always", false));
        always.setOnCheckedChangeListener((v, yes) ->
                Monitor.prefs(this).edit().putBoolean("always", yes).apply());
        card.addView(always);
        if (d == null && question != null) question.dismiss();
        if (d != null && d.getDisplayId() != askedFor && !BorkService.mayTakeOver(this)) askToTakeOver(d);
        if (!Settings.canDrawOverlays(this)) {
            addText("Allow BORK to display over other apps, so it can hold the resolution while a game is running.");
            addButton(row(), "Allow", Plastic.CARNATION, v -> startActivity(new Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))));
        }
    }

    /** The monitor's name, with the power button beside it while BORK is running. */
    private void addHeading(String title, String name, Display d) {
        LinearLayout row = new LinearLayout(this);
        row.setClipChildren(false);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        LinearLayout names = new LinearLayout(this);
        names.setOrientation(LinearLayout.VERTICAL);
        names.addView(Ui.text(this, title, 18, Ui.TEXT));
        TextView t = Ui.text(this, name, 11, Ui.SOFT);
        t.setPadding(0, Ui.dp(this, 4), 0, 0);
        names.addView(t);
        row.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
        if (BorkService.running) {
            row.addView(Ui.power(this, "Turn off", v -> {
                askedFor = d.getDisplayId();
                stopService(new Intent(this, BorkService.class));
                card.postDelayed(refresh, 300);
            }), new LinearLayout.LayoutParams(Ui.dp(this, 52), Ui.dp(this, 52)));
        }
        card.addView(row);
    }

    private void addText(String s) {
        TextView t = Ui.text(this, s, 11, Ui.SOFT);
        t.setPadding(0, Ui.dp(this, 4), 0, 0);
        card.addView(t);
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(this);
        row.setClipChildren(false);
        row.setBaselineAligned(false);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = Ui.dp(this, 10);
        card.addView(row, p);
        return row;
    }

    private void addButton(LinearLayout row, String label, Plastic.Tone tone, View.OnClickListener click) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
        if (row.getChildCount() > 0) p.leftMargin = Ui.dp(this, 8);
        Button b = Ui.button(this, label, tone, click);
        b.setTypeface(Plastic.titleFont(this));
        b.setTextSize(10.5f);
        b.setLineSpacing(Ui.dp(this, 3), 1);
        row.addView(b, p);
    }

    private void chooseMode() {
        Display d = Monitor.find(this);
        if (d == null) return;
        Sheet s = new Sheet(this, "Video output").closable();
        fillModes(s, d);
        s.show();
    }

    private void fillModes(Sheet s, Display d) {
        List<ModePicker.Mode> modes = Monitor.modes(d);
        ModePicker.Mode now = Monitor.chosen(this, d), own = Monitor.automatic(d);
        if (now == null) return;
        Runnable again = () -> {
            s.clear();
            fillModes(s, d);
        };
        List<ModePicker.Mode> sizes = ModePicker.resolutions(modes), rates = ModePicker.rates(modes, now);
        List<String> names = new ArrayList<>();
        int chosen = 0;
        for (ModePicker.Mode m : sizes) {
            boolean isOwn = m.width == own.width && m.height == own.height;
            if (m.width == now.width && m.height == now.height) chosen = names.size();
            names.add(m.size() + (isOwn ? " (native)" : ""));
        }
        s.dropDown("Resolution", names, 2, chosen, n -> {
            ModePicker.Mode m = ModePicker.upTo(modes, sizes.get(n), now.hz), back = ModePicker.modest(modes);
            if (!ModePicker.isLarge(m)) setMode(d, m, again);
            else warn(m.size(), "high resolution", back == null ? null : ModePicker.upTo(modes, back, now.hz),
                    back == null ? "Go back" : back.height == 1080 ? "Go back to 1080p" : "Go back to " + back.size(), d, m, again);
        });
        names = new ArrayList<>();
        chosen = 0;
        for (ModePicker.Mode m : rates) {
            if (m.key().equals(now.key())) chosen = names.size();
            names.add(m.rate());
        }
        s.dropDown("Refresh rate", names, 3, chosen, n -> {
            ModePicker.Mode m = rates.get(n), back = ModePicker.upTo(modes, m, 60);
            if (!ModePicker.isFast(m)) setMode(d, m, again);
            else warn(m.rate(), "high refresh rate", back, "Go back to " + back.rate(), d, m, again);
        });
        s.message("Some devices may require you to select the resolution and refresh rate manually in settings.");
    }

    /** Closing it without an answer changes nothing. */
    private void warn(String at, String gaming, ModePicker.Mode back, String backLabel, Display d, ModePicker.Mode m, Runnable then) {
        new Sheet(this, "Your phone may overheat").warning()
                .message("At " + at + ", your phone will allocate more computing resources, causing the phone to heat up "
                        + "and consume more battery.")
                .message("During gameplay, your phone may drop the FPS to protect the phone's hardware.")
                .message("Use a phone cooler to enjoy sustained " + gaming + " gaming.")
                .button("I understand the risk", Plastic.CARNATION, () -> setMode(d, m, then))
                .button(backLabel, Plastic.WHITE, back == null ? null : () -> setMode(d, back, then))
                .show();
    }

    private void setMode(Display d, ModePicker.Mode m, Runnable then) {
        Monitor.saveMode(this, d, m.key());
        BorkService.start(this);
        showMonitor();
        then.run();
    }

    private void askToTakeOver(Display d) {
        askedFor = d.getDisplayId();
        if (question != null) question.dismiss();
        question = new Sheet(this, "Take over this monitor?")
                .message("BORK will replace the phone's mirroring or desktop on " + Monitor.name(d)
                        + " with its own full-screen home, at the monitor's resolution.")
                .button("Take over", Plastic.CARNATION, () -> takeOver(d))
                .button("Not now", Plastic.WHITE, null)
                .show();
    }

    private void takeOver(Display d) {
        if (!Link.isUp() && !Monitor.canRunApps(this, d)) {
            startHelper();
            return;
        }
        startForegroundService(new Intent(this, BorkService.class).setAction(BorkService.HOME));
        card.postDelayed(refresh, 300);
    }

    private void startHelper() {
        boolean paired = HelperStarter.hasPaired(this);
        if (paired && BorkService.helperResult != HelperStarter.Result.WIRELESS_DEBUGGING_OFF) {
            BorkService.start(this);
            return;
        }
        String steps = "1. Connect to Wi-Fi.\n2. In Developer options, turn on Wireless debugging";
        steps += paired ? ".\n3. Come back to BORK. The helper starts by itself."
                : " and tap its name to open it.\n3. Tap Pair device with pairing code. Leave the code on screen."
                        + "\n4. Pull down the notifications and type the code into BORK's.\n\nYou only pair once. It "
                        + "gives BORK the same access to this phone as a computer with USB debugging.";
        BorkService.helperResult = null;
        new Sheet(this, paired ? "Turn on Wireless debugging" : "Pair BORK with this phone")
                .message(steps)
                .button("Open settings", Plastic.CARNATION, () -> {
                    if (!paired) startForegroundService(new Intent(this, BorkService.class).setAction(BorkService.PAIR));
                    try {
                        startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
                    } catch (android.content.ActivityNotFoundException e) {
                        startActivity(new Intent(Settings.ACTION_SETTINGS));
                    }
                })
                .button("Cancel", Plastic.WHITE, null)
                .show();
    }

    private void openPerformance() { startActivity(new Intent(this, PerformanceActivity.class)); }

    private void openGamepad() {
        if (Link.isUp()) startActivity(new Intent(this, GamepadActivity.class));
        else startHelper();
    }
}
