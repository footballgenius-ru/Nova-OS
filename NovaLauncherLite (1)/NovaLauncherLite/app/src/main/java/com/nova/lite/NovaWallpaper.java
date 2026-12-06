package com.nova.lite;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.service.wallpaper.WallpaperService;
import android.view.SurfaceHolder;

import java.util.Random;

/** Живые обои Nova Live: лёгкая анимация на Canvas, рисуется только пока экран виден. */
public class NovaWallpaper extends WallpaperService {

    @Override public Engine onCreateEngine() { return new NovaEngine(); }

    private class NovaEngine extends Engine {
        private final Handler hd = new Handler(Looper.getMainLooper());
        private final Cfg cfg = new Cfg(NovaWallpaper.this);
        private final float dens = getResources().getDisplayMetrics().density;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bg = new Paint();
        private final Paint[] blobs = new Paint[4];
        private final float[] sx = new float[80], sy = new float[80], sr = new float[80], ss = new float[80];
        private final int[] colors = {0xAA7C5CFF, 0xAA00C8FF, 0xAAFF5CA8, 0xAA4F8FFF};
        private int w, h, style = -1, fps = 20, tick;
        private float speed = 1f, blobR;
        private boolean vis;
        private float xo;
        private final long t0 = SystemClock.uptimeMillis();

        private final Runnable frame = new Runnable() {
            @Override public void run() {
                if (!vis) return;
                tick++;
                if (tick % 40 == 0) readCfg();
                draw();
                hd.postDelayed(this, Math.max(16, 1000 / fps));
            }
        };

        @Override public void onSurfaceChanged(SurfaceHolder holder, int format, int width, int height) {
            super.onSurfaceChanged(holder, format, width, height);
            w = width;
            h = height;
            readCfg();
            build();
            draw();
        }

        @Override public void onVisibilityChanged(boolean visible) {
            vis = visible;
            hd.removeCallbacks(frame);
            if (visible) {
                readCfg();
                hd.post(frame);
            }
        }

        @Override public void onSurfaceDestroyed(SurfaceHolder holder) {
            vis = false;
            hd.removeCallbacks(frame);
            super.onSurfaceDestroyed(holder);
        }

        @Override public void onDestroy() {
            vis = false;
            hd.removeCallbacks(frame);
            super.onDestroy();
        }

        @Override public void onOffsetsChanged(float xOffset, float yOffset, float xStep, float yStep, int xPixels, int yPixels) {
            super.onOffsetsChanged(xOffset, yOffset, xStep, yStep, xPixels, yPixels);
            xo = xOffset;
        }

        private void readCfg() {
            int st = cfg.i("wps_style", 0);
            int sp = cfg.i("wps_speed", 2);
            speed = sp == 1 ? 0.5f : (sp == 3 ? 2f : 1f);
            fps = Math.max(8, Math.min(30, cfg.i("wps_fps", 20)));
            if (st != style) {
                style = st;
                build();
            }
        }

        private void build() {
            if (w <= 0 || h <= 0) return;
            Random r = new Random(7);
            if (style == 0) {
                blobR = Math.max(w, h) * 0.6f;
                for (int i = 0; i < 4; i++) {
                    Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
                    p.setShader(new RadialGradient(0, 0, blobR, colors[i], colors[i] & 0x00FFFFFF, Shader.TileMode.CLAMP));
                    blobs[i] = p;
                }
            } else if (style == 1) {
                bg.setShader(new LinearGradient(0, 0, 0, h, 0xFF0B1030, 0xFF000000, Shader.TileMode.CLAMP));
                for (int i = 0; i < 70; i++) {
                    sx[i] = r.nextFloat() * w;
                    sy[i] = r.nextFloat() * h;
                    sr[i] = 0.8f + r.nextFloat() * 2f;
                    ss[i] = 4f + r.nextFloat() * 14f;
                }
            } else {
                bg.setShader(new LinearGradient(0, 0, 0, h, 0xFF0A2540, 0xFF021018, Shader.TileMode.CLAMP));
                for (int i = 0; i < 18; i++) {
                    sx[i] = r.nextFloat() * w;
                    sy[i] = r.nextFloat() * h;
                    sr[i] = 14f + r.nextFloat() * 40f;
                    ss[i] = 20f + r.nextFloat() * 50f;
                }
            }
        }

        private void draw() {
            if (w <= 0 || h <= 0 || style < 0) return;
            SurfaceHolder sh = getSurfaceHolder();
            Canvas c = null;
            try {
                c = sh.lockCanvas();
                if (c != null) render(c);
            } catch (Exception e) {
                // поверхность могла исчезнуть: пропускаем кадр
            } finally {
                if (c != null) {
                    try { sh.unlockCanvasAndPost(c); } catch (Exception e) { }
                }
            }
        }

        private void render(Canvas c) {
            float t = (SystemClock.uptimeMillis() - t0) / 1000f * speed;
            float shift = -xo * w * 0.15f;
            if (style == 0) {
                c.drawColor(0xFF0D0B24);
                for (int i = 0; i < 4; i++) {
                    float x = shift + w * (0.5f + 0.35f * (float) Math.sin(t * 0.30f + i * 1.7f));
                    float y = h * (0.5f + 0.35f * (float) Math.cos(t * 0.24f + i * 2.3f));
                    c.save();
                    c.translate(x, y);
                    c.drawCircle(0, 0, blobR, blobs[i]);
                    c.restore();
                }
            } else if (style == 1) {
                c.drawRect(0, 0, w, h, bg);
                paint.setStyle(Paint.Style.FILL);
                for (int i = 0; i < 70; i++) {
                    float y = (sy[i] + t * ss[i] * dens) % h;
                    paint.setColor(0xFFFFFFFF);
                    paint.setAlpha((int) (140 + 115 * Math.sin(t * 2f + i)));
                    c.drawCircle(sx[i] + shift, y, sr[i] * dens, paint);
                }
            } else {
                c.drawRect(0, 0, w, h, bg);
                for (int i = 0; i < 18; i++) {
                    float rr = sr[i] * dens;
                    float y = h + rr - ((sy[i] + t * ss[i] * dens) % (h + 2 * rr));
                    float x = shift + sx[i] + 18f * dens * (float) Math.sin(t * 0.8f + i);
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(0x22FFFFFF);
                    c.drawCircle(x, y, rr, paint);
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(1.5f * dens);
                    paint.setColor(0x66FFFFFF);
                    c.drawCircle(x, y, rr, paint);
                }
                paint.setStyle(Paint.Style.FILL);
            }
        }
    }
}
