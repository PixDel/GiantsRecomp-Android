package de.pixdel.ssarecomp;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Environment;

import java.io.File;

/**
 * Where the game's files (rom/, the extracted disc) live: the app's own folder on the device's storage, or the app's
 * own folder on a microSD card (Android/data/<app>/files on the card, no permission needed; removed with the app).
 * The setup screen chooses; the game starts from whichever of the two has rom/default.xex, the chosen one first, so
 * files moved there by hand are found too. Saves, settings and figures stay on the device's storage.
 */
final class GameStorage {
    private static final String PREFS = "storage";
    private static final String KEY = "location";
    static final String INTERNAL = "internal";
    static final String SD = "sd";

    private GameStorage() {}

    /** The app's folder on the first mounted removable card, or null. */
    static File sdBase(Context c) {
        File[] dirs = c.getExternalFilesDirs(null);
        for (int i = 1; i < dirs.length; ++i) {
            File d = dirs[i];
            if (d != null && Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState(d))) return d;
        }
        return null;
    }

    static File internalBase(Context c) { return c.getExternalFilesDir(null); }

    static String chosen(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String v = p.getString(KEY, null);
        if (v != null) return v;
        // Not chosen yet: where the game already is, else the card when there is one (more room).
        if (installedIn(sdBase(c))) return SD;
        if (installedIn(internalBase(c))) return INTERNAL;
        return sdBase(c) != null ? SD : INTERNAL;
    }

    static void choose(Context c, String location) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, location).apply();
    }

    /** The folder new game files go to: the chosen one, the device's when the card is missing. */
    static File gameBase(Context c) {
        File sd = sdBase(c);
        return SD.equals(chosen(c)) && sd != null ? sd : internalBase(c);
    }

    private static boolean installedIn(File base) {
        return base != null && new File(new File(base, "rom"), "default.xex").isFile();
    }

    /** The game's files: the chosen place when they are there, else the other one, else where they would go. */
    static File rom(Context c) {
        File chosen = gameBase(c);
        if (installedIn(chosen)) return new File(chosen, "rom");
        File other = chosen.equals(internalBase(c)) ? sdBase(c) : internalBase(c);
        if (installedIn(other)) return new File(other, "rom");
        return new File(chosen, "rom");
    }
}
