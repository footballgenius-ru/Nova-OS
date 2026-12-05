package com.nova.launcher;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.provider.Settings;
import android.util.Base64;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.util.Collections;
import java.util.List;

/** Лаунчер Nova: интерфейс на HTML (assets/index.html) + мост к настоящим приложениям Android. */
public class MainActivity extends Activity {
    private WebView web;
    private ValueCallback<Uri[]> fileCb;

    private final BroadcastReceiver pkgRx = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { js("window.novaApps&&novaApps()"); }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        web = new WebView(this);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        web.setBackgroundColor(0xFF0D0B24);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        web.addJavascriptInterface(new Bridge(), "Android");
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView w, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("image/*");
                try { startActivityForResult(Intent.createChooser(i, "Фото"), 7); }
                catch (Exception e) { fileCb = null; return false; }
                return true;
            }
        });
        web.loadUrl("file:///android_asset/index.html");
    }

    @Override protected void onActivityResult(int rq, int rs, Intent d) {
        super.onActivityResult(rq, rs, d);
        if (rq == 7 && fileCb != null) {
            Uri[] r = null;
            if (rs == RESULT_OK && d != null && d.getData() != null) r = new Uri[]{d.getData()};
            fileCb.onReceiveValue(r);
            fileCb = null;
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
    }

    @Override protected void onStop() {
        super.onStop();
        try { unregisterReceiver(pkgRx); } catch (Exception e) { }
    }

    // Кнопка «Домой» при уже открытом лаунчере
    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (Intent.ACTION_MAIN.equals(i.getAction())) js("window.novaHome&&novaHome()");
    }

    // Кнопка «Назад» обрабатывается интерфейсом; лаунчер не закрывается
    @Override public void onBackPressed() { js("window.novaBack&&novaBack()"); }

    private void js(final String code) {
        runOnUiThread(new Runnable() { public void run() { if (web != null) web.evaluateJavascript(code, null); } });
    }

    private void go(Intent i) {
        if (i == null) return;
        try { i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(i); } catch (Exception e) { }
    }

    /** Методы, доступные из JavaScript как Android.метод() */
    private class Bridge {
        @JavascriptInterface public String getApps() {
            PackageManager pm = getPackageManager();
            Intent q = new Intent(Intent.ACTION_MAIN);
            q.addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> l = pm.queryIntentActivities(q, 0);
            final PackageManager fpm = pm;
            Collections.sort(l, (a, b) -> a.loadLabel(fpm).toString().compareToIgnoreCase(b.loadLabel(fpm).toString()));
            JSONArray arr = new JSONArray();
            for (ResolveInfo r : l) {
                String p = r.activityInfo.packageName;
                if (p.equals(getPackageName())) continue;
                try {
                    JSONObject o = new JSONObject();
                    o.put("n", r.loadLabel(pm).toString());
                    o.put("p", p);
                    arr.put(o);
                } catch (Exception e) { }
            }
            return arr.toString();
        }

        @JavascriptInterface public String getIcon(String p) {
            try {
                Drawable d = getPackageManager().getApplicationIcon(p);
                int sz = 80;
                Bitmap bm = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888);
                d.setBounds(0, 0, sz, sz);
                d.draw(new Canvas(bm));
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                bm.compress(Bitmap.CompressFormat.PNG, 100, o);
                bm.recycle();
                return "data:image/png;base64," + Base64.encodeToString(o.toByteArray(), Base64.NO_WRAP);
            } catch (Exception e) { return ""; }
        }

        @JavascriptInterface public void launch(String p) { go(getPackageManager().getLaunchIntentForPackage(p)); }

        @JavascriptInterface public boolean isInstalled(String p) {
            try { getPackageManager().getPackageInfo(p, 0); return true; } catch (Exception e) { return false; }
        }

        @JavascriptInterface public void openStore(String p) {
            try { go(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + p))); }
            catch (Exception e) { go(new Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=" + p))); }
        }

        @JavascriptInterface public void uninstall(String p) { go(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + p))); }

        @JavascriptInterface public void appInfo(String p) {
            go(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + p)));
        }

        @JavascriptInterface public void openSettings(String k) {
            String a = Settings.ACTION_SETTINGS;
            switch (k) {
                case "wifi": a = Settings.ACTION_WIFI_SETTINGS; break;
                case "bt": a = Settings.ACTION_BLUETOOTH_SETTINGS; break;
                case "air": a = Settings.ACTION_AIRPLANE_MODE_SETTINGS; break;
                case "data": case "hot": a = Settings.ACTION_WIRELESS_SETTINGS; break;
                case "home": a = Settings.ACTION_HOME_SETTINGS; break;
            }
            go(new Intent(a));
        }

        @JavascriptInterface public void launchIntent(String k) {
            Intent i = null;
            if (k.equals("camera")) i = new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA);
            else if (k.equals("gallery")) i = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY);
            else if (k.equals("dialer")) i = new Intent(Intent.ACTION_DIAL);
            else if (k.equals("sms")) i = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MESSAGING);
            go(i);
        }

        @JavascriptInterface public void setBrightness(final float v) {
            runOnUiThread(new Runnable() { public void run() {
                WindowManager.LayoutParams lp = getWindow().getAttributes();
                lp.screenBrightness = v;
                getWindow().setAttributes(lp);
            } });
        }

        @JavascriptInterface public int battery() {
            Intent i = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (i == null) return 100;
            int l = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 100), s = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            return s > 0 ? l * 100 / s : 100;
        }

        @JavascriptInterface public boolean isLowEnd() {
            ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            return Build.VERSION.SDK_INT < 26 || am.isLowRamDevice() || am.getMemoryClass() <= 128;
        }
    }
}
