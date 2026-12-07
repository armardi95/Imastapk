package app.imast.widgethost;

import android.app.Activity;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.SizeF;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Collections;
import java.util.Locale;

/**
 * Держит виджеты Imast, как рабочий стол, в заданных размерах (dp), чтобы снять их скриншотами.
 * mode=bind    — выделить и привязать id (3 «Прогресса» разного размера и «Сегодня»), id запоминаются;
 * mode=render  — показать уже привязанные (после обновления Imast они должны остаться привязанными);
 * mode=preview — превью из каталога (previewLayout на нужном языке) и previewImage.
 * В logcat: строки WIDGETCHECK (живы ли id, где на экране каждый блок — чтобы вырезать превью).
 */
public class HostActivity extends Activity {
    static final String T = "WIDGETCHECK";
    static final String PKG = "app.imast.demo";
    static final int HOST_ID = 4242;
    /**
     * Размеры виджетов (dp), как их дают лаунчеры на ходовых телефонах шириной 360–412 dp:
     * 2×2, 3×2, 4×1, 4×2 (Honor Марка ~345×185), 4×2 на 412 dp, 4×3, 4×4 и растянутый почти на весь экран.
     * Наборы a–d — что помещается на один скриншот.
     */
    static final int[][] SIZES = {{150, 150}, {250, 150}, {340, 80}, {345, 185}, {392, 200}, {340, 270}, {392, 420}, {392, 640}};
    static final int[][] TODAY = {{340, 190}, {392, 300}};
    static final String[] SETS = {"a:p0,p1,p2,p3", "b:p4,p5,t0", "c:p6,t1", "d:p7"};
    AppWidgetHost host;
    LinearLayout col;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        host = new AppWidgetHost(getApplicationContext(), HOST_ID);
        // пересоздание (смена шрифта) не должно повторять bind: id виджетов уже выданы
        run(b == null ? getIntent() : new Intent().putExtra("mode", "render"));
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        run(i);
    }

    @Override protected void onStart() { super.onStart(); host.startListening(); }
    @Override protected void onStop() { super.onStop(); try { host.stopListening(); } catch (Exception ignored) {} }

    float dp() { return getResources().getDisplayMetrics().density; }
    int px(float v) { return Math.round(v * dp()); }

    void run(Intent i) {
        String mode = i.getStringExtra("mode");
        String title = i.getStringExtra("title");
        if (mode == null) mode = "render";
        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(px(16), px(28), px(16), px(16));
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xFF3B4A5E, 0xFF5E6B57});
        col.setBackground(bg);
        TextView h = new TextView(this);
        h.setText((title == null ? mode : title) + " · font " + getResources().getConfiguration().fontScale + " · " + getResources().getConfiguration().screenWidthDp + " dp");
        h.setTextColor(Color.WHITE);
        h.setTextSize(11);
        col.addView(h);
        setContentView(col);

        SharedPreferences p = getSharedPreferences("ids", MODE_PRIVATE);
        AppWidgetManager m = AppWidgetManager.getInstance(this);
        if (mode.equals("bind")) {
            host.deleteHost();
            StringBuilder ids = new StringBuilder();
            for (int k = 0; k < SIZES.length; k++) ids.append(k == 0 ? "" : ",").append(bind(m, "app.imast.QuoteWidget", SIZES[k]));
            p.edit().putString("progress", ids.toString()).remove("today").apply();
            Log.i(T, "bound progress=" + ids);
        }
        if (mode.equals("bindtoday")) {
            String t = bind(m, "app.imast.TodayWidget", TODAY[0]) + "," + bind(m, "app.imast.TodayWidget", TODAY[1]);
            p.edit().putString("todays", t).apply();
            Log.i(T, "bound today=" + t);
        }
        if (mode.equals("preview")) { previews(m, i.getStringExtra("lang")); return; }

        String[] ids = p.getString("progress", "").split(",");
        String[] tids = p.getString("todays", "").split(",");
        String set = i.getStringExtra("set");
        String spec = "a:p0,p1,p2,p3";
        for (String x : SETS) if (set != null && x.startsWith(set + ":")) spec = x;
        if (set == null && !mode.equals("render")) spec = "a:p0,p1,p2,p3";
        for (String it : spec.substring(2).split(",")) {
            int n = Integer.parseInt(it.substring(1));
            if (it.charAt(0) == 'p' && n < ids.length && !ids[n].isEmpty())
                show(m, Integer.parseInt(ids[n]), SIZES[n], "progress " + SIZES[n][0] + "×" + SIZES[n][1]);
            if (it.charAt(0) == 't' && n < tids.length && !tids[n].isEmpty())
                show(m, Integer.parseInt(tids[n]), TODAY[n], "today " + TODAY[n][0] + "×" + TODAY[n][1]);
        }
        new Handler(Looper.getMainLooper()).postDelayed(this::logBounds, 1500);
    }

    int bind(AppWidgetManager m, String cls, int[] size) {
        int id = host.allocateAppWidgetId();
        Bundle o = opts(size);
        boolean ok = m.bindAppWidgetIdIfAllowed(id, new ComponentName(PKG, cls), o);
        // сразу после установки Imast лаунчер-сервис иногда ещё не знает провайдер: одна повторная попытка
        if (!ok) { try { Thread.sleep(1500); } catch (InterruptedException ignored) {} ok = m.bindAppWidgetIdIfAllowed(id, new ComponentName(PKG, cls), o); }
        Log.i(T, "bind " + cls + " id=" + id + " ok=" + ok);
        return id;
    }

    Bundle opts(int[] s) {
        Bundle o = new Bundle();
        o.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, s[0]);
        o.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, s[0]);
        o.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, s[1]);
        o.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, s[1]);
        return o;
    }

    void show(AppWidgetManager m, int id, int[] size, String name) {
        AppWidgetProviderInfo info = m.getAppWidgetInfo(id);
        TextView cap = new TextView(this);
        cap.setTextColor(info == null ? Color.RED : 0xCCFFFFFF);
        cap.setTextSize(10);
        cap.setText(name + " · id " + id + (info == null ? " · LOST (виджет пропал)" : " · " + info.provider.getShortClassName()));
        cap.setPadding(0, px(6), 0, px(3));
        col.addView(cap);
        Log.i(T, "widget " + name + " id=" + id + " info=" + (info == null ? "LOST" : info.provider.flattenToShortString()));
        if (info == null) return;
        AppWidgetHostView v = host.createView(getApplicationContext(), id, info);
        v.setTag(name);
        if (Build.VERSION.SDK_INT >= 31) v.updateAppWidgetSize(new Bundle(), Collections.singletonList(new SizeF(size[0], size[1])));
        else v.updateAppWidgetSize(opts(size), size[0], size[1], size[0], size[1]);
        col.addView(v, new LinearLayout.LayoutParams(px(size[0]), px(size[1])));
    }

    /** Превью из каталога: previewLayout на языке lang и с текущим масштабом шрифта; previewImage как есть */
    void previews(AppWidgetManager m, String lang) {
        for (AppWidgetProviderInfo info : m.getInstalledProvidersForPackage(PKG, null)) {
            String n = info.provider.getShortClassName();
            int[] size = n.contains("Today") ? new int[]{328, 170} : new int[]{328, 150};
            TextView cap = new TextView(this);
            cap.setTextColor(0xCCFFFFFF);
            cap.setTextSize(10);
            cap.setPadding(0, px(10), 0, px(4));
            cap.setText((Build.VERSION.SDK_INT >= 31 ? "previewLayout " : "previewImage (Android 11 и старше) ") + n + " · " + lang + " · label «" + info.loadLabel(getPackageManager()) + "»");
            col.addView(cap);
            if (Build.VERSION.SDK_INT >= 31) try {
                Context pc = createPackageContext(PKG, 0);
                Configuration c = new Configuration(getResources().getConfiguration());
                c.setLocale(new Locale(lang == null ? "en" : lang));
                Context lc = pc.createConfigurationContext(c);
                FrameLayout box = new FrameLayout(this);
                box.setTag("preview_" + n + "_" + lang);
                View pv = LayoutInflater.from(lc).inflate(info.previewLayout, box, false);
                box.addView(pv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                col.addView(box, new LinearLayout.LayoutParams(px(size[0]), px(size[1])));
                String desc = lc.getResources().getString(lc.getResources().getIdentifier(n.contains("Today") ? "w_today_desc" : "w_progress_desc", "string", PKG));
                TextView d = new TextView(this);
                d.setTextColor(0xCCFFFFFF);
                d.setTextSize(10);
                d.setText("описание: " + desc);
                col.addView(d);
            } catch (Exception e) {
                Log.e(T, "preview " + n, e);
            }
            ImageView img = new ImageView(this);
            img.setImageDrawable(info.loadPreviewImage(this, 0));
            img.setAdjustViewBounds(true);
            img.setTag("previewImage_" + n);
            col.addView(img, new LinearLayout.LayoutParams(px(size[0]), ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        new Handler(Looper.getMainLooper()).postDelayed(this::logBounds, 1500);
    }

    void logBounds() {
        for (int k = 0; k < col.getChildCount(); k++) {
            View v = col.getChildAt(k);
            if (v.getTag() == null) continue;
            int[] xy = new int[2];
            v.getLocationOnScreen(xy);
            Log.i(T, "bounds " + v.getTag() + " " + xy[0] + " " + xy[1] + " " + v.getWidth() + " " + v.getHeight());
        }
    }
}
