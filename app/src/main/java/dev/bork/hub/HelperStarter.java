package dev.bork.hub;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.File;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** Starts {@link Helper} through this phone's own Wireless debugging, so no computer is needed. */
final class HelperStarter {
    enum Result { STARTED, WIRELESS_DEBUGGING_OFF, NOT_PAIRED, WRONG_CODE, FAILED }

    private static final String CONNECT = "_adb-tls-connect._tcp", PAIR = "_adb-tls-pairing._tcp";
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private final Context context;
    private Search pairingSearch;

    HelperStarter(Context c) { context = c.getApplicationContext(); }

    static boolean hasPaired(Context c) { return Monitor.prefs(c).getBoolean("paired", false); }

    void start(Consumer<Result> done) {
        if (Link.isUp()) {
            done.accept(Result.STARTED);
            return;
        }
        new Search(CONNECT, 6000, port -> {
            if (port < 0) done.accept(Result.WIRELESS_DEBUGGING_OFF);
            else WORK.execute(() -> report(done, launch(port)));
        });
    }

    private Result launch(int port) {
        try (AdbShell adb = new AdbShell(port, key())) {
            adb.run("pkill -f 'dev.bork.hub.[H]elper'");
            // The shell's terminal closes right after this line, which would take the helper with it.
            adb.run("trap '' HUP; CLASSPATH=" + context.getPackageCodePath() + " setsid nohup app_process / dev.bork.hub.Helper"
                    + " >/data/local/tmp/bork-helper.log 2>&1 </dev/null &");
            for (int i = 0; i < 20 && !Link.isUp(); i++) Thread.sleep(300);
            if (Link.isUp()) return Result.STARTED;
            Log.w("BORK", "Helper said: " + adb.run("cat /data/local/tmp/bork-helper.log"));
            return Result.FAILED;
        } catch (AdbShell.NotPaired e) {
            Log.i("BORK", "Not paired", e);
            Monitor.prefs(context).edit().putBoolean("paired", false).apply();
            return Result.NOT_PAIRED;
        } catch (Exception e) {
            Log.w("BORK", "Could not start the helper", e);
            return Result.FAILED;
        }
    }

    /** Calls back once Android shows a pairing code, for as long as that screen stays open. */
    void awaitPairing(IntConsumer found) {
        stopAwaiting();
        pairingSearch = new Search(PAIR, 5 * 60 * 1000, port -> {
            if (port > 0) found.accept(port);
        });
    }

    void stopAwaiting() {
        if (pairingSearch != null) pairingSearch.stop();
        pairingSearch = null;
    }

    void pair(int port, String code, Consumer<Result> done) {
        WORK.execute(() -> {
            try {
                AdbPairing.pair(port, code, key());
                Monitor.prefs(context).edit().putBoolean("paired", true).apply();
                MAIN.post(() -> start(done));
            } catch (AdbPairing.WrongCode e) {
                report(done, Result.WRONG_CODE);
            } catch (Exception e) {
                Log.w("BORK", "Pairing failed", e);
                report(done, Result.FAILED);
            }
        });
    }

    private AdbKey key() throws Exception { return new AdbKey(new File(context.getNoBackupFilesDir(), "adb_key")); }

    private static void report(Consumer<Result> done, Result r) {
        Log.i("BORK", "Helper start: " + r);
        MAIN.post(() -> done.accept(r));
    }

    /** Looks for one of adb's services on this phone, ignoring other phones on the same Wi-Fi. */
    private final class Search implements NsdManager.DiscoveryListener {
        private final NsdManager nsd = context.getSystemService(NsdManager.class);
        private final IntConsumer found;
        private boolean finished;

        Search(String type, long timeout, IntConsumer found) {
            this.found = found;
            nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, this);
            MAIN.postDelayed(() -> finish(-1), timeout);
        }

        private void finish(int port) {
            MAIN.post(() -> {
                if (finished) return;
                stop();
                found.accept(port);
            });
        }

        void stop() {
            if (finished) return;
            finished = true;
            try {
                nsd.stopServiceDiscovery(this);
            } catch (IllegalArgumentException ignored) {
                // It never started.
            }
        }

        @SuppressWarnings("deprecation")
        @Override public void onServiceFound(NsdServiceInfo s) {
            nsd.resolveService(s, new NsdManager.ResolveListener() {
                @Override public void onResolveFailed(NsdServiceInfo i, int error) {
                    Log.i("BORK", "Resolve failed: " + error);
                }
                @Override public void onServiceResolved(NsdServiceInfo i) {
                    if (isThisPhone(i.getHost())) finish(i.getPort());
                }
            });
        }

        @Override public void onStartDiscoveryFailed(String t, int error) { finish(-1); }
        @Override public void onStopDiscoveryFailed(String t, int error) {}
        @Override public void onDiscoveryStarted(String t) {}
        @Override public void onDiscoveryStopped(String t) {}
        @Override public void onServiceLost(NsdServiceInfo s) {}
    }

    private static boolean isThisPhone(InetAddress a) {
        try {
            return a != null && (a.isLoopbackAddress() || NetworkInterface.getByInetAddress(a) != null);
        } catch (java.net.SocketException e) {
            return false;
        }
    }
}
