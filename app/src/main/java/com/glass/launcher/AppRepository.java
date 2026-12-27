package com.glass.launcher;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Keeps package discovery off the UI thread (caller owns the worker thread). */
public final class AppRepository {
    public List<AppEntry> load(Context context) {
        PackageManager pm = context.getPackageManager();
        Intent query = new Intent(Intent.ACTION_MAIN);
        query.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> results = pm.queryIntentActivities(query, 0);
        ArrayList<AppEntry> apps = new ArrayList<>();
        for (ResolveInfo info : results) {
            if (info.activityInfo == null) continue;
            String packageName = info.activityInfo.packageName;
            if (context.getPackageName().equals(packageName)) continue;
            apps.add(new AppEntry(info.loadLabel(pm).toString(), packageName,
                    info.activityInfo.name, info.loadIcon(pm)));
        }
        Collections.sort(apps, (a, b) -> a.label.compareToIgnoreCase(b.label));
        return apps;
    }
}
