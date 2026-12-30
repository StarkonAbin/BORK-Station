package dev.bork.hub;

import android.content.ComponentName;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.SystemClock;
import android.util.Log;
import android.view.Surface;

/** BORK's end of the connection to {@link Helper}. Only adb's shell user can connect a helper. */
public final class Link extends ContentProvider {
    static final String AUTHORITY = "dev.bork.hub.link";
    private static final int SHELL_UID = 2000;
    /** A helper that dies sooner than this has a problem that starting it again won't fix. */
    private static final long STABLE_MS = 10_000;
    private static volatile IBinder helper;
    /** Runs on a binder thread when a helper that was working stops. */
    static volatile Runnable lost;

    static boolean isUp() {
        IBinder h = helper;
        return h != null && h.isBinderAlive();
    }

    @Override public Bundle call(String method, String arg, Bundle extras) {
        if (Binder.getCallingUid() != SHELL_UID || !"helper".equals(method) || extras == null) {
            throw new SecurityException("Only adb can connect the BORK helper");
        }
        IBinder h = extras.getBinder("helper");
        long since = SystemClock.elapsedRealtime();
        helper = h;
        try {
            h.linkToDeath(() -> {
                if (helper == h) helper = null;
                Runnable r = lost;
                if (r != null && !isUp() && SystemClock.elapsedRealtime() - since > STABLE_MS) r.run();
            }, 0);
        } catch (RemoteException e) {
            helper = null;
        }
        Log.i("BORK", "Helper connected");
        return Bundle.EMPTY;
    }

    /** Creates or updates the virtual display. Returns its id, or -1. */
    static int create(Surface surface, int width, int height, int dpi, float hz) {
        Parcel in = Parcel.obtain(), out = Parcel.obtain();
        try {
            surface.writeToParcel(in, 0);
            in.writeInt(width);
            in.writeInt(height);
            in.writeInt(dpi);
            in.writeFloat(hz);
            return send(Helper.CREATE, in, out) ? out.readInt() : -1;
        } finally {
            in.recycle();
            out.recycle();
        }
    }

    /** Switches the monitor itself to a mode, which takes a moment. Call it off the main thread. */
    static boolean setRate(int monitor, int width, int height, float hz) {
        Parcel in = Parcel.obtain(), out = Parcel.obtain();
        try {
            in.writeInt(monitor);
            in.writeInt(width);
            in.writeInt(height);
            in.writeFloat(hz);
            return send(Helper.RATE, in, out) && out.readInt() == 1;
        } finally {
            in.recycle();
            out.recycle();
        }
    }

    /** Blocks until the app is up, so call it off the main thread. */
    static String open(ComponentName app) {
        Parcel in = Parcel.obtain(), out = Parcel.obtain();
        try {
            in.writeString(app.flattenToString());
            return send(Helper.OPEN, in, out) ? out.readString() : "Error: helper is gone";
        } finally {
            in.recycle();
            out.recycle();
        }
    }

    /** The name of the connected Wi-Fi network, or null without a helper. Call it off the main thread. */
    static String wifiName() {
        Parcel in = Parcel.obtain(), out = Parcel.obtain();
        try {
            return send(Helper.WIFI_NAME, in, out) ? out.readString() : null;
        } finally {
            in.recycle();
            out.recycle();
        }
    }

    /** The frame rate, and with everything also clocks and temperatures. Null without a helper. Call it off the main thread. */
    static Bundle stats(boolean everything) {
        Parcel in = Parcel.obtain(), out = Parcel.obtain();
        try {
            in.writeInt(everything ? 1 : 0);
            return send(Helper.STATS, in, out) ? out.readBundle(Link.class.getClassLoader()) : null;
        } finally {
            in.recycle();
            out.recycle();
        }
    }

    /** Opens CurtainActivity on the monitor. Call it off the main thread. */
    static void curtain(int monitor) {
        Parcel in = Parcel.obtain(), out = Parcel.obtain();
        try {
            in.writeInt(monitor);
            send(Helper.CURTAIN, in, out);
        } finally {
            in.recycle();
            out.recycle();
        }
    }

    /** See Helper.steady. It can take seconds, so call it off the main thread. */
    static int steady(int monitor, float hz) {
        Parcel in = Parcel.obtain(), out = Parcel.obtain();
        try {
            in.writeInt(monitor);
            in.writeFloat(hz);
            return send(Helper.STEADY, in, out) ? out.readInt() : 0;
        } finally {
            in.recycle();
            out.recycle();
        }
    }

    static void touch(int action, float x, float y) {
        Parcel in = Parcel.obtain();
        in.writeInt(action);
        in.writeFloat(x);
        in.writeFloat(y);
        sendQuickly(Helper.TOUCH, in);
    }

    /** Plugs in the virtual controller, unless it already is. */
    static void connectPad() { sendQuickly(Helper.PAD_CONNECT, Parcel.obtain()); }

    /** Types into the app on the monitor. */
    static void text(String s) {
        Parcel in = Parcel.obtain();
        in.writeString(s);
        sendQuickly(Helper.TEXT, in);
    }

    static void key(int code) {
        Parcel in = Parcel.obtain();
        in.writeInt(code);
        sendQuickly(Helper.KEY, in);
    }

    static void pad(int type, int code, int value) {
        Parcel in = Parcel.obtain();
        in.writeInt(type);
        in.writeInt(code);
        in.writeInt(value);
        sendQuickly(Helper.PAD, in);
    }

    /** Doesn't wait for an answer, so it is safe on the main thread. The order is kept. */
    private static void sendQuickly(int code, Parcel in) {
        IBinder h = helper;
        try {
            if (h != null) h.transact(code, in, null, IBinder.FLAG_ONEWAY);
        } catch (RemoteException e) {
            if (helper == h) helper = null;
        } finally {
            in.recycle();
        }
    }

    static void release() {
        Parcel in = Parcel.obtain(), out = Parcel.obtain();
        send(Helper.RELEASE, in, out);
        in.recycle();
        out.recycle();
    }

    private static boolean send(int code, Parcel in, Parcel out) {
        IBinder h = helper;
        try {
            return h != null && h.transact(code, in, out, 0);
        } catch (RemoteException e) {
            if (helper == h) helper = null;
            return false;
        }
    }

    @Override public boolean onCreate() { return true; }
    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
