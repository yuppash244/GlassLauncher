package com.glass.launcher;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.ActivityOptions;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextClock;
import android.widget.TextView;
import android.widget.Toast;
import android.text.Editable;
import android.text.TextWatcher;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * GlassLauncher: lightweight, native HOME app for Android 9+.
 * UI is deliberately built with platform views to keep the APK small and fast
 * on devices with limited memory.
 */
public class MainActivity extends Activity {
    private static final int BLUE = Color.rgb(49, 119, 224);
    private static final int INK = Color.rgb(30, 47, 67);
    private static final int MUTED = Color.rgb(119, 137, 158);
    private final AppRepository repository = new AppRepository();
    private LauncherPrefs prefs;
    private final ArrayList<AppEntry> apps = new ArrayList<>();
    private final ArrayList<AppEntry> visibleApps = new ArrayList<>();
    private FrameLayout root;
    private LinearLayout homePage, drawerPage, settingsPage;
    private GridView drawerGrid;
    private EditText search;
    private TextView favoriteHint;
    private boolean drawerVisible, settingsVisible, panelVisible, torchOn;
    private float startX, startY;

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        // Activity context is attached only after super.onCreate; do not create
        // SharedPreferences from an Activity field initializer.
        prefs = new LauncherPrefs(this);
        getWindow().setStatusBarColor(Color.rgb(238, 244, 252));
        getWindow().setNavigationBarColor(Color.rgb(244, 247, 251));
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        root = new FrameLayout(this);
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFFE7F1FF, 0xFFF4EFFB, 0xFFEAF5F1}));
        setContentView(root);
        buildHome();
        buildDrawer();
        buildSettings();
        loadApps();
    }

    private GradientDrawable surface(int color, int stroke, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        if (stroke != 0) d.setStroke(dp(1), stroke);
        return d;
    }

    private LinearLayout column() {
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        return v;
    }

    private LinearLayout row() {
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.HORIZONTAL);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }

    private TextView text(String value, float size, int color) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER_VERTICAL);
        return t;
    }

    private void buildHome() {
        homePage = column();
        homePage.setPadding(dp(22), dp(10), dp(22), dp(8));
        LinearLayout brand = row();
        ImageView mark = new ImageView(this);
        mark.setImageResource(R.drawable.ic_glass_launcher);
        brand.addView(mark, new LinearLayout.LayoutParams(dp(34), dp(34)));
        TextView name = text("GLASS  /  HOME", 12, MUTED);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        name.setLetterSpacing(.12f);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(0, dp(36), 1);
        nameLp.leftMargin = dp(10);
        brand.addView(name, nameLp);
        TextView settings = text("⚙", 22, INK);
        settings.setGravity(Gravity.CENTER);
        settings.setOnClickListener(v -> showSettings());
        brand.addView(settings, new LinearLayout.LayoutParams(dp(42), dp(42)));
        homePage.addView(brand);

        TextClock clock = new TextClock(this);
        clock.setFormat12Hour("h:mm");
        clock.setFormat24Hour("HH:mm");
        clock.setTextSize(66);
        clock.setTextColor(INK);
        clock.setGravity(Gravity.CENTER);
        clock.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        LinearLayout.LayoutParams clockLp = new LinearLayout.LayoutParams(-1, dp(90));
        clockLp.topMargin = dp(22);
        homePage.addView(clock, clockLp);

        TextClock date = new TextClock(this);
        date.setFormat12Hour("EEEE, d MMMM");
        date.setFormat24Hour("EEEE, d MMMM");
        date.setTextSize(13);
        date.setTextColor(MUTED);
        date.setGravity(Gravity.CENTER);
        homePage.addView(date, new LinearLayout.LayoutParams(-1, dp(26)));

        LinearLayout widget = row();
        widget.setPadding(dp(17), dp(12), dp(16), dp(12));
        widget.setBackground(surface(0xDFFFFFFF, 0xBFFFFFFF, 23));
        LinearLayout words = column();
        TextView greeting = text("A calmer home", 17, INK);
        TextView subtitle = text("Everything you need, one swipe away", 11, MUTED);
        words.addView(greeting);
        words.addView(subtitle);
        widget.addView(words, new LinearLayout.LayoutParams(0, dp(48), 1));
        TextView star = text("✦", 25, BLUE);
        star.setGravity(Gravity.CENTER);
        widget.addView(star, new LinearLayout.LayoutParams(dp(42), dp(42)));
        LinearLayout.LayoutParams widgetLp = new LinearLayout.LayoutParams(-1, dp(72));
        widgetLp.topMargin = dp(18);
        homePage.addView(widget, widgetLp);

        LinearLayout searchBar = row();
        searchBar.setPadding(dp(16), 0, dp(16), 0);
        searchBar.setBackground(surface(0xEFFFFFFF, 0xAFFFFFFF, 25));
        TextView magnify = text("⌕", 25, MUTED);
        searchBar.addView(magnify, new LinearLayout.LayoutParams(dp(30), dp(50)));
        TextView hint = text("Search apps", 14, MUTED);
        searchBar.addView(hint, new LinearLayout.LayoutParams(0, dp(50), 1));
        searchBar.setOnClickListener(v -> showDrawer());
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(-1, dp(50));
        searchLp.topMargin = dp(15);
        homePage.addView(searchBar, searchLp);

        LinearLayout section = row();
        TextView favorites = text("Favourites", 15, INK);
        favorites.setTypeface(Typeface.DEFAULT_BOLD);
        section.addView(favorites, new LinearLayout.LayoutParams(0, dp(42), 1));
        TextView all = text("All apps  ›", 12, BLUE);
        all.setOnClickListener(v -> showDrawer());
        section.addView(all);
        homePage.addView(section);

        LinearLayout favoritesGrid = column();
        homePage.addView(favoritesGrid, new LinearLayout.LayoutParams(-1, 0, 1));
        favoriteHint = text("Long-press an app in All apps to pin it here.", 10, MUTED);
        favoriteHint.setGravity(Gravity.CENTER);
        homePage.addView(favoriteHint, new LinearLayout.LayoutParams(-1, dp(22)));

        LinearLayout dock = row();
        dock.setGravity(Gravity.CENTER);
        dock.setPadding(dp(7), dp(5), dp(7), dp(5));
        dock.setBackground(surface(0xEFFFFFFF, 0xBFFFFFFF, 25));
        homePage.addView(dock, new LinearLayout.LayoutParams(-1, dp(66)));
        TextView gesture = text("Swipe up · Apps          Swipe down · Controls", 10, MUTED);
        gesture.setGravity(Gravity.CENTER);
        homePage.addView(gesture, new LinearLayout.LayoutParams(-1, dp(25)));
        root.addView(homePage);
    }

    private void buildDrawer() {
        drawerPage = column();
        drawerPage.setPadding(dp(18), dp(18), dp(18), dp(12));
        drawerPage.setBackgroundColor(0xFFF1F5FA);
        drawerPage.setVisibility(View.GONE);
        LinearLayout header = row();
        TextView back = text("‹", 34, INK);
        back.setGravity(Gravity.CENTER);
        back.setOnClickListener(v -> hideDrawer());
        header.addView(back, new LinearLayout.LayoutParams(dp(42), dp(48)));
        TextView title = text("All apps", 24, INK);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, dp(48), 1));
        drawerPage.addView(header);
        LinearLayout searchBox = row();
        searchBox.setPadding(dp(12), 0, dp(12), 0);
        searchBox.setBackground(surface(Color.WHITE, 0xFFE2E9F1, 18));
        search = new EditText(this);
        search.setSingleLine(true);
        search.setTextSize(14);
        search.setHint("Find an app");
        search.setTextColor(INK);
        search.setHintTextColor(MUTED);
        search.setBackgroundColor(Color.TRANSPARENT);
        searchBox.addView(search, new LinearLayout.LayoutParams(-1, dp(48)));
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(-1, dp(50));
        searchLp.topMargin = dp(12);
        drawerPage.addView(searchBox, searchLp);

        drawerGrid = new GridView(this);
        drawerGrid.setNumColumns(4);
        drawerGrid.setVerticalSpacing(dp(13));
        drawerGrid.setHorizontalSpacing(dp(4));
        drawerGrid.setSelector(android.R.color.transparent);
        drawerGrid.setVerticalScrollBarEnabled(false);
        drawerGrid.setAdapter(new AppGridAdapter());
        drawerGrid.setOnItemClickListener((parent, view, position, id) ->
                launch(visibleApps.get(position), view));
        drawerGrid.setOnItemLongClickListener((parent, view, position, id) -> {
            showAppMenu(visibleApps.get(position));
            return true;
        });
        drawerPage.addView(drawerGrid, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(drawerPage);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { filter(s.toString()); }
            @Override public void afterTextChanged(Editable s) {}
        });
    }

    private void buildSettings() {
        settingsPage = column();
        settingsPage.setPadding(dp(20), dp(20), dp(20), dp(16));
        settingsPage.setBackgroundColor(0xFFF1F5FA);
        settingsPage.setVisibility(View.GONE);
        LinearLayout header = row();
        TextView back = text("‹", 34, INK);
        back.setGravity(Gravity.CENTER);
        back.setOnClickListener(v -> hideSettings());
        header.addView(back, new LinearLayout.LayoutParams(dp(42), dp(48)));
        TextView title = text("Glass settings", 23, INK);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title);
        settingsPage.addView(header);
        addSetting("Home app", "Choose GlassLauncher as your default HOME app",
                () -> openSystemSetting(Settings.ACTION_HOME_SETTINGS));
        addSetting("Display", "Brightness, screen timeout and display options",
                () -> openSystemSetting(Settings.ACTION_DISPLAY_SETTINGS));
        addSetting("Wallpaper", "Open Android wallpaper picker",
                () -> openWallpaperPicker());
        addSetting("App grid", "Choose 3, 4 or 5 columns in the app drawer",
                () -> new AlertDialog.Builder(this).setTitle("App grid")
                        .setSingleChoiceItems(new String[]{"3 columns", "4 columns", "5 columns"},
                                prefs.getColumns() - 3, (dialog, which) -> {
                                    prefs.setColumns(which + 3);
                                    drawerGrid.setNumColumns(prefs.getColumns());
                                    dialog.dismiss();
                                }).setNegativeButton("Cancel", null).show());
        addSetting("About", "GlassLauncher · lightweight Android home",
                () -> new AlertDialog.Builder(this).setTitle("GlassLauncher")
                        .setMessage("A native Android launcher inspired by ColorOS design. Built for Android 10 and newer.")
                        .setPositiveButton("OK", null).show());
        root.addView(settingsPage);
    }

    private void addSetting(String title, String detail, Runnable action) {
        LinearLayout card = column();
        card.setPadding(dp(15), dp(10), dp(15), dp(10));
        card.setBackground(surface(Color.WHITE, 0xFFE3EAF1, 17));
        card.addView(text(title, 15, INK));
        card.addView(text(detail, 11, MUTED));
        card.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(68));
        lp.topMargin = dp(10);
        settingsPage.addView(card, lp);
    }

    private void loadApps() {
        new Thread(() -> {
            List<AppEntry> found = repository.load(this);
            runOnUiThread(() -> {
                apps.clear();
                apps.addAll(found);
                filter(search == null ? "" : search.getText().toString());
                refreshHome();
            });
        }, "glass-app-scan").start();
    }

    private void filter(String query) {
        String q = query == null ? "" : query.toLowerCase(Locale.ROOT).trim();
        visibleApps.clear();
        for (AppEntry app : apps) {
            if (app.label.toLowerCase(Locale.ROOT).contains(q)) visibleApps.add(app);
        }
        if (drawerGrid != null) ((BaseAdapter) drawerGrid.getAdapter()).notifyDataSetChanged();
    }

    private void refreshHome() {
        if (homePage == null) return;
        LinearLayout favoritesGrid = (LinearLayout) homePage.getChildAt(6);
        LinearLayout dock = (LinearLayout) homePage.getChildAt(8);
        favoritesGrid.removeAllViews();
        dock.removeAllViews();
        ArrayList<AppEntry> pinned = new ArrayList<>();
        for (String pkg : prefs.getPinned()) {
            for (AppEntry app : apps) if (app.packageName.equals(pkg)) { pinned.add(app); break; }
        }
        if (pinned.isEmpty()) pinned.addAll(apps.subList(0, Math.min(8, apps.size())));
        for (int i = 0; i < pinned.size(); i += 4) {
            LinearLayout line = row();
            for (int j = i; j < Math.min(i + 4, pinned.size()); j++)
                line.addView(createAppCell(pinned.get(j), 48), new LinearLayout.LayoutParams(0, dp(88), 1));
            favoritesGrid.addView(line, new LinearLayout.LayoutParams(-1, dp(88)));
        }
        for (int i = 0; i < Math.min(4, pinned.size()); i++)
            dock.addView(createDockIcon(pinned.get(i)), new LinearLayout.LayoutParams(0, -1, 1));
        favoriteHint.setVisibility(prefs.getPinned().isEmpty() ? View.VISIBLE : View.GONE);
    }

    private View createAppCell(AppEntry app, int iconSize) {
        LinearLayout cell = column();
        cell.setGravity(Gravity.CENTER);
        ImageView icon = new ImageView(this);
        icon.setImageDrawable(app.icon);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        cell.addView(icon, new LinearLayout.LayoutParams(dp(iconSize), dp(iconSize)));
        TextView label = text(app.label, 10, INK);
        label.setGravity(Gravity.CENTER);
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        cell.addView(label, new LinearLayout.LayoutParams(-1, dp(21)));
        cell.setOnClickListener(v -> launch(app, v));
        cell.setOnLongClickListener(v -> { showAppMenu(app); return true; });
        return cell;
    }

    private View createDockIcon(AppEntry app) {
        ImageView icon = new ImageView(this);
        icon.setImageDrawable(app.icon);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setPadding(dp(8), dp(7), dp(8), dp(7));
        icon.setOnClickListener(v -> launch(app, v));
        icon.setOnLongClickListener(v -> { showAppMenu(app); return true; });
        return icon;
    }

    private void launch(AppEntry app, View source) {
        try {
            Intent intent = getPackageManager().getLaunchIntentForPackage(app.packageName);
            if (intent == null) return;
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (Build.VERSION.SDK_INT >= 16 && source != null)
                startActivity(intent, ActivityOptions.makeScaleUpAnimation(source, 0, 0,
                        Math.max(1, source.getWidth()), Math.max(1, source.getHeight())).toBundle());
            else startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, "Could not open " + app.label, Toast.LENGTH_SHORT).show();
        }
    }

    private void showAppMenu(AppEntry app) {
        String pinLabel = prefs.isPinned(app.packageName) ? "Remove from favourites" : "Add to favourites";
        new AlertDialog.Builder(this).setTitle(app.label)
                .setItems(new String[]{pinLabel, "App info", "Uninstall"}, (dialog, which) -> {
                    if (which == 0) {
                        prefs.togglePinned(app.packageName);
                        refreshHome();
                    } else if (which == 1) {
                        openSystemSetting(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:" + app.packageName));
                    } else {
                        try { startActivity(new Intent(Intent.ACTION_DELETE,
                                Uri.parse("package:" + app.packageName))); }
                        catch (Exception ignored) {}
                    }
                }).show();
    }

    private final class AppGridAdapter extends BaseAdapter {
        @Override public int getCount() { return visibleApps.size(); }
        @Override public Object getItem(int position) { return visibleApps.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public View getView(int position, View recycled, ViewGroup parent) {
            AppEntry app = visibleApps.get(position);
            LinearLayout cell = column();
            cell.setGravity(Gravity.CENTER);
            ImageView icon = new ImageView(MainActivity.this);
            icon.setImageDrawable(app.icon);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            cell.addView(icon, new LinearLayout.LayoutParams(dp(46), dp(46)));
            TextView label = text(app.label, 11, INK);
            label.setGravity(Gravity.CENTER);
            label.setSingleLine(true);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            cell.addView(label, new LinearLayout.LayoutParams(-1, dp(24)));
            return cell;
        }
    }

    private void showDrawer() {
        drawerVisible = true;
        drawerPage.setVisibility(View.VISIBLE);
        drawerPage.setAlpha(0f);
        drawerPage.setTranslationY(dp(24));
        drawerPage.animate().alpha(1f).translationY(0).setDuration(220)
                .setInterpolator(new DecelerateInterpolator()).start();
        search.setText("");
    }

    private void hideDrawer() {
        drawerVisible = false;
        drawerPage.animate().alpha(0f).translationY(dp(18)).setDuration(160)
                .withEndAction(() -> { drawerPage.setVisibility(View.GONE); drawerPage.setTranslationY(0); }).start();
    }

    private void showSettings() {
        settingsVisible = true;
        settingsPage.setVisibility(View.VISIBLE);
        settingsPage.setAlpha(0f);
        settingsPage.animate().alpha(1f).setDuration(180).start();
    }

    private void hideSettings() {
        settingsVisible = false;
        settingsPage.animate().alpha(0f).setDuration(150)
                .withEndAction(() -> settingsPage.setVisibility(View.GONE)).start();
    }

    private void openSystemSetting(String action) {
        try { startActivity(new Intent(action)); }
        catch (Exception e) { Toast.makeText(this, "Setting is not available on this device", Toast.LENGTH_SHORT).show(); }
    }

    private void openSystemSetting(String action, Uri uri) {
        try { startActivity(new Intent(action, uri)); }
        catch (Exception e) { Toast.makeText(this, "Unable to open settings", Toast.LENGTH_SHORT).show(); }
    }

    private void openWallpaperPicker() {
        try { startActivity(new Intent(Intent.ACTION_SET_WALLPAPER)); }
        catch (Exception e) { Toast.makeText(this, "Wallpaper picker unavailable", Toast.LENGTH_SHORT).show(); }
    }

    private void showControlCenter() {
        if (panelVisible) return;
        panelVisible = true;
        FrameLayout overlay = new FrameLayout(this);
        overlay.setTag("glass_control_center");
        overlay.setBackgroundColor(0x990E1B2B);
        overlay.setOnClickListener(v -> closeControlCenter());
        LinearLayout panel = column();
        panel.setPadding(dp(18), dp(18), dp(18), dp(18));
        panel.setBackground(surface(0xFFF3F6FB, Color.WHITE, 28));
        panel.setOnClickListener(v -> {});
        LinearLayout title = row();
        TextView heading = text("Control Center", 23, INK);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        title.addView(heading, new LinearLayout.LayoutParams(0, dp(42), 1));
        TextView close = text("×", 28, MUTED);
        close.setGravity(Gravity.CENTER);
        close.setOnClickListener(v -> closeControlCenter());
        title.addView(close, new LinearLayout.LayoutParams(dp(38), dp(42)));
        panel.addView(title);
        TextClock date = new TextClock(this);
        date.setFormat12Hour("EEEE, d MMMM");
        date.setFormat24Hour("EEEE, d MMMM");
        date.setTextSize(12);
        date.setTextColor(MUTED);
        panel.addView(date, new LinearLayout.LayoutParams(-1, dp(28)));

        GridView tiles = new GridView(this);
        tiles.setNumColumns(2);
        tiles.setVerticalSpacing(dp(7));
        tiles.setHorizontalSpacing(dp(7));
        tiles.setSelector(android.R.color.transparent);
        String[] names = {"Internet", "Bluetooth", "Flashlight", "Airplane mode", "Location", "Display"};
        String[] actions = {Settings.ACTION_WIFI_SETTINGS, Settings.ACTION_BLUETOOTH_SETTINGS, "TORCH",
                Settings.ACTION_AIRPLANE_MODE_SETTINGS, Settings.ACTION_LOCATION_SOURCE_SETTINGS,
                Settings.ACTION_DISPLAY_SETTINGS};
        tiles.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return names.length; }
            @Override public Object getItem(int p) { return names[p]; }
            @Override public long getItemId(int p) { return p; }
            @Override public View getView(int p, View old, ViewGroup parent) {
                LinearLayout card = column();
                card.setPadding(dp(13), dp(10), dp(8), dp(10));
                card.setGravity(Gravity.CENTER_VERTICAL);
                card.setBackground(surface(Color.WHITE, 0xFFE0E7F0, 17));
                card.addView(text(new String[]{"◉", "ᛒ", "ϟ", "✈", "⌁", "◐"}[p] + "  " + names[p], 14, INK));
                card.addView(text("Open system control", 10, MUTED));
                return card;
            }
        });
        tiles.setOnItemClickListener((parent, view, position, id) -> {
            String action = actions[position];
            if ("TORCH".equals(action)) toggleTorch();
            else openSystemSetting(action);
        });
        panel.addView(tiles, new LinearLayout.LayoutParams(-1, dp(218)));
        TextView volumeLabel = text("Media volume", 12, MUTED);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(-1, dp(28));
        vlp.topMargin = dp(8);
        panel.addView(volumeLabel, vlp);
        AudioManager audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        SeekBar volume = new SeekBar(this);
        volume.setMax(audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
        volume.setProgress(audio.getStreamVolume(AudioManager.STREAM_MUSIC));
        volume.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean user) {
                if (user) audio.setStreamVolume(AudioManager.STREAM_MUSIC, value, 0);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        panel.addView(volume);
        FrameLayout.LayoutParams panelLp = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        panelLp.setMargins(dp(8), dp(8), dp(8), 0);
        overlay.addView(panel, panelLp);
        root.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
        panel.setTranslationY(-dp(300));
        panel.animate().translationY(0).setDuration(260).setInterpolator(new DecelerateInterpolator()).start();
    }

    private void closeControlCenter() {
        View overlay = root.findViewWithTag("glass_control_center");
        if (overlay != null) root.removeView(overlay);
        panelVisible = false;
    }

    private void toggleTorch() {
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, 71);
            return;
        }
        try {
            CameraManager manager = (CameraManager) getSystemService(CAMERA_SERVICE);
            String[] ids = manager.getCameraIdList();
            if (ids.length == 0) throw new IllegalStateException("No camera");
            torchOn = !torchOn;
            manager.setTorchMode(ids[0], torchOn);
            Toast.makeText(this, torchOn ? "Flashlight on" : "Flashlight off", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "Flashlight unavailable", Toast.LENGTH_SHORT).show();
        }
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == 71 && results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED)
            toggleTorch();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_DOWN) {
            startX = event.getX();
            startY = event.getY();
        } else if (event.getAction() == MotionEvent.ACTION_UP) {
            float dx = event.getX() - startX;
            float dy = event.getY() - startY;
            if (Math.abs(dy) > dp(85) && Math.abs(dy) > Math.abs(dx) * 1.2f) {
                if (dy < 0 && !drawerVisible && !settingsVisible && !panelVisible) {
                    showDrawer();
                    return true;
                }
                if (dy > 0 && !drawerVisible && !settingsVisible && !panelVisible && startY < dp(180)) {
                    showControlCenter();
                    return true;
                }
                if (dy > 0 && drawerVisible) {
                    hideDrawer();
                    return true;
                }
            }
        }
        return super.dispatchTouchEvent(event);
    }

    @Override public void onBackPressed() {
        if (panelVisible) { closeControlCenter(); return; }
        if (settingsVisible) { hideSettings(); return; }
        if (drawerVisible) { hideDrawer(); return; }
        super.onBackPressed();
    }
}
