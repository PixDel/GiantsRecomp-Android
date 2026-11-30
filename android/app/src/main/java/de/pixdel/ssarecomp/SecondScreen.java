package de.pixdel.ssarecomp;

import android.app.Presentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.TypedValue;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The portal on a second screen (the Ayn Thor's lower one): the game's Skylanders as pictures; a tap
 * puts that one on the portal for player 1, as the portal menu's quick swap does, and the one on
 * the portal now is framed. The list and the pictures come from the game (the portal menu's picture
 * cache, skylanders-portal portal_menu.cpp "Second screen"), once it has made them.
 *
 * The window never takes the focus (FLAG_NOT_FOCUSABLE): a controller keeps playing the game on the
 * main screen while the second one is tapped. Off with second_screen_portal = false.
 */
final class SecondScreen {
    private static final String TAG = "GiantsRecomp";

    private static native String nativeSecondScreenFigures();
    private static native String nativeSecondScreenOnPortal();
    private static native void nativeSwapToFigure(int id, int variant);
    private static native int[] nativeFigurePicture(int id, int variant);

    private static final class Figure {
        int id, variant;
        String game, name, key;
        Bitmap picture;
    }

    private final SSAActivity activity;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final DisplayManager displays;
    private Presentation presentation;
    private final List<Figure> figures = new ArrayList<>();
    private final Set<String> onPortal = new HashSet<>();
    private Adapter adapter;
    private TextView status;
    private boolean running;

    private final DisplayManager.DisplayListener listener = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int id) { if (running) show(); }
        @Override public void onDisplayRemoved(int id) {
            if (presentation != null && presentation.getDisplay().getDisplayId() == id) dismiss();
        }
        @Override public void onDisplayChanged(int id) {}
    };

    SecondScreen(SSAActivity activity) {
        this.activity = activity;
        this.displays = (DisplayManager) activity.getSystemService(Context.DISPLAY_SERVICE);
    }

    void start() {
        if (running || displays == null) return;
        running = true;
        displays.registerDisplayListener(listener, handler);
        show();
        handler.postDelayed(poll, 1000);
    }

    void stop() {
        if (!running) return;
        running = false;
        handler.removeCallbacks(poll);
        if (displays != null) displays.unregisterDisplayListener(listener);
        dismiss();
    }

    private Display secondDisplay() {
        Display[] list = displays.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION);
        if (list.length > 0) return list[0];
        int main = activity.getWindowManager().getDefaultDisplay().getDisplayId();
        for (Display d : displays.getDisplays()) {
            if (d.getDisplayId() != main && d.isValid()) return d;
        }
        return null;
    }

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                activity.getResources().getDisplayMetrics());
    }

    private void show() {
        if (presentation != null) return;
        Display display = secondDisplay();
        if (display == null) return;
        try {
            presentation = new Presentation(activity, display);
            presentation.getWindow().addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            presentation.setCancelable(false);
            LinearLayout root = new LinearLayout(presentation.getContext());
            root.setOrientation(LinearLayout.VERTICAL);
            root.setBackgroundColor(Color.rgb(10, 16, 40));
            status = new TextView(presentation.getContext());
            status.setTextColor(Color.rgb(255, 214, 90));
            status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
            status.setPadding(dp(12), dp(8), dp(12), dp(4));
            status.setText(activity.getString(R.string.second_screen_waiting));
            root.addView(status);
            GridView grid = new GridView(presentation.getContext());
            grid.setNumColumns(GridView.AUTO_FIT);
            grid.setColumnWidth(dp(96));
            grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
            grid.setVerticalSpacing(dp(6));
            grid.setHorizontalSpacing(dp(6));
            grid.setPadding(dp(8), dp(4), dp(8), dp(8));
            adapter = new Adapter(presentation.getContext());
            grid.setAdapter(adapter);
            grid.setOnItemClickListener((parent, view, position, id) -> {
                Figure f = figures.get(position);
                Log.i(TAG, "second screen: " + f.name);
                try {
                    nativeSwapToFigure(f.id, f.variant);
                } catch (UnsatisfiedLinkError e) {
                    Log.w(TAG, "second screen: the game isn't loaded yet");
                }
            });
            root.addView(grid, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            presentation.setContentView(root);
            presentation.show();
            Log.i(TAG, "second screen: portal on display " + display.getDisplayId() + " (" + display.getName() + ")");
        } catch (RuntimeException e) {
            Log.w(TAG, "second screen: could not show the portal", e);
            presentation = null;
        }
    }

    private void dismiss() {
        if (presentation == null) return;
        try {
            presentation.dismiss();
        } catch (RuntimeException ignored) {
        }
        presentation = null;
        adapter = null;
        status = null;
    }

    // Every second: the list once the game has its pictures, and what is on the portal now.
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (!running) return;
            try {
                if (figures.isEmpty()) loadFigures();
                else loadPictures();
                Set<String> now = new HashSet<>();
                for (String key : nativeSecondScreenOnPortal().trim().split(" ")) {
                    if (!key.isEmpty()) now.add(key);
                }
                if (!now.equals(onPortal)) {
                    onPortal.clear();
                    onPortal.addAll(now);
                    if (adapter != null) adapter.notifyDataSetChanged();
                }
            } catch (UnsatisfiedLinkError ignored) {
                // libmain not loaded yet
            }
            handler.postDelayed(this, 1000);
        }
    };

    private void loadFigures() {
        String text = nativeSecondScreenFigures();
        List<Figure> list = new ArrayList<>();
        for (String line : text.split("\n")) {
            String[] parts = line.split("\t");
            if (parts.length < 4) continue;
            Figure f = new Figure();
            try {
                f.id = Integer.parseInt(parts[0]);
                f.variant = Integer.parseInt(parts[1]);
            } catch (NumberFormatException e) {
                continue;
            }
            f.game = parts[2];
            f.name = parts[3];
            f.key = f.id + "-" + f.variant;
            list.add(f);
        }
        if (list.isEmpty()) return;
        figures.addAll(list);
        if (status != null) status.setText(activity.getString(R.string.second_screen_title));
        if (adapter != null) adapter.notifyDataSetChanged();
        Log.i(TAG, "second screen: " + list.size() + " Skylanders");
    }

    // The pictures from the game, a few each second until all are there (the game loads them in the background).
    private void loadPictures() {
        int asked = 0;
        boolean changed = false;
        for (Figure f : figures) {
            if (f.picture != null) continue;
            if (++asked > 6) break;
            int[] data = nativeFigurePicture(f.id, f.variant);
            if (data == null || data.length < 2) continue;
            int w = data[0], h = data[1];
            if (w <= 0 || h <= 0 || data.length < 2 + w * h) continue;
            Bitmap full = Bitmap.createBitmap(data, 2, w, w, h, Bitmap.Config.ARGB_8888);
            int size = dp(84);
            f.picture = w > size * 2 ? Bitmap.createScaledBitmap(full, size * 2, size * 2 * h / w, true) : full;
            changed = true;
        }
        if (changed && adapter != null) adapter.notifyDataSetChanged();
    }

    private final class Adapter extends BaseAdapter {
        private final Context context;

        Adapter(Context context) { this.context = context; }

        @Override public int getCount() { return figures.size(); }
        @Override public Object getItem(int position) { return figures.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override public View getView(int position, View convert, ViewGroup parent) {
            LinearLayout cell = convert instanceof LinearLayout ? (LinearLayout) convert : null;
            ImageView image;
            TextView name;
            if (cell == null) {
                cell = new LinearLayout(context);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(Gravity.CENTER_HORIZONTAL);
                cell.setPadding(dp(4), dp(4), dp(4), dp(4));
                image = new ImageView(context);
                image.setScaleType(ImageView.ScaleType.FIT_CENTER);
                cell.addView(image, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(84)));
                name = new TextView(context);
                name.setTextColor(Color.WHITE);
                name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                name.setGravity(Gravity.CENTER);
                name.setMaxLines(2);
                cell.addView(name);
            } else {
                image = (ImageView) cell.getChildAt(0);
                name = (TextView) cell.getChildAt(1);
            }
            Figure f = figures.get(position);
            image.setImageBitmap(f.picture);
            name.setText(f.name);
            GradientDrawable frame = new GradientDrawable();
            frame.setCornerRadius(dp(10));
            boolean on = onPortal.contains(f.key);
            frame.setColor(on ? Color.rgb(70, 60, 20) : Color.rgb(24, 32, 70));
            frame.setStroke(dp(on ? 3 : 1), on ? Color.rgb(255, 214, 90) : Color.rgb(60, 80, 140));
            cell.setBackground(frame);
            return cell;
        }
    }
}
