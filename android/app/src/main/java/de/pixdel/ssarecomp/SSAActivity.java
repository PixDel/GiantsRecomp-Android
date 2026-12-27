package de.pixdel.ssarecomp;

import android.util.Log;

import org.libsdl.app.SDLActivity;

import java.io.File;
import java.util.ArrayList;

/**
 * Starts the recompiled game (libmain.so) through SDL. The game's files live in the app's own
 * external folder, which needs no storage permission and which adb can fill:
 *   Android/data/de.pixdel.giantsrecomp/files/rom       the extracted disc (rom/default.xex)
 *   Android/data/de.pixdel.giantsrecomp/files/userdata  saves, figures and settings
 */
public class SSAActivity extends SDLActivity {
    /**
     * Always landscape, never turned (the owner's wish, 2026-11-29). SDL would ask for the sensor's
     * landscape from its window; the manifest's fixed landscape stays instead.
     */
    @Override
    public void setOrientationBis(int w, int h, boolean resizable, String hint) {
        setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
    }

    private static final String TAG = "GiantsRecomp";

    @Override
    protected void onCreate(android.os.Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        preferDisplayRate(displayRate());
        if (secondScreenWanted()) secondScreen = new SecondScreen(this);
        // The on-screen controls, drawn by Android over the game's surface (TouchOverlayView).
        if (mLayout != null) {
            mLayout.addView(new TouchOverlayView(this), new android.view.ViewGroup.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT));
        }
    }

    // The portal on a second screen (the Ayn Thor's lower one), SecondScreen.java.
    private SecondScreen secondScreen;

    @Override
    protected void onResume() {
        super.onResume();
        if (secondScreen != null) secondScreen.start();
    }

    @Override
    protected void onPause() {
        if (secondScreen != null) secondScreen.stop();
        super.onPause();
    }

    /** second_screen_portal = false in giantsrecomp.toml (or the test arguments) turns it off. */
    private boolean secondScreenWanted() {
        java.util.regex.Pattern off = java.util.regex.Pattern.compile("second_screen_portal[ \\t]*=[ \\t]*false");
        String extra = getIntent() != null ? getIntent().getStringExtra("args") : null;
        if (extra != null && off.matcher(extra.replace("--", "")).find()) return false;
        File toml = new File(getExternalFilesDir(null), "giantsrecomp.toml");
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader(toml))) {
            for (String line; (line = r.readLine()) != null; ) {
                if (off.matcher(line).find()) return false;
            }
        } catch (java.io.IOException ignored) {
        }
        return true;
    }

    /**
     * The display rate to ask for: android_display_rate (the same setting the native presenter
     * reads) from the test arguments or giantsrecomp.toml; 60 when it is not set, 0 = the system's.
     */
    private int displayRate() {
        java.util.regex.Pattern arg = java.util.regex.Pattern.compile("--android_display_rate=(\\d+)");
        String extra = getIntent() != null ? getIntent().getStringExtra("args") : null;
        if (extra != null) {
            java.util.regex.Matcher m = arg.matcher(extra);
            if (m.find()) return Integer.parseInt(m.group(1));
        }
        File toml = new File(getExternalFilesDir(null), "giantsrecomp.toml");
        java.util.regex.Pattern line =
                java.util.regex.Pattern.compile("^\\s*android_display_rate\\s*=\\s*(\\d+)");
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader(toml))) {
            for (String l; (l = r.readLine()) != null; ) {
                java.util.regex.Matcher m = line.matcher(l);
                if (m.find()) return Integer.parseInt(m.group(1));
            }
        } catch (Throwable ignored) {
        }
        return 60;
    }

    /**
     * Asks for the display mode of the given rate (60 by default): the game runs at up to 60 (30
     * on most tablets) and paces evenly only on a rate its frames divide (a 30 FPS frame is 4.8
     * refreshes at 144 Hz), and frame generation shows its frame and the real one on consecutive
     * refreshes. 120 Hz shows a frame that missed a 60 Hz refresh 8 ms later instead of 16.
     * Many tablets fix 120 Hz by policy; a window's preferred mode still wins there.
     */
    private void preferDisplayRate(int rate) {
        if (rate <= 0) return;
        try {
            android.view.Display display = getWindowManager().getDefaultDisplay();
            android.view.Display.Mode current = display.getMode();
            android.view.Display.Mode best = null;
            for (android.view.Display.Mode mode : display.getSupportedModes()) {
                if (mode.getPhysicalWidth() != current.getPhysicalWidth()
                        || mode.getPhysicalHeight() != current.getPhysicalHeight()) {
                    continue;
                }
                if (Math.abs(mode.getRefreshRate() - rate) < 1.0f) {
                    best = mode;
                }
            }
            if (best != null) {
                android.view.WindowManager.LayoutParams params = getWindow().getAttributes();
                params.preferredDisplayModeId = best.getModeId();
                getWindow().setAttributes(params);
                Log.i(TAG, "display mode " + best.getModeId() + " (" + best.getRefreshRate() + " Hz) asked");
            } else {
                Log.i(TAG, "no " + rate + " Hz display mode");
            }
        } catch (Throwable t) {
            Log.w(TAG, "no " + rate + " Hz display mode: " + t);
        }
    }

    @Override
    protected String[] getLibraries() {
        return new String[] { "c++_shared", "SDL3", "main" };
    }

    @Override
    protected String[] getArguments() {
        File base = getExternalFilesDir(null);
        File rom = GameStorage.rom(this);  // the device or the microSD card
        File userData = new File(base, "userdata");
        userData.mkdirs();

        ArrayList<String> args = new ArrayList<>();
        args.add("--game_data_root=" + rom.getAbsolutePath());
        args.add("--user_data_root=" + userData.getAbsolutePath());
        args.add("--config_file=" + new File(base, "giantsrecomp.toml").getAbsolutePath());
        // No gpu_backend here: the settings file chooses the renderer (Standard or New Vulkan), both run on Vulkan.
        // The Vulkan drivers the player can choose from in the settings menu (vulkan_driver_choice):
        // Qualcomm's own driver draws the 3D scene as one flat colour, so the app brings Mesa
        // Turnip (MIT; tools/android/build.ps1), for Adreno GPUs only; a driver the player
        // imported on the setup screen lives in files/drivers/.
        File bundled = new File(getApplicationInfo().nativeLibraryDir, "libvulkan_turnip.so");
        if (bundled.isFile() && isAdreno() && android.os.Build.VERSION.SDK_INT >= 30) {
            args.add("--vulkan_driver_bundled=" + bundled.getAbsolutePath());
        }
        File custom = SetupActivity.importedDriver(base);
        if (custom != null) args.add("--vulkan_driver_custom=" + custom.getAbsolutePath());

        // Extra arguments for test runs: adb shell am start ... --es args "--a=1 --b=2"
        String extra = getIntent() != null ? getIntent().getStringExtra("args") : null;
        if (extra != null && !extra.trim().isEmpty()) {
            for (String a : extra.trim().split("[ \\t]+")) args.add(a);
        }
        Log.i(TAG, "arguments: " + args);
        return args.toArray(new String[0]);
    }

    /**
     * Called by the game (settings menu "Spiel beenden", any thread): closes the app, also out of
     * the recent apps, and ends the process (the game keeps nothing unsaved at that point).
     */
    public void quitGame() {
        Log.i(TAG, "quitting");
        runOnUiThread(() -> {
            finishAndRemoveTask();
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                    () -> android.os.Process.killProcess(android.os.Process.myPid()), 300);
        });
    }

    private static native void nativeBackPressed();

    // The window's surface (rexglue window_sdl.cpp): the presenter lets go of it before Android
    // destroys it (app in the background, device closed) and attaches to the new one, which SDL
    // alone did not do: the picture stayed black after coming back.
    private static native void nativeSurfaceDestroyed();
    private static native void nativeSurfaceCreated();

    private static final class SSASurface extends org.libsdl.app.SDLSurface {
        SSASurface(android.content.Context context) {
            super(context);
        }

        @Override
        public void surfaceCreated(android.view.SurfaceHolder holder) {
            super.surfaceCreated(holder);
            try {
                nativeSurfaceCreated();
            } catch (UnsatisfiedLinkError e) {
                Log.w(TAG, "nativeSurfaceCreated: " + e);
            }
        }

        @Override
        public void surfaceDestroyed(android.view.SurfaceHolder holder) {
            try {
                nativeSurfaceDestroyed();
            } catch (UnsatisfiedLinkError e) {
                Log.w(TAG, "nativeSurfaceDestroyed: " + e);
            }
            super.surfaceDestroyed(holder);
        }
    }

    @Override
    protected org.libsdl.app.SDLSurface createSDLSurface(android.content.Context context) {
        return new SSASurface(context);
    }

    /**
     * Android's Back (gesture or button): opens the settings menu, or closes the open one, instead
     * of leaving the game; from the menu, "Spiel beenden" closes it properly.
     */
    // SDL takes Back as a key (its surface consumes it), so onBackPressed never comes: caught here
    // first. A controller's own buttons (gamepad sources) stay SDL's.
    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        if (event.getKeyCode() == android.view.KeyEvent.KEYCODE_BACK) {
            int source = event.getSource();
            boolean pad = (source & android.view.InputDevice.SOURCE_GAMEPAD) == android.view.InputDevice.SOURCE_GAMEPAD
                    || (source & android.view.InputDevice.SOURCE_JOYSTICK) == android.view.InputDevice.SOURCE_JOYSTICK;
            if (!pad) {
                if (event.getAction() == android.view.KeyEvent.ACTION_UP && !event.isCanceled()) {
                    onBackPressed();
                }
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public void onBackPressed() {
        try {
            nativeBackPressed();
        } catch (UnsatisfiedLinkError e) {
            super.onBackPressed();  // the game's library isn't loaded (yet)
        }
    }

    /** Qualcomm SoC (Adreno GPU), the only GPUs Turnip drives. */
    private static boolean isAdreno() {
        String soc = android.os.Build.VERSION.SDK_INT >= 31 ? android.os.Build.SOC_MANUFACTURER : "";
        String hw = android.os.Build.HARDWARE + " " + android.os.Build.BOARD;
        return soc.equalsIgnoreCase("QTI") || soc.toLowerCase(java.util.Locale.ROOT).contains("qualcomm")
                || hw.toLowerCase(java.util.Locale.ROOT).matches(".*(qcom|qualcomm|sm\\d|kalama|pineapple|sun|taro|lahaina).*");
    }

    /**
     * Called by the game (settings menu, any thread): starts the game again, for settings that
     * apply only at start-up. A helper in its own process (RestartActivity) waits for this process
     * to end and then opens the game, with the same test arguments if there were any.
     */
    public void restartGame() {
        android.content.Intent intent = new android.content.Intent(this, RestartActivity.class);
        intent.putExtra(RestartActivity.EXTRA_PID, android.os.Process.myPid());
        String extra = getIntent() != null ? getIntent().getStringExtra("args") : null;
        if (extra != null) intent.putExtra("args", extra);
        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(intent);
        Log.i(TAG, "restarting");
        android.os.Process.killProcess(android.os.Process.myPid());
    }
}
