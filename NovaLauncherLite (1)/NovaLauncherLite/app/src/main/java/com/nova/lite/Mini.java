package com.nova.lite;

import android.app.TimePickerDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Handler;
import android.os.Looper;
import android.os.Vibrator;
import android.provider.AlarmClock;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.TimePicker;

import java.math.BigDecimal;
import java.math.MathContext;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/** Мини-приложения лаунчера: калькулятор, заметки, часы, магазин. Без внешних библиотек. */
final class Mini {

    interface Host {
        void toast(String s);
        int dp(int v);
        int accent();
        Cfg cfg();
        boolean installed(String pkg);
        void open(String pkg);
        void play(String pkg);
        void go(Intent i);
    }

    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private Mini() { }

    // ---------- общие помощники ----------

    static LinearLayout.LayoutParams lp(int w, int h) { return new LinearLayout.LayoutParams(w, h); }
    static LinearLayout.LayoutParams lp(int w, int h, float wt) { return new LinearLayout.LayoutParams(w, h, wt); }

    static GradientDrawable glass(Host h, int radiusDp, int alpha) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.argb(alpha, 255, 255, 255));
        g.setCornerRadius(h.dp(radiusDp));
        g.setStroke(h.dp(1), Color.argb(70, 255, 255, 255));
        return g;
    }

    static TextView text(Context c, String t, int sp, int color) {
        TextView v = new TextView(c);
        v.setText(t);
        v.setTextSize(sp);
        v.setTextColor(color);
        return v;
    }

    static TextView button(Context c, Host h, String t, View.OnClickListener l) {
        TextView v = text(c, t, 15, Color.WHITE);
        v.setGravity(Gravity.CENTER);
        v.setPadding(h.dp(12), h.dp(12), h.dp(12), h.dp(12));
        v.setBackgroundDrawable(glass(h, 14, 40));
        v.setOnClickListener(l);
        return v;
    }

    private static void margin(View v, int l, int t, int r, int b) {
        ViewGroup.LayoutParams p = v.getLayoutParams();
        if (p instanceof LinearLayout.LayoutParams) ((LinearLayout.LayoutParams) p).setMargins(l, t, r, b);
    }

    // ---------- калькулятор ----------

    /** Разбор выражения без Function и regex: + - × ÷ ( ) % и унарный минус. */
    private static final class Parser {
        private final String s;
        private int i;
        Parser(String s) { this.s = s; }
        double run() {
            double v = expr();
            if (i < s.length()) throw new RuntimeException("x");
            return v;
        }
        private char peek() { return i < s.length() ? s.charAt(i) : '\0'; }
        private double expr() {
            double v = term();
            while (true) {
                char c = peek();
                if (c == '+') { i++; v += term(); }
                else if (c == '-') { i++; v -= term(); }
                else return v;
            }
        }
        private double term() {
            double v = factor();
            while (true) {
                char c = peek();
                if (c == '\u00D7') { i++; v *= factor(); }
                else if (c == '\u00F7') { i++; v /= factor(); }
                else return v;
            }
        }
        private double factor() {
            char c = peek();
            if (c == '-') { i++; return -factor(); }
            double v;
            if (c == '(') {
                i++;
                v = expr();
                if (peek() != ')') throw new RuntimeException("x");
                i++;
            } else {
                int st = i;
                while (Character.isDigit(peek()) || peek() == '.') i++;
                if (st == i) throw new RuntimeException("x");
                v = Double.parseDouble(s.substring(st, i));
            }
            while (peek() == '%') { i++; v /= 100.0; }
            return v;
        }
    }

    private static String fmt(double v) {
        return new BigDecimal(v, new MathContext(10)).stripTrailingZeros().toPlainString();
    }

    static View calc(final Context c, final Host h) {
        LinearLayout root = new LinearLayout(c);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(h.dp(16), 0, h.dp(16), h.dp(12));
        final TextView expr = text(c, "", 30, Color.WHITE);
        expr.setGravity(Gravity.RIGHT | Gravity.BOTTOM);
        expr.setMinHeight(h.dp(90));
        expr.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        final TextView res = text(c, "", 18, 0x99FFFFFF);
        res.setGravity(Gravity.RIGHT);
        root.addView(expr, lp(MATCH, WRAP));
        root.addView(res, lp(MATCH, WRAP));
        final StringBuilder sb = new StringBuilder();
        final Runnable refresh = new Runnable() {
            @Override public void run() {
                expr.setText(sb.toString());
                try { res.setText(sb.length() == 0 ? "" : "= " + fmt(new Parser(sb.toString()).run())); }
                catch (Exception e) { res.setText(""); }
            }
        };
        View.OnClickListener l = new View.OnClickListener() {
            @Override public void onClick(View v) {
                String k = ((TextView) v).getText().toString();
                if (k.equals("C")) sb.setLength(0);
                else if (k.equals("\u232B")) { if (sb.length() > 0) sb.setLength(sb.length() - 1); }
                else if (k.equals("=")) {
                    try {
                        String r = fmt(new Parser(sb.toString()).run());
                        sb.setLength(0);
                        sb.append(r);
                    } catch (Exception e) { res.setText("Ошибка"); return; }
                } else sb.append(k);
                refresh.run();
            }
        };
        String[][] rows = {
                {"C", "\u232B", "%", "\u00F7"},
                {"7", "8", "9", "\u00D7"},
                {"4", "5", "6", "-"},
                {"1", "2", "3", "+"},
                {"(", "0", ".", "="}};
        for (String[] row : rows) {
            LinearLayout r = new LinearLayout(c);
            r.setOrientation(LinearLayout.HORIZONTAL);
            for (String k : row) {
                TextView b = button(c, h, k, l);
                b.setTextSize(22);
                if (k.equals("=")) b.setBackgroundDrawable(tint(h, h.accent() & 0x00FFFFFF | 0xCC000000));
                LinearLayout.LayoutParams p = lp(0, h.dp(58), 1f);
                p.setMargins(h.dp(4), h.dp(4), h.dp(4), h.dp(4));
                r.addView(b, p);
            }
            root.addView(r, lp(MATCH, WRAP));
        }
        return root;
    }

    private static GradientDrawable tint(Host h, int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(h.dp(14));
        return g;
    }

    // ---------- заметки ----------

    private static List<String[]> loadNotes(Cfg cfg) {
        List<String[]> l = new ArrayList<String[]>();
        String s = cfg.s("notes", "");
        if (s.length() == 0) return l;
        for (String rec : s.split("\u0001")) {
            String[] p = rec.split("\u0002", -1);
            l.add(new String[]{p[0], p.length > 1 ? p[1] : ""});
        }
        return l;
    }

    private static void saveNotes(Cfg cfg, List<String[]> l) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < l.size(); i++) {
            if (i > 0) sb.append('\u0001');
            sb.append(l.get(i)[0]).append('\u0002').append(l.get(i)[1]);
        }
        cfg.put("notes", sb.toString());
    }

    private static final class NotesPane extends LinearLayout {
        private final Context c;
        private final Host h;
        private final List<String[]> data;
        private EditText titleEd, bodyEd;
        private int editing = -1;

        NotesPane(Context c, Host h) {
            super(c);
            this.c = c;
            this.h = h;
            this.data = loadNotes(h.cfg());
            setOrientation(VERTICAL);
            setPadding(h.dp(16), 0, h.dp(16), h.dp(12));
            showList();
        }

        private void commit() {
            if (editing >= 0 && editing < data.size() && titleEd != null) {
                String t = titleEd.getText().toString().trim(), b = bodyEd.getText().toString();
                if (t.length() == 0 && b.trim().length() == 0) data.remove(editing);
                else data.set(editing, new String[]{t, b});
                saveNotes(h.cfg(), data);
            }
            editing = -1;
            titleEd = null;
            bodyEd = null;
        }

        @Override protected void onDetachedFromWindow() {
            commit();
            super.onDetachedFromWindow();
        }

        private void showList() {
            removeAllViews();
            TextView add = button(c, h, "+ Новая заметка", new View.OnClickListener() {
                @Override public void onClick(View v) { data.add(0, new String[]{"", ""}); showEdit(0); }
            });
            addView(add, lp(MATCH, WRAP));
            ScrollView sv = new ScrollView(c);
            LinearLayout col = new LinearLayout(c);
            col.setOrientation(VERTICAL);
            sv.addView(col, new ScrollView.LayoutParams(MATCH, WRAP));
            if (data.isEmpty()) {
                TextView e = text(c, "Заметок пока нет", 14, 0x99FFFFFF);
                e.setPadding(h.dp(4), h.dp(16), 0, 0);
                col.addView(e);
            }
            for (int i = 0; i < data.size(); i++) {
                final int idx = i;
                String[] n = data.get(i);
                LinearLayout row = new LinearLayout(c);
                row.setOrientation(VERTICAL);
                row.setPadding(h.dp(14), h.dp(12), h.dp(14), h.dp(12));
                row.setBackgroundDrawable(glass(h, 14, 22));
                TextView t = text(c, n[0].length() == 0 ? "Без названия" : n[0], 16, Color.WHITE);
                t.setTypeface(Typeface.DEFAULT_BOLD);
                t.setSingleLine(true);
                TextView b = text(c, n[1].length() == 0 ? "Пусто" : n[1], 13, 0x99FFFFFF);
                b.setMaxLines(2);
                row.addView(t);
                row.addView(b);
                row.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { showEdit(idx); }
                });
                LinearLayout.LayoutParams p = lp(MATCH, WRAP);
                p.topMargin = h.dp(8);
                col.addView(row, p);
            }
            addView(sv, lp(MATCH, 0, 1f));
        }

        private void showEdit(int idx) {
            removeAllViews();
            editing = idx;
            String[] n = data.get(idx);
            titleEd = new EditText(c);
            titleEd.setHint("Заголовок");
            titleEd.setHintTextColor(0x88FFFFFF);
            titleEd.setTextColor(Color.WHITE);
            titleEd.setSingleLine(true);
            titleEd.setText(n[0]);
            bodyEd = new EditText(c);
            bodyEd.setHint("Текст заметки");
            bodyEd.setHintTextColor(0x88FFFFFF);
            bodyEd.setTextColor(Color.WHITE);
            bodyEd.setGravity(Gravity.TOP);
            bodyEd.setText(n[1]);
            addView(titleEd, lp(MATCH, WRAP));
            addView(bodyEd, lp(MATCH, 0, 1f));
            LinearLayout bar = new LinearLayout(c);
            bar.setOrientation(HORIZONTAL);
            TextView back = button(c, h, "Назад", new View.OnClickListener() {
                @Override public void onClick(View v) { commit(); showList(); }
            });
            TextView del = button(c, h, "Удалить", new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (editing >= 0 && editing < data.size()) data.remove(editing);
                    saveNotes(h.cfg(), data);
                    editing = -1;
                    titleEd = null;
                    bodyEd = null;
                    showList();
                }
            });
            LinearLayout.LayoutParams a = lp(0, WRAP, 1f);
            a.rightMargin = h.dp(8);
            bar.addView(back, a);
            bar.addView(del, lp(0, WRAP, 1f));
            addView(bar, lp(MATCH, WRAP));
        }
    }

    static View notes(Context c, Host h) { return new NotesPane(c, h); }

    // ---------- часы ----------

    private static final class ClockPane extends LinearLayout {
        private final Context c;
        private final Host h;
        private final Handler hd = new Handler(Looper.getMainLooper());
        private final LinearLayout box;
        private int tab = 0;
        private final List<TextView> worldViews = new ArrayList<TextView>();
        private final List<String> worldZones = new ArrayList<String>();
        private TextView swText, tmText, localText;
        private long swAcc, swStart;
        private boolean swOn;
        private final List<String> laps = new ArrayList<String>();
        private int tmPreset = 300;
        private long tmEnd;
        private boolean tmOn;

        private final Runnable loop = new Runnable() {
            @Override public void run() { update(); hd.postDelayed(this, 100); }
        };

        ClockPane(Context c, Host h) {
            super(c);
            this.c = c;
            this.h = h;
            setOrientation(VERTICAL);
            setPadding(h.dp(16), 0, h.dp(16), h.dp(12));
            LinearLayout tabs = new LinearLayout(c);
            tabs.setOrientation(HORIZONTAL);
            String[] names = {"Мир", "Будильник", "Секундомер", "Таймер"};
            for (int i = 0; i < names.length; i++) {
                final int t = i;
                TextView b = button(c, h, names[i], new View.OnClickListener() {
                    @Override public void onClick(View v) { tab = t; show(); }
                });
                b.setTextSize(12);
                LinearLayout.LayoutParams p = lp(0, WRAP, 1f);
                p.rightMargin = h.dp(4);
                tabs.addView(b, p);
            }
            addView(tabs, lp(MATCH, WRAP));
            box = new LinearLayout(c);
            box.setOrientation(VERTICAL);
            addView(box, lp(MATCH, 0, 1f));
            show();
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            hd.post(loop);
        }

        @Override protected void onDetachedFromWindow() {
            hd.removeCallbacks(loop);
            super.onDetachedFromWindow();
        }

        private long swNow() { return swOn ? swAcc + System.currentTimeMillis() - swStart : swAcc; }

        private String ms(long t) {
            long s = t / 1000;
            return String.format(Locale.US, "%02d:%02d.%d", s / 60, s % 60, (t / 100) % 10);
        }

        private void show() {
            box.removeAllViews();
            worldViews.clear();
            worldZones.clear();
            swText = null;
            tmText = null;
            localText = null;
            if (tab == 0) buildWorld();
            else if (tab == 1) buildAlarm();
            else if (tab == 2) buildStopwatch();
            else buildTimer();
            update();
        }

        private void buildWorld() {
            localText = text(c, "", 56, Color.WHITE);
            localText.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
            localText.setGravity(Gravity.CENTER);
            localText.setPadding(0, h.dp(16), 0, h.dp(16));
            box.addView(localText, lp(MATCH, WRAP));
            String[][] cities = {{"Москва", "Europe/Moscow"}, {"Лондон", "Europe/London"},
                    {"Нью-Йорк", "America/New_York"}, {"Дубай", "Asia/Dubai"},
                    {"Токио", "Asia/Tokyo"}, {"Сидней", "Australia/Sydney"}};
            for (String[] ct : cities) {
                LinearLayout row = new LinearLayout(c);
                row.setOrientation(HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(h.dp(14), h.dp(12), h.dp(14), h.dp(12));
                row.setBackgroundDrawable(glass(h, 14, 22));
                row.addView(text(c, ct[0], 16, Color.WHITE), lp(0, WRAP, 1f));
                TextView t = text(c, "", 22, Color.WHITE);
                row.addView(t);
                worldViews.add(t);
                worldZones.add(ct[1]);
                LinearLayout.LayoutParams p = lp(MATCH, WRAP);
                p.topMargin = h.dp(6);
                box.addView(row, p);
            }
        }

        private void buildAlarm() {
            TextView info = text(c, "Будильники создаются в системных часах телефона, поэтому сработают даже если лаунчер закрыт.", 13, 0x99FFFFFF);
            info.setPadding(0, h.dp(16), 0, h.dp(12));
            box.addView(info);
            TextView set = button(c, h, "Поставить будильник", new View.OnClickListener() {
                @Override public void onClick(View v) {
                    new TimePickerDialog(c, new TimePickerDialog.OnTimeSetListener() {
                        @Override public void onTimeSet(TimePicker p, int hour, int min) {
                            Intent i = new Intent(AlarmClock.ACTION_SET_ALARM);
                            i.putExtra(AlarmClock.EXTRA_HOUR, hour);
                            i.putExtra(AlarmClock.EXTRA_MINUTES, min);
                            i.putExtra(AlarmClock.EXTRA_MESSAGE, "Nova");
                            i.putExtra(AlarmClock.EXTRA_SKIP_UI, true);
                            h.go(i);
                            h.toast(String.format(Locale.US, "Будильник на %02d:%02d", hour, min));
                        }
                    }, 7, 30, true).show();
                }
            });
            box.addView(set, lp(MATCH, WRAP));
            TextView mine = button(c, h, "Мои будильники", new View.OnClickListener() {
                @Override public void onClick(View v) { h.go(new Intent(AlarmClock.ACTION_SHOW_ALARMS)); }
            });
            LinearLayout.LayoutParams p = lp(MATCH, WRAP);
            p.topMargin = h.dp(8);
            box.addView(mine, p);
        }

        private void buildStopwatch() {
            swText = text(c, "", 56, Color.WHITE);
            swText.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
            swText.setGravity(Gravity.CENTER);
            swText.setPadding(0, h.dp(20), 0, h.dp(16));
            box.addView(swText, lp(MATCH, WRAP));
            LinearLayout bar = new LinearLayout(c);
            bar.setOrientation(HORIZONTAL);
            final TextView go = button(c, h, swOn ? "Стоп" : "Старт", null);
            final TextView lap = button(c, h, swOn ? "Круг" : "Сброс", null);
            go.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (swOn) { swAcc += System.currentTimeMillis() - swStart; swOn = false; }
                    else { swStart = System.currentTimeMillis(); swOn = true; }
                    show();
                }
            });
            lap.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (swOn) laps.add(0, ms(swNow())); else { swAcc = 0; laps.clear(); }
                    show();
                }
            });
            LinearLayout.LayoutParams a = lp(0, WRAP, 1f);
            a.rightMargin = h.dp(8);
            bar.addView(go, a);
            bar.addView(lap, lp(0, WRAP, 1f));
            box.addView(bar, lp(MATCH, WRAP));
            ScrollView sv = new ScrollView(c);
            LinearLayout col = new LinearLayout(c);
            col.setOrientation(VERTICAL);
            sv.addView(col, new ScrollView.LayoutParams(MATCH, WRAP));
            for (int i = 0; i < laps.size(); i++) {
                TextView t = text(c, "Круг " + (laps.size() - i) + "     " + laps.get(i), 15, Color.WHITE);
                t.setPadding(h.dp(6), h.dp(8), 0, h.dp(8));
                col.addView(t);
            }
            box.addView(sv, lp(MATCH, 0, 1f));
        }

        private void buildTimer() {
            tmText = text(c, "", 56, Color.WHITE);
            tmText.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
            tmText.setGravity(Gravity.CENTER);
            tmText.setPadding(0, h.dp(20), 0, h.dp(16));
            box.addView(tmText, lp(MATCH, WRAP));
            LinearLayout pre = new LinearLayout(c);
            pre.setOrientation(HORIZONTAL);
            int[] mins = {1, 3, 5, 10, 30};
            for (int m : mins) {
                final int sec = m * 60;
                TextView b = button(c, h, m + " мин", new View.OnClickListener() {
                    @Override public void onClick(View v) { if (!tmOn) { tmPreset = sec; update(); } }
                });
                b.setTextSize(12);
                LinearLayout.LayoutParams p = lp(0, WRAP, 1f);
                p.rightMargin = h.dp(4);
                pre.addView(b, p);
            }
            box.addView(pre, lp(MATCH, WRAP));
            LinearLayout bar = new LinearLayout(c);
            bar.setOrientation(HORIZONTAL);
            TextView go = button(c, h, tmOn ? "Пауза" : "Старт", new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (tmOn) { tmPreset = (int) Math.max(0, (tmEnd - System.currentTimeMillis() + 999) / 1000); tmOn = false; }
                    else if (tmPreset > 0) { tmEnd = System.currentTimeMillis() + tmPreset * 1000L; tmOn = true; }
                    show();
                }
            });
            TextView rs = button(c, h, "Сброс", new View.OnClickListener() {
                @Override public void onClick(View v) { tmOn = false; tmPreset = 300; show(); }
            });
            LinearLayout.LayoutParams a = lp(0, WRAP, 1f);
            a.rightMargin = h.dp(8);
            bar.addView(go, a);
            bar.addView(rs, lp(0, WRAP, 1f));
            LinearLayout.LayoutParams bp = lp(MATCH, WRAP);
            bp.topMargin = h.dp(12);
            box.addView(bar, bp);
            TextView note = text(c, "Таймер работает, пока лаунчер запущен.", 12, 0x80FFFFFF);
            note.setPadding(h.dp(4), h.dp(12), 0, 0);
            box.addView(note);
        }

        private void alert() {
            try { new ToneGenerator(AudioManager.STREAM_ALARM, 100).startTone(ToneGenerator.TONE_PROP_BEEP2, 1500); }
            catch (Exception e) { }
            try { ((Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE)).vibrate(800); } catch (Exception e) { }
            h.toast("Таймер завершён");
        }

        private void update() {
            Date now = new Date();
            if (localText != null) localText.setText(new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(now));
            for (int i = 0; i < worldViews.size(); i++) {
                SimpleDateFormat f = new SimpleDateFormat("HH:mm", Locale.getDefault());
                f.setTimeZone(TimeZone.getTimeZone(worldZones.get(i)));
                worldViews.get(i).setText(f.format(now));
            }
            if (swText != null) swText.setText(ms(swNow()));
            if (tmOn && System.currentTimeMillis() >= tmEnd) {
                tmOn = false;
                tmPreset = 300;
                alert();
                if (tab == 3) show();
            }
            if (tmText != null) {
                long s = tmOn ? (tmEnd - System.currentTimeMillis() + 999) / 1000 : tmPreset;
                tmText.setText(String.format(Locale.US, "%02d:%02d", s / 60, s % 60));
            }
        }
    }

    static View clock(Context c, Host h) { return new ClockPane(c, h); }

    // ---------- магазин (настоящие приложения, установка через Google Play) ----------

    private static final String[][] APPS = {
            {"Telegram", "org.telegram.messenger", "Telegram FZ-LLC", "#2AABEE"},
            {"WhatsApp", "com.whatsapp", "Meta", "#25D366"},
            {"Instagram", "com.instagram.android", "Meta", "#E1306C"},
            {"VK", "com.vkontakte.android", "VK", "#0077FF"},
            {"TikTok", "com.zhiliaoapp.musically", "TikTok Ltd", "#111827"},
            {"YouTube", "com.google.android.youtube", "Google", "#FF0000"},
            {"Netflix", "com.netflix.mediaclient", "Netflix", "#E50914"},
            {"Spotify", "com.spotify.music", "Spotify AB", "#1DB954"},
            {"Яндекс Музыка", "ru.yandex.music", "Яндекс", "#F5C400"},
            {"Chrome", "com.android.chrome", "Google", "#4285F4"},
            {"Gmail", "com.google.android.gm", "Google", "#EA4335"},
            {"Google Карты", "com.google.android.apps.maps", "Google", "#34A853"},
            {"Google Диск", "com.google.android.apps.docs", "Google", "#1FA463"},
            {"Яндекс Go", "ru.yandex.taxi", "Яндекс", "#FC3F1D"},
            {"СберБанк Онлайн", "ru.sberbankmobile", "Сбер", "#21A038"},
            {"Zoom", "us.zoom.videomeetings", "Zoom", "#2D8CFF"},
            {"Notion", "notion.id", "Notion Labs", "#2B2B2B"},
            {"Duolingo", "com.duolingo", "Duolingo", "#58CC02"},
            {"Minecraft", "com.mojang.minecraftpe", "Mojang", "#62B47A"},
            {"Among Us", "com.innersloth.spacemafia", "Innersloth", "#C51111"},
            {"Clash of Clans", "com.supercell.clashofclans", "Supercell", "#F4A300"},
            {"Genshin Impact", "com.miHoYo.GenshinImpact", "HoYoverse", "#4F8FFF"}};

    static View store(final Context c, final Host h) {
        LinearLayout root = new LinearLayout(c);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(h.dp(16), 0, h.dp(16), h.dp(12));
        final EditText q = new EditText(c);
        q.setHint("Поиск приложений");
        q.setHintTextColor(0xAAFFFFFF);
        q.setTextColor(Color.WHITE);
        q.setSingleLine(true);
        q.setPadding(h.dp(16), h.dp(10), h.dp(16), h.dp(10));
        q.setBackgroundDrawable(glass(h, 22, 45));
        root.addView(q, lp(MATCH, WRAP));
        ScrollView sv = new ScrollView(c);
        final LinearLayout list = new LinearLayout(c);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list, new ScrollView.LayoutParams(MATCH, WRAP));
        LinearLayout.LayoutParams sp = lp(MATCH, 0, 1f);
        sp.topMargin = h.dp(8);
        root.addView(sv, sp);
        final Runnable[] draw = new Runnable[1];
        draw[0] = new Runnable() {
            @Override public void run() {
                list.removeAllViews();
                String f = q.getText().toString().trim().toLowerCase();
                for (final String[] a : APPS) {
                    if (f.length() > 0 && !a[0].toLowerCase().contains(f)) continue;
                    LinearLayout row = new LinearLayout(c);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(h.dp(12), h.dp(10), h.dp(12), h.dp(10));
                    row.setBackgroundDrawable(glass(h, 14, 22));
                    TextView ic = text(c, a[0].substring(0, 1), 20, Color.WHITE);
                    ic.setGravity(Gravity.CENTER);
                    ic.setTypeface(Typeface.DEFAULT_BOLD);
                    GradientDrawable g = new GradientDrawable();
                    g.setColor(Color.parseColor(a[3]));
                    g.setCornerRadius(h.dp(12));
                    ic.setBackgroundDrawable(g);
                    row.addView(ic, lp(h.dp(44), h.dp(44)));
                    LinearLayout tx = new LinearLayout(c);
                    tx.setOrientation(LinearLayout.VERTICAL);
                    tx.addView(text(c, a[0], 16, Color.WHITE));
                    tx.addView(text(c, a[2], 12, 0x99FFFFFF));
                    LinearLayout.LayoutParams tp = lp(0, WRAP, 1f);
                    tp.leftMargin = h.dp(12);
                    row.addView(tx, tp);
                    final boolean inst = h.installed(a[1]);
                    TextView b = button(c, h, inst ? "Открыть" : "Установить", new View.OnClickListener() {
                        @Override public void onClick(View v) { if (inst) h.open(a[1]); else h.play(a[1]); }
                    });
                    b.setTextSize(13);
                    b.setPadding(h.dp(12), h.dp(8), h.dp(12), h.dp(8));
                    row.addView(b);
                    LinearLayout.LayoutParams p = lp(MATCH, WRAP);
                    p.topMargin = h.dp(6);
                    list.addView(row, p);
                }
            }
        };
        q.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int d) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int d) { draw[0].run(); }
            @Override public void afterTextChanged(Editable e) { }
        });
        draw[0].run();
        return root;
    }
}
