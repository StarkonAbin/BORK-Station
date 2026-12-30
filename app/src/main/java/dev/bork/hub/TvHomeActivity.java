package dev.bork.hub;

import android.app.Activity;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.Bundle;
import android.view.Display;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;

import java.lang.ref.WeakReference;

/** The console home screen on the monitor. Works with a gamepad, keyboard or mouse. */
public final class TvHomeActivity extends Activity {
    private static WeakReference<TvHomeActivity> shown = new WeakReference<>(null);

    private SelectorView selector;
    private StatusIcons status;
    private boolean started;
    /** A library change on the phone shows here right away. */
    private final SharedPreferences.OnSharedPreferenceChangeListener libraryChanged = (p, key) -> {
        if (AppList.CHANGED.equals(key)) load();
    };

    static boolean resumed;

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        BorkService.alignCounter();
    }

    @Override protected void onPause() {
        resumed = false;
        BorkService.alignCounter();
        super.onPause();
    }

    static void close() {
        TvHomeActivity a = shown.get();
        if (a != null) a.finishAndRemoveTask();
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        shown = new WeakReference<>(this);
        status = new StatusIcons(this, () -> selector.invalidate());
        selector = new SelectorView(this, status, game -> {
            Monitor.prefs(this).edit().putString("last", game.component.flattenToString()).apply();
            Monitor.launchApp(this, game);
        });
        getWindow().setBackgroundDrawable(null);
        setContentView(selector);
        selector.requestFocus();
    }

    @Override protected void onStart() {
        super.onStart();
        if (leaveIfOnPhone()) return;
        holdResolution();
        status.start();
        selector.wake();
        started = true;
        Monitor.prefs(this).registerOnSharedPreferenceChangeListener(libraryChanged);
        load();
    }

    @Override protected void onStop() {
        if (started) {
            status.stop();
            selector.rest();
            Art.trim();
            Monitor.prefs(this).unregisterOnSharedPreferenceChangeListener(libraryChanged);
        }
        started = false;
        super.onStop();
    }

    private void load() {
        AppList.load(this, list -> selector.show(AppList.library(list), Monitor.prefs(this).getString("last", null)));
    }

    /** Covers the home screen itself when the overlay permission is missing. */
    private void holdResolution() {
        if (BorkService.screen != null) return;
        ModePicker.Mode mode = Monitor.wanted(this, getDisplay());
        // With the permission, the service does this once the monitor has settled.
        if (mode == null || android.provider.Settings.canDrawOverlays(this)) return;
        WindowManager.LayoutParams p = getWindow().getAttributes();
        p.preferredDisplayModeId = mode.id;
        getWindow().setAttributes(p);
    }

    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        leaveIfOnPhone();
    }

    /** Android moves a monitor's apps to the phone when it is unplugged. This one has no use there. */
    private boolean leaveIfOnPhone() {
        Display d = getDisplay();
        if (d != null && d.getDisplayId() != Display.DEFAULT_DISPLAY) return false;
        finishAndRemoveTask();
        return true;
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        WindowInsetsController bars = getWindow().getInsetsController();
        if (!focused || bars == null) return;
        bars.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        bars.hide(WindowInsets.Type.systemBars());
    }

    @Override public void onBackPressed() {
        // This is home. There is nothing behind it.
    }

    @Override protected void onDestroy() {
        if (shown.get() == this) shown.clear();
        super.onDestroy();
    }
}
