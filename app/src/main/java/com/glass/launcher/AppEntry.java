package com.glass.launcher;

import android.graphics.drawable.Drawable;

/** One launchable activity discovered from PackageManager. */
public final class AppEntry {
    public final String label;
    public final String packageName;
    public final String className;
    public final Drawable icon;

    public AppEntry(String label, String packageName, String className, Drawable icon) {
        this.label = label;
        this.packageName = packageName;
        this.className = className;
        this.icon = icon;
    }
}
