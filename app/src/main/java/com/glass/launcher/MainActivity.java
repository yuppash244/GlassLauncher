package com.glass.launcher;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityOptions;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.AudioManager;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.hardware.camera2.CameraManager;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextClock;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class MainActivity extends Activity {
    private static final int REQUEST_CAMERA = 701;
    private static final int DOCK_LIMIT = 4;

    static class AppEntry {
        String name;
        String packageName;
        String activityName;
        Drawable icon;
    }

    private final List<AppEntry> allApps = new ArrayList<>();
    private final List<AppEntry> visibleApps = new ArrayList<>();

    private FrameLayout root;
    private LinearLayout dock;
    private LinearLayout controlPanel;
    private FrameLayout controlOverlay;
    private EditText search;
    private TextView batteryLabel;
    private BaseAdapter appAdapter;
    private boolean torchOn = false;
    private float downY;

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        configureSystemBars();
        buildInterface();
        loadApps();
        updateBattery();
    }

    private void configureSystemBars() {
        Window window = getWindow();
        window.setStatusBarColor(Color.rgb(10, 14, 35));
        window.setNavigationBarColor(Color.rgb(10, 14, 35));
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        if (Build.VERSION.SDK_INT >= 29) {
            window.setNavigationBarContrastEnforced(false);
            window.setStatusBarContrastEnforced(false);
        }
    }

    private void buildInterface() {
        root = new FrameLayout(this);
        GradientDrawable wallpaper = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[] {
                        Color.rgb(9, 18, 48),
                        Color.rgb(28, 39, 87),
                        Color.rgb(66, 43, 105),
                        Color.rgb(13, 83, 105)
                });
        root.setBackground(wallpaper);

        AmbientGlow glow = new AmbientGlow(this);
        root.addView(glow, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout home = new LinearLayout(this);
        home.setOrientation(LinearLayout.VERTICAL);
        home.setPadding(dp(18), dp(12), dp(18), dp(12));
        root.addView(home, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout topRow = new LinearLayout(this);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView brand = label("GLASS  /  LAUNCHER", 11, 0xFFD9E8FF, Typeface.BOLD);
        brand.setLetterSpacing(0.12f);
        topRow.addView(brand, new LinearLayout.LayoutParams(0, dp(34), 1));
        batteryLabel = pill("BATTERY  --%");
        topRow.addView(batteryLabel);
        home.addView(topRow);

        LinearLayout clockCard = vertical();
        clockCard.setPadding(dp(20), dp(15), dp(20), dp(17));
        clockCard.setBackground(glass(30, 40));
        clockCard.setElevation(dp(8));

        TextView greeting = label("GOOD TO SEE YOU", 10, 0xFFD5E1FF, Typeface.BOLD);
        greeting.setLetterSpacing(0.16f);
        greeting.setGravity(Gravity.CENTER);
        clockCard.addView(greeting);

        TextClock clock = new TextClock(this);
        clock.setFormat12Hour("h:mm");
        clock.setFormat24Hour("HH:mm");
        clock.setTextColor(Color.WHITE);
        clock.setTextSize(62);
        clock.setGravity(Gravity.CENTER);
        clock.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        clockCard.addView(clock, new LinearLayout.LayoutParams(-1, dp(82)));

        TextClock date = new TextClock(this);
        date.setFormat12Hour("EEEE  ·  d MMMM");
        date.setFormat24Hour("EEEE  ·  d MMMM");
        date.setTextColor(0xFFE0E9FF);
        date.setTextSize(13);
        date.setGravity(Gravity.CENTER);
        clockCard.addView(date);

        clockCard.setOnTouchListener((view, event) -> {
            if (event.getAction() == MotionEvent.ACTION_DOWN) {
                downY = event.getRawY();
                return true;
            }
            if (event.getAction() == MotionEvent.ACTION_UP) {
                float distance = event.getRawY() - downY;
                if (distance > dp(28)) showControlCenter();
                view.performClick();
                return true;
            }
            return true;
        });
        clockCard.setOnClickListener(v -> { });
        LinearLayout.LayoutParams clockParams = new LinearLayout.LayoutParams(-1, dp(158));
        clockParams.topMargin = dp(14);
        home.addView(clockCard, clockParams);
        enter(clockCard, 40);

        search = new EditText(this);
        search.setSingleLine(true);
        search.setTextColor(Color.WHITE);
        search.setHintTextColor(0xBFE8EEFF);
        search.setHint("⌕   Search your apps");
        search.setTextSize(15);
        search.setPadding(dp(18), 0, dp(18), 0);
        search.setBackground(glass(22, 32));
        search.setCompoundDrawablePadding(dp(8));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { filterApps(); }
            @Override public void afterTextChanged(Editable s) { }
        });
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(-1, dp(52));
        searchParams.topMargin = dp(14);
        home.addView(search, searchParams);
        enter(search, 90);

        LinearLayout section = new LinearLayout(this);
        section.setGravity(Gravity.CENTER_VERTICAL);
        TextView sectionTitle = label("YOUR APPS", 11, 0xFFE6EDFF, Typeface.BOLD);
        sectionTitle.setLetterSpacing(0.14f);
        section.addView(sectionTitle, new LinearLayout.LayoutParams(0, dp(36), 1));
        TextView swipeHint = label("HOLD AN ICON  ·  MORE", 9, 0xAFCBD9FF, Typeface.NORMAL);
        section.addView(swipeHint);
        LinearLayout.LayoutParams sectionParams = new LinearLayout.LayoutParams(-1, dp(36));
        sectionParams.topMargin = dp(7);
        home.addView(section, sectionParams);

        GridView appGrid = new GridView(this);
        appGrid.setNumColumns(4);
        appGrid.setHorizontalSpacing(dp(4));
        appGrid.setVerticalSpacing(dp(12));
        appGrid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        appGrid.setSelector(android.R.color.transparent);
        appGrid.setVerticalScrollBarEnabled(false);
        appGrid.setClipToPadding(false);
        appGrid.setPadding(0, dp(4), 0, dp(6));
        appAdapter = new BaseAdapter() {
            @Override public int getCount() { return visibleApps.size(); }
            @Override public Object getItem(int position) { return visibleApps.get(position); }
            @Override public long getItemId(int position) { return position; }

            @Override public View getView(int position, View recycled, ViewGroup parent) {
                LinearLayout cell;
                if (recycled instanceof LinearLayout) {
                    cell = (LinearLayout) recycled;
                } else {
                    cell = new LinearLayout(MainActivity.this);
                    cell.setOrientation(LinearLayout.VERTICAL);
                    cell.setGravity(Gravity.CENTER);
                    cell.setPadding(dp(2), dp(5), dp(2), dp(5));
                    ImageView icon = new ImageView(MainActivity.this);
                    icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    cell.addView(icon, new LinearLayout.LayoutParams(dp(50), dp(50)));
                    TextView name = label("", 10, Color.WHITE, Typeface.NORMAL);
                    name.setGravity(Gravity.CENTER);
                    name.setMaxLines(1);
                    name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(-1, dp(22));
                    nameParams.topMargin = dp(4);
                    cell.addView(name, nameParams);
                    cell.setBackground(ripple(glass(18, 10)));
                }
                AppEntry app = visibleApps.get(position);
                ImageView icon = (ImageView) cell.getChildAt(0);
                TextView name = (TextView) cell.getChildAt(1);
                icon.setImageDrawable(app.icon);
                name.setText(app.name);
                cell.setOnClickListener(v -> launchApp(app, v));
                cell.setOnLongClickListener(v -> { showAppMenu(app); return true; });
                return cell;
            }
        };
        appGrid.setAdapter(appAdapter);
        home.addView(appGrid, new LinearLayout.LayoutParams(-1, 0, 1));

        dock = new LinearLayout(this);
        dock.setGravity(Gravity.CENTER);
        dock.setPadding(dp(9), dp(10), dp(9), dp(10));
        dock.setBackground(glass(28, 48));
        dock.setElevation(dp(12));
        LinearLayout.LayoutParams dockParams = new LinearLayout.LayoutParams(-1, dp(72));
        dockParams.topMargin = dp(7);
        home.addView(dock, dockParams);
        enter(dock, 140);

        buildControlCenter();
        setContentView(root);
        enter(home, 0);
    }

    private void buildControlCenter() {
        controlOverlay = new FrameLayout(this);
        controlOverlay.setVisibility(View.GONE);
        View scrim = new View(this);
        scrim.setBackgroundColor(0x99050A1A);
        scrim.setOnClickListener(v -> hideControlCenter());
        controlOverlay.addView(scrim, new FrameLayout.LayoutParams(-1, -1));

        controlPanel = vertical();
        controlPanel.setPadding(dp(20), dp(18), dp(20), dp(24));
        controlPanel.setBackground(glass(34, 76));
        controlPanel.setElevation(dp(20));

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = label("CONTROL CENTER", 13, Color.WHITE, Typeface.BOLD);
        title.setLetterSpacing(0.1f);
        titleRow.addView(title, new LinearLayout.LayoutParams(0, dp(36), 1));
        TextView close = label("CLOSE  ×", 11, 0xFFE6ECFF, Typeface.BOLD);
        close.setPadding(dp(12), dp(8), dp(12), dp(8));
        close.setBackground(ripple(glass(18, 42)));
        close.setOnClickListener(v -> hideControlCenter());
        titleRow.addView(close);
        controlPanel.addView(titleRow);

        TextView subtitle = label("Quick settings", 12, 0xBFD7E3FF, Typeface.NORMAL);
        LinearLayout.LayoutParams subtitleParams = new LinearLayout.LayoutParams(-1, dp(25));
        subtitleParams.bottomMargin = dp(9);
        controlPanel.addView(subtitle, subtitleParams);

        android.widget.GridLayout tiles = new android.widget.GridLayout(this);
        tiles.setColumnCount(2);
        controlPanel.addView(tiles);

        addControlTile(tiles, "◉", "Flashlight", this::toggleTorch);
        addControlTile(tiles, "⌁", "Wi-Fi settings", () -> openSettings(new Intent(Settings.ACTION_WIFI_SETTINGS)));
        addControlTile(tiles, "ᛒ", "Bluetooth", () -> openSettings(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)));
        addControlTile(tiles, "☼", "Display", () -> openSettings(new Intent(Settings.ACTION_DISPLAY_SETTINGS)));
        addControlTile(tiles, "⚙", "System settings", () -> openSettings(new Intent(Settings.ACTION_SETTINGS)));
        addControlTile(tiles, "Ⅱ", "Play / pause", () -> sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE));

        TextView volumeTitle = label("MEDIA VOLUME", 10, 0xDDE8F5FF, Typeface.BOLD);
        volumeTitle.setLetterSpacing(0.12f);
        LinearLayout.LayoutParams volumeTitleParams = new LinearLayout.LayoutParams(-1, dp(28));
        volumeTitleParams.topMargin = dp(11);
        controlPanel.addView(volumeTitle, volumeTitleParams);
        SeekBar volume = new SeekBar(this);
        AudioManager audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        volume.setMax(audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
        volume.setProgress(audio.getStreamVolume(AudioManager.STREAM_MUSIC));
        volume.setProgressTintList(ColorStateList.valueOf(0xFFB8D8FF));
        volume.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
        volume.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (fromUser) audio.setStreamVolume(AudioManager.STREAM_MUSIC, progress, 0);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });
        controlPanel.addView(volume, new LinearLayout.LayoutParams(-1, dp(46)));

        FrameLayout.LayoutParams panelParams = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        panelParams.setMargins(dp(10), dp(30), dp(10), dp(10));
        controlOverlay.addView(controlPanel, panelParams);
        root.addView(controlOverlay);
        controlOverlay.setOnClickListener(v -> hideControlCenter());
        controlPanel.setOnClickListener(v -> { });
    }

    private void addControlTile(android.widget.GridLayout grid, String symbol, String caption, Runnable action) {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.HORIZONTAL);
        tile.setGravity(Gravity.CENTER_VERTICAL);
        tile.setPadding(dp(14), dp(10), dp(10), dp(10));
        tile.setBackground(ripple(glass(20, 40)));
        TextView glyph = label(symbol, 24, Color.WHITE, Typeface.NORMAL);
        glyph.setGravity(Gravity.CENTER);
        tile.addView(glyph, new LinearLayout.LayoutParams(dp(34), dp(42)));
        TextView text = label(caption, 12, Color.WHITE, Typeface.NORMAL);
        text.setPadding(dp(8), 0, 0, 0);
        tile.addView(text, new LinearLayout.LayoutParams(0, -1, 1));
        tile.setOnClickListener(v -> {
            v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
            action.run();
            press(tile);
        });
        android.widget.GridLayout.LayoutParams params = new android.widget.GridLayout.LayoutParams();
        params.width = (getResources().getDisplayMetrics().widthPixels - dp(76)) / 2;
        params.height = dp(60);
        params.setMargins(dp(4), dp(4), dp(4), dp(4));
        grid.addView(tile, params);
    }

    private void showControlCenter() {
        if (controlOverlay.getVisibility() == View.VISIBLE) return;
        controlOverlay.setVisibility(View.VISIBLE);
        controlOverlay.setAlpha(0f);
        controlPanel.setTranslationY(dp(420));
        controlOverlay.animate().alpha(1f).setDuration(180).start();
        controlPanel.animate().translationY(0).setDuration(360)
                .setInterpolator(new DecelerateInterpolator(1.6f)).start();
    }

    private void hideControlCenter() {
        if (controlOverlay == null || controlOverlay.getVisibility() != View.VISIBLE) return;
        controlOverlay.animate().alpha(0f).setDuration(160).start();
        controlPanel.animate().translationY(dp(420)).setDuration(220)
                .setInterpolator(new DecelerateInterpolator())
                .withEndAction(() -> {
                    controlOverlay.setVisibility(View.GONE);
                    controlPanel.setTranslationY(0);
                }).start();
    }

    private void toggleTorch() {
        if (Build.VERSION.SDK_INT < 23) {
            Toast.makeText(this, "Flashlight is not supported", Toast.LENGTH_SHORT).show();
            return;
        }
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQUEST_CAMERA);
            return;
        }
        setTorch(!torchOn);
    }

    private void setTorch(boolean enabled) {
        try {
            CameraManager manager = (CameraManager) getSystemService(CAMERA_SERVICE);
            String[] cameras = manager.getCameraIdList();
            if (cameras.length == 0) throw new IllegalStateException("No camera");
            manager.setTorchMode(cameras[0], enabled);
            torchOn = enabled;
            Toast.makeText(this, enabled ? "Flashlight on" : "Flashlight off", Toast.LENGTH_SHORT).show();
        } catch (Exception error) {
            Toast.makeText(this, "Flashlight unavailable on this device", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQUEST_CAMERA && results.length > 0
                && results[0] == PackageManager.PERMISSION_GRANTED) {
            setTorch(true);
        } else if (requestCode == REQUEST_CAMERA) {
            Toast.makeText(this, "Camera permission is needed for the flashlight", Toast.LENGTH_SHORT).show();
        }
    }

    private void sendMediaKey(int keyCode) {
        AudioManager audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, keyCode));
        audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, keyCode));
    }

    private void openSettings(Intent intent) {
        try {
            startActivity(intent);
        } catch (Exception error) {
            Toast.makeText(this, "This setting is unavailable", Toast.LENGTH_SHORT).show();
        }
    }

    private void loadApps() {
        new Thread(() -> {
            List<AppEntry> discovered = new ArrayList<>();
            Intent query = new Intent(Intent.ACTION_MAIN);
            query.addCategory(Intent.CATEGORY_LAUNCHER);
            PackageManager manager = getPackageManager();

            for (ResolveInfo info : manager.queryIntentActivities(query, 0)) {
                if (info.activityInfo == null || info.activityInfo.packageName.equals(getPackageName())) continue;
                AppEntry app = new AppEntry();
                app.name = info.loadLabel(manager).toString();
                app.packageName = info.activityInfo.packageName;
                app.activityName = info.activityInfo.name;
                app.icon = info.loadIcon(manager);
                discovered.add(app);
            }

            Collections.sort(discovered, (left, right) -> left.name.compareToIgnoreCase(right.name));
            runOnUiThread(() -> {
                allApps.clear();
                allApps.addAll(discovered);
                filterApps();
                refreshDock();
            });
        }).start();
    }

    private void filterApps() {
        if (search == null || appAdapter == null) return;
        String query = search.getText().toString().trim().toLowerCase();
        visibleApps.clear();
        for (AppEntry app : allApps) {
            if (app.name.toLowerCase().contains(query)) visibleApps.add(app);
        }
        appAdapter.notifyDataSetChanged();
    }

    private void launchApp(AppEntry app, View source) {
        try {
            Intent launch = new Intent(Intent.ACTION_MAIN);
            launch.addCategory(Intent.CATEGORY_LAUNCHER);
            launch.setClassName(app.packageName, app.activityName);
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (Build.VERSION.SDK_INT >= 16) {
                ActivityOptions options = ActivityOptions.makeScaleUpAnimation(
                        source, 0, 0, source.getWidth(), source.getHeight());
                startActivity(launch, options.toBundle());
            } else {
                startActivity(launch);
            }
            source.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
        } catch (Exception error) {
            Toast.makeText(this, "Unable to open " + app.name, Toast.LENGTH_SHORT).show();
            loadApps();
        }
    }

    private Set<String> pinnedPackages() {
        return new HashSet<>(getPreferences(MODE_PRIVATE)
                .getStringSet("dock_packages", new HashSet<>()));
    }

    private void showAppMenu(AppEntry app) {
        Set<String> pinned = pinnedPackages();
        String dockAction = pinned.contains(app.packageName) ? "Remove from dock" : "Add to dock";
        String[] actions = {dockAction, "App info", "Uninstall"};
        new AlertDialog.Builder(this)
                .setTitle(app.name)
                .setItems(actions, (dialog, which) -> {
                    Uri packageUri = Uri.parse("package:" + app.packageName);
                    if (which == 1) {
                        openSettings(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri));
                    } else if (which == 2) {
                        try {
                            startActivity(new Intent(Intent.ACTION_DELETE, packageUri));
                        } catch (Exception error) {
                            Toast.makeText(this, "Uninstall is unavailable", Toast.LENGTH_SHORT).show();
                        }
                    } else {
                        if (!pinned.remove(app.packageName)) {
                            if (pinned.size() >= DOCK_LIMIT) {
                                Toast.makeText(this, "Dock is full — remove an app first", Toast.LENGTH_SHORT).show();
                                return;
                            }
                            pinned.add(app.packageName);
                        }
                        getPreferences(MODE_PRIVATE).edit()
                                .putStringSet("dock_packages", pinned).apply();
                        refreshDock();
                    }
                }).show();
    }

    private void refreshDock() {
        if (dock == null) return;
        dock.removeAllViews();
        Set<String> pinned = pinnedPackages();

        for (AppEntry app : allApps) {
            if (!pinned.contains(app.packageName)) continue;
            FrameLayout holder = new FrameLayout(this);
            ImageView icon = new ImageView(this);
            icon.setImageDrawable(app.icon);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            FrameLayout.LayoutParams iconParams = new FrameLayout.LayoutParams(dp(42), dp(42), Gravity.CENTER);
            holder.addView(icon, iconParams);
            holder.setOnClickListener(v -> launchApp(app, holder));
            holder.setOnLongClickListener(v -> { showAppMenu(app); return true; });
            dock.addView(holder, new LinearLayout.LayoutParams(0, -1, 1));
        }

        if (dock.getChildCount() == 0) {
            TextView hint = label("HOLD AN APP ICON TO PIN IT HERE", 10, 0xDDE9FFFF, Typeface.NORMAL);
            hint.setGravity(Gravity.CENTER);
            dock.addView(hint, new LinearLayout.LayoutParams(-1, -1));
        }
    }

    private void updateBattery() {
        Intent battery = registerReceiver(null, new android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (battery == null || batteryLabel == null) return;
        int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, 0);
        int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        int percent = scale > 0 ? Math.round(level * 100f / scale) : 0;
        batteryLabel.setText("◉  " + percent + "%");
    }

    private LinearLayout vertical() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private TextView label(String value, int size, int color, int style) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTypeface(Typeface.create("sans-serif", style));
        return view;
    }

    private TextView pill(String value) {
        TextView view = label(value, 10, Color.WHITE, Typeface.BOLD);
        view.setPadding(dp(12), dp(7), dp(12), dp(7));
        view.setBackground(ripple(glass(18, 55)));
        return view;
    }

    private Drawable glass(int radius, int opacity) {
        GradientDrawable body = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[] {
                        Color.argb(Math.min(255, opacity + 34), 255, 255, 255),
                        Color.argb(opacity, 177, 205, 255),
                        Color.argb(Math.max(12, opacity - 10), 117, 145, 215)
                });
        body.setCornerRadius(dp(radius));
        body.setStroke(dp(1), 0x88FFFFFF);
        return body;
    }

    private Drawable ripple(Drawable background) {
        return new RippleDrawable(
                ColorStateList.valueOf(0x44FFFFFF), background, null);
    }

    private void enter(View view, long delay) {
        view.setAlpha(0f);
        view.setTranslationY(dp(16));
        view.animate().alpha(1f).translationY(0f).setStartDelay(delay)
                .setDuration(480).setInterpolator(new DecelerateInterpolator(1.5f)).start();
    }

    private void press(View view) {
        view.animate().scaleX(0.96f).scaleY(0.96f).setDuration(80).withEndAction(() ->
                view.animate().scaleX(1f).scaleY(1f).setDuration(230)
                        .setInterpolator(new OvershootInterpolator(2.1f)).start()).start();
    }

    @Override protected void onResume() {
        super.onResume();
        loadApps();
        updateBattery();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (search != null) search.setText("");
        hideControlCenter();
        updateBattery();
    }

    @Override public void onBackPressed() {
        if (controlOverlay != null && controlOverlay.getVisibility() == View.VISIBLE) {
            hideControlCenter();
        } else if (search != null && search.length() > 0) {
            search.setText("");
        } else {
            super.onBackPressed();
        }
    }

    private final class AmbientGlow extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float phase = 0f;

        AmbientGlow(Context context) {
            super(context);
            setLayerType(View.LAYER_TYPE_SOFTWARE, null);
            android.animation.ValueAnimator animator = android.animation.ValueAnimator.ofFloat(0f, 1f);
            animator.setDuration(14000);
            animator.setRepeatCount(android.animation.ValueAnimator.INFINITE);
            animator.setRepeatMode(android.animation.ValueAnimator.REVERSE);
            animator.addUpdateListener(value -> {
                phase = (float) value.getAnimatedValue();
                invalidate();
            });
            animator.start();
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            drawGlow(canvas, w * (0.16f + phase * 0.12f), h * 0.17f, Math.min(w, h) * 0.45f, 0x6657B9FF);
            drawGlow(canvas, w * (0.88f - phase * 0.16f), h * 0.62f, Math.min(w, h) * 0.55f, 0x665D70FF);
            drawGlow(canvas, w * 0.42f, h * (0.92f - phase * 0.12f), Math.min(w, h) * 0.42f, 0x5542D6C8);
        }

        private void drawGlow(Canvas canvas, float x, float y, float radius, int color) {
            paint.setShader(new RadialGradient(x, y, radius,
                    new int[]{color, color & 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
            canvas.drawCircle(x, y, radius, paint);
            paint.setShader(null);
        }
    }
}
