package dev.bork.hub;

import android.app.Activity;
import android.hardware.display.DisplayManager;
import android.os.Bundle;
import android.view.Display;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.Toast;

/** Turns the phone into a game controller for the monitor. */
public final class GamepadActivity extends Activity implements DisplayManager.DisplayListener {
    private GamepadView pad;
    private Typist typist;

    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(base);
        Ui.enlarge(this, base);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getAttributes().layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        getWindow().setDecorFitsSystemWindows(false);
        // The keyboard covers the gamepad instead of squeezing it.
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
        typist = new Typist(this);
        pad = new GamepadView(this, () -> {
            Display d = Monitor.find(this);
            if (d != null || BorkService.screen != null) Monitor.showHome(this, d);
        }, this::finish, typist::toggle);
        android.widget.FrameLayout root = new android.widget.FrameLayout(this);
        root.addView(typist, new android.widget.FrameLayout.LayoutParams(1, 1));
        root.addView(pad);
        setContentView(root);
        WindowInsetsController bars = getWindow().getInsetsController();
        if (bars != null) {
            bars.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            bars.hide(WindowInsets.Type.systemBars());
        }
    }

    @Override protected void onStart() {
        super.onStart();
        if (!Link.isUp()) {
            Toast.makeText(this, "The gamepad needs BORK's helper. Start it first.", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        Link.connectPad();
        getSystemService(DisplayManager.class).registerDisplayListener(this, null);
    }

    @Override public void onBackPressed() {
        if (pad.isEditing()) pad.setEditing(false);
        else super.onBackPressed();
    }

    @Override protected void onStop() {
        getSystemService(DisplayManager.class).unregisterDisplayListener(this);
        pad.releaseAll();
        typist.hide();
        super.onStop();
    }

    @Override public void onDisplayAdded(int id) {}
    @Override public void onDisplayChanged(int id) {}
    @Override public void onDisplayRemoved(int id) {
        if (Monitor.find(this) == null) finish();
    }
}
