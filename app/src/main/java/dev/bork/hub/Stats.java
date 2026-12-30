package dev.bork.hub;

import android.os.Bundle;
import android.os.SystemClock;
import android.system.Os;
import android.system.OsConstants;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads what an ordinary app may not: clocks, chip temperature and frame times. Runs in {@link Helper},
 * and only while someone is looking.
 */
final class Stats {
    private static final long IDLE_MS = 4000;
    private static final String LEVELS = "/data/local/tmp/bork-gpu-levels";
    private static final String TRACING = "/sys/kernel/tracing/";
    private static final String[] EVENTS = {"kgsl/kgsl_pwrlevel", "kgsl/kgsl_buslevel", "kgsl/kgsl_pwrstats", "power/gpu_frequency"};
    private static final Pattern TEMPERATURE = Pattern.compile("mValue=([0-9.]+), mType=([01]),");

    private final FrameTimes frames = new FrameTimes();
    private volatile String game;
    private volatile long wantedAt, detailsWantedAt = -IDLE_MS;
    private boolean running, followingGpu;
    private Bundle latest = new Bundle();
    private List<String> layers = new ArrayList<>();
    private String layer;
    private long[] cpuBefore;

    private volatile long gpuHz;
    private long gpuBusy, gpuTotal;
    private final Map<Integer, Long> gpuLevels = new HashMap<>();

    /** The app whose frames count. */
    void watch(String packageName) { game = packageName; }

    /** Only the frame rate takes little work, so a counter can stay on while a game runs. */
    synchronized Bundle read(boolean everything) {
        wantedAt = SystemClock.elapsedRealtime();
        if (everything) detailsWantedAt = wantedAt;
        if (!running) {
            running = true;
            latest = new Bundle();
            new Thread(this::run, "stats").start();
        }
        // It may still be finishing the last time, and has to switch tracing off before it starts again.
        if (everything && !followingGpu) {
            followingGpu = true;
            new Thread(this::followGpu, "gpu").start();
        }
        return latest;
    }

    private boolean wanted() { return SystemClock.elapsedRealtime() - wantedAt < IDLE_MS; }

    private boolean detailsWanted() { return SystemClock.elapsedRealtime() - detailsWantedAt < IDLE_MS; }

    private void run() {
        String counted = null;
        cpuBefore = null;
        long looked = 0, published = 0;
        while (true) {
            synchronized (this) {
                if (!wanted()) {
                    running = false;
                    return;
                }
            }
            long time = SystemClock.elapsedRealtime();
            String now = game;
            if (now == null || !now.equals(counted)) {
                frames.clear();
                layers.clear();
                layer = null;
                counted = now;
            }
            try {
                boolean look = time - looked >= 1500;
                if (look) looked = time;
                if (now != null) readFrames(now, look);
            } catch (Exception e) {
                layer = null;
            }
            if (time - published >= 900) {
                published = time;
                publish(now);
            }
            // Android keeps 63 frames: half a second at 120 Hz, but only a third of one at 200 Hz.
            SystemClock.sleep(frames.fps(System.nanoTime()) > 110 ? 130 : 300);
        }
    }

    private void publish(String app) {
        Bundle b = new Bundle();
        if (detailsWanted()) {
            readCpu(b);
            if (gpuHz > 0) b.putLong("gpu", gpuHz);
            synchronized (gpuLevels) {
                if (gpuTotal > 0) b.putInt("gpuLoad", (int) Math.min(100, 100 * gpuBusy / gpuTotal));
                gpuBusy = gpuTotal = 0;
            }
            readTemperatures(b);
        } else {
            cpuBefore = null;
        }
        float fps = frames.fps(System.nanoTime());
        if (app != null && fps >= 0) {
            b.putString("game", app);
            b.putFloat("fps", fps);
            float low = frames.onePercentLow();
            if (low >= 0) b.putFloat("low", low);
        }
        synchronized (this) {
            latest = b;
        }
    }

    private void readCpu(Bundle b) {
        long fastest = 0, most = 0;
        for (int i = 0; ; i++) {
            String dir = "/sys/devices/system/cpu/cpu" + i;
            if (!new File(dir).exists()) break;
            fastest = Math.max(fastest, number(dir + "/cpufreq/scaling_cur_freq"));
            most = Math.max(most, number(dir + "/cpufreq/cpuinfo_max_freq"));
        }
        if (fastest > 0) b.putLong("cpu", fastest * 1000);
        if (most > 0) b.putLong("cpuMax", most * 1000);
        try {
            String[] f = line("/proc/stat").trim().split("\\s+");
            long total = 0;
            for (int i = 1; i <= 8; i++) total += Long.parseLong(f[i]);
            long idle = Long.parseLong(f[4]) + Long.parseLong(f[5]);
            if (cpuBefore != null && total > cpuBefore[0]) {
                b.putInt("cpuLoad", (int) (100 - 100 * (idle - cpuBefore[1]) / (total - cpuBefore[0])));
            }
            cpuBefore = new long[] {total, idle};
        } catch (IOException | RuntimeException e) {
            cpuBefore = null;
        }
    }

    private static void readTemperatures(Bundle b) {
        try {
            String s = Helper.dump("thermalservice");
            // The cached ones above this can be hours old.
            int at = s.indexOf("Current temperatures from HAL"), end = s.indexOf("Current cooling", Math.max(0, at));
            Matcher m = TEMPERATURE.matcher(s.substring(Math.max(0, at), end < 0 ? s.length() : end));
            float[] hottest = new float[2];
            while (m.find()) {
                int type = m.group(2).charAt(0) - '0';
                hottest[type] = Math.max(hottest[type], Float.parseFloat(m.group(1)));
            }
            if (hottest[0] > 0) b.putFloat("cpuTemp", hottest[0]);
            if (hottest[1] > 0) b.putFloat("gpuTemp", hottest[1]);
        } catch (Exception e) {
            // Shown as unknown.
        }
    }

    /** A game may have several layers. The one that is drawing the most is the picture. */
    private void readFrames(String app, boolean look) throws Exception {
        if (look || layer == null) {
            layers.clear();
            for (String l : Helper.dump("SurfaceFlinger", "--list").split("\n")) {
                Matcher m = Pattern.compile("^(?:RequestedLayerState\\{)?(.*#\\d+)").matcher(l);
                if (l.contains(app + "/") && !l.contains("ActivityRecord") && !l.contains("Bounds for")
                        && !l.contains("Background for") && m.find()) layers.add(m.group(1));
            }
            long since = System.nanoTime() - FrameTimes.SECOND;
            String best = null;
            int most = 0;
            for (String l : layers) {
                int count = 0;
                for (long t : shown(l)) if (t > since) count++;
                if (count > most) {
                    most = count;
                    best = l;
                }
            }
            if (best != null && !best.equals(layer)) frames.clear();
            if (best != null) layer = best;
        }
        if (layer != null) frames.add(shown(layer));
    }

    /** When the layer's latest frames reached the screen, oldest first. */
    private static long[] shown(String layer) throws Exception {
        String[] lines = Helper.dump("SurfaceFlinger", "--latency", layer).split("\n");
        long[] out = new long[lines.length];
        int n = 0;
        for (int i = 1; i < lines.length; i++) {
            String[] f = lines[i].trim().split("\\s+");
            if (f.length != 3) continue;
            long t = Long.parseLong(f[1]);
            // 0 is an empty place, and the largest number is a frame still on its way.
            if (t > 0 && t < Long.MAX_VALUE) out[n++] = t;
        }
        return java.util.Arrays.copyOf(out, n);
    }

    /**
     * This phone hides the file with the GPU's clock, but the kernel reports it in trace events. While
     * tracing is on, programs all over the phone write notes too, thousands a second. Following them all
     * kept a whole processor core busy and heated the phone, so this only listens briefly, once a second.
     */
    private void followGpu() {
        String before = "0";
        try {
            before = line(TRACING + "tracing_on").trim();
            // Someone else is recording. Leave their trace alone.
            if (before.equals("1")) {
                while (detailsWanted()) SystemClock.sleep(1000);
                return;
            }
            for (String e : EVENTS) put(TRACING + "events/" + e + "/enable", "1");
            loadLevels();
            gpuHz = 0;
            for (int turn = 0; detailsWanted(); turn++) {
                put(TRACING + "tracing_on", "1");
                // Listen longer until the clock is known, but not for ever.
                SystemClock.sleep(gpuHz == 0 && turn < 20 ? 250 : 60);
                put(TRACING + "tracing_on", "0");
                for (String l : traced().split("\n")) {
                    if (l.contains("kgsl_") || l.contains("gpu_frequency: ")) gpuEvent(l);
                }
                SystemClock.sleep(940);
            }
        } catch (IOException | android.system.ErrnoException e) {
            System.out.println("No GPU clock: " + e);
        } finally {
            if (!before.equals("1")) stopTracing("0");
            synchronized (this) {
                followingGpu = false;
            }
        }
    }

    /** What the kernel noted since the last time. An ordinary read would wait for more. */
    private static String traced() throws IOException, android.system.ErrnoException {
        java.io.FileDescriptor pipe = Os.open(TRACING + "trace_pipe", OsConstants.O_RDONLY | OsConstants.O_NONBLOCK, 0);
        java.io.ByteArrayOutputStream text = new java.io.ByteArrayOutputStream();
        try {
            byte[] part = new byte[65536];
            long end = SystemClock.elapsedRealtime() + 300;
            int n;
            while (SystemClock.elapsedRealtime() < end && (n = Os.read(pipe, part, 0, part.length)) > 0) text.write(part, 0, n);
        } catch (android.system.ErrnoException e) {
            if (e.errno != OsConstants.EAGAIN) throw e;
        } finally {
            Os.close(pipe);
        }
        return text.toString();
    }

    private void gpuEvent(String l) {
        if (l.contains("kgsl_pwrlevel: ")) {
            long hz = field(l, " freq=");
            if (hz <= 0) return;
            gpuHz = hz;
            learn((int) field(l, " pwrlevel="), hz);
            long old = field(l, " prev_freq=");
            if (old > 0) learn((int) field(l, " prev_pwrlevel="), old);
        } else if (l.contains("kgsl_buslevel: ")) {
            // Says only the level, so it helps once that level's clock is known.
            Long hz = gpuLevels.get((int) field(l, " pwrlevel="));
            if (hz != null) gpuHz = hz;
        } else if (l.contains("kgsl_pwrstats: ")) {
            synchronized (gpuLevels) {
                gpuTotal += Math.max(0, field(l, " total="));
                gpuBusy += Math.max(0, field(l, " busy="));
            }
        } else if (l.contains("gpu_frequency: ")) {
            long khz = field(l, " state=");
            if (khz > 0) gpuHz = khz * 1000;
        }
    }

    /**
     * The kernel names a level's clock only when the GPU changes to it, and otherwise just the level. The
     * clocks never change, so they are kept for the next time.
     */
    private void learn(int level, long hz) {
        if (level < 0 || Long.valueOf(hz).equals(gpuLevels.put(level, hz))) return;
        StringBuilder s = new StringBuilder();
        for (Map.Entry<Integer, Long> e : gpuLevels.entrySet()) s.append(e.getKey()).append(' ').append(e.getValue()).append(';');
        put(LEVELS, s.toString());
    }

    private void loadLevels() {
        if (!gpuLevels.isEmpty()) return;
        try {
            for (String e : line(LEVELS).split(";")) {
                String[] f = e.split(" ");
                if (f.length == 2) gpuLevels.put(Integer.parseInt(f[0]), Long.parseLong(f[1]));
            }
        } catch (IOException | NumberFormatException e) {
            // Nothing learned yet.
        }
    }

    private static long field(String l, String name) {
        int at = l.indexOf(name);
        if (at < 0) return -1;
        int end = at += name.length();
        while (end < l.length() && Character.isDigit(l.charAt(end))) end++;
        return end == at ? -1 : Long.parseLong(l.substring(at, end));
    }

    static void stopTracing(String tracingOn) {
        put(TRACING + "tracing_on", tracingOn);
        for (String e : EVENTS) put(TRACING + "events/" + e + "/enable", "0");
    }

    private static void put(String file, String value) {
        try (FileWriter w = new FileWriter(file)) {
            w.write(value);
        } catch (IOException e) {
            // Another chip doesn't have this event.
        }
    }

    private static String line(String file) throws IOException {
        try (BufferedReader r = new BufferedReader(new FileReader(file))) {
            String s = r.readLine();
            return s == null ? "" : s;
        }
    }

    private static long number(String file) {
        try {
            return Long.parseLong(line(file).trim());
        } catch (IOException | NumberFormatException e) {
            return 0;
        }
    }
}
