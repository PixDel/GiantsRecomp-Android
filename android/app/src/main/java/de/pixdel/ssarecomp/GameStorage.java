package de.pixdel.ssarecomp;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Environment;

import java.io.File;

/**
 * Where the game's files (rom/, the extracted disc) live: the app's own folder on the device's storage, or a microSD
 * card. On the card they go to skylanders-android/<game title>/rom, one folder for all the Skylanders games, when the
 * app may use all files (MANAGE_EXTERNAL_STORAGE, asked for on the setup screen; such files stay when the app is
 * removed); without that permission to the app's own folder on the card (Android/data/<app>/files, removed with the
 * app). The game starts from whichever place has rom/default.xex, the chosen one first. Saves, settings and figures
 * stay on the device's storage.
 */
final class GameStorage {
    private static final String PREFS = "storage";
    private static final String KEY = "location";
    static final String INTERNAL = "internal";
    static final String SD = "sd";
    /** The shared folder on the card, and each game's folder in it (game_folder in the strings). */
    static final String SHARED = "skylanders-android";

    private GameStorage() {}

    /** The app's folder on the first mounted removable card, or null. */
    static File sdAppBase(Context c) {
        File[] dirs = c.getExternalFilesDirs(null);
        for (int i = 1; i < dirs.length; ++i) {
            File d = dirs[i];
            if (d != null && Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState(d))) return d;
        }
        return null;
    }

    /** The card's root (/storage/XXXX-XXXX), from the app's folder on it. */
    static File sdRoot(Context c) {
        File app = sdAppBase(c);
        if (app == null) return null;
        String path = app.getAbsolutePath();
        int at = path.indexOf("/Android/data/");
        return at > 0 ? new File(path.substring(0, at)) : null;
    }

    /** The app may read and write anywhere on the storage (Android 11+: "All files access"). */
    static boolean allFiles() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager();
    }

    /** skylanders-android/<game title> on the card, or null without a card. */
    static File sdSharedBase(Context c) {
        File root = sdRoot(c);
        return root != null ? new File(new File(root, SHARED), c.getString(R.string.game_folder)) : null;
    }

    /** The folder on the card the game files go to: the shared one when allowed, else the app's own. */
    static File sdBase(Context c) {
        File shared = sdSharedBase(c);
        return shared != null && allFiles() ? shared : sdAppBase(c);
    }

    static File internalBase(Context c) { return c.getExternalFilesDir(null); }

    static String chosen(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String v = p.getString(KEY, null);
        if (v != null) return v;
        // Not chosen yet: where the game already is, else the card when there is one (more room).
        if (allFiles() && installedIn(sdSharedBase(c))) return SD;
        if (installedIn(sdAppBase(c))) return SD;
        if (installedIn(internalBase(c))) return INTERNAL;
        return sdAppBase(c) != null ? SD : INTERNAL;
    }

    static void choose(Context c, String location) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, location).apply();
    }

    /** The folder new game files go to: the chosen one, the device's when the card is missing. */
    static File gameBase(Context c) {
        File sd = sdBase(c);
        if (SD.equals(chosen(c)) && sd != null) {
            sd.mkdirs();
            return sd;
        }
        return internalBase(c);
    }

    private static boolean installedIn(File base) {
        return base != null && new File(new File(base, "rom"), "default.xex").isFile();
    }

    /** The game's files: the chosen place when they are there, else any other, else where they would go. */
    static File rom(Context c) {
        File chosen = gameBase(c);
        if (installedIn(chosen)) return new File(chosen, "rom");
        File[] others = {allFiles() ? sdSharedBase(c) : null, sdAppBase(c), internalBase(c)};
        for (File o : others) {
            if (installedIn(o)) return new File(o, "rom");
        }
        return new File(chosen, "rom");
    }
}
