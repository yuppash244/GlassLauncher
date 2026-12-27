package com.glass.launcher;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.*;
import android.view.*;
import android.view.animation.DecelerateInterpolator;
import android.widget.*;
import java.util.*;

public class MainActivity extends Activity {
    static class AppItem { String name, pkg, cls; android.graphics.drawable.Drawable icon; }
    final ArrayList<AppItem> apps = new ArrayList<>(), shown = new ArrayList<>();
    LinearLayout dock, controlPanel;
    FrameLayout overlay;
    EditText search;
    TextView battery;
    GridView grid;
    BaseAdapter adapter;
    boolean panelOpen, torchOn;
    int dp(float v) { return (int)(v * getResources().getDisplayMetrics().density + .5f); }

    GradientDrawable bg(int color, int stroke, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color); d.setCornerRadius(dp(radius));
        if (stroke != 0) d.setStroke(dp(1), stroke);
        return d;
    }
    TextView text(String value, float size, int color) {
        TextView t = new TextView(this); t.setText(value); t.setTextSize(size);
        t.setTextColor(color); t.setGravity(Gravity.CENTER); return t;
    }
    LinearLayout column() { LinearLayout l = new LinearLayout(this); l.setOrientation(1); return l; }
    void animatePress(View v) {
        v.setOnTouchListener((view, e) -> {
            if (e.getAction() == MotionEvent.ACTION_DOWN)
                view.animate().scaleX(.96f).scaleY(.96f).setDuration(80).start();
            else if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL)
                view.animate().scaleX(1).scaleY(1).setDuration(180).setInterpolator(new DecelerateInterpolator()).start();
            return false;
        });
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(0xFFEAF1F8);
        getWindow().setNavigationBarColor(0xFFF4F7FB);
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);

        FrameLayout root = new FrameLayout(this);
        GradientDrawable wallpaper = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            new int[]{0xFFE5F0FA, 0xFFF1ECF8, 0xFFE6F4EF});
        root.setBackground(wallpaper);

        LinearLayout home = column();
        home.setPadding(dp(20), dp(10), dp(20), dp(12));

        LinearLayout status = new LinearLayout(this);
        status.setGravity(Gravity.CENTER_VERTICAL);
        TextView greeting = text("Good evening", 14, 0xFF718399);
        greeting.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
        status.addView(greeting, new LinearLayout.LayoutParams(0, dp(28), 1));
        battery = text("●  --%", 12, 0xFF718399);
        status.addView(battery);
        home.addView(status);

        TextClock clock = new TextClock(this);
        clock.setFormat12Hour("h:mm"); clock.setFormat24Hour("HH:mm");
        clock.setTextSize(62); clock.setTextColor(0xFF1B3048);
        clock.setGravity(Gravity.CENTER);
        clock.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        home.addView(clock, new LinearLayout.LayoutParams(-1, dp(78)));

        TextClock date = new TextClock(this);
        date.setFormat12Hour("EEEE, d MMMM"); date.setFormat24Hour("EEEE, d MMMM");
        date.setTextSize(13); date.setTextColor(0xFF73869A); date.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams dateLp = new LinearLayout.LayoutParams(-1, dp(28));
        dateLp.bottomMargin = dp(16); home.addView(date, dateLp);

        LinearLayout searchBox = new LinearLayout(this);
        searchBox.setGravity(Gravity.CENTER_VERTICAL);
        searchBox.setPadding(dp(16), 0, dp(14), 0);
        searchBox.setBackground(bg(0xDFFFFFFF, 0x99FFFFFF, 26));
        TextView magnify = text("⌕", 25, 0xFF8495A8);
        searchBox.addView(magnify, new LinearLayout.LayoutParams(dp(28), dp(48)));
        search = new EditText(this);
        search.setSingleLine(true); search.setTextSize(14);
        search.setTextColor(0xFF263B52); search.setHintTextColor(0xFF91A0B0);
        search.setHint("Search apps"); search.setBackgroundColor(Color.TRANSPARENT);
        searchBox.addView(search, new LinearLayout.LayoutParams(0, dp(48), 1));
        home.addView(searchBox);

        LinearLayout section = new LinearLayout(this);
        section.setGravity(Gravity.CENTER_VERTICAL);
        TextView appsTitle = text("ALL APPS", 11, 0xFF8999AA);
        appsTitle.setLetterSpacing(.14f);
        section.addView(appsTitle, new LinearLayout.LayoutParams(0, dp(38), 1));
        TextView swipeHint = text("Swipe down for controls", 10, 0xFF9AA8B7);
        section.addView(swipeHint);
        home.addView(section);

        grid = new GridView(this);
        grid.setNumColumns(4); grid.setVerticalSpacing(dp(14));
        grid.setHorizontalSpacing(dp(2)); grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setSelector(android.R.color.transparent); grid.setVerticalScrollBarEnabled(false);
        grid.setPadding(0, dp(4), 0, dp(6));
        adapter = new BaseAdapter() {
            public int getCount() { return shown.size(); }
            public Object getItem(int p) { return shown.get(p); }
            public long getItemId(int p) { return p; }
            public View getView(int p, View old, ViewGroup parent) {
                LinearLayout cell = old instanceof LinearLayout ? (LinearLayout)old : column();
                cell.setGravity(Gravity.CENTER); cell.removeAllViews();
                AppItem a = shown.get(p);
                ImageView icon = new ImageView(MainActivity.this);
                icon.setImageDrawable(a.icon); icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
                cell.addView(icon, new LinearLayout.LayoutParams(dp(50), dp(50)));
                TextView name = text(a.name, 11, 0xFF354B62);
                name.setMaxLines(1); name.setEllipsize(TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(22));
                lp.topMargin = dp(3); cell.addView(name, lp);
                return cell;
            }
        };
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((p,v,pos,id) -> launch(shown.get(pos), v));
        grid.setOnItemLongClickListener((p,v,pos,id) -> { appMenu(shown.get(pos)); return true; });
        home.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));

        dock = new LinearLayout(this);
        dock.setGravity(Gravity.CENTER);
        dock.setBackground(bg(0xDFFFFFFF, 0xAAFFFFFF, 28));
        dock.setPadding(dp(8), dp(7), dp(8), dp(7));
        home.addView(dock, new LinearLayout.LayoutParams(-1, dp(72)));
        root.addView(home);

        // Pull-down panel is an app-owned overlay; Android's native shade remains system-controlled.
        overlay = new FrameLayout(this);
        overlay.setBackgroundColor(0x660C1A2B);
        overlay.setVisibility(View.GONE);
        overlay.setOnClickListener(v -> closePanel());
        controlPanel = column();
        controlPanel.setPadding(dp(18), dp(16), dp(18), dp(18));
        controlPanel.setBackground(bg(0xFFF2F6FB, 0xFFFFFFFF, 30));
        controlPanel.setOnClickListener(v -> {});
        FrameLayout.LayoutParams panelLp = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        panelLp.setMargins(dp(8), dp(8), dp(8), 0);
        overlay.addView(controlPanel, panelLp);
        buildControlPanel();
        root.addView(overlay);

        // Swipe from the top/header area to reveal the custom quick panel.
        final float[] startY = new float[1];
        status.setOnTouchListener((v,e) -> {
            if (e.getAction() == MotionEvent.ACTION_DOWN) { startY[0] = e.getY(); return true; }
            if (e.getAction() == MotionEvent.ACTION_UP) {
                if (e.getY() - startY[0] > dp(18)) openPanel();
                return true;
            }
            return true;
        });
        setContentView(root);

        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s,int st,int c,int a) {}
            public void onTextChanged(CharSequence s,int st,int before,int count) { filterApps(); }
            public void afterTextChanged(Editable s) {}
        });
        loadApps(); updateBattery();
    }

    void buildControlPanel() {
        LinearLayout heading = new LinearLayout(this);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("Control Center", 23, 0xFF1D324A);
        title.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
        heading.addView(title, new LinearLayout.LayoutParams(0, dp(42), 1));
        TextView close = text("×", 28, 0xFF64778C);
        close.setOnClickListener(v -> closePanel());
        heading.addView(close, new LinearLayout.LayoutParams(dp(38), dp(42)));
        controlPanel.addView(heading);
        TextView caption = text("Quick settings", 12, 0xFF8797A8);
        caption.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
        controlPanel.addView(caption, new LinearLayout.LayoutParams(-1, dp(27)));

        GridLayout tiles = new GridLayout(this); tiles.setColumnCount(2);
        controlPanel.addView(tiles);
        addTile(tiles, "◉", "Internet", "Wi-Fi settings", () -> setting(Settings.ACTION_WIFI_SETTINGS));
        addTile(tiles, "ᛒ", "Bluetooth", "Bluetooth settings", () -> setting(Settings.ACTION_BLUETOOTH_SETTINGS));
        addTile(tiles, "ϟ", "Flashlight", "Torch", this::toggleTorch);
        addTile(tiles, "☼", "Display", "Brightness settings", () -> setting(Settings.ACTION_DISPLAY_SETTINGS));
        addTile(tiles, "♫", "Sound", "Sound settings", () -> setting(Settings.ACTION_SOUND_SETTINGS));
        addTile(tiles, "✈", "Airplane mode", "Network settings", () -> setting(Settings.ACTION_AIRPLANE_MODE_SETTINGS));

        TextView volumeTitle = text("Media volume", 12, 0xFF657A90);
        volumeTitle.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(-1, dp(34));
        vlp.topMargin = dp(8); controlPanel.addView(volumeTitle, vlp);
        AudioManager audio = (AudioManager)getSystemService(AUDIO_SERVICE);
        SeekBar volume = new SeekBar(this);
        volume.setMax(audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
        volume.setProgress(audio.getStreamVolume(AudioManager.STREAM_MUSIC));
        volume.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar b,int p,boolean user) { if(user) audio.setStreamVolume(AudioManager.STREAM_MUSIC,p,0); }
            public void onStartTrackingTouch(SeekBar b) {}
            public void onStopTrackingTouch(SeekBar b) {}
        });
        controlPanel.addView(volume, new LinearLayout.LayoutParams(-1, dp(40)));
        TextView note = text("Some controls open Android settings", 10, 0xFF97A5B3);
        controlPanel.addView(note, new LinearLayout.LayoutParams(-1, dp(25)));
    }

    void addTile(GridLayout grid, String symbol, String name, String sub, Runnable action) {
        LinearLayout tile = column();
        tile.setGravity(Gravity.CENTER_VERTICAL);
        tile.setPadding(dp(13), dp(7), dp(8), dp(7));
        tile.setBackground(bg(Color.WHITE, 0xFFDDE6EF, 19));
        TextView main = text(symbol + "   " + name, 14, 0xFF2A4058);
        main.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
        tile.addView(main, new LinearLayout.LayoutParams(-1, dp(24)));
        TextView detail = text(sub, 10, 0xFF8A9AAA);
        detail.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
        tile.addView(detail, new LinearLayout.LayoutParams(-1, dp(17)));
        tile.setOnClickListener(v -> action.run()); animatePress(tile);
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
        lp.width = (getResources().getDisplayMetrics().widthPixels - dp(70)) / 2;
        lp.height = dp(60); lp.setMargins(dp(3), dp(3), dp(3), dp(3));
        grid.addView(tile, lp);
    }

    void toggleTorch() {
        try {
            CameraManager cm = (CameraManager)getSystemService(CAMERA_SERVICE);
            String[] ids = cm.getCameraIdList();
            if (ids.length == 0) throw new Exception();
            torchOn = !torchOn; cm.setTorchMode(ids[0], torchOn);
            Toast.makeText(this, torchOn ? "Flashlight on" : "Flashlight off", Toast.LENGTH_SHORT).show();
        } catch (Exception e) { Toast.makeText(this, "Flashlight unavailable", Toast.LENGTH_SHORT).show(); }
    }
    void setting(String action) {
        try { startActivity(new Intent(action)); }
        catch (Exception e) { Toast.makeText(this, "Setting unavailable", Toast.LENGTH_SHORT).show(); }
    }
    void openPanel() {
        if (panelOpen) return;
        panelOpen = true; overlay.setVisibility(View.VISIBLE); overlay.setAlpha(0f);
        controlPanel.setTranslationY(-dp(300));
        overlay.animate().alpha(1f).setDuration(150).start();
        controlPanel.animate().translationY(0).setDuration(280).setInterpolator(new DecelerateInterpolator(2)).start();
    }
    void closePanel() {
        if (!panelOpen) return;
        panelOpen = false;
        controlPanel.animate().translationY(-dp(300)).setDuration(190).start();
        overlay.animate().alpha(0f).setDuration(190).withEndAction(() -> overlay.setVisibility(View.GONE)).start();
    }

    void loadApps() {
        new Thread(() -> {
            ArrayList<AppItem> result = new ArrayList<>();
            PackageManager pm = getPackageManager();
            Intent query = new Intent(Intent.ACTION_MAIN);
            query.addCategory(Intent.CATEGORY_LAUNCHER);
            for (ResolveInfo info : pm.queryIntentActivities(query, 0)) {
                if (info.activityInfo.packageName.equals(getPackageName())) continue;
                AppItem item = new AppItem();
                item.name = info.loadLabel(pm).toString();
                item.pkg = info.activityInfo.packageName; item.cls = info.activityInfo.name;
                item.icon = info.loadIcon(pm); result.add(item);
            }
            Collections.sort(result, (a,b) -> a.name.compareToIgnoreCase(b.name));
            runOnUiThread(() -> { apps.clear(); apps.addAll(result); filterApps(); fillDock(); });
        }).start();
    }
    void filterApps() {
        if (search == null || adapter == null) return;
        String q = search.getText().toString().toLowerCase(Locale.ROOT).trim();
        shown.clear();
        for (AppItem a : apps) if (a.name.toLowerCase(Locale.ROOT).contains(q)) shown.add(a);
        adapter.notifyDataSetChanged();
    }
    void launch(AppItem a, View source) {
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.addCategory(Intent.CATEGORY_LAUNCHER); i.setClassName(a.pkg, a.cls);
        try {
            startActivity(i, ActivityOptions.makeScaleUpAnimation(source,0,0,source.getWidth(),source.getHeight()).toBundle());
        } catch (Exception e) { try { startActivity(i); } catch (Exception ignored) {} }
    }
    Set<String> pinned() {
        return new HashSet<>(getPreferences(0).getStringSet("dock_apps", new HashSet<>()));
    }
    void fillDock() {
        if (dock == null) return;
        dock.removeAllViews(); Set<String> saved = pinned(); int count = 0;
        for (AppItem a : apps) if (saved.contains(a.pkg)) {
            ImageView icon = new ImageView(this); icon.setImageDrawable(a.icon);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER); icon.setPadding(dp(7),dp(3),dp(7),dp(3));
            icon.setContentDescription(a.name); icon.setOnClickListener(v -> launch(a,v));
            icon.setOnLongClickListener(v -> { appMenu(a); return true; });
            animatePress(icon); dock.addView(icon,new LinearLayout.LayoutParams(0,-1,1)); count++;
        }
        if (count == 0) dock.addView(text("Hold an app icon to pin it here",12,0xFF8192A4),
            new LinearLayout.LayoutParams(-1,-1));
    }
    void appMenu(AppItem a) {
        Set<String> saved = pinned();
        String pin = saved.contains(a.pkg) ? "Remove from dock" : "Pin to dock";
        new AlertDialog.Builder(this).setTitle(a.name)
            .setItems(new String[]{pin,"App info","Uninstall"},(d,w) -> {
                Uri uri = Uri.parse("package:" + a.pkg);
                if (w == 0) {
                    if (saved.contains(a.pkg)) saved.remove(a.pkg);
                    else if (saved.size() < 5) saved.add(a.pkg);
                    else { Toast.makeText(this,"Dock is full",Toast.LENGTH_SHORT).show(); return; }
                    getPreferences(0).edit().putStringSet("dock_apps",saved).apply(); fillDock();
                } else if (w == 1) settingWithUri(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,uri);
                else try { startActivity(new Intent(Intent.ACTION_DELETE,uri)); }
                     catch (Exception e) { Toast.makeText(this,"Unable to uninstall",Toast.LENGTH_SHORT).show(); }
            }).show();
    }
    void settingWithUri(String action, Uri uri) {
        try { startActivity(new Intent(action,uri)); }
        catch (Exception e) { Toast.makeText(this,"Unable to open app info",Toast.LENGTH_SHORT).show(); }
    }
    void updateBattery() {
        Intent i = registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (i != null && battery != null) {
            int level = i.getIntExtra("level",0), scale = i.getIntExtra("scale",100);
            battery.setText("●  " + (level * 100 / Math.max(1,scale)) + "%");
        }
    }
    @Override protected void onResume() {
        super.onResume();
        updateBattery();
        if (grid != null) loadApps();
    }
    @Override public void onBackPressed() {
        if (panelOpen) closePanel();
        else if (search != null && search.length() > 0) search.setText("");
        else super.onBackPressed();
    }
}