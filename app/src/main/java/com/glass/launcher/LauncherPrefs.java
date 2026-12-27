package com.glass.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;

/** Small persistent settings store for launcher-owned preferences. */
public final class LauncherPrefs {
    private final SharedPreferences values;

    public LauncherPrefs(Context context) {
        values = context.getSharedPreferences("glass_launcher", Context.MODE_PRIVATE);
    }

    public int getColumns() { return Math.max(3, Math.min(5, values.getInt("columns", 4))); }
    public void setColumns(int columns) { values.edit().putInt("columns", Math.max(3, Math.min(5, columns))).apply(); }

    public Set<String> getPinned() {
        return new LinkedHashSet<>(values.getStringSet("pinned_apps", new LinkedHashSet<>()));
    }

    public boolean isPinned(String packageName) { return getPinned().contains(packageName); }

    public void togglePinned(String packageName) {
        Set<String> pinned = getPinned();
        if (!pinned.add(packageName)) pinned.remove(packageName);
        values.edit().putStringSet("pinned_apps", pinned).apply();
    }
}
