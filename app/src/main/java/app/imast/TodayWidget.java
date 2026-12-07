package app.imast;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.view.View;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Виджет Б «Сегодня» (решение Марка 07.12.2026): привычки на сегодня по расписанию, отметка одним касанием.
 * Отдельно от «Прогресса»: смысл этого виджета — нажимать, у «Прогресса» — смотреть.
 * Строка списка высотой от 48 dp целиком — кнопка; повторное касание снимает отметку (на случай промаха).
 */
public class TodayWidget extends AppWidgetProvider {
    static final String A_TOGGLE = "app.imast.T_TOGGLE";

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        updateAll(c);
    }

    @Override
    public void onReceive(Context c, Intent intent) {
        super.onReceive(c, intent);
        if (!A_TOGGLE.equals(intent.getAction())) return;
        String id = intent.getStringExtra("id");
        if (id == null) return;
        WState.toggle(c, id);
        QuoteWidget.refreshAll(c);
    }

    static void updateAll(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int[] ids = m.getAppWidgetIds(new ComponentName(c, TodayWidget.class));
        if (ids == null || ids.length == 0) return;
        for (int id : ids) {
            try { m.updateAppWidget(id, build(c, id)); } catch (Exception ignored) {}
        }
        m.notifyAppWidgetViewDataChanged(ids, R.id.list);
    }

    private static RemoteViews build(Context c, int widgetId) {
        SharedPreferences p = QuoteWidget.prefs(c);
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_today);
        JSONObject s = WState.load(c);
        JSONArray due = WState.dueToday(s);
        int done = 0;
        for (int i = 0; i < due.length(); i++) if (due.optJSONObject(i).optBoolean("done")) done++;

        v.setTextViewText(R.id.title, QuoteWidget.tr(p, "СЕГОДНЯ", "TODAY"));
        v.setTextViewText(R.id.count, due.length() == 0 ? "" : done + QuoteWidget.tr(p, " из ", " of ") + due.length() + (done == due.length() ? " ✓" : ""));
        v.setViewVisibility(R.id.todayBar, due.length() == 0 ? View.GONE : View.VISIBLE);
        if (due.length() > 0) v.setProgressBar(R.id.todayBar, due.length(), done, false);
        v.setContentDescription(R.id.count, due.length() == 0 ? "" : QuoteWidget.tr(p, "Отмечено ", "Done ") + done + QuoteWidget.tr(p, " из ", " of ") + due.length());

        String emptyText, emptyBtn;
        if (!WState.hasState(c)) {
            emptyText = QuoteWidget.tr(p, "Откройте Imast, чтобы увидеть привычки", "Open Imast to see today's habits");
            emptyBtn = QuoteWidget.tr(p, "Открыть Imast", "Open Imast");
        } else if (WState.habitCount(s) == 0) {
            emptyText = QuoteWidget.tr(p, "Привычек пока нет", "No habits yet");
            emptyBtn = QuoteWidget.tr(p, "Добавить привычку", "Add a habit");
        } else {
            emptyText = QuoteWidget.tr(p, "Сегодня по расписанию привычек нет", "No habits scheduled for today");
            emptyBtn = QuoteWidget.tr(p, "Все привычки", "All habits");
        }
        v.setTextViewText(R.id.emptyText, emptyText);
        v.setTextViewText(R.id.emptyBtn, emptyBtn);
        PendingIntent habits = QuoteWidget.open(c, "habits", 120);
        v.setOnClickPendingIntent(R.id.emptyBtn, habits);
        v.setOnClickPendingIntent(R.id.header, habits);

        Intent svc = new Intent(c, TodayService.class).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId);
        svc.setData(Uri.parse(svc.toUri(Intent.URI_INTENT_SCHEME)));
        v.setRemoteAdapter(R.id.list, svc);
        // пустой список показываем сами, не через setEmptyView: на Android 10 до подключения списка не видно ни того, ни другого
        boolean none = due.length() == 0;
        v.setViewVisibility(R.id.list, none ? View.GONE : View.VISIBLE);
        v.setViewVisibility(R.id.empty, none ? View.VISIBLE : View.GONE);

        // шаблон касания по строке; id привычки строка добавляет сама (fill-in). Явный адресат — только наш приёмник.
        Intent t = new Intent(c, TodayWidget.class).setAction(A_TOGGLE);
        int fl = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
        v.setPendingIntentTemplate(R.id.list, PendingIntent.getBroadcast(c, 121, t, fl));
        return v;
    }

    /** Строки списка: привычки на сегодня */
    public static class TodayService extends RemoteViewsService {
        @Override
        public RemoteViewsFactory onGetViewFactory(Intent intent) {
            return new Factory(getApplicationContext());
        }
    }

    static class Factory implements RemoteViewsService.RemoteViewsFactory {
        private final Context c;
        private JSONArray rows = new JSONArray();

        Factory(Context c) { this.c = c; }

        @Override public void onCreate() { load(); }
        @Override public void onDataSetChanged() { load(); }
        @Override public void onDestroy() {}
        @Override public int getCount() { return rows.length(); }
        @Override public RemoteViews getLoadingView() { return null; }
        @Override public int getViewTypeCount() { return 1; }
        @Override public long getItemId(int i) { return rows.optJSONObject(i) == null ? i : rows.optJSONObject(i).optString("id").hashCode(); }
        @Override public boolean hasStableIds() { return true; }

        private void load() {
            rows = WState.dueToday(WState.load(c));
        }

        @Override
        public RemoteViews getViewAt(int i) {
            RemoteViews r = new RemoteViews(c.getPackageName(), R.layout.widget_today_row);
            JSONObject h = rows.optJSONObject(i);
            if (h == null) return r;
            SharedPreferences p = QuoteWidget.prefs(c);
            boolean done = h.optBoolean("done");
            String name = h.optString("n"), time = h.optString("t", "");
            r.setTextViewText(R.id.name, name);
            r.setTextColor(R.id.name, done ? QuoteWidget.MUTED : QuoteWidget.TEXT);
            r.setImageViewResource(R.id.check, done ? R.drawable.widget_check_on : R.drawable.widget_check_off);
            if (time.isEmpty()) r.setViewVisibility(R.id.time, View.GONE);
            else { r.setViewVisibility(R.id.time, View.VISIBLE); r.setTextViewText(R.id.time, time); }
            r.setContentDescription(R.id.row, name + (time.isEmpty() ? "" : ", " + time) + ". "
                    + (done ? QuoteWidget.tr(p, "Отмечено. Нажмите, чтобы снять отметку", "Done. Tap to undo")
                            : QuoteWidget.tr(p, "Не отмечено. Нажмите, чтобы отметить", "Not done. Tap to mark as done")));
            r.setOnClickFillInIntent(R.id.row, new Intent().putExtra("id", h.optString("id")));
            return r;
        }
    }
}
