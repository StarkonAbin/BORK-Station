package dev.bork.hub;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.zip.ZipFile;

/** Installed apps: pinned first, then games, then the rest. */
final class AppList {
    static final class App {
        ComponentName component;
        String label;
        boolean game, pinned, inLibrary;
    }

    static final String CHANGED = "libraryChanged";
    private static final String PINS = "pins", ADDED = "added", REMOVED = "removed";
    private static final String[] ENGINES = {"libunity.so", "libUE4.so", "libUnreal.so", "libgodot_android.so",
            "libcocos2dcpp.so", "libcocos2dlua.so", "libcocos2djs.so", "libgdx.so", "libyoyo.so", "liblove.so"};
    private static final ExecutorService LOADER = Executors.newSingleThreadExecutor();

    /** Only used on the loader's thread. */
    private static final java.util.Map<String, String> LABELS = new java.util.HashMap<>();

    private AppList() {}

    static void load(Context context, Consumer<List<App>> done) {
        Context c = context.getApplicationContext();
        LOADER.execute(() -> {
            int before = LABELS.size();
            List<App> apps = read(c);
            // The files stay open until the next collection, which can be minutes away.
            if (LABELS.size() - before > 40) Runtime.getRuntime().gc();
            new Handler(Looper.getMainLooper()).post(() -> done.accept(apps));
        });
    }

    @SuppressWarnings("deprecation")
    private static List<App> read(Context c) {
        PackageManager pm = c.getPackageManager();
        Set<String> pins = names(c, PINS), added = names(c, ADDED), removed = names(c, REMOVED);
        List<App> apps = new ArrayList<>();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        for (ResolveInfo r : pm.queryIntentActivities(launcher, 0)) {
            if (r.activityInfo.packageName.equals(c.getPackageName())) continue;
            ApplicationInfo info = r.activityInfo.applicationInfo;
            App a = new App();
            a.component = new ComponentName(r.activityInfo.packageName, r.activityInfo.name);
            a.label = label(r, pm);
            a.game = info.category == ApplicationInfo.CATEGORY_GAME
                    || (info.flags & ApplicationInfo.FLAG_IS_GAME) != 0 || hasGameEngine(c, info);
            String name = a.component.flattenToString();
            a.pinned = pins.contains(name);
            a.inLibrary = a.pinned || added.contains(name) || a.game && !removed.contains(name);
            apps.add(a);
        }
        sort(apps);
        return apps;
    }

    /** Reading a name opens the app's file, hundreds of megabytes for all of them. The path changes with every update. */
    private static String label(ResolveInfo r, PackageManager pm) {
        String key = r.activityInfo.name + "@" + r.activityInfo.applicationInfo.sourceDir + "@" + java.util.Locale.getDefault();
        String known = LABELS.get(key);
        if (known == null) LABELS.put(key, known = r.loadLabel(pm).toString().replace((char) 0xA0, (char) 32));
        return known;
    }

    /** Some games, such as Zenless Zone Zero, aren't labelled as games. The engine inside gives them away. */
    private static boolean hasGameEngine(Context c, ApplicationInfo info) {
        if ((info.flags & ApplicationInfo.FLAG_SYSTEM) != 0) return false;
        // Looking inside is slow, so remember the answer. The path changes with every update.
        SharedPreferences known = c.getSharedPreferences("engines", Context.MODE_PRIVATE);
        if (known.contains(info.sourceDir)) return known.getBoolean(info.sourceDir, false);
        List<String> files = new ArrayList<>();
        files.add(info.sourceDir);
        if (info.splitSourceDirs != null) files.addAll(Arrays.asList(info.splitSourceDirs));
        boolean found = false;
        for (String file : files) {
            try (ZipFile zip = new ZipFile(file)) {
                for (String engine : ENGINES) {
                    found |= zip.getEntry("lib/arm64-v8a/" + engine) != null
                            || zip.getEntry("lib/armeabi-v7a/" + engine) != null;
                }
            } catch (IOException ignored) {
                // Treat an unreadable app as not a game. Holding it still adds it.
            }
        }
        known.edit().putBoolean(info.sourceDir, found).apply();
        return found;
    }

    static void sort(List<App> apps) {
        apps.sort((a, b) -> {
            int byRank = rank(a) - rank(b);
            return byRank != 0 ? byRank : a.label.compareToIgnoreCase(b.label);
        });
    }

    private static int rank(App a) {
        return a.pinned ? 0 : a.inLibrary ? 1 : 2;
    }

    private static Set<String> names(Context c, String list) {
        return new HashSet<>(Monitor.prefs(c).getStringSet(list, new HashSet<>()));
    }

    /** Pinned apps come first in the library. Unpinning leaves an app in the library. */
    static void setPinned(Context c, App a, boolean pinned) {
        a.pinned = pinned;
        a.inLibrary = true;
        save(c, a);
    }

    static void setInLibrary(Context c, App a, boolean inLibrary) {
        a.inLibrary = inLibrary;
        a.pinned = false;
        save(c, a);
    }

    private static void save(Context c, App a) {
        SharedPreferences.Editor e = Monitor.prefs(c).edit();
        put(c, e, PINS, a, a.pinned);
        put(c, e, ADDED, a, a.inLibrary && !a.game);
        put(c, e, REMOVED, a, !a.inLibrary && a.game);
        // The monitor listens for this one, which changes every time.
        e.putLong(CHANGED, System.nanoTime()).apply();
    }

    private static void put(Context c, SharedPreferences.Editor e, String list, App a, boolean in) {
        Set<String> names = names(c, list);
        if (in) names.add(a.component.flattenToString());
        else names.remove(a.component.flattenToString());
        e.putStringSet(list, names);
    }

    /** What the monitor's game selector shows: every game that wasn't removed, and whatever was added. */
    static List<App> library(List<App> all) {
        List<App> out = new ArrayList<>();
        for (App a : all) if (a.inLibrary) out.add(a);
        return out;
    }

    interface Picked { void app(App a); }

    /** Rows of tiles under two headings: the game library, then everything else. */
    static final class Adapter extends BaseAdapter {
        private final Context context;
        private final int columns;
        private final Picked tap, hold;
        /** A heading, or a List of apps for one row. */
        private final List<Object> rows = new ArrayList<>();

        Adapter(Context context, int columns, Picked tap, Picked hold) {
            this.context = context;
            this.columns = columns;
            this.tap = tap;
            this.hold = hold;
        }

        void show(List<App> apps) {
            rows.clear();
            List<App> library = library(apps), others = new ArrayList<>(apps);
            others.removeAll(library);
            add("Game library", library);
            add("Other apps", others);
            notifyDataSetChanged();
        }

        private void add(String heading, List<App> apps) {
            if (apps.isEmpty()) return;
            rows.add(heading);
            for (int i = 0; i < apps.size(); i += columns) {
                rows.add(new ArrayList<>(apps.subList(i, Math.min(apps.size(), i + columns))));
            }
        }

        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int i) { return rows.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public int getViewTypeCount() { return 2; }
        @Override public int getItemViewType(int i) { return rows.get(i) instanceof String ? 0 : 1; }
        @Override public boolean areAllItemsEnabled() { return false; }
        @Override public boolean isEnabled(int i) { return false; }

        @SuppressWarnings("unchecked")
        @Override public View getView(int i, View old, ViewGroup parent) {
            if (getItemViewType(i) == 0) {
                TextView t = old != null ? (TextView) old : Ui.title(context, "", 19);
                t.setPadding(0, Ui.dp(context, 14), 0, Ui.dp(context, 12));
                t.setText((String) rows.get(i));
                return t;
            }
            LinearLayout row = (LinearLayout) old;
            if (row == null) {
                row = new LinearLayout(context);
                row.setPadding(0, 0, 0, Ui.dp(context, 10));
                for (int n = 0; n < columns; n++) {
                    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
                    if (n > 0) p.leftMargin = Ui.dp(context, 12);
                    row.addView(new AppTile(context, true), p);
                }
            }
            List<App> apps = (List<App>) rows.get(i);
            for (int n = 0; n < columns; n++) {
                AppTile tile = (AppTile) row.getChildAt(n);
                App a = n < apps.size() ? apps.get(n) : null;
                tile.show(a);
                tile.setOnClickListener(a == null ? null : v -> tap.app(a));
                tile.setOnLongClickListener(a == null ? null : v -> {
                    hold.app(a);
                    return true;
                });
            }
            return row;
        }
    }
}
