package com.glass.launcher;

import android.app.*;
import android.content.*;
import android.content.pm.ResolveInfo;
import android.graphics.*;
import android.graphics.drawable.*;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.*;
import android.view.*;
import android.view.animation.*;
import android.widget.*;
import java.util.*;

public class MainActivity extends Activity {
  static class App { String name, pkg, cls; Drawable icon; }
  final List<App> all = new ArrayList<>(), shown = new ArrayList<>();
  LinearLayout dock, panel, home;
  EditText search;
  TextView battery;
  BaseAdapter adapter;
  boolean torch;

  int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

  // Glass: translucent gradient plus a bright edge. No live blur, so it stays cheap.
  Drawable glass(int radius, int alpha) {
    GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
        new int[]{Color.argb(alpha + 30, 255, 255, 255), Color.argb(alpha, 190, 220, 255)});
    g.setCornerRadius(dp(radius));
    g.setStroke(dp(1), 0x66FFFFFF);
    return g;
  }

  TextView text(String s, int size) {
    TextView t = new TextView(this);
    t.setText(s); t.setTextSize(size); t.setTextColor(Color.WHITE); t.setGravity(Gravity.CENTER);
    return t;
  }

  LinearLayout column() {
    LinearLayout l = new LinearLayout(this);
    l.setOrientation(LinearLayout.VERTICAL);
    return l;
  }

  void bounce(View v) {
    v.setOnTouchListener((x, e) -> {
      int a = e.getAction();
      if (a == MotionEvent.ACTION_DOWN) x.animate().scaleX(.9f).scaleY(.9f).setDuration(90).start();
      if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL)
        x.animate().scaleX(1).scaleY(1).setDuration(260).setInterpolator(new OvershootInterpolator(3)).start();
      return false;
    });
  }

  @Override public void onCreate(Bundle b) {
    super.onCreate(b);
    FrameLayout root = new FrameLayout(this);
    root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TR_BL,
        new int[]{0xFF123C69, 0xFF5B4B8A, 0xFF0E7C7B}));

    home = column();
    home.setPadding(dp(12), dp(12), dp(12), dp(12));

    LinearLayout header = column();
    TextClock clock = new TextClock(this);
    clock.setTextSize(64); clock.setTextColor(Color.WHITE); clock.setGravity(Gravity.CENTER);
    clock.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
    TextClock date = new TextClock(this);
    date.setFormat12Hour("EEEE, d MMMM"); date.setFormat24Hour("EEEE, d MMMM");
    date.setTextColor(Color.WHITE); date.setGravity(Gravity.CENTER);
    battery = text("", 13);
    header.addView(clock); header.addView(date); header.addView(battery);
    header.addView(text("Swipe down here for controls", 11));
    final float[] y = new float[1];
    header.setOnTouchListener((v, e) -> {
      if (e.getAction() == MotionEvent.ACTION_DOWN) y[0] = e.getY();
      if (e.getAction() == MotionEvent.ACTION_UP && e.getY() - y[0] > dp(40)) showPanel(true);
      return true;
    });
    home.addView(header);

    search = new EditText(this);
    search.setHint("Search apps"); search.setSingleLine(true);
    search.setTextColor(Color.WHITE); search.setHintTextColor(0xCCFFFFFF);
    search.setBackground(glass(24, 40)); search.setPadding(dp(18), dp(10), dp(18), dp(10));
    search.addTextChangedListener(new TextWatcher() {
      public void beforeTextChanged(CharSequence s, int a, int c, int d) {}
      public void onTextChanged(CharSequence s, int a, int c, int d) { filter(); }
      public void afterTextChanged(Editable s) {}
    });
    home.addView(search);

    GridView grid = new GridView(this);
    grid.setNumColumns(4); grid.setVerticalSpacing(dp(16));
    grid.setVerticalScrollBarEnabled(false); grid.setPadding(0, dp(16), 0, dp(8));
    adapter = new BaseAdapter() {
      public int getCount() { return shown.size(); }
      public Object getItem(int i) { return shown.get(i); }
      public long getItemId(int i) { return i; }
      public View getView(int i, View old, ViewGroup p) {
        TextView t = old != null ? (TextView) old : text("", 12);
        App a = shown.get(i);
        a.icon.setBounds(0, 0, dp(54), dp(54));
        t.setCompoundDrawables(null, a.icon, null, null);
        t.setText(a.name); t.setMaxLines(1); t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
      }
    };
    grid.setAdapter(adapter);
    grid.setOnItemClickListener((p, v, i, id) -> open(shown.get(i), v));
    grid.setOnItemLongClickListener((p, v, i, id) -> { menu(shown.get(i)); return true; });
    home.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));

    dock = new LinearLayout(this);
    dock.setBackground(glass(32, 45)); dock.setPadding(dp(8), dp(12), dp(8), dp(12));
    home.addView(dock, new LinearLayout.LayoutParams(-1, dp(82)));
    root.addView(home);

    panel = column();
    panel.setBackground(glass(32, 70)); panel.setPadding(dp(18), dp(18), dp(18), dp(18));
    // Solid tint underneath keeps the controls readable over the icons.
    LinearLayout shade = column();
    shade.setBackgroundColor(0xE6101C33);
    GridLayout tiles = new GridLayout(this);
    tiles.setColumnCount(2);
    panel.addView(tiles);
    tile(tiles, "\uD83D\uDD26\nTorch", () -> {
      try {
        CameraManager c = (CameraManager) getSystemService(CAMERA_SERVICE);
        c.setTorchMode(c.getCameraIdList()[0], torch = !torch);
      } catch (Exception e) { Toast.makeText(this, "Torch unavailable", Toast.LENGTH_SHORT).show(); }
    });
    tile(tiles, "\uD83D\uDCF6\nWi-Fi", () -> go(new Intent(Settings.ACTION_WIFI_SETTINGS)));
    tile(tiles, "\uD83C\uDFA7\nBluetooth", () -> go(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)));
    tile(tiles, "\u2600\uFE0F\nBrightness", () -> go(new Intent(Settings.ACTION_DISPLAY_SETTINGS)));
    tile(tiles, "\u23EE\nPrevious", () -> media(KeyEvent.KEYCODE_MEDIA_PREVIOUS));
    tile(tiles, "\u23EF\nPlay / pause", () -> media(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE));
    tile(tiles, "\u23ED\nNext", () -> media(KeyEvent.KEYCODE_MEDIA_NEXT));
    tile(tiles, "\u2715\nClose", () -> showPanel(false));
    AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
    panel.addView(text("Media volume", 13));
    SeekBar vol = new SeekBar(this);
    vol.setMax(am.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
    vol.setProgress(am.getStreamVolume(AudioManager.STREAM_MUSIC));
    vol.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      public void onProgressChanged(SeekBar s, int p, boolean user) {
        if (user) am.setStreamVolume(AudioManager.STREAM_MUSIC, p, 0);
      }
      public void onStartTrackingTouch(SeekBar s) {}
      public void onStopTrackingTouch(SeekBar s) {}
    });
    vol.setMinimumHeight(dp(56)); vol.setScaleY(1.6f);
    panel.addView(vol, new LinearLayout.LayoutParams(-1, dp(56)));
    FrameLayout overlay = new FrameLayout(this);
    shade.addView(panel);
    overlay.addView(shade, new FrameLayout.LayoutParams(-1, -2));
    overlay.setVisibility(View.GONE);
    overlay.setOnClickListener(v -> showPanel(false));
    root.addView(overlay);
    setContentView(root);
  }

  void tile(GridLayout grid, String label, Runnable r) {
    TextView t = text(label, 15);
    t.setBackground(glass(28, 40));
    t.setOnClickListener(v -> r.run()); bounce(t);
    GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
    lp.width = (getResources().getDisplayMetrics().widthPixels - dp(68)) / 2;
    lp.height = dp(78);
    lp.setMargins(dp(4), dp(4), dp(4), dp(4));
    grid.addView(t, lp);
  }

  void media(int key) {
    AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
    am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key));
    am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
  }

  void showPanel(boolean show) {
    View overlay = (View) panel.getParent().getParent();
    if (show) {
      overlay.setVisibility(View.VISIBLE); overlay.setAlpha(0); overlay.setTranslationY(-dp(80));
      overlay.animate().alpha(1).translationY(0).setDuration(280)
          .setInterpolator(new DecelerateInterpolator(2)).withEndAction(null).start();
    } else {
      overlay.animate().alpha(0).translationY(-dp(80)).setDuration(200)
          .withEndAction(() -> overlay.setVisibility(View.GONE)).start();
    }
  }

  void go(Intent i) {
    try { startActivity(i); }
    catch (Exception e) { Toast.makeText(this, "Can't open this on your phone", Toast.LENGTH_SHORT).show(); }
  }

  void open(App a, View v) {
    Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        .setClassName(a.pkg, a.cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    try {
      startActivity(i, ActivityOptions.makeScaleUpAnimation(v, 0, 0, v.getWidth(), v.getHeight()).toBundle());
    } catch (Exception e) { load(); }
  }

  Set<String> pinned() {
    return new HashSet<>(getPreferences(0).getStringSet("dock", new HashSet<>()));
  }

  void menu(App a) {
    Set<String> p = pinned();
    String[] items = {p.contains(a.pkg) ? "Remove from dock" : "Add to dock", "App info", "Uninstall"};
    new AlertDialog.Builder(this).setTitle(a.name).setItems(items, (d, w) -> {
      Uri u = Uri.parse("package:" + a.pkg);
      if (w == 1) go(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, u));
      else if (w == 2) go(new Intent(Intent.ACTION_DELETE, u));
      else {
        if (!p.remove(a.pkg)) {
          if (p.size() >= 4) { Toast.makeText(this, "Dock is full (4 apps)", Toast.LENGTH_SHORT).show(); return; }
          p.add(a.pkg);
        }
        getPreferences(0).edit().putStringSet("dock", p).apply();
        fillDock();
      }
    }).show();
  }

  void fillDock() {
    dock.removeAllViews();
    Set<String> p = pinned();
    for (App a : all) {
      if (!p.contains(a.pkg)) continue;
      ImageView v = new ImageView(this);
      v.setImageDrawable(a.icon);
      v.setOnClickListener(x -> open(a, x));
      v.setOnLongClickListener(x -> { menu(a); return true; });
      bounce(v);
      dock.addView(v, new LinearLayout.LayoutParams(0, -1, 1));
    }
    if (dock.getChildCount() == 0)
      dock.addView(text("Hold an app to add it here", 13), new LinearLayout.LayoutParams(-1, -1));
  }

  // Draws each icon once into a small rounded bitmap so scrolling stays smooth.
  Drawable rounded(Drawable d) {
    int s = dp(54);
    Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(b);
    Path path = new Path();
    path.addRoundRect(0, 0, s, s, s * .24f, s * .24f, Path.Direction.CW);
    c.clipPath(path);
    d.setBounds(0, 0, s, s); d.draw(c);
    return new BitmapDrawable(getResources(), b);
  }

  void load() {
    new Thread(() -> {
      List<App> found = new ArrayList<>();
      Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
      for (ResolveInfo r : getPackageManager().queryIntentActivities(q, 0)) {
        if (r.activityInfo.packageName.equals(getPackageName())) continue;
        App a = new App();
        a.name = r.loadLabel(getPackageManager()).toString();
        a.pkg = r.activityInfo.packageName; a.cls = r.activityInfo.name;
        a.icon = rounded(r.loadIcon(getPackageManager()));
        found.add(a);
      }
      found.sort((x, z) -> x.name.compareToIgnoreCase(z.name));
      runOnUiThread(() -> { all.clear(); all.addAll(found); filter(); fillDock(); });
    }).start();
  }

  void filter() {
    String q = search.getText().toString().toLowerCase();
    shown.clear();
    for (App a : all) if (a.name.toLowerCase().contains(q)) shown.add(a);
    adapter.notifyDataSetChanged();
  }

  @Override protected void onResume() {
    super.onResume();
    load();
    Intent i = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
    if (i != null) battery.setText("Battery " + i.getIntExtra("level", 0) * 100 / i.getIntExtra("scale", 100) + "%");
  }

  @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); search.setText(""); showPanel(false); }

  @Override public void onBackPressed() { search.setText(""); showPanel(false); }
}
