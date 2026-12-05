package com.nova.lite;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Лёгкий лаунчер Nova на обычных Android-виджетах (без WebView): работает на Android 4.4+. */
public class MainActivity extends Activity {

    static class AppItem {
        final String label, pkg, cls;
        AppItem(String l, String p, String c) { label = l; pkg = p; cls = c; }
        String key() { return pkg + "/" + cls; }
    }

    private final List<AppItem> all = new ArrayList<AppItem>();
    private final List<AppItem> shown = new ArrayList<AppItem>();
    private final Map<String, Drawable> icons = Collections.synchronizedMap(new HashMap<String, Drawable>());
    private PackageManager pm;
    private float dens;
    private EditText search;
    private GridView grid;
    private BaseAdapter adapter;

    private final BroadcastReceiver pkgRx = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { loadApps(); }
    };

    private int dp(int v) { return (int) (v * dens + 0.5f); }

    private GradientDrawable glass(int radiusDp, int alpha) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.argb(alpha, 255, 255, 255));
        g.setCornerRadius(dp(radiusDp));
        g.setStroke(dp(1), Color.argb(100, 255, 255, 255));
        return g;
    }

    private TextView pill(String text, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(Color.WHITE);
        t.setTextSize(13);
        t.setPadding(dp(14), dp(7), dp(14), dp(7));
        t.setBackgroundDrawable(glass(18, 45));
        t.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(8);
        t.setLayoutParams(lp);
        return t;
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        pm = getPackageManager();
        dens = getResources().getDisplayMetrics().density;

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0x44000000);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(24), dp(16), dp(12));
        root.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        TextClock clock = new TextClock(this);
        clock.setFormat24Hour("HH:mm");
        clock.setFormat12Hour("h:mm");
        clock.setTextColor(Color.WHITE);
        clock.setTextSize(TypedValue.COMPLEX_UNIT_SP, 56);
        clock.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        clock.setShadowLayer(6, 0, 2, 0x66000000);
        col.addView(clock);

        TextClock date = new TextClock(this);
        date.setFormat24Hour("EEEE, d MMMM");
        date.setFormat12Hour("EEEE, d MMMM");
        date.setTextColor(0xCCFFFFFF);
        date.setTextSize(15);
        col.addView(date);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(12), 0, dp(10));
        row.addView(pill("Обои", new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { startActivity(Intent.createChooser(new Intent(Intent.ACTION_SET_WALLPAPER), "Обои")); }
                catch (Exception e) { }
            }
        }));
        row.addView(pill("Настройки", new View.OnClickListener() {
            @Override public void onClick(View v) { go(new Intent(Settings.ACTION_SETTINGS)); }
        }));
        col.addView(row);

        search = new EditText(this);
        search.setHint("Поиск приложений");
        search.setHintTextColor(0xAAFFFFFF);
        search.setTextColor(Color.WHITE);
        search.setSingleLine(true);
        search.setTextSize(15);
        search.setPadding(dp(16), dp(10), dp(16), dp(10));
        search.setBackgroundDrawable(glass(22, 45));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b2, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b2, int c) { filter(s.toString()); }
            @Override public void afterTextChanged(Editable e) { }
        });
        col.addView(search);

        grid = new GridView(this);
        grid.setNumColumns(4);
        grid.setVerticalSpacing(dp(4));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setSelector(new ColorDrawable(Color.TRANSPARENT));
        grid.setCacheColorHint(Color.TRANSPARENT);
        adapter = new AppAdapter();
        grid.setAdapter(adapter);
        grid.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) { launch(shown.get(pos)); }
        });
        grid.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override public boolean onItemLongClick(AdapterView<?> p, View v, int pos, long id) {
                menu(shown.get(pos));
                return true;
            }
        });
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        glp.topMargin = dp(8);
        col.addView(grid, glp);

        LinearLayout dock = new LinearLayout(this);
        dock.setOrientation(LinearLayout.HORIZONTAL);
        dock.setGravity(Gravity.CENTER);
        dock.setPadding(dp(8), dp(10), dp(8), dp(10));
        dock.setBackgroundDrawable(glass(26, 50));
        addDock(dock, new Intent(Intent.ACTION_DIAL));
        addDock(dock, Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MESSAGING));
        addDock(dock, Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER));
        addDock(dock, new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = dp(8);
        col.addView(dock, dlp);

        setContentView(root);
    }

    private void addDock(LinearLayout dock, final Intent intent) {
        ResolveInfo ri = pm.resolveActivity(intent, 0);
        if (ri == null) return;
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(ri.loadIcon(pm));
        iv.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { go(intent); }
        });
        dock.addView(iv, new LinearLayout.LayoutParams(0, dp(52), 1f));
    }

    private void go(Intent i) {
        try { i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(i); } catch (Exception e) { }
    }

    private void launch(AppItem a) {
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.addCategory(Intent.CATEGORY_LAUNCHER);
        i.setComponent(new ComponentName(a.pkg, a.cls));
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try { startActivity(i); } catch (Exception e) { }
    }

    private void menu(final AppItem a) {
        new AlertDialog.Builder(this)
                .setTitle(a.label)
                .setItems(new CharSequence[]{"О приложении", "Удалить"}, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        Uri u = Uri.parse("package:" + a.pkg);
                        if (which == 0) go(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, u));
                        else go(new Intent(Intent.ACTION_DELETE, u));
                    }
                }).show();
    }

    private void loadApps() {
        Intent q = new Intent(Intent.ACTION_MAIN);
        q.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> l = pm.queryIntentActivities(q, 0);
        all.clear();
        for (ResolveInfo r : l) {
            if (r.activityInfo.packageName.equals(getPackageName())) continue;
            all.add(new AppItem(r.loadLabel(pm).toString(), r.activityInfo.packageName, r.activityInfo.name));
        }
        Collections.sort(all, new Comparator<AppItem>() {
            @Override public int compare(AppItem a, AppItem b) { return a.label.compareToIgnoreCase(b.label); }
        });
        filter(search.getText().toString());
        preloadIcons();
    }

    private void filter(String q) {
        String s = q.trim().toLowerCase();
        shown.clear();
        for (AppItem a : all) if (s.length() == 0 || a.label.toLowerCase().contains(s)) shown.add(a);
        adapter.notifyDataSetChanged();
    }

    private void preloadIcons() {
        final List<AppItem> copy = new ArrayList<AppItem>(all);
        new Thread(new Runnable() {
            @Override public void run() {
                for (AppItem a : copy) {
                    if (icons.containsKey(a.key())) continue;
                    try { icons.put(a.key(), pm.getActivityIcon(new ComponentName(a.pkg, a.cls))); }
                    catch (Exception e) { }
                }
                runOnUiThread(new Runnable() { @Override public void run() { adapter.notifyDataSetChanged(); } });
            }
        }).start();
    }

    private class AppAdapter extends BaseAdapter {
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int i) { return shown.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override public View getView(int pos, View cv, ViewGroup parent) {
            LinearLayout v;
            ImageView iv;
            TextView tv;
            if (cv == null) {
                v = new LinearLayout(MainActivity.this);
                v.setOrientation(LinearLayout.VERTICAL);
                v.setGravity(Gravity.CENTER_HORIZONTAL);
                v.setPadding(dp(2), dp(8), dp(2), dp(4));
                iv = new ImageView(MainActivity.this);
                iv.setId(1);
                v.addView(iv, new LinearLayout.LayoutParams(dp(52), dp(52)));
                tv = new TextView(MainActivity.this);
                tv.setId(2);
                tv.setTextColor(Color.WHITE);
                tv.setTextSize(11);
                tv.setSingleLine(true);
                tv.setEllipsize(TextUtils.TruncateAt.END);
                tv.setGravity(Gravity.CENTER);
                tv.setShadowLayer(3, 0, 1, 0xAA000000);
                v.addView(tv, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            } else {
                v = (LinearLayout) cv;
                iv = (ImageView) v.findViewById(1);
                tv = (TextView) v.findViewById(2);
            }
            AppItem a = shown.get(pos);
            iv.setImageDrawable(icons.get(a.key()));
            tv.setText(a.label);
            return v;
        }
    }

    @Override protected void onStart() {
        super.onStart();
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_REPLACED);
        f.addDataScheme("package");
        registerReceiver(pkgRx, f);
        loadApps();
    }

    @Override protected void onStop() {
        super.onStop();
        try { unregisterReceiver(pkgRx); } catch (Exception e) { }
    }

    // Кнопка «Домой» при уже открытом лаунчере: очистить поиск и вернуться наверх
    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (Intent.ACTION_MAIN.equals(i.getAction())) {
            search.setText("");
            grid.setSelection(0);
            InputMethodManager im = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (im != null) im.hideSoftInputFromWindow(search.getWindowToken(), 0);
        }
    }

    @Override public void onBackPressed() {
        if (search.getText().length() > 0) search.setText("");
    }
}
