package dev.bork.hub;

import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyEvent;
import android.view.MotionEvent;

/**
 * Turns the on-screen gamepad's buttons and sticks into events for one screen. Runs in {@link Helper} up to Android 13,
 * where a controller can't be tied to a screen: its buttons would go to the phone as soon as that is touched. Android may
 * replace the software controller's id in these events, so a game that insists on a real controller can ignore them.
 */
final class DirectPad {
    interface Sender { void send(InputEvent e) throws Exception; }

    private static final int[][] KEYS = {
            {VirtualPad.A, KeyEvent.KEYCODE_BUTTON_A}, {VirtualPad.B, KeyEvent.KEYCODE_BUTTON_B},
            {VirtualPad.X, KeyEvent.KEYCODE_BUTTON_X}, {VirtualPad.Y, KeyEvent.KEYCODE_BUTTON_Y},
            {VirtualPad.LB, KeyEvent.KEYCODE_BUTTON_L1}, {VirtualPad.RB, KeyEvent.KEYCODE_BUTTON_R1},
            {VirtualPad.SELECT, KeyEvent.KEYCODE_BUTTON_SELECT}, {VirtualPad.START, KeyEvent.KEYCODE_BUTTON_START},
            {VirtualPad.L3, KeyEvent.KEYCODE_BUTTON_THUMBL}, {VirtualPad.R3, KeyEvent.KEYCODE_BUTTON_THUMBR}};

    private final Sender sender;
    private final MotionEvent.PointerCoords axes = new MotionEvent.PointerCoords();
    private final long[] pressedAt = new long[KEYS.length];

    DirectPad(Sender sender) { this.sender = sender; }

    /** The same values as {@link VirtualPad#send}. */
    void send(int type, int code, int value) throws Exception {
        long now = android.os.SystemClock.uptimeMillis();
        if (type == VirtualPad.AXIS) {
            move(code, value);
            MotionEvent.PointerProperties p = new MotionEvent.PointerProperties();
            p.id = 0;
            MotionEvent e = MotionEvent.obtain(now, now, MotionEvent.ACTION_MOVE, 1, new MotionEvent.PointerProperties[] {p},
                    new MotionEvent.PointerCoords[] {axes}, 0, 0, 1, 1, device(), 0, InputDevice.SOURCE_JOYSTICK, 0);
            sender.send(e);
            e.recycle();
            return;
        }
        for (int i = 0; i < KEYS.length; i++) {
            if (KEYS[i][0] != code) continue;
            if (value != 0) pressedAt[i] = now;
            sender.send(new KeyEvent(pressedAt[i], now, value != 0 ? KeyEvent.ACTION_DOWN : KeyEvent.ACTION_UP, KEYS[i][1], 0, 0,
                    device(), 0, 0, InputDevice.SOURCE_GAMEPAD | InputDevice.SOURCE_KEYBOARD));
        }
    }

    /** The axes that Android gives an Xbox controller. */
    private void move(int code, int value) {
        float stick = Math.max(-1, value / (float) VirtualPad.STICK_MAX), trigger = value / (float) VirtualPad.TRIGGER_MAX;
        switch (code) {
            case VirtualPad.LEFT_X: axes.setAxisValue(MotionEvent.AXIS_X, stick); break;
            case VirtualPad.LEFT_Y: axes.setAxisValue(MotionEvent.AXIS_Y, stick); break;
            case VirtualPad.RIGHT_X: axes.setAxisValue(MotionEvent.AXIS_Z, stick); break;
            case VirtualPad.RIGHT_Y: axes.setAxisValue(MotionEvent.AXIS_RZ, stick); break;
            case VirtualPad.HAT_X: axes.setAxisValue(MotionEvent.AXIS_HAT_X, value); break;
            case VirtualPad.HAT_Y: axes.setAxisValue(MotionEvent.AXIS_HAT_Y, value); break;
            case VirtualPad.LT:
                axes.setAxisValue(MotionEvent.AXIS_LTRIGGER, trigger);
                axes.setAxisValue(MotionEvent.AXIS_BRAKE, trigger);
                break;
            case VirtualPad.RT:
                axes.setAxisValue(MotionEvent.AXIS_RTRIGGER, trigger);
                axes.setAxisValue(MotionEvent.AXIS_GAS, trigger);
                break;
            default:
        }
    }

    private static int device() {
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (d != null && VirtualPad.NAME.equals(d.getName())) return id;
        }
        return android.view.KeyCharacterMap.VIRTUAL_KEYBOARD;
    }
}
