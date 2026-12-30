package dev.bork.hub;

import android.app.Activity;
import android.os.Bundle;
import android.view.Display;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;

import java.lang.ref.WeakReference;

/**
 * An empty page under BORK's screen on the monitor. Where the phone has its own desktop there, Android draws
 * that desktop's taskbar and clock over BORK, and only a full-screen app may send them away.
 */
public final class CurtainActivity extends Activity {
    private static WeakReference<CurtainActivity> shown = new WeakReference<>(null);
    static boolean resumed;

    static void close() {
        CurtainActivity a = shown.get();
        if (a != null) a.finishAndRemoveTask();
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        shown = new WeakReference<>(this);
        getWindow().getDecorView().setBackgroundColor(0xFF000000);
        getWindow().setDecorFitsSystemWindows(false);
        WindowManager.LayoutParams p = getWindow().getAttributes();
        p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        getWindow().setAttributes(p);
        hideBars();
    }

    private void hideBars() {
        WindowInsetsController bars = getWindow().getInsetsController();
        if (bars == null) return;
        bars.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        bars.hide(WindowInsets.Type.systemBars());
    }

    @Override protected void onResume() {
        super.onResume();
        Display d = getDisplay();
        // Android moves it to the phone when the monitor is unplugged. It has no use there, or without BORK's screen.
        if (BorkService.screen == null || d == null || d.getDisplayId() == Display.DEFAULT_DISPLAY) {
            finishAndRemoveTask();
            return;
        }
        resumed = true;
        hideBars();
    }

    @Override protected void onPause() {
        resumed = false;
        super.onPause();
    }

    @Override public void onBackPressed() {}

    @Override protected void onDestroy() {
        if (shown.get() == this) shown.clear();
        super.onDestroy();
    }
}
