package com.nova.lite;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.WallpaperManager;
import android.bluetooth.BluetoothAdapter;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Camera;
import android.media.AudioManager;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextClock;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Nova Lite 2: лаунчер на обычных виджетах Android (без WebView).
 * Рассчитан на Android 4.4+ и 1 ГБ ОЗУ: ленивые иконки с ограниченным кэшем,
 * без размытия, без лишних слоёв.
 */
public class MainActivity extends Activity {

    private static final int REQ_WP = 7;
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final int[] ACCENTS = {0xFF8EA2FF, 0xFFFF6B9D, 0xFF4ADE80, 0xFFFBBF24, 0xFF22D3EE, 0xFFF87171};
    private static final String[] LIVE_STYLES = {"Аврора", "Звёзды", "Пузыри"};

    private interface IntCb { void on(int v); }

    static class AppItem {
        final String label, pkg, cls;
        AppItem(String l, String p, String c) { label = l; pkg = p; cls = c; }
        String key() { return pkg + "/" + cls; }
    }

    /** Тонкий индикатор (батарея, память) без ProgressBar. */
    static class Bar extends View {
        private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private float v;
        Bar(Context c, int accent) { super(c); bg.setColor(0x33FFFFFF); fg.setColor(accent); }
        void set(float x) { v = Math.max(0f, Math.min(1f, x)); invalidate(); }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), rad = h / 2f;
            r.set(0, 0, w, h);
            c.drawRoundRect(r, rad, rad, bg);
            if (v > 0f) { r.set(0, 0, Math.max(h, w * v), h); c.drawRoundRect(r, rad, rad, fg); }
        }
    }

    static class Slot {
        int p, r, c;
        String key;
        Slot(int p, int r, int c, String key) { this.p = p; this.r = r; this.c = c; this.key = key; }
    }

    /** Точки-индикатор экранов. */
    static class Dots extends View {
        private final Paint pt = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float d;
        private int n, accent = 0xFF8EA2FF;
        private float pos;
        Dots(Context c) { super(c); d = c.getResources().getDisplayMetrics().density; }
        void set(int n, float pos) { this.n = n; this.pos = pos; invalidate(); }
        void setAccent(int a) { accent = a; }
        @Override protected void onDraw(Canvas c) {
            if (n <= 1) return;
            float gap = 14 * d, rad = 3 * d, x0 = getWidth() / 2f - (n - 1) * gap / 2f, y = getHeight() / 2f;
            float q = Math.max(0f, Math.min(n - 1f, pos));
            pt.setColor(0x66FFFFFF);
            for (int i = 0; i < n; i++) c.drawCircle(x0 + i * gap, y, rad, pt);
            pt.setColor(accent);
            c.drawCircle(x0 + q * gap, y, rad * 1.4f, pt);
        }
    }

    private Cfg cfg;
    private PackageManager pm;
    private ActivityManager actMgr;
    private WifiManager wm;
    private BluetoothAdapter bt;
    private AudioManager audio;
    private float dens;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<AppItem> all = new ArrayList<AppItem>();
    private final List<AppItem> shown = new ArrayList<AppItem>();
    private final Map<String, AppItem> byKey = new HashMap<String, AppItem>();
    private LruCache<String, Drawable> icons;
    private final ExecutorService loader = Executors.newSingleThreadExecutor();

    private FrameLayout root;
    private View scrim;
    private LinearLayout homeBox, homeContent, dockRow;
    private ScrollView homeScroll;
    private FrameLayout drawer, settingsLayer;
    private EditText search;
    private GridView grid;
    private BaseAdapter adapter;
    private ScrollView settingsScroll;
    private LinearLayout settingsCol;
    private TextView batText, memText, noteText, tWifi, tBt, tSnd, tTorch;
    private Bar batBar, memBar;
    private boolean drawerOpen, settingsOpen, miniOpen;
    private Pager pager;
    private Dots dots;
    private TextView banner, webRow;
    private final List<Slot> slots = new ArrayList<Slot>();
    private boolean slotsLoaded;
    private String placing;
    private Slot moving;
    private FrameLayout appLayer;
    private GestureDetector gd;
    private Camera cam;
    private boolean torch;

    private final BroadcastReceiver pkgRx = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { loadApps(); buildHome(); }
    };

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            refreshWidgets();
            ui.postDelayed(this, cfg.b("eco", false) ? 60000 : 30000);
        }
    };

    // ---------- утилиты ----------

    private int dp(int v) { return (int) (v * dens + 0.5f); }
    private int accent() { return cfg.i("acc", ACCENTS[0]); }
    private int dur() { return cfg.b("anim", true) ? 200 : 0; }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    private LinearLayout.LayoutParams lp(int w, int h) { return new LinearLayout.LayoutParams(w, h); }
    private LinearLayout.LayoutParams lp(int w, int h, float wt) { return new LinearLayout.LayoutParams(w, h, wt); }

    private GradientDrawable glass(int radiusDp, int alpha) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.argb(alpha, 255, 255, 255));
        g.setCornerRadius(dp(radiusDp));
        g.setStroke(dp(1), Color.argb(70, 255, 255, 255));
        return g;
    }

    private GradientDrawable panel() { return glass(cfg.i("rad", 20), cfg.i("gls", 18) * 255 / 100); }

    private GradientDrawable tint(int radiusDp, int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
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
        LinearLayout.LayoutParams p = lp(WRAP, WRAP);
        p.rightMargin = dp(8);
        t.setLayoutParams(p);
        return t;
    }

    private void go(Intent i) {
        try { i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(i); } catch (Exception e) { }
    }

    private void launch(AppItem a) {
        cfg.put("cnt_" + a.key(), cfg.i("cnt_" + a.key(), 0) + 1);
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.addCategory(Intent.CATEGORY_LAUNCHER);
        i.setComponent(new ComponentName(a.pkg, a.cls));
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try { startActivity(i); } catch (Exception e) { }
    }

    private void hideKeyboard() {
        InputMethodManager im = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (im != null && search != null) im.hideSoftInputFromWindow(search.getWindowToken(), 0);
    }

    // ---------- жизненный цикл ----------

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        cfg = new Cfg(this);
        pm = getPackageManager();
        actMgr = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        bt = BluetoothAdapter.getDefaultAdapter();
        audio = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        dens = getResources().getDisplayMetrics().density;

        if (!cfg.has("eco")) {
            boolean low = actMgr.isLowRamDevice() || actMgr.getMemoryClass() <= 96;
            cfg.put("eco", low);
            if (low) cfg.put("anim", false);
        }
        icons = new LruCache<String, Drawable>(cfg.b("eco", false) ? 40 : 90);

        buildRoot();
        setContentView(root);

        gd = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (e1 == null || e2 == null || settingsOpen || miniOpen || placing != null) return false;
                float dy = e2.getY() - e1.getY(), dx = e2.getX() - e1.getX();
                if (Math.abs(dy) < dp(90) || Math.abs(dy) < Math.abs(dx) * 1.5f) return false;
                if (drawerOpen) {
                    if (dy > 0 && gridAtTop()) closeDrawer();
                } else if (dy < 0 && cfg.b("gup", true) && !canScroll(1)) {
                    openDrawer();
                } else if (dy > 0 && cfg.b("gdn", true) && !canScroll(-1)) {
                    expandShade();
                }
                return false;
            }
        });
    }

    @Override public boolean dispatchTouchEvent(MotionEvent ev) {
        if (gd != null) gd.onTouchEvent(ev);
        return super.dispatchTouchEvent(ev);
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
        buildHome();
    }

    @Override protected void onResume() {
        super.onResume();
        ui.removeCallbacks(tick);
        ui.post(tick);
        updateTiles();
    }

    @Override protected void onPause() {
        super.onPause();
        ui.removeCallbacks(tick);
    }

    @Override protected void onStop() {
        super.onStop();
        try { unregisterReceiver(pkgRx); } catch (Exception e) { }
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        releaseTorch();
        loader.shutdownNow();
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (Intent.ACTION_MAIN.equals(i.getAction())) {
            if (miniOpen) closeMini();
            if (settingsOpen) closeSettings();
            if (drawerOpen) closeDrawer();
            pager.goTo(0, true);
            View first = pager.pageAt(0);
            if (first instanceof ScrollView) ((ScrollView) first).scrollTo(0, 0);
        }
    }

    @Override public void onBackPressed() {
        if (placing != null) cancelPlacing();
        else if (miniOpen) closeMini();
        else if (settingsOpen) closeSettings();
        else if (drawerOpen) {
            if (search.length() > 0) search.setText(""); else closeDrawer();
        }
    }

    // ---------- каркас ----------

    private void buildRoot() {
        root = new FrameLayout(this);
        scrim = new View(this);
        root.addView(scrim, new FrameLayout.LayoutParams(MATCH, MATCH));
        applyScrim();

        homeBox = new LinearLayout(this);
        homeBox.setOrientation(LinearLayout.VERTICAL);
        banner = new TextView(this);
        banner.setTextColor(0xFF0B0D14);
        banner.setTextSize(13);
        banner.setGravity(Gravity.CENTER);
        banner.setPadding(dp(12), dp(24), dp(12), dp(10));
        banner.setVisibility(View.GONE);
        banner.setOnClickListener(v -> cancelPlacing());
        homeBox.addView(banner, lp(MATCH, WRAP));
        homeContent = new LinearLayout(this);
        homeContent.setOrientation(LinearLayout.VERTICAL);
        homeContent.setPadding(dp(16), dp(22), dp(16), dp(8));
        pager = new Pager(this);
        pager.setPageWidth(getResources().getDisplayMetrics().widthPixels);
        pager.setListener(new Pager.Listener() {
            @Override public void onScroll(float pos, int count) {
                dots.set(count, pos);
                parallax(pos, count);
            }
        });
        homeBox.addView(pager, lp(MATCH, 0, 1f));
        dots = new Dots(this);
        dots.setAccent(accent());
        homeBox.addView(dots, lp(MATCH, dp(18)));
        dockRow = new LinearLayout(this);
        dockRow.setOrientation(LinearLayout.HORIZONTAL);
        dockRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams dlp = lp(MATCH, WRAP);
        dlp.setMargins(dp(12), dp(4), dp(12), dp(12));
        homeBox.addView(dockRow, dlp);
        root.addView(homeBox, new FrameLayout.LayoutParams(MATCH, MATCH));

        buildDrawer();
        root.addView(drawer, new FrameLayout.LayoutParams(MATCH, MATCH));
        drawer.setVisibility(View.GONE);

        settingsLayer = new FrameLayout(this);
        root.addView(settingsLayer, new FrameLayout.LayoutParams(MATCH, MATCH));
        settingsLayer.setVisibility(View.GONE);

        appLayer = new FrameLayout(this);
        root.addView(appLayer, new FrameLayout.LayoutParams(MATCH, MATCH));
        appLayer.setVisibility(View.GONE);
    }

    private void applyScrim() { scrim.setBackgroundColor(Color.argb(cfg.i("scr", 25) * 255 / 100, 0, 0, 0)); }

    private void applyAll() {
        applyScrim();
        rebuildDrawer();
        buildHome();
    }

    // ---------- иконки и ячейки ----------

    private LinearLayout makeCell() {
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setGravity(Gravity.CENTER_HORIZONTAL);
        v.setPadding(dp(2), dp(8), dp(2), dp(4));
        ImageView iv = new ImageView(this);
        iv.setId(1);
        int s = dp(cfg.i("isz", 52));
        v.addView(iv, lp(s, s));
        TextView tv = new TextView(this);
        tv.setId(2);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(11);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setGravity(Gravity.CENTER);
        tv.setShadowLayer(3, 0, 1, 0xAA000000);
        if (!cfg.b("lbl", true)) tv.setVisibility(View.GONE);
        v.addView(tv, lp(MATCH, WRAP));
        return v;
    }

    private void bindCell(View v, AppItem a) {
        bindIcon((ImageView) v.findViewById(1), a);
        ((TextView) v.findViewById(2)).setText(a.label);
    }

    private void bindIcon(final ImageView iv, final AppItem a) {
        final String k = a.key();
        iv.setTag(k);
        Drawable d = icons.get(k);
        if (d != null) { iv.setImageDrawable(d); return; }
        iv.setImageDrawable(null);
        try {
            loader.execute(new Runnable() {
                @Override public void run() {
                    Drawable dd = null;
                    try { dd = pm.getActivityIcon(new ComponentName(a.pkg, a.cls)); } catch (Exception e) { }
                    final Drawable fd = dd;
                    if (fd != null) icons.put(k, fd);
                    ui.post(new Runnable() {
                        @Override public void run() {
                            if (fd != null && k.equals(iv.getTag())) iv.setImageDrawable(fd);
                        }
                    });
                }
            });
        } catch (Exception e) { }
    }

    // ---------- список приложений и избранное ----------

    private void loadApps() {
        Intent q = new Intent(Intent.ACTION_MAIN);
        q.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> l = pm.queryIntentActivities(q, 0);
        final List<String> hid = hiddenList();
        all.clear();
        byKey.clear();
        for (ResolveInfo r : l) {
            if (r.activityInfo.packageName.equals(getPackageName())) continue;
            if (hid.contains(r.activityInfo.packageName + "/" + r.activityInfo.name)) continue;
            AppItem a = new AppItem(r.loadLabel(pm).toString(), r.activityInfo.packageName, r.activityInfo.name);
            all.add(a);
            byKey.put(a.key(), a);
        }
        final boolean byUse = cfg.i("sort", 0) == 1;
        Collections.sort(all, new Comparator<AppItem>() {
            @Override public int compare(AppItem a, AppItem b) {
                if (byUse) {
                    int d = cfg.i("cnt_" + b.key(), 0) - cfg.i("cnt_" + a.key(), 0);
                    if (d != 0) return d;
                }
                return a.label.compareToIgnoreCase(b.label);
            }
        });
        seedFavs();
        ensureSlots();
        filter(search == null ? "" : search.getText().toString());
    }

    private void filter(String q) {
        String s = q.trim().toLowerCase();
        shown.clear();
        for (AppItem a : all) if (s.length() == 0 || a.label.toLowerCase().contains(s)) shown.add(a);
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    private List<String> favs() {
        List<String> l = new ArrayList<String>();
        String s = cfg.s("favs", "");
        if (s.length() > 0) for (String k : s.split("\n")) if (k.length() > 0) l.add(k);
        return l;
    }

    private void saveFavs(List<String> l) { cfg.put("favs", TextUtils.join("\n", l)); }

    private List<String> hiddenList() {
        List<String> l = new ArrayList<String>();
        String s = cfg.s("hid", "");
        if (s.length() > 0) for (String k : s.split("\n")) if (k.length() > 0) l.add(k);
        return l;
    }

    private void saveHidden(List<String> l) { cfg.put("hid", TextUtils.join("\n", l)); }

    private void hideApp(AppItem a) {
        List<String> l = hiddenList();
        if (!l.contains(a.key())) l.add(a.key());
        saveHidden(l);
        removeApp(a.key());
        loadApps();
        buildHome();
        toast("Скрыто. Вернуть можно в настройках");
    }

    private void showHiddenDialog() {
        final List<String> keys = hiddenList();
        if (keys.isEmpty()) { toast("Скрытых приложений нет"); return; }
        List<String> names = new ArrayList<String>();
        for (String k : keys) {
            String label = k;
            try {
                ComponentName cn = ComponentName.unflattenFromString(k);
                if (cn != null) label = pm.getActivityInfo(cn, 0).loadLabel(pm).toString();
            } catch (Exception e) { }
            names.add(label);
        }
        final boolean[] checked = new boolean[keys.size()];
        new AlertDialog.Builder(this)
                .setTitle("Показать в списке")
                .setMultiChoiceItems(names.toArray(new CharSequence[0]), checked, (d, w, c) -> checked[w] = c)
                .setPositiveButton("Показать", (d, w) -> {
                    List<String> left = new ArrayList<String>();
                    for (int i = 0; i < keys.size(); i++) if (!checked[i]) left.add(keys.get(i));
                    saveHidden(left);
                    loadApps();
                    buildHome();
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void toggleFav(AppItem a) {
        List<String> l = favs();
        if (l.contains(a.key())) l.remove(a.key());
        else if (l.size() >= 20) { toast("На рабочем столе не больше 20 приложений"); return; }
        else l.add(a.key());
        saveFavs(l);
        buildHome();
        toast(l.contains(a.key()) ? "Добавлено на рабочий стол" : "Убрано с рабочего стола");
    }

    private void seedFavs() {
        if (cfg.b("seeded", false) || all.isEmpty()) return;
        cfg.put("seeded", true);
        List<String> l = new ArrayList<String>();
        String[] cats = {Intent.CATEGORY_APP_GALLERY, Intent.CATEGORY_APP_CALENDAR, Intent.CATEGORY_APP_MUSIC,
                Intent.CATEGORY_APP_EMAIL, Intent.CATEGORY_APP_MAPS, Intent.CATEGORY_APP_CALCULATOR,
                Intent.CATEGORY_APP_CONTACTS, Intent.CATEGORY_APP_MARKET};
        for (String c : cats) {
            ResolveInfo ri = pm.resolveActivity(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, c), 0);
            if (ri == null) continue;
            String k = ri.activityInfo.packageName + "/" + ri.activityInfo.name;
            if (byKey.containsKey(k) && !l.contains(k)) l.add(k);
        }
        saveFavs(l);
    }

    private void appMenu(final AppItem a) {
        final boolean on = slotOf(a.key()) != null;
        CharSequence[] items = on
                ? new CharSequence[]{"Переместить", "Убрать с рабочего стола", "О приложении", "Скрыть из списка", "Удалить"}
                : new CharSequence[]{"На рабочий стол", "Выбрать место…", "О приложении", "Скрыть из списка", "Удалить"};
        new AlertDialog.Builder(this)
                .setTitle(a.label)
                .setItems(items, (d, w) -> {
                    Uri u = Uri.parse("package:" + a.pkg);
                    if (w == 0) {
                        if (on) startPlacing(a);
                        else if (addAtFree(a.key())) { saveSlots(); buildHome(); toast("Добавлено на рабочий стол"); }
                        else toast("На рабочем столе нет свободного места");
                    } else if (w == 1) {
                        if (on) { removeApp(a.key()); buildHome(); toast("Убрано с рабочего стола"); }
                        else startPlacing(a);
                    } else if (w == 2) go(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, u));
                    else if (w == 3) hideApp(a);
                    else go(new Intent(Intent.ACTION_DELETE, u));
                }).show();
    }

    // ---------- рабочий стол ----------

    private TextView small(String t) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextColor(0xB3FFFFFF);
        v.setTextSize(12);
        return v;
    }

    private TextView big(String t) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextColor(Color.WHITE);
        v.setTextSize(20);
        v.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        return v;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(12), dp(10), dp(12), dp(12));
        c.setBackgroundDrawable(panel());
        c.setClickable(true);
        return c;
    }

    private TextView tile(String label, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(Color.WHITE);
        t.setTextSize(12);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(4), dp(10), dp(4), dp(10));
        t.setOnClickListener(l);
        LinearLayout.LayoutParams p = lp(0, WRAP, 1f);
        p.rightMargin = dp(6);
        t.setLayoutParams(p);
        return t;
    }

    private void buildHome() {
        homeContent.removeAllViews();
        dockRow.removeAllViews();
        batText = null; memText = null; noteText = null;
        tWifi = null; tBt = null; tSnd = null; tTorch = null;
        int acc = accent();

        TextClock clock = new TextClock(this);
        String fmt = cfg.b("h24", true) ? "HH:mm" : "h:mm";
        clock.setFormat24Hour(fmt);
        clock.setFormat12Hour(fmt);
        clock.setTextColor(Color.WHITE);
        clock.setTextSize(TypedValue.COMPLEX_UNIT_SP, cfg.i("clk", 56));
        clock.setTypeface(Typeface.create(cfg.b("cbold", false) ? "sans-serif" : "sans-serif-light", cfg.b("cbold", false) ? Typeface.BOLD : Typeface.NORMAL));
        clock.setShadowLayer(6, 0, 2, 0x66000000);
        homeContent.addView(clock);

        TextClock date = new TextClock(this);
        date.setFormat24Hour("EEEE, d MMMM");
        date.setFormat12Hour("EEEE, d MMMM");
        date.setTextColor(0xCCFFFFFF);
        date.setTextSize(15);
        homeContent.addView(date);

        LinearLayout pills = new LinearLayout(this);
        pills.setOrientation(LinearLayout.HORIZONTAL);
        pills.setPadding(0, dp(12), 0, dp(10));
        pills.addView(pill("Приложения", v -> openDrawer()));
        pills.addView(pill("Обои", v -> wallpaperMenu()));
        pills.addView(pill("Настройки", v -> openSettings()));
        homeContent.addView(pills);

        if (cfg.b("wid", true)) {
            LinearLayout wr = new LinearLayout(this);
            wr.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout bc = card();
            bc.addView(small("Батарея"));
            batText = big("");
            bc.addView(batText);
            batBar = new Bar(this, acc);
            LinearLayout.LayoutParams bl = lp(MATCH, dp(6));
            bl.topMargin = dp(8);
            bc.addView(batBar, bl);
            LinearLayout mc = card();
            mc.addView(small("Память (нажмите, чтобы очистить)"));
            memText = big("");
            mc.addView(memText);
            memBar = new Bar(this, acc);
            LinearLayout.LayoutParams ml = lp(MATCH, dp(6));
            ml.topMargin = dp(8);
            mc.addView(memBar, ml);
            mc.setOnClickListener(v -> cleanMemory());
            LinearLayout.LayoutParams l1 = lp(0, WRAP, 1f);
            l1.rightMargin = dp(8);
            wr.addView(bc, l1);
            wr.addView(mc, lp(0, WRAP, 1f));
            LinearLayout.LayoutParams wl = lp(MATCH, WRAP);
            wl.bottomMargin = dp(8);
            homeContent.addView(wr, wl);

            noteText = new TextView(this);
            noteText.setTextColor(Color.WHITE);
            noteText.setTextSize(14);
            noteText.setMaxLines(3);
            noteText.setEllipsize(TextUtils.TruncateAt.END);
            noteText.setPadding(dp(14), dp(12), dp(14), dp(12));
            noteText.setBackgroundDrawable(panel());
            noteText.setOnClickListener(v -> editNote());
            LinearLayout.LayoutParams nl = lp(MATCH, WRAP);
            nl.bottomMargin = dp(8);
            homeContent.addView(noteText, nl);
            showNote();
        }

        LinearLayout tiles = new LinearLayout(this);
        tiles.setOrientation(LinearLayout.HORIZONTAL);
        tWifi = tile("Wi\u2011Fi", v -> toggleWifi());
        tBt = tile("Bluetooth", v -> toggleBt());
        tSnd = tile("Звук", v -> cycleSound());
        tTorch = tile("Фонарик", v -> toggleTorch());
        tiles.addView(tWifi);
        tiles.addView(tBt);
        tiles.addView(tSnd);
        tiles.addView(tTorch);
        LinearLayout.LayoutParams tl = lp(MATCH, WRAP);
        tl.bottomMargin = dp(10);
        homeContent.addView(tiles, tl);

        LinearLayout minis = new LinearLayout(this);
        minis.setOrientation(LinearLayout.HORIZONTAL);
        String[][] mm = {{"calc", "Калькулятор"}, {"notes", "Заметки"}, {"clock", "Часы"}, {"store", "Магазин"}};
        for (final String[] m : mm) {
            TextView mt = tile(m[1], v -> openMini(m[0]));
            mt.setTextSize(11);
            mt.setBackgroundDrawable(tint(cfg.i("rad", 20), (accent() & 0x00FFFFFF) | 0x44000000));
            minis.addView(mt);
        }
        LinearLayout.LayoutParams mlp = lp(MATCH, WRAP);
        mlp.bottomMargin = dp(10);
        homeContent.addView(minis, mlp);

        if (cfg.b("freq", true)) {
            List<AppItem> top = new ArrayList<AppItem>();
            for (AppItem t : all) if (cfg.i("cnt_" + t.key(), 0) > 0) top.add(t);
            Collections.sort(top, new Comparator<AppItem>() {
                @Override public int compare(AppItem a, AppItem b) {
                    return cfg.i("cnt_" + b.key(), 0) - cfg.i("cnt_" + a.key(), 0);
                }
            });
            if (!top.isEmpty()) {
                TextView fl = small("Часто используемые");
                fl.setPadding(dp(4), 0, 0, dp(2));
                homeContent.addView(fl);
                LinearLayout fr = new LinearLayout(this);
                fr.setOrientation(LinearLayout.HORIZONTAL);
                for (int j = 0; j < 4; j++) {
                    if (j < top.size()) {
                        final AppItem fa = top.get(j);
                        View fc = makeCell();
                        bindCell(fc, fa);
                        fc.setOnClickListener(v -> launch(fa));
                        fc.setOnLongClickListener(v -> { appMenu(fa); return true; });
                        fr.addView(fc, lp(0, WRAP, 1f));
                    } else {
                        fr.addView(new View(this), lp(0, 1, 1f));
                    }
                }
                LinearLayout.LayoutParams frl = lp(MATCH, WRAP);
                frl.bottomMargin = dp(6);
                homeContent.addView(fr, frl);
            }
        }

        buildPages();

        if (cfg.b("dock", true)) {
            dockRow.setVisibility(View.VISIBLE);
            dockRow.setBackgroundDrawable(panel());
            dockRow.setPadding(dp(8), dp(8), dp(8), dp(8));
            addDock(new Intent(Intent.ACTION_DIAL));
            addDock(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MESSAGING));
            TextView all2 = new TextView(this);
            all2.setText("\u25B2");
            all2.setTextColor(Color.WHITE);
            all2.setTextSize(20);
            all2.setGravity(Gravity.CENTER);
            all2.setBackgroundDrawable(tint(26, 0x33FFFFFF));
            all2.setOnClickListener(v -> openDrawer());
            LinearLayout.LayoutParams cl = lp(0, dp(52), 1f);
            cl.leftMargin = dp(6);
            cl.rightMargin = dp(6);
            dockRow.addView(all2, cl);
            addDock(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER));
            addDock(new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA));
        } else {
            dockRow.setVisibility(View.GONE);
        }

        refreshWidgets();
        updateTiles();
    }

    private void addDock(final Intent intent) {
        ResolveInfo ri = pm.resolveActivity(intent, 0);
        if (ri == null) return;
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(ri.loadIcon(pm));
        iv.setOnClickListener(v -> go(intent));
        dockRow.addView(iv, lp(0, dp(52), 1f));
    }

    // ---------- виджеты ----------

    private long freeMem() {
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        actMgr.getMemoryInfo(mi);
        return mi.availMem;
    }

    private void refreshWidgets() {
        if (batText != null) {
            Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (b != null) {
                int l = b.getIntExtra(BatteryManager.EXTRA_LEVEL, 0);
                int s = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                int st = b.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                int pct = s > 0 ? l * 100 / s : l;
                boolean ch = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL;
                batText.setText(pct + "%" + (ch ? " · зарядка" : ""));
                batBar.set(pct / 100f);
            }
        }
        if (memText != null) {
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            actMgr.getMemoryInfo(mi);
            long tot = mi.totalMem;
            memText.setText((mi.availMem >> 20) + " из " + (tot >> 20) + " МБ");
            memBar.set(tot > 0 ? 1f - (float) mi.availMem / tot : 0f);
        }
    }

    private void cleanMemory() {
        final long before = freeMem();
        List<ActivityManager.RunningAppProcessInfo> l = actMgr.getRunningAppProcesses();
        if (l != null) {
            for (ActivityManager.RunningAppProcessInfo p : l) {
                if (p.importance < ActivityManager.RunningAppProcessInfo.IMPORTANCE_BACKGROUND) continue;
                for (String pk : p.pkgList) {
                    if (!pk.equals(getPackageName())) {
                        try { actMgr.killBackgroundProcesses(pk); } catch (Exception e) { }
                    }
                }
            }
        }
        icons.evictAll();
        ui.postDelayed(new Runnable() {
            @Override public void run() {
                long freed = Math.max(0, freeMem() - before) >> 20;
                toast("Освобождено ~" + freed + " МБ");
                refreshWidgets();
            }
        }, 700);
    }

    private void showNote() {
        if (noteText == null) return;
        String n = cfg.s("note", "");
        noteText.setText(n.length() == 0 ? "Нажмите, чтобы добавить заметку" : n);
        noteText.setAlpha(n.length() == 0 ? 0.6f : 1f);
    }

    private void editNote() {
        final EditText e = new EditText(this);
        e.setText(cfg.s("note", ""));
        e.setMinLines(3);
        e.setGravity(Gravity.TOP);
        new AlertDialog.Builder(this)
                .setTitle("Заметка на рабочем столе")
                .setView(e)
                .setPositiveButton("Сохранить", (d, w) -> { cfg.put("note", e.getText().toString().trim()); showNote(); })
                .setNegativeButton("Отмена", null)
                .show();
    }

    // ---------- быстрые переключатели ----------

    private void setTile(TextView t, boolean on) {
        if (t == null) return;
        t.setBackgroundDrawable(on ? tint(cfg.i("rad", 20), (accent() & 0x00FFFFFF) | 0xAA000000) : panel());
    }

    private void updateTiles() {
        if (tWifi == null) return;
        boolean w = false;
        try { w = wm != null && wm.isWifiEnabled(); } catch (Exception e) { }
        boolean b = false;
        try { b = bt != null && bt.isEnabled(); } catch (Exception e) { }
        setTile(tWifi, w);
        setTile(tBt, b);
        int m = audio.getRingerMode();
        tSnd.setText(m == AudioManager.RINGER_MODE_NORMAL ? "Звук" : m == AudioManager.RINGER_MODE_VIBRATE ? "Вибро" : "Тихо");
        setTile(tSnd, m == AudioManager.RINGER_MODE_NORMAL);
        setTile(tTorch, torch);
    }

    private void toggleWifi() {
        try { wm.setWifiEnabled(!wm.isWifiEnabled()); }
        catch (Exception e) { go(new Intent(Settings.ACTION_WIFI_SETTINGS)); }
        ui.postDelayed(new Runnable() { @Override public void run() { updateTiles(); } }, 900);
    }

    private void toggleBt() {
        if (bt == null) { toast("Bluetooth недоступен"); return; }
        try { if (bt.isEnabled()) bt.disable(); else bt.enable(); }
        catch (Exception e) { go(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)); }
        ui.postDelayed(new Runnable() { @Override public void run() { updateTiles(); } }, 900);
    }

    private void cycleSound() {
        int m = audio.getRingerMode();
        int n = m == AudioManager.RINGER_MODE_NORMAL ? AudioManager.RINGER_MODE_VIBRATE
                : m == AudioManager.RINGER_MODE_VIBRATE ? AudioManager.RINGER_MODE_SILENT
                : AudioManager.RINGER_MODE_NORMAL;
        try { audio.setRingerMode(n); } catch (Exception e) { }
        updateTiles();
    }

    private void toggleTorch() {
        try {
            if (!torch) {
                cam = Camera.open();
                Camera.Parameters p = cam.getParameters();
                p.setFlashMode(Camera.Parameters.FLASH_MODE_TORCH);
                cam.setParameters(p);
                cam.setPreviewTexture(new SurfaceTexture(0));
                cam.startPreview();
                torch = true;
            } else {
                releaseTorch();
            }
        } catch (Exception e) {
            releaseTorch();
            toast("Фонарик недоступен");
        }
        updateTiles();
    }

    private void releaseTorch() {
        torch = false;
        if (cam != null) {
            try { cam.stopPreview(); } catch (Exception e) { }
            try { cam.release(); } catch (Exception e) { }
            cam = null;
        }
    }

    // ---------- шторка уведомлений ----------

    private void expandShade() {
        try {
            Object sb = getSystemService("statusbar");
            Class<?> c = Class.forName("android.app.StatusBarManager");
            try { c.getMethod("expandNotificationsPanel").invoke(sb); }
            catch (NoSuchMethodException e) { c.getMethod("expand").invoke(sb); }
        } catch (Throwable t) { }
    }

    // ---------- список приложений ----------

    private void buildDrawer() {
        drawer = new FrameLayout(this);
        drawer.setBackgroundColor(0xEE0E0F18);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(26), dp(16), dp(8));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("Все приложения");
        title.setTextColor(Color.WHITE);
        title.setTextSize(22);
        head.addView(title, lp(0, WRAP, 1f));
        TextView close = pill("Закрыть", v -> closeDrawer());
        ((LinearLayout.LayoutParams) close.getLayoutParams()).rightMargin = 0;
        head.addView(close);
        col.addView(head);

        search = new EditText(this);
        search.setHint("Поиск приложений");
        search.setHintTextColor(0xAAFFFFFF);
        search.setTextColor(Color.WHITE);
        search.setSingleLine(true);
        search.setTextSize(15);
        search.setPadding(dp(16), dp(10), dp(16), dp(10));
        search.setBackgroundDrawable(glass(22, 45));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { filter(s.toString()); updateWeb(s.toString()); }
            @Override public void afterTextChanged(Editable e) { }
        });
        LinearLayout.LayoutParams sl = lp(MATCH, WRAP);
        sl.topMargin = dp(12);
        col.addView(search, sl);
        buildWebRow(col);

        grid = new GridView(this);
        grid.setNumColumns(cfg.i("cols", 4));
        grid.setVerticalSpacing(dp(4));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setSelector(new ColorDrawable(Color.TRANSPARENT));
        grid.setCacheColorHint(Color.TRANSPARENT);
        grid.setFastScrollEnabled(true);
        adapter = new AppAdapter();
        grid.setAdapter(adapter);
        grid.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) { launch(shown.get(pos)); }
        });
        grid.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override public boolean onItemLongClick(AdapterView<?> p, View v, int pos, long id) {
                appMenu(shown.get(pos));
                return true;
            }
        });
        LinearLayout.LayoutParams gl = lp(MATCH, 0, 1f);
        gl.topMargin = dp(8);
        col.addView(grid, gl);
        drawer.addView(col, new FrameLayout.LayoutParams(MATCH, MATCH));
    }

    private void rebuildDrawer() {
        int idx = root.indexOfChild(drawer);
        root.removeView(drawer);
        buildDrawer();
        root.addView(drawer, idx, new FrameLayout.LayoutParams(MATCH, MATCH));
        drawer.setVisibility(drawerOpen ? View.VISIBLE : View.GONE);
        filter("");
    }

    private boolean gridAtTop() {
        if (grid.getFirstVisiblePosition() > 0) return false;
        View c = grid.getChildAt(0);
        return c == null || c.getTop() >= grid.getPaddingTop();
    }

    private void openDrawer() {
        if (drawerOpen || settingsOpen) return;
        drawerOpen = true;
        search.setText("");
        drawer.animate().cancel();
        drawer.setVisibility(View.VISIBLE);
        if (dur() > 0) {
            drawer.setTranslationY(getResources().getDisplayMetrics().heightPixels / 3f);
            drawer.setAlpha(0f);
            drawer.animate().translationY(0).alpha(1f).setDuration(dur());
        } else {
            drawer.setTranslationY(0);
            drawer.setAlpha(1f);
        }
    }

    private void closeDrawer() {
        if (!drawerOpen) return;
        drawerOpen = false;
        hideKeyboard();
        drawer.animate().cancel();
        if (dur() > 0) {
            drawer.animate().translationY(getResources().getDisplayMetrics().heightPixels / 3f).alpha(0f)
                    .setDuration(dur()).withEndAction(new Runnable() {
                        @Override public void run() { if (!drawerOpen) drawer.setVisibility(View.GONE); }
                    });
        } else {
            drawer.setVisibility(View.GONE);
        }
    }

    private class AppAdapter extends BaseAdapter {
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int i) { return shown.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public View getView(int pos, View cv, ViewGroup parent) {
            View v = cv != null ? cv : makeCell();
            bindCell(v, shown.get(pos));
            return v;
        }
    }

    // ---------- экраны, размещение иконок, календарь ----------

    private boolean canScroll(int dir) {
        View v = pager.pageAt(pager.currentPage());
        return v instanceof ScrollView && v.canScrollVertically(dir);
    }

    private int pagesN() { return Math.max(1, Math.min(7, cfg.i("pgs", 3))); }

    private void loadSlots() {
        slots.clear();
        String s = cfg.s("place", "");
        if (s.length() == 0) return;
        for (String ln : s.split("\n")) {
            String[] f = ln.split(";", 4);
            if (f.length < 4) continue;
            try { slots.add(new Slot(Integer.parseInt(f[0]), Integer.parseInt(f[1]), Integer.parseInt(f[2]), f[3])); }
            catch (NumberFormatException e) { }
        }
    }

    private void saveSlots() {
        StringBuilder sb = new StringBuilder();
        for (Slot s : slots) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(s.p).append(';').append(s.r).append(';').append(s.c).append(';').append(s.key);
        }
        cfg.put("place", sb.toString());
    }

    /** Первый запуск новой схемы: переносим прежний список избранного в ячейки экранов. */
    private void ensureSlots() {
        if (slotsLoaded) return;
        slotsLoaded = true;
        if (cfg.has("place")) { loadSlots(); return; }
        slots.clear();
        for (String k : favs()) if (byKey.containsKey(k)) addAtFree(k);
        saveSlots();
    }

    private Slot slotAt(int p, int r, int c) {
        for (Slot s : slots) if (s.p == p && s.r == r && s.c == c) return s;
        return null;
    }

    private Slot slotOf(String key) {
        for (Slot s : slots) if (s.key.equals(key)) return s;
        return null;
    }

    /** Свободная ячейка: сначала второй и следующие экраны, главный экран в последнюю очередь. */
    private boolean addAtFree(String key) {
        int rows = cfg.i("rws", 4), cols = cfg.i("cols", 4), n = pagesN();
        for (int k = 0; k < n; k++) {
            int p = n == 1 ? 0 : (k + 1) % n;
            for (int r = 0; r < rows; r++)
                for (int c = 0; c < cols; c++)
                    if (slotAt(p, r, c) == null) { slots.add(new Slot(p, r, c, key)); return true; }
        }
        return false;
    }

    private void removeApp(String key) {
        Slot s = slotOf(key);
        if (s != null) { slots.remove(s); saveSlots(); }
    }

    /** После смены размера сетки или числа экранов переносим выпавшие иконки на свободные места. */
    private void reflow() {
        int rows = cfg.i("rws", 4), cols = cfg.i("cols", 4), n = pagesN();
        List<Slot> bad = new ArrayList<Slot>();
        for (Slot s : slots) if (s.p >= n || s.r >= rows || s.c >= cols) bad.add(s);
        slots.removeAll(bad);
        int lost = 0;
        for (Slot s : bad) if (!addAtFree(s.key)) lost++;
        saveSlots();
        if (lost > 0) toast("Не всё поместилось: убрано приложений: " + lost);
    }

    private void startPlacing(AppItem a) {
        placing = a.key();
        moving = slotOf(a.key());
        if (drawerOpen) closeDrawer();
        if (settingsOpen) closeSettings();
        if (miniOpen) closeMini();
        banner.setText("Выберите ячейку для «" + a.label + "». Нажмите сюда, чтобы отменить");
        banner.setBackgroundColor((accent() & 0x00FFFFFF) | 0xCC000000);
        banner.setVisibility(View.VISIBLE);
        buildHome();
    }

    private void cancelPlacing() {
        placing = null;
        moving = null;
        banner.setVisibility(View.GONE);
        buildHome();
    }

    private void placeAt(int p, int r, int c) {
        if (placing == null) return;
        Slot old = slotAt(p, r, c);
        if (old != null) slots.remove(old);
        if (moving != null) slots.remove(moving);
        slots.add(new Slot(p, r, c, placing));
        saveSlots();
        placing = null;
        moving = null;
        banner.setVisibility(View.GONE);
        buildHome();
    }

    private void pickForCell(final int p, final int r, final int c) {
        final List<AppItem> list = new ArrayList<AppItem>(all);
        CharSequence[] names = new CharSequence[list.size()];
        for (int i = 0; i < names.length; i++) names[i] = list.get(i).label;
        new AlertDialog.Builder(this)
                .setTitle("Поставить приложение сюда")
                .setItems(names, (d, w) -> {
                    AppItem a = list.get(w);
                    Slot ex = slotOf(a.key());
                    if (ex != null) slots.remove(ex);
                    Slot old = slotAt(p, r, c);
                    if (old != null) slots.remove(old);
                    slots.add(new Slot(p, r, c, a.key()));
                    saveSlots();
                    buildHome();
                }).show();
    }

    private void emptyMenu(final int p, final int r, final int c) {
        new AlertDialog.Builder(this)
                .setItems(new CharSequence[]{"Поставить приложение сюда", "Обои", "Настройки рабочего стола"},
                        (d, w) -> {
                            if (w == 0) pickForCell(p, r, c);
                            else if (w == 1) wallpaperMenu();
                            else openSettings();
                        }).show();
    }

    private void buildPages() {
        int count = pagesN();
        int cur = Math.min(pager.currentPage(), count - 1);
        pager.clearPages();
        ViewGroup old = (ViewGroup) homeContent.getParent();
        if (old != null) old.removeView(homeContent);
        int pw = getResources().getDisplayMetrics().widthPixels;
        pager.setPageWidth(pw);
        for (int i = 0; i < count; i++) {
            ScrollView sv = new ScrollView(this);
            sv.setVerticalScrollBarEnabled(false);
            sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
            LinearLayout content;
            if (i == 0) {
                content = homeContent;
            } else {
                content = new LinearLayout(this);
                content.setOrientation(LinearLayout.VERTICAL);
                content.setPadding(dp(16), dp(22), dp(16), dp(8));
                if (i == 1 && cfg.b("cal", true)) addCalendar(content);
            }
            addGrid(content, i);
            sv.addView(content, new FrameLayout.LayoutParams(MATCH, WRAP));
            pager.addPage(sv, pw);
        }
        dots.setAccent(accent());
        dots.set(count, cur);
        try {
            WallpaperManager.getInstance(this).setWallpaperOffsetSteps(count > 1 ? 1f / (count - 1) : 1f, 1f);
        } catch (Exception e) { }
        final int target = cur;
        pager.post(new Runnable() { @Override public void run() { pager.goTo(target, false); } });
    }

    private void addGrid(LinearLayout content, final int page) {
        int cols = cfg.i("cols", 4), rows = cfg.i("rws", 4);
        int cellH = dp(cfg.i("isz", 52)) + dp(cfg.b("lbl", true) ? 34 : 18);
        boolean pl = placing != null;
        for (int r = 0; r < rows; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int c = 0; c < cols; c++) {
                final int rr = r, cc = c;
                Slot s = slotAt(page, r, c);
                final AppItem a = s == null ? null : byKey.get(s.key);
                FrameLayout cell = new FrameLayout(this);
                if (a != null) {
                    View v = makeCell();
                    bindCell(v, a);
                    if (pl) v.setAlpha(0.4f);
                    v.setOnClickListener(x -> { if (placing != null) toast("Это место занято"); else launch(a); });
                    v.setOnLongClickListener(x -> { if (placing == null) appMenu(a); return true; });
                    cell.addView(v, new FrameLayout.LayoutParams(MATCH, MATCH));
                } else if (pl) {
                    View box = new View(this);
                    GradientDrawable g = new GradientDrawable();
                    g.setColor(0x22FFFFFF);
                    g.setCornerRadius(dp(14));
                    g.setStroke(dp(1), 0xAAFFFFFF, dp(4), dp(4));
                    box.setBackgroundDrawable(g);
                    FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(MATCH, MATCH);
                    bp.setMargins(dp(5), dp(5), dp(5), dp(5));
                    cell.addView(box, bp);
                    TextView plus = new TextView(this);
                    plus.setText("+");
                    plus.setTextColor(Color.WHITE);
                    plus.setTextSize(24);
                    plus.setGravity(Gravity.CENTER);
                    cell.addView(plus, new FrameLayout.LayoutParams(MATCH, MATCH));
                    cell.setOnClickListener(x -> placeAt(page, rr, cc));
                } else {
                    cell.setOnLongClickListener(x -> { emptyMenu(page, rr, cc); return true; });
                }
                row.addView(cell, lp(0, cellH, 1f));
            }
            content.addView(row);
        }
    }

    private void addCalendar(LinearLayout content) {
        java.util.Calendar cal = java.util.Calendar.getInstance();
        String[] months = {"Январь", "Февраль", "Март", "Апрель", "Май", "Июнь", "Июль", "Август",
                "Сентябрь", "Октябрь", "Ноябрь", "Декабрь"};
        String[] wd = {"Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс"};
        int today = cal.get(java.util.Calendar.DAY_OF_MONTH);
        int days = cal.getActualMaximum(java.util.Calendar.DAY_OF_MONTH);
        java.util.Calendar f = (java.util.Calendar) cal.clone();
        f.set(java.util.Calendar.DAY_OF_MONTH, 1);
        int off = (f.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7;
        LinearLayout card = card();
        card.addView(big(months[cal.get(java.util.Calendar.MONTH)] + " " + cal.get(java.util.Calendar.YEAR)));
        LinearLayout hr = new LinearLayout(this);
        hr.setOrientation(LinearLayout.HORIZONTAL);
        hr.setPadding(0, dp(8), 0, dp(2));
        for (String w : wd) hr.addView(dayText(w, false, true), lp(0, WRAP, 1f));
        card.addView(hr);
        int d = 1 - off;
        for (int wk = 0; wk < 6 && d <= days; wk++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int i = 0; i < 7; i++, d++) {
                boolean ok = d >= 1 && d <= days;
                row.addView(dayText(ok ? String.valueOf(d) : "", ok && d == today, false), lp(0, dp(30), 1f));
            }
            card.addView(row);
        }
        card.setOnClickListener(v -> go(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR)));
        LinearLayout.LayoutParams p = lp(MATCH, WRAP);
        p.bottomMargin = dp(12);
        content.addView(card, p);
    }

    private TextView dayText(String t, boolean today, boolean head) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setGravity(Gravity.CENTER);
        v.setTextSize(head ? 11 : 13);
        v.setTextColor(head ? 0x99FFFFFF : Color.WHITE);
        if (today) {
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor((accent() & 0x00FFFFFF) | 0xCC000000);
            v.setBackgroundDrawable(g);
            v.setTextColor(0xFF0B0D14);
        }
        return v;
    }

    private void parallax(float pos, int count) {
        if (!cfg.b("par", true) || root == null || root.getWindowToken() == null) return;
        try {
            float off = count > 1 ? Math.max(0f, Math.min(1f, pos / (count - 1))) : 0.5f;
            WallpaperManager.getInstance(this).setWallpaperOffsets(root.getWindowToken(), off, 0.5f);
        } catch (Exception e) { }
    }

    private void wallpaperMenu() {
        new AlertDialog.Builder(this)
                .setTitle("Обои")
                .setItems(new CharSequence[]{"Выбрать из системных", "Живые обои Nova Live", "Другие живые обои", "Своё фото"},
                        (d, w) -> {
                            if (w == 0) pickSystemWallpaper();
                            else if (w == 1) setNovaLive();
                            else if (w == 2) openLiveChooser();
                            else pickPhotoWallpaper();
                        }).show();
    }

    private void buildWebRow(LinearLayout col) {
        webRow = new TextView(this);
        webRow.setTextColor(Color.WHITE);
        webRow.setTextSize(14);
        webRow.setPadding(dp(16), dp(10), dp(16), dp(10));
        webRow.setBackgroundDrawable(glass(18, 30));
        webRow.setVisibility(View.GONE);
        LinearLayout.LayoutParams p = lp(MATCH, WRAP);
        p.topMargin = dp(8);
        col.addView(webRow, p);
    }

    private void updateWeb(final String q) {
        if (webRow == null) return;
        final String t = q.trim();
        if (t.length() == 0) { webRow.setVisibility(View.GONE); return; }
        webRow.setText("Искать «" + t + "» в интернете");
        webRow.setVisibility(View.VISIBLE);
        webRow.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_WEB_SEARCH);
            i.putExtra(android.app.SearchManager.QUERY, t);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try { startActivity(i); }
            catch (Exception e) { go(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(t)))); }
        });
    }

    // ---------- мини-приложения ----------

    private void openMini(final String id) {
        if (miniOpen) return;
        if (drawerOpen) closeDrawer();
        if (settingsOpen) closeSettings();
        final Mini.Host host = new Mini.Host() {
            @Override public void toast(String s) { MainActivity.this.toast(s); }
            @Override public int dp(int v) { return MainActivity.this.dp(v); }
            @Override public int accent() { return MainActivity.this.accent(); }
            @Override public Cfg cfg() { return cfg; }
            @Override public boolean installed(String pkg) {
                try { pm.getPackageInfo(pkg, 0); return true; } catch (Exception e) { return false; }
            }
            @Override public void open(String pkg) {
                Intent i = pm.getLaunchIntentForPackage(pkg);
                if (i != null) MainActivity.this.go(i);
            }
            @Override public void play(String pkg) {
                try {
                    Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + pkg));
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                } catch (Exception e) {
                    MainActivity.this.go(new Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://play.google.com/store/apps/details?id=" + pkg)));
                }
            }
            @Override public void go(Intent i) { MainActivity.this.go(i); }
        };
        String title;
        View content;
        if (id.equals("calc")) { title = "Калькулятор"; content = Mini.calc(this, host); }
        else if (id.equals("notes")) { title = "Заметки"; content = Mini.notes(this, host); }
        else if (id.equals("clock")) { title = "Часы"; content = Mini.clock(this, host); }
        else { title = "Магазин"; content = Mini.store(this, host); }

        appLayer.removeAllViews();
        appLayer.setBackgroundColor(0xF2101018);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), dp(26), dp(16), dp(8));
        TextView tt = new TextView(this);
        tt.setText(title);
        tt.setTextColor(Color.WHITE);
        tt.setTextSize(24);
        bar.addView(tt, lp(0, WRAP, 1f));
        TextView close = pill("Закрыть", v -> closeMini());
        ((LinearLayout.LayoutParams) close.getLayoutParams()).rightMargin = 0;
        bar.addView(close);
        box.addView(bar);
        box.addView(content, lp(MATCH, 0, 1f));
        appLayer.addView(box, new FrameLayout.LayoutParams(MATCH, MATCH));
        miniOpen = true;
        appLayer.setVisibility(View.VISIBLE);
        appLayer.animate().cancel();
        if (dur() > 0) {
            appLayer.setAlpha(0f);
            appLayer.animate().alpha(1f).setDuration(dur());
        } else {
            appLayer.setAlpha(1f);
        }
    }

    private void closeMini() {
        miniOpen = false;
        hideKeyboard();
        appLayer.animate().cancel();
        appLayer.removeAllViews();
        appLayer.setVisibility(View.GONE);
    }

    // ---------- живые обои и системные ползунки ----------

    private void setNovaLive() {
        Intent i = new Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER);
        i.putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, new ComponentName(this, NovaWallpaper.class));
        try { startActivity(i); }
        catch (Exception e) { openLiveChooser(); }
    }

    private void openLiveChooser() {
        try { startActivity(new Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)); }
        catch (Exception e) { toast("Живые обои недоступны на этом телефоне"); }
    }

    private void setScreenBrightness(int value) {
        int p = Math.max(10, value);
        try {
            Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
            Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, p);
        } catch (Exception e) { toast("Нет разрешения менять яркость"); }
        android.view.WindowManager.LayoutParams wl = getWindow().getAttributes();
        wl.screenBrightness = p / 255f;
        getWindow().setAttributes(wl);
    }

    private void setVol(int stream, int v) {
        try { audio.setStreamVolume(stream, v, 0); } catch (Exception e) { }
    }

    private void rawSeekRow(String title, int max, int cur, final IntCb cb) {
        SeekBar sb = new SeekBar(this);
        sb.setMax(max);
        sb.setProgress(cur);
        sb.setLayoutParams(lp(dp(150), WRAP));
        rowBase(title, null, sb);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) { if (user) cb.on(p); }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
    }

    // ---------- обои ----------

    private void pickSystemWallpaper() {
        try { startActivity(Intent.createChooser(new Intent(Intent.ACTION_SET_WALLPAPER), "Обои")); }
        catch (Exception e) { }
    }

    private void pickPhotoWallpaper() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("image/*");
        try { startActivityForResult(Intent.createChooser(i, "Выберите фото"), REQ_WP); }
        catch (Exception e) { toast("Не найдено приложение для выбора фото"); }
    }

    @Override protected void onActivityResult(int rq, int rs, Intent d) {
        super.onActivityResult(rq, rs, d);
        if (rq == REQ_WP && rs == RESULT_OK && d != null && d.getData() != null) applyWallpaper(d.getData());
    }

    private void applyWallpaper(final Uri u) {
        toast("Устанавливаю обои…");
        new Thread(new Runnable() {
            @Override public void run() {
                String msg;
                try {
                    DisplayMetrics dm = getResources().getDisplayMetrics();
                    int tw = dm.widthPixels, th = dm.heightPixels;
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inJustDecodeBounds = true;
                    InputStream in = getContentResolver().openInputStream(u);
                    BitmapFactory.decodeStream(in, null, o);
                    in.close();
                    int s = 1;
                    while (o.outWidth / (s * 2) >= tw && o.outHeight / (s * 2) >= th) s *= 2;
                    BitmapFactory.Options o2 = new BitmapFactory.Options();
                    o2.inSampleSize = s;
                    o2.inPreferredConfig = Bitmap.Config.RGB_565;
                    in = getContentResolver().openInputStream(u);
                    Bitmap bm = BitmapFactory.decodeStream(in, null, o2);
                    in.close();
                    if (bm == null) throw new RuntimeException("decode");
                    WallpaperManager.getInstance(MainActivity.this).setBitmap(bm);
                    bm.recycle();
                    msg = "Обои установлены";
                } catch (Throwable e) {
                    msg = "Не удалось установить обои";
                }
                final String m = msg;
                runOnUiThread(new Runnable() { @Override public void run() { toast(m); } });
            }
        }).start();
    }

    // ---------- настройки ----------

    private void openSettings() {
        if (settingsOpen) return;
        if (drawerOpen) closeDrawer();
        settingsScroll = null;
        buildSettings(0);
        settingsOpen = true;
        settingsLayer.setVisibility(View.VISIBLE);
        settingsLayer.animate().cancel();
        if (dur() > 0) {
            settingsLayer.setAlpha(0f);
            settingsLayer.animate().alpha(1f).setDuration(dur());
        } else {
            settingsLayer.setAlpha(1f);
        }
    }

    private void closeSettings() {
        settingsOpen = false;
        settingsLayer.animate().cancel();
        settingsLayer.setVisibility(View.GONE);
    }

    private void rebuildSettings() {
        final int sy = settingsScroll != null ? settingsScroll.getScrollY() : 0;
        buildSettings(sy);
    }

    private void buildSettings(final int scrollTo) {
        settingsLayer.removeAllViews();
        settingsLayer.setBackgroundColor(0xF2101018);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), dp(26), dp(16), dp(8));
        TextView title = new TextView(this);
        title.setText("Настройки");
        title.setTextColor(Color.WHITE);
        title.setTextSize(24);
        bar.addView(title, lp(0, WRAP, 1f));
        TextView done = pill("Готово", v -> closeSettings());
        ((LinearLayout.LayoutParams) done.getLayoutParams()).rightMargin = 0;
        bar.addView(done);
        box.addView(bar);

        settingsScroll = new ScrollView(this);
        settingsScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        settingsCol = new LinearLayout(this);
        settingsCol.setOrientation(LinearLayout.VERTICAL);
        settingsCol.setPadding(dp(12), 0, dp(12), dp(24));
        settingsScroll.addView(settingsCol, new FrameLayout.LayoutParams(MATCH, WRAP));
        box.addView(settingsScroll, lp(MATCH, 0, 1f));
        settingsLayer.addView(box, new FrameLayout.LayoutParams(MATCH, MATCH));

        sec("Рабочий стол");
        swRow("Виджеты", "Батарея, память, заметка", "wid", true, () -> buildHome());
        swRow("Док", "Нижняя панель с быстрыми приложениями", "dock", true, () -> buildHome());
        seekRow("Колонок в сетке", "cols", 4, 5, 4, "", true, () -> { reflow(); applyAll(); });
        seekRow("Строк на экране", "rws", 3, 6, 4, "", true, () -> { reflow(); applyAll(); });
        seekRow("Экранов рабочего стола", "pgs", 1, 7, 3, "", true, () -> { reflow(); applyAll(); });
        swRow("Календарь на втором экране", null, "cal", true, () -> buildHome());
        swRow("Параллакс обоев", "Обои сдвигаются при листании экранов", "par", true, () -> parallax(pager.getScrollX() / (float) Math.max(1, pager.width0()), pager.count()));
        seekRow("Размер иконок", "isz", 40, 64, 52, " dp", true, () -> applyAll());
        swRow("Подписи под иконками", null, "lbl", true, () -> applyAll());
        seekRow("Размер часов", "clk", 36, 80, 56, " sp", true, () -> buildHome());
        swRow("24-часовой формат", null, "h24", true, () -> buildHome());
        swRow("Жирные часы", null, "cbold", false, () -> buildHome());
        swRow("Часто используемые", "Ряд приложений, которые вы запускаете чаще всего", "freq", true, () -> buildHome());
        btnRow("Порядок списка: " + (cfg.i("sort", 0) == 1 ? "по частоте запуска" : "по алфавиту"), "Нажмите, чтобы сменить", () -> {
            cfg.put("sort", cfg.i("sort", 0) == 1 ? 0 : 1);
            loadApps();
            rebuildSettings();
        });
        btnRow("Скрытые приложения", "Вернуть скрытые приложения в список", () -> showHiddenDialog());

        sec("Оформление");
        seekRow("Затемнение обоев", "scr", 0, 70, 25, "%", false, () -> applyScrim());
        seekRow("Прозрачность панелей", "gls", 5, 60, 18, "%", true, () -> applyAll());
        seekRow("Скругление панелей", "rad", 6, 32, 20, " dp", true, () -> applyAll());
        colorRow();
        btnRow("Выбрать обои", "Системный выбор обоев", () -> pickSystemWallpaper());
        btnRow("Своё фото как обои", "Выберите картинку из галереи", () -> pickPhotoWallpaper());

        sec("Живые обои");
        btnRow("Включить Nova Live", "Анимированные обои, почти не нагружают память", () -> setNovaLive());
        btnRow("Стиль: " + LIVE_STYLES[cfg.i("wps_style", 0) % LIVE_STYLES.length], "Нажмите, чтобы сменить", () -> {
            cfg.put("wps_style", (cfg.i("wps_style", 0) + 1) % LIVE_STYLES.length);
            rebuildSettings();
        });
        seekRow("Скорость анимации", "wps_speed", 1, 3, 2, "", false, () -> { });
        seekRow("Плавность", "wps_fps", 10, 30, 20, " к/с", false, () -> { });
        btnRow("Другие живые обои", "Системный список живых обоев", () -> openLiveChooser());

        sec("Экран и звук");
        int lvBr = 128;
        try { lvBr = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS); } catch (Exception e) { }
        rawSeekRow("Яркость экрана", 255, lvBr, pb -> setScreenBrightness(pb));
        rawSeekRow("Громкость музыки", audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC),
                audio.getStreamVolume(AudioManager.STREAM_MUSIC), pm1 -> setVol(AudioManager.STREAM_MUSIC, pm1));
        rawSeekRow("Громкость звонка", audio.getStreamMaxVolume(AudioManager.STREAM_RING),
                audio.getStreamVolume(AudioManager.STREAM_RING), pr1 -> setVol(AudioManager.STREAM_RING, pr1));

        sec("Жесты");
        swRow("Свайп вверх", "Открывает список приложений", "gup", true, null);
        swRow("Свайп вниз", "Открывает шторку уведомлений", "gdn", true, null);

        sec("Производительность");
        swRow("Режим экономии памяти", "Меньше кэша и без анимаций (для 1 ГБ ОЗУ)", "eco", false, () -> {
            boolean eco = cfg.b("eco", false);
            cfg.put("anim", !eco);
            icons = new LruCache<String, Drawable>(eco ? 40 : 90);
            rebuildSettings();
        });
        swRow("Анимации", null, "anim", true, null);
        btnRow("Очистить кэш иконок", "Освободит немного памяти", () -> { icons.evictAll(); toast("Кэш очищен"); });
        btnRow("Освободить память", "Закроет фоновые приложения", () -> cleanMemory());

        sec("Система");
        btnRow("Настройки Android", null, () -> go(new Intent(Settings.ACTION_SETTINGS)));
        btnRow("Wi\u2011Fi", null, () -> go(new Intent(Settings.ACTION_WIFI_SETTINGS)));
        btnRow("Bluetooth", null, () -> go(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)));
        btnRow("Экран", null, () -> go(new Intent(Settings.ACTION_DISPLAY_SETTINGS)));
        btnRow("Звук", null, () -> go(new Intent(Settings.ACTION_SOUND_SETTINGS)));
        btnRow("Батарея", null, () -> go(new Intent(Intent.ACTION_POWER_USAGE_SUMMARY)));
        btnRow("Приложения", null, () -> go(new Intent(Settings.ACTION_APPLICATION_SETTINGS)));
        btnRow("Лаунчер по умолчанию", "Выбрать главный экран", () -> {
            Intent h = new Intent(Intent.ACTION_MAIN);
            h.addCategory(Intent.CATEGORY_HOME);
            go(h);
        });

        sec("О программе");
        btnRow("Nova Lite 2.0", "Лёгкий лаунчер для Android 4.4+", null);
        btnRow("Сбросить настройки", "Вернёт всё как при первом запуске", () ->
                new AlertDialog.Builder(this)
                        .setTitle("Сбросить настройки?")
                        .setPositiveButton("Сбросить", (d, w) -> {
                            cfg.reset();
                            slotsLoaded = false;
                            slots.clear();
                            icons.evictAll();
                            loadApps();
                            applyAll();
                            rebuildSettings();
                        })
                        .setNegativeButton("Отмена", null)
                        .show());

        if (scrollTo > 0) {
            settingsScroll.post(new Runnable() { @Override public void run() { settingsScroll.scrollTo(0, scrollTo); } });
        }
    }

    private void sec(String t) {
        TextView v = new TextView(this);
        v.setText(t.toUpperCase());
        v.setTextColor(accent());
        v.setTextSize(12);
        v.setPadding(dp(6), dp(18), 0, dp(6));
        settingsCol.addView(v);
    }

    /** Строка настроек: слева заголовок и пояснение (id=3), справа элемент управления. */
    private LinearLayout rowBase(String title, String sum, View control) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(14), dp(12), dp(14), dp(12));
        r.setBackgroundDrawable(glass(14, 22));
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(Color.WHITE);
        t.setTextSize(15);
        tx.addView(t);
        if (sum != null) {
            TextView s = new TextView(this);
            s.setId(3);
            s.setText(sum);
            s.setTextColor(0x99FFFFFF);
            s.setTextSize(12);
            tx.addView(s);
        }
        r.addView(tx, lp(0, WRAP, 1f));
        if (control != null) r.addView(control);
        LinearLayout.LayoutParams p = lp(MATCH, WRAP);
        p.bottomMargin = dp(6);
        settingsCol.addView(r, p);
        return r;
    }

    private void swRow(String title, String sum, final String key, boolean def, final Runnable after) {
        Switch sw = new Switch(this);
        sw.setChecked(cfg.b(key, def));
        sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean c) {
                cfg.put(key, c);
                if (after != null) after.run();
            }
        });
        rowBase(title, sum, sw);
    }

    private void seekRow(String title, final String key, final int min, final int max, int def,
                         final String unit, final boolean sum, final Runnable after) {
        int cur = cfg.i(key, def);
        SeekBar sb = new SeekBar(this);
        sb.setMax(max - min);
        sb.setProgress(cur - min);
        sb.setLayoutParams(lp(dp(150), WRAP));
        final LinearLayout r = rowBase(title, cur + unit, sb);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                TextView t = (TextView) r.findViewById(3);
                if (t != null) t.setText((p + min) + unit);
                if (user && !sum) { cfg.put(key, p + min); after.run(); }
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) {
                if (sum) { cfg.put(key, s.getProgress() + min); after.run(); }
            }
        });
    }

    private void btnRow(String title, String sum, final Runnable action) {
        TextView chev = new TextView(this);
        chev.setText(action == null ? "" : "\u203A");
        chev.setTextColor(0x99FFFFFF);
        chev.setTextSize(22);
        LinearLayout r = rowBase(title, sum, chev);
        if (action != null) r.setOnClickListener(v -> action.run());
    }

    private void colorRow() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
        final int cur = accent();
        for (final int c : ACCENTS) {
            View dot = new View(this);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(c);
            g.setStroke(dp(c == cur ? 3 : 1), c == cur ? Color.WHITE : 0x55FFFFFF);
            dot.setBackgroundDrawable(g);
            LinearLayout.LayoutParams p = lp(dp(26), dp(26));
            p.leftMargin = dp(6);
            dot.setLayoutParams(p);
            dot.setOnClickListener(v -> { cfg.put("acc", c); applyAll(); rebuildSettings(); });
            box.addView(dot);
        }
        rowBase("Акцентный цвет", null, box);
    }
}
