package com.glass.launcher;

import android.app.*;
import android.content.*;
import android.content.pm.*;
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
    static class App { String name,pkg,cls; Drawable icon; }
    final ArrayList<App> all=new ArrayList<>(), filtered=new ArrayList<>();
    FrameLayout root, homeLayer, drawerLayer, quickLayer, settingsLayer;
    LinearLayout home, homeApps, dock, quickPanel, settingsBody;
    GridView appGrid;
    EditText drawerSearch;
    TextView pageTitle;
    int columns=4, accent=0xFF3987E8;
    boolean torch=false, drawerOpen=false, quickOpen=false, settingsOpen=false, animations=true;
    float downX,downY;
    int dp(float n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}
    GradientDrawable shape(int color,int stroke,int radius){
        GradientDrawable d=new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(radius));
        if(stroke!=0)d.setStroke(dp(1),stroke); return d;
    }
    TextView label(String s,float size,int color){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);
        t.setGravity(Gravity.CENTER);return t;
    }
    LinearLayout vertical(){LinearLayout l=new LinearLayout(this);l.setOrientation(1);return l;}
    LinearLayout horizontal(){LinearLayout l=new LinearLayout(this);l.setOrientation(0);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    void press(View v){
        v.setOnTouchListener((view,e)->{
            if(e.getAction()==MotionEvent.ACTION_DOWN){
                view.animate().scaleX(.965f).scaleY(.965f).setDuration(85).start();
                view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            }else if(e.getAction()==MotionEvent.ACTION_UP||e.getAction()==MotionEvent.ACTION_CANCEL){
                view.animate().scaleX(1f).scaleY(1f).setDuration(210).setInterpolator(new OvershootInterpolator(1.15f)).start();
            }return false;
        });
    }
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        getWindow().setStatusBarColor(0xFFEAF0F8);getWindow().setNavigationBarColor(0xFFF4F6FA);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        columns=getPreferences(0).getInt("columns",4);
        root=new FrameLayout(this);
        GradientDrawable wallpaper=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            new int[]{0xFFE8F2FF,0xFFF2ECF8,0xFFE8F4F0});
        root.setBackground(wallpaper);
        buildHome();buildDrawer();buildQuickPanel();buildSettings();
        setContentView(root);
        loadApps();
    }
    void buildHome(){
        homeLayer=new FrameLayout(this);
        home=vertical();home.setPadding(dp(20),dp(8),dp(20),dp(12));
        LinearLayout top=horizontal();
        ImageView logo=new ImageView(this);logo.setImageResource(R.drawable.ic_glass_launcher);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        top.addView(logo,new LinearLayout.LayoutParams(dp(29),dp(29)));
        TextView brand=label("GLASSLAUNCHER",11,0xFF526D88);brand.setGravity(Gravity.LEFT|Gravity.CENTER_VERTICAL);
        brand.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));brand.setLetterSpacing(.13f);
        LinearLayout.LayoutParams brandLp=new LinearLayout.LayoutParams(0,dp(30),1);
        brandLp.leftMargin=dp(8);top.addView(brand,brandLp);
        TextView battery=label("◉  --%",12,0xFF73869B);top.addView(battery,new LinearLayout.LayoutParams(-2,dp(30)));
        Intent bat=registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if(bat!=null){int lv=bat.getIntExtra("level",0),sc=bat.getIntExtra("scale",100);battery.setText("◉  "+(lv*100/Math.max(sc,1))+"%");}
        home.addView(top);
        TextClock clock=new TextClock(this);clock.setFormat12Hour("h:mm");clock.setFormat24Hour("HH:mm");
        clock.setTextSize(64);clock.setTextColor(0xFF20354B);clock.setGravity(Gravity.CENTER);
        clock.setTypeface(Typeface.create("sans-serif-light",0));
        home.addView(clock,new LinearLayout.LayoutParams(-1,dp(82)));
        TextClock date=new TextClock(this);date.setFormat12Hour("EEEE, d MMMM");date.setFormat24Hour("EEEE, d MMMM");
        date.setTextSize(13);date.setTextColor(0xFF7A8DA2);date.setGravity(Gravity.CENTER);
        home.addView(date,new LinearLayout.LayoutParams(-1,dp(25)));
        LinearLayout widget=horizontal();widget.setPadding(dp(16),dp(10),dp(16),dp(10));
        widget.setBackground(shape(0xBFFFFFFF,0x99FFFFFF,23));
        LinearLayout wtxt=vertical();
        TextView wt=label("Good day",16,0xFF30465D);wt.setGravity(Gravity.LEFT|Gravity.CENTER_VERTICAL);
        TextView ws=label("Your space, flowing naturally",11,0xFF8A9BAE);ws.setGravity(Gravity.LEFT|Gravity.CENTER_VERTICAL);
        wtxt.addView(wt);wtxt.addView(ws);
        widget.addView(wtxt,new LinearLayout.LayoutParams(0,dp(48),1));
        TextView orb=label("✦",25,accent);widget.addView(orb,new LinearLayout.LayoutParams(dp(48),dp(48)));
        LinearLayout.LayoutParams wlp=new LinearLayout.LayoutParams(-1,dp(70));wlp.topMargin=dp(18);home.addView(widget,wlp);
        LinearLayout srch=horizontal();srch.setPadding(dp(15),0,dp(15),0);srch.setBackground(shape(0xDFFFFFFF,0x88FFFFFF,25));
        TextView mag=label("⌕",25,0xFF7D91A6);srch.addView(mag,new LinearLayout.LayoutParams(dp(28),dp(48)));
        TextView hint=label("Search apps and more",13,0xFF899BAF);hint.setGravity(Gravity.LEFT|Gravity.CENTER_VERTICAL);
        srch.addView(hint,new LinearLayout.LayoutParams(0,dp(48),1));
        TextView mic=label("◉",17,0xFF8799AD);srch.addView(mic,new LinearLayout.LayoutParams(dp(28),dp(48)));
        srch.setOnClickListener(v->openDrawer());press(srch);
        LinearLayout.LayoutParams slp=new LinearLayout.LayoutParams(-1,dp(50));slp.topMargin=dp(14);home.addView(srch,slp);
        LinearLayout row=horizontal();row.setPadding(dp(2),dp(10),dp(2),dp(5));
        TextView fav=label("Favourites",14,0xFF344B62);fav.setGravity(Gravity.LEFT|Gravity.CENTER_VERTICAL);
        row.addView(fav,new LinearLayout.LayoutParams(0,dp(30),1));
        TextView allBtn=label("All apps  ›",12,accent);allBtn.setOnClickListener(v->openDrawer());row.addView(allBtn);
        home.addView(row);
        homeApps=vertical();homeApps.setGravity(Gravity.TOP);home.addView(homeApps,new LinearLayout.LayoutParams(-1,0,1));
        dock=horizontal();dock.setGravity(Gravity.CENTER);dock.setPadding(dp(7),dp(6),dp(7),dp(6));
        dock.setBackground(shape(0xDFFFFFFF,0xAAFFFFFF,25));
        home.addView(dock,new LinearLayout.LayoutParams(-1,dp(68)));
        TextView gesture=label("Swipe up for apps   •   Swipe down for Control Center",10,0xFF91A1B1);
        LinearLayout.LayoutParams glp=new LinearLayout.LayoutParams(-1,dp(24));home.addView(gesture,glp);
        homeLayer.addView(home);root.addView(homeLayer);
    }
    void buildDrawer(){
        drawerLayer=new FrameLayout(this);drawerLayer.setVisibility(View.GONE);
        drawerLayer.setBackgroundColor(0xFFF0F4FA);
        LinearLayout body=vertical();body.setPadding(dp(18),dp(20),dp(18),dp(12));
        LinearLayout head=horizontal();
        TextView back=label("‹",34,0xFF263D55);back.setOnClickListener(v->closeDrawer());
        head.addView(back,new LinearLayout.LayoutParams(dp(42),dp(45)));
        pageTitle=label("All apps",24,0xFF233A52);pageTitle.setGravity(Gravity.LEFT|Gravity.CENTER_VERTICAL);
        head.addView(pageTitle,new LinearLayout.LayoutParams(0,dp(45),1));
        TextView gear=label("⚙",21,0xFF61768C);gear.setOnClickListener(v->openSettings());
        head.addView(gear,new LinearLayout.LayoutParams(dp(42),dp(45)));body.addView(head);
        LinearLayout search=horizontal();search.setPadding(dp(14),0,dp(12),0);search.setBackground(shape(Color.WHITE,0xFFE3EAF2,20));
        TextView glass=label("⌕",23,0xFF8798AA);search.addView(glass,new LinearLayout.LayoutParams(dp(27),dp(48)));
        drawerSearch=new EditText(this);drawerSearch.setSingleLine(true);drawerSearch.setTextSize(14);
        drawerSearch.setTextColor(0xFF273D54);drawerSearch.setHintTextColor(0xFF98A6B5);
        drawerSearch.setHint("Search all apps");drawerSearch.setBackgroundColor(Color.TRANSPARENT);
        search.addView(drawerSearch,new LinearLayout.LayoutParams(0,dp(48),1));
        LinearLayout.LayoutParams qlp=new LinearLayout.LayoutParams(-1,dp(50));qlp.topMargin=dp(14);body.addView(search,qlp);
        appGrid=new GridView(this);appGrid.setNumColumns(columns);appGrid.setVerticalSpacing(dp(14));
        appGrid.setHorizontalSpacing(dp(3));appGrid.setSelector(android.R.color.transparent);
        appGrid.setVerticalScrollBarEnabled(false);appGrid.setPadding(0,dp(14),0,0);
        appGrid.setAdapter(new BaseAdapter(){
            public int getCount(){return filtered.size();}public Object getItem(int p){return filtered.get(p);}
            public long getItemId(int p){return p;}
            public View getView(int p,View old,ViewGroup parent){
                App a=filtered.get(p);LinearLayout cell=vertical();cell.setGravity(Gravity.CENTER);
                ImageView iv=new ImageView(MainActivity.this);iv.setImageDrawable(a.icon);iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                cell.addView(iv,new LinearLayout.LayoutParams(dp(48),dp(48)));
                TextView name=label(a.name,11,0xFF354B62);name.setSingleLine(true);name.setEllipsize(TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(-1,dp(24));np.topMargin=dp(4);cell.addView(name,np);
                return cell;
            }
        });
        appGrid.setOnItemClickListener((p,v,pos,id)->launch(filtered.get(pos),v));
        appGrid.setOnItemLongClickListener((p,v,pos,id)->{appOptions(filtered.get(pos));return true;});
        body.addView(appGrid,new LinearLayout.LayoutParams(-1,0,1));
        drawerLayer.addView(body);root.addView(drawerLayer);
        drawerSearch.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int st,int c,int a){}
            public void onTextChanged(CharSequence s,int st,int before,int count){filter(s.toString());}
            public void afterTextChanged(Editable e){}
        });
    }
    void buildQuickPanel(){
        quickLayer=new FrameLayout(this);quickLayer.setVisibility(View.GONE);quickLayer.setBackgroundColor(0x880D1A2A);
        quickLayer.setOnClickListener(v->closeQuick());
        quickPanel=vertical();quickPanel.setPadding(dp(18),dp(17),dp(18),dp(18));
        quickPanel.setBackground(shape(0xF5F4F7FC,0xFFFFFFFF,30));quickPanel.setOnClickListener(v->{});
        LinearLayout title=horizontal();
        TextView ttl=label("Control Center",23,0xFF20364D);ttl.setGravity(Gravity.LEFT|Gravity.CENTER_VERTICAL);
        title.addView(ttl,new LinearLayout.LayoutParams(0,dp(42),1));
        TextView close=label("×",28,0xFF647A91);close.setOnClickListener(v->closeQuick());title.addView(close,new LinearLayout.LayoutParams(dp(40),dp(42)));
        quickPanel.addView(title);
        TextView sub=label("Sunday, 27 December",12,0xFF8293A6);sub.setGravity(Gravity.LEFT|Gravity.CENTER_VERTICAL);
        quickPanel.addView(sub,new LinearLayout.LayoutParams(-1,dp(27)));
        GridLayout tiles=new GridLayout(this);tiles.setColumnCount(2);quickPanel.addView(tiles);
        tile(tiles,"◉","Internet","Wi-Fi & network",()->openSetting(Settings.ACTION_WIFI_SETTINGS));
        tile(tiles,"ᛒ","Bluetooth","Connected devices",()->openSetting(Settings.ACTION_BLUETOOTH_SETTINGS));
        tile(tiles,"ϟ","Flashlight","Tap to toggle",this::toggleTorch);
        tile(tiles,"◐","Dark mode","Display appearance",()->openSetting(Settings.ACTION_DISPLAY_SETTINGS));
        tile(tiles,"✈","Airplane mode","Wireless settings",()->openSetting(Settings.ACTION_AIRPLANE_MODE_SETTINGS));
        tile(tiles,"⌁","Location","Location settings",()->openSetting(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
        TextView vol=label("Media volume",12,0xFF657A90);vol.setGravity(Gravity.LEFT|Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams vlp=new LinearLayout.LayoutParams(-1,dp(34));vlp.topMargin=dp(9);quickPanel.addView(vol,vlp);
        AudioManager am=(AudioManager)getSystemService(AUDIO_SERVICE);SeekBar seek=new SeekBar(this);
        seek.setMax(am.getStreamMaxVolume(AudioManager.STREAM_MUSIC));seek.setProgress(am.getStreamVolume(AudioManager.STREAM_MUSIC));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar b,int p,boolean u){if(u)am.setStreamVolume(AudioManager.STREAM_MUSIC,p,0);}
            public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}
        });quickPanel.addView(seek,new LinearLayout.LayoutParams(-1,dp(40)));
        TextView settings=label("Quick panel settings  ›",12,accent);settings.setOnClickListener(v->{closeQuick();openSettings();});
        quickPanel.addView(settings,new LinearLayout.LayoutParams(-1,dp(35)));
        FrameLayout.LayoutParams pp=new FrameLayout.LayoutParams(-1,-2,Gravity.TOP);pp.setMargins(dp(8),dp(8),dp(8),0);
        quickLayer.addView(quickPanel,pp);root.addView(quickLayer);
    }
    void tile(GridLayout g,String icon,String name,String detail,Runnable run){
        LinearLayout box=vertical();box.setPadding(dp(13),dp(7),dp(8),dp(7));box.setGravity(Gravity.CENTER_VERTICAL);
        box.setBackground(shape(0xFFFFFFFF,0xFFDCE5EF,18));
        TextView a=label(icon+"   "+name,14,0xFF2B4057);a.setGravity(Gravity.LEFT|Gravity.CENTER_VERTICAL);
        box.addView(a,new LinearLayout.LayoutParams(-1,dp(24)));
        TextView b=label(detail,10,0xFF8B9BAD);b.setGravity(Gravity.LEFT|Gravity.CENTER_VERTICAL);
        box.addView(b,new LinearLayout.LayoutParams(-1,dp(17)));
        box.setOnClickListener(v->run.run());press(box);
        GridLayout.LayoutParams lp=new GridLayout.LayoutParams();lp.width=(getResources().getDisplayMetrics().widthPixels-dp(68))/2;
        lp.height=dp(60);lp.setMargins(dp(3),dp(3),dp(3),dp(3));g.addView(box,lp);
    }
    void buildSettings(){
        settingsLayer=new FrameLayout(this);settingsLayer.setVisibility(View.GONE);settingsLayer.setBackgroundColor(0xFFF1F5FA);
        LinearLayout page=vertical();page.setPadding(dp(20),dp(18),dp(20),dp(15));
        LinearLayout head=horizontal();TextView back=label("‹",34,0xFF263D55);back.setOnClickListener(v->closeSettings());
        head.addView(back,new LinearLayout.LayoutParams(dp(42),dp(48)));
        TextView title=label("Settings",25,0xFF20364D);title.setGravity(Gravity.LEFT|Gravity.CENTER_VERTICAL);
        head.addView(title);page.addView(head);
        ScrollView scroll=new ScrollView(this);settingsBody=vertical();settingsBody.setPadding(0,dp(12),0,dp(12));
        settingRow("Home screen layout","Choose the app grid",()->{
            String[] opts={"3 columns","4 columns","5 columns"};
            new AlertDialog.Builder(this).setTitle("App grid").setSingleChoiceItems(opts,columns-3,(d,w)->{
                columns=w+3;getPreferences(0).edit().putInt("columns",columns).apply();
                appGrid.setNumColumns(columns);d.dismiss();
            }).setNegativeButton("Cancel",null).show();
        });
        settingRow("Wallpaper & style","Choose a soft ColorOS-inspired palette",()->{
            String[] names={"Ocean blue","Lavender","Mint","Midnight"};
            int[] colors={0xFF3987E8,0xFF9276D8,0xFF3B9B83,0xFF607FBA};
            new AlertDialog.Builder(this).setTitle("Accent color").setItems(names,(d,w)->{
                accent=colors[w];getPreferences(0).edit().putInt("accent",accent).apply();
                Toast.makeText(this,"Accent updated",Toast.LENGTH_SHORT).show();
            }).show();
        });
        settingRow("Animations","Elastic touch feedback and app launch motion",()->{
            animations=!animations;Toast.makeText(this,animations?"Animations enabled":"Animations reduced",Toast.LENGTH_SHORT).show();
        });
        settingRow("Default Home app","Set GlassLauncher as your phone's launcher",()->openSetting(Settings.ACTION_HOME_SETTINGS));
        settingRow("App info","Permissions and storage",()->openSetting(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())));
        settingRow("About GlassLauncher","ColorOS-inspired Android home environment",()->new AlertDialog.Builder(this).setTitle("GlassLauncher").setMessage("A native Android launcher experience inspired by ColorOS 17 Living Flow design.").setPositiveButton("OK",null).show());
        scroll.addView(settingsBody);page.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        settingsLayer.addView(page);root.addView(settingsLayer);
    }
    void settingRow(String name,String desc,Runnable action){
        LinearLayout row=vertical();row.setPadding(dp(15),dp(10),dp(15),dp(10));row.setBackground(shape(Color.WHITE,0xFFE5EBF2,18));
        TextView n=label(name,15,0xFF2B4057);n.setGravity(Gravity.LEFT|Gravity.CENTER_VERTICAL);row.addView(n);
        TextView d=label(desc,11,0xFF8A9BAC);d.setGravity(Gravity.LEFT|Gravity.CENTER_VERTICAL);row.addView(d);
        row.setOnClickListener(v->action.run());press(row);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(66));lp.bottomMargin=dp(9);settingsBody.addView(row,lp);
    }
    void loadApps(){
        new Thread(()->{
            PackageManager pm=getPackageManager();Intent q=new Intent(Intent.ACTION_MAIN);q.addCategory(Intent.CATEGORY_LAUNCHER);
            ArrayList<App> result=new ArrayList<>();
            for(ResolveInfo ri:pm.queryIntentActivities(q,0)){
                if(ri.activityInfo.packageName.equals(getPackageName()))continue;
                App a=new App();a.name=ri.loadLabel(pm).toString();a.pkg=ri.activityInfo.packageName;
                a.cls=ri.activityInfo.name;a.icon=ri.loadIcon(pm);result.add(a);
            }
            Collections.sort(result,(a,b)->a.name.compareToIgnoreCase(b.name));
            runOnUiThread(()->{all.clear();all.addAll(result);filter("");populateHome();});
        }).start();
    }
    void filter(String q){
        filtered.clear();String query=q.toLowerCase(Locale.ROOT).trim();
        for(App a:all)if(a.name.toLowerCase(Locale.ROOT).contains(query))filtered.add(a);
        if(appGrid!=null)((BaseAdapter)appGrid.getAdapter()).notifyDataSetChanged();
    }
    void populateHome(){
        homeApps.removeAllViews();dock.removeAllViews();
        int n=Math.min(8,all.size()),rows=(n+3)/4;
        for(int r=0;r<rows;r++){
            LinearLayout line=horizontal();line.setGravity(Gravity.CENTER);
            for(int c=0;c<4;c++){
                int index=r*4+c;if(index>=n)break;App a=all.get(index);
                line.addView(appIcon(a,50),new LinearLayout.LayoutParams(0,dp(82),1));
            }
            homeApps.addView(line,new LinearLayout.LayoutParams(-1,dp(88)));
        }
        int count=Math.min(4,all.size());
        for(int i=0;i<count;i++){App a=all.get(i);dock.addView(appIcon(a,42),new LinearLayout.LayoutParams(0,-1,1));}
    }
    View appIcon(App a,int size){
        LinearLayout cell=vertical();cell.setGravity(Gravity.CENTER);
        ImageView iv=new ImageView(this);iv.setImageDrawable(a.icon);iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        cell.addView(iv,new LinearLayout.LayoutParams(dp(size),dp(size)));
        TextView name=label(a.name,10,0xFF354B62);name.setSingleLine(true);name.setEllipsize(TextUtils.TruncateAt.END);
        cell.addView(name,new LinearLayout.LayoutParams(-1,dp(19)));
        cell.setOnClickListener(v->launch(a,v));cell.setOnLongClickListener(v->{appOptions(a);return true;});
        return cell;
    }
    void launch(App a,View source){
        try{
            Intent i=new Intent(Intent.ACTION_MAIN);i.addCategory(Intent.CATEGORY_LAUNCHER);i.setClassName(a.pkg,a.cls);
            if(animations)startActivity(i,ActivityOptions.makeScaleUpAnimation(source,0,0,source.getWidth(),source.getHeight()).toBundle());
            else startActivity(i);
        }catch(Exception e){Toast.makeText(this,"Unable to open app",Toast.LENGTH_SHORT).show();}
    }
    void appOptions(App a){
        new AlertDialog.Builder(this).setTitle(a.name).setItems(new String[]{"App info","Uninstall"},(d,w)->{
            Uri u=Uri.parse("package:"+a.pkg);
            try{startActivity(new Intent(w==0?Settings.ACTION_APPLICATION_DETAILS_SETTINGS:Intent.ACTION_DELETE,u));}
            catch(Exception e){Toast.makeText(this,"Action unavailable",Toast.LENGTH_SHORT).show();}
        }).show();
    }
    void openDrawer(){
        if(drawerOpen)return;drawerOpen=true;drawerLayer.setVisibility(View.VISIBLE);
        drawerLayer.setAlpha(0);drawerLayer.setTranslationY(dp(35));
        drawerLayer.animate().alpha(1).translationY(0).setDuration(260).setInterpolator(new DecelerateInterpolator(1.5f)).start();
        drawerSearch.setText("");
    }
    void closeDrawer(){
        if(!drawerOpen)return;drawerOpen=false;
        drawerLayer.animate().alpha(0).translationY(dp(25)).setDuration(180).withEndAction(()->{
            drawerLayer.setVisibility(View.GONE);drawerLayer.setTranslationY(0);
        }).start();
    }
    void openQuick(){
        if(quickOpen)return;quickOpen=true;quickLayer.setVisibility(View.VISIBLE);quickLayer.setAlpha(0);
        quickPanel.setTranslationY(-dp(350));quickLayer.animate().alpha(1).setDuration(150).start();
        quickPanel.animate().translationY(0).setDuration(300).setInterpolator(new DecelerateInterpolator(1.6f)).start();
    }
    void closeQuick(){
        if(!quickOpen)return;quickOpen=false;quickPanel.animate().translationY(-dp(350)).setDuration(190).start();
        quickLayer.animate().alpha(0).setDuration(190).withEndAction(()->quickLayer.setVisibility(View.GONE)).start();
    }
    void openSettings(){settingsOpen=true;settingsLayer.setVisibility(View.VISIBLE);settingsLayer.setAlpha(0);
        settingsLayer.animate().alpha(1).setDuration(220).start();}
    void closeSettings(){settingsOpen=false;settingsLayer.animate().alpha(0).setDuration(180).withEndAction(()->settingsLayer.setVisibility(View.GONE)).start();}
    void openSetting(String action){try{startActivity(new Intent(action));}catch(Exception e){Toast.makeText(this,"Setting unavailable",Toast.LENGTH_SHORT).show();}}
    void openSetting(String action,Uri uri){try{startActivity(new Intent(action,uri));}catch(Exception e){Toast.makeText(this,"Unable to open setting",Toast.LENGTH_SHORT).show();}}
    void toggleTorch(){
        if(Build.VERSION.SDK_INT>=23 && checkSelfPermission(android.Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{android.Manifest.permission.CAMERA},41);return;
        }
        try{CameraManager cm=(CameraManager)getSystemService(CAMERA_SERVICE);String[] ids=cm.getCameraIdList();
            if(ids.length==0)throw new Exception();torch=!torch;cm.setTorchMode(ids[0],torch);
            Toast.makeText(this,torch?"Flashlight on":"Flashlight off",Toast.LENGTH_SHORT).show();
        }catch(Exception e){Toast.makeText(this,"Flashlight unavailable",Toast.LENGTH_SHORT).show();}
    }
    @Override public void onRequestPermissionsResult(int requestCode,String[] permissions,int[] grantResults){
        super.onRequestPermissionsResult(requestCode,permissions,grantResults);
        if(requestCode==41 && grantResults.length>0 && grantResults[0]==PackageManager.PERMISSION_GRANTED)toggleTorch();
        else if(requestCode==41)Toast.makeText(this,"Camera permission is needed for flashlight",Toast.LENGTH_SHORT).show();
    }
    @Override public boolean dispatchTouchEvent(MotionEvent e){
        if(e.getAction()==MotionEvent.ACTION_DOWN){downX=e.getX();downY=e.getY();}
        if(e.getAction()==MotionEvent.ACTION_UP){
            float dx=e.getX()-downX,dy=e.getY()-downY;
            if(Math.abs(dy)>dp(75)&&Math.abs(dy)>Math.abs(dx)*1.2f){
                if(dy<0&&!drawerOpen&&!quickOpen&&!settingsOpen){openDrawer();return true;}
                if(dy>0&&!quickOpen&&!settingsOpen&&downY<dp(180)){openQuick();return true;}
                if(dy>0&&drawerOpen){closeDrawer();return true;}
            }
        }return super.dispatchTouchEvent(e);
    }
    @Override public void onBackPressed(){
        if(quickOpen){closeQuick();return;}if(settingsOpen){closeSettings();return;}
        if(drawerOpen){closeDrawer();return;}super.onBackPressed();
    }
    @Override protected void onResume(){super.onResume();if(homeApps!=null&&all.size()>0)populateHome();}
}