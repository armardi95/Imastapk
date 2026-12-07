package app.imast;

import android.Manifest;
import android.app.AlarmManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.AlarmClock;
import android.provider.CalendarContract;
import android.provider.Settings;
import android.webkit.JavascriptInterface;

import java.util.ArrayList;
import java.util.Calendar;

/**
 * Мост между страницей и телефоном. В JavaScript доступен как window.ImastNative.
 * Ответы на асинхронные запросы приходят в window.ImastNativeCallback(type, value).
 */
public class NativeBridge {
    private final MainActivity a;

    NativeBridge(MainActivity a) { this.a = a; }

    @JavascriptInterface public String version() { return BuildConfig.VERSION_NAME; }

    /** Сведения об устройстве для отчёта о проблеме: без личных данных пользователя. */
    @JavascriptInterface
    public String deviceInfo() {
        try {
            android.content.res.Configuration c = a.getResources().getConfiguration();
            android.util.DisplayMetrics m = a.getResources().getDisplayMetrics();
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("maker", Build.MANUFACTURER);
            o.put("model", Build.MODEL);
            o.put("release", Build.VERSION.RELEASE);
            o.put("sdk", Build.VERSION.SDK_INT);
            o.put("fontScale", c.fontScale);
            o.put("density", m.density);
            o.put("widthDp", c.screenWidthDp);
            o.put("heightDp", c.screenHeightDp);
            o.put("app", BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")");
            if (Build.VERSION.SDK_INT >= 26) {
                android.content.pm.PackageInfo w = android.webkit.WebView.getCurrentWebViewPackage();
                if (w != null) o.put("webview", w.versionName);
            }
            return o.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    // ---------- разрешения ----------

    /** name: notifications | calendar | exactAlarm | biometric */
    @JavascriptInterface
    public boolean hasPermission(String name) {
        switch (name) {
            case "notifications":
                return Build.VERSION.SDK_INT < 33 || granted(Manifest.permission.POST_NOTIFICATIONS);
            case "calendar":
                return granted(Manifest.permission.WRITE_CALENDAR) && granted(Manifest.permission.READ_CALENDAR);
            case "exactAlarm":
                if (Build.VERSION.SDK_INT < 31) return true;
                return ((AlarmManager) a.getSystemService(Context.ALARM_SERVICE)).canScheduleExactAlarms();
            case "biometric":
                return a.biometricAvailable();
            default:
                return false;
        }
    }

    /** Показывает системный запрос. Итог придёт в ImastNativeCallback('permission:'+name, true|false). */
    @JavascriptInterface
    public void requestPermission(final String name) {
        a.runOnUiThread(() -> {
            switch (name) {
                case "notifications":
                    if (Build.VERSION.SDK_INT >= 33) {
                        a.askPermissions(name, new String[]{Manifest.permission.POST_NOTIFICATIONS});
                    } else {
                        a.callback("permission:" + name, "true");
                    }
                    break;
                case "calendar":
                    a.askPermissions(name, new String[]{Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR});
                    break;
                case "exactAlarm":
                    if (Build.VERSION.SDK_INT >= 31 && !hasPermission("exactAlarm")) {
                        Intent i = new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                Uri.parse("package:" + a.getPackageName()));
                        a.startActivity(i);
                    } else {
                        a.callback("permission:" + name, "true");
                    }
                    break;
                default:
                    a.callback("permission:" + name, "false");
            }
        });
    }

    @JavascriptInterface
    public void openAppSettings() {
        a.runOnUiThread(() -> a.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + a.getPackageName()))));
    }

    // ---------- напоминания (уведомления) ----------

    /** days: "1,2,3,4,5" (1 = понедельник), пустая строка = каждый день */
    @JavascriptInterface
    public void setReminder(String id, String title, String text, int hour, int minute, String days) {
        Reminders.ensureChannel(a);
        Reminders.set(a, id, title, text, hour, minute, days);
    }

    @JavascriptInterface public void cancelReminder(String id) { Reminders.cancel(a, id); }

    @JavascriptInterface public String listReminders() { return Reminders.list(a); }

    // ---------- будильник в системных часах ----------

    @JavascriptInterface
    public void setAlarmClock(final int hour, final int minute, final String label, final String days) {
        a.runOnUiThread(() -> {
            Intent i = new Intent(AlarmClock.ACTION_SET_ALARM)
                    .putExtra(AlarmClock.EXTRA_HOUR, hour)
                    .putExtra(AlarmClock.EXTRA_MINUTES, minute)
                    .putExtra(AlarmClock.EXTRA_MESSAGE, label)
                    .putExtra(AlarmClock.EXTRA_SKIP_UI, false);
            ArrayList<Integer> d = calendarDays(days);
            if (!d.isEmpty()) i.putExtra(AlarmClock.EXTRA_DAYS, d);
            safeStart(i);
        });
    }

    // ---------- событие в календаре (открывает календарь для подтверждения) ----------

    @JavascriptInterface
    public void addCalendarEvent(final String title, final String description, final String startDate,
                                 final int hour, final int minute, final int durationMin, final String days) {
        a.runOnUiThread(() -> {
            Calendar c = Calendar.getInstance();
            try {
                String[] p = startDate.split("-");
                c.set(Integer.parseInt(p[0]), Integer.parseInt(p[1]) - 1, Integer.parseInt(p[2]), hour, minute, 0);
            } catch (Exception e) {
                c.set(Calendar.HOUR_OF_DAY, hour);
                c.set(Calendar.MINUTE, minute);
            }
            long begin = c.getTimeInMillis();
            Intent i = new Intent(Intent.ACTION_INSERT)
                    .setData(CalendarContract.Events.CONTENT_URI)
                    .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
                    .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, begin + durationMin * 60000L)
                    .putExtra(CalendarContract.Events.TITLE, title)
                    .putExtra(CalendarContract.Events.DESCRIPTION, description);
            String rrule = rrule(days);
            if (rrule != null) i.putExtra(CalendarContract.Events.RRULE, rrule);
            safeStart(i);
        });
    }

    // ---------- биометрия ----------

    /** Итог придёт в ImastNativeCallback('auth', 'true'|'false'|'unavailable') */
    @JavascriptInterface
    public void authenticate(final String title) {
        a.runOnUiThread(() -> a.authenticate(title));
    }

    // ---------- обмен данными ----------

    /** Резервная копия: открывает меню «Поделиться» (сохранить в файлы, отправить себе). */
    @JavascriptInterface
    public void shareText(final String text, final String subject) {
        a.runOnUiThread(() -> {
            Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, text)
                    .putExtra(Intent.EXTRA_SUBJECT, subject);
            safeStart(Intent.createChooser(i, subject));
        });
    }

    /** Резервная копия файлом: системное окно «Сохранить как». Итог в ImastNativeCallback('saved', true|false). */
    @JavascriptInterface
    public void saveFile(final String name, final String text) {
        a.runOnUiThread(() -> a.saveFile(name, text));
    }

    @JavascriptInterface
    public void vibrate(int ms) {
        Vibrator v = (Vibrator) a.getSystemService(Context.VIBRATOR_SERVICE);
        if (v == null) return;
        if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
        else v.vibrate(ms);
    }

    // ---------- виджеты «Imast · прогресс» и «Сегодня» (с 1.21) ----------

    /** Снимок данных для обоих виджетов (см. WState): привычки, дерево, серия, «Дни без», вехи, скрытые и закреплённая карточки */
    @JavascriptInterface
    public void setWidgetState(String json) {
        WState.set(a, json);
        QuoteWidget.refreshAll(a);
    }

    /** Первые утренний и вечерний вопросы — для карточки «Вопрос» */
    @JavascriptInterface
    public void setWidgetQuestions(String qm, String qe) { QuoteWidget.setQuestions(a, qm, qe); }

    /** Отметки, сделанные в виджете «Сегодня»: [{id, d, v, ts}]. Страница применяет те, что новее её ack. */
    @JavascriptInterface
    public String widgetLog() { return WState.logJson(a); }

    /** Сколько виджетов стоит на экране: {"progress": n, "today": n} */
    @JavascriptInterface
    public String widgetCount() {
        android.appwidget.AppWidgetManager m = android.appwidget.AppWidgetManager.getInstance(a);
        int[] p = m.getAppWidgetIds(new android.content.ComponentName(a, QuoteWidget.class));
        int[] t = m.getAppWidgetIds(new android.content.ComponentName(a, TodayWidget.class));
        return "{\"progress\":" + (p == null ? 0 : p.length) + ",\"today\":" + (t == null ? 0 : t.length) + "}";
    }

    /** Просит лаунчер поставить виджет: kind = "progress" | "today" (Android 8+, если лаунчер умеет) */
    @JavascriptInterface
    public boolean pinWidget(String kind) {
        if (Build.VERSION.SDK_INT < 26) return false;
        android.appwidget.AppWidgetManager m = a.getSystemService(android.appwidget.AppWidgetManager.class);
        if (m == null || !m.isRequestPinAppWidgetSupported()) return false;
        Class<?> cls = "today".equals(kind) ? TodayWidget.class : QuoteWidget.class;
        return m.requestPinAppWidget(new android.content.ComponentName(a, cls), null, null);
    }

    // ---------- старый мост виджета цитат (страницы до 07.12.2026) ----------

    /** quotesJson: цитаты больше не показываются; qm/qe — первые утренний и вечерний вопросы */
    @JavascriptInterface
    public void setWidgetData(String quotesJson, String qm, String qe) { QuoteWidget.setData(a, quotesJson, qm, qe); }

    /** Язык приложения ("ru" | "en"): виджеты, уведомления и системные окна говорят на нём же */
    @JavascriptInterface
    public void setLang(String lang) {
        QuoteWidget.setLang(a, lang);
        Reminders.ensureChannel(a);
    }

    /** Начало утреннего и вечернего окна вопросов (каждое длится час) */
    @JavascriptInterface
    public void setWidgetTimes(int mh, int mm, int eh, int em) { QuoteWidget.setTimes(a, mh * 60 + mm, eh * 60 + em); }

    /** sess: m | e, date: yyyy-MM-dd */
    @JavascriptInterface
    public void markAnswered(String sess, String date) { QuoteWidget.markAnswered(a, sess, date); }

    /** Привычка id отмечена сегодня (date = yyyy-MM-dd) или отметку сняли (date = ""): напоминание в этот день не придёт */
    @JavascriptInterface
    public void markDone(String id, String date) { Reminders.markDone(a, id, date); }

    /** Оценки цитат из старого виджета: {"индекс": 1 | -1} */
    @JavascriptInterface public String getWidgetVotes() { return QuoteWidget.votesJson(a); }

    @JavascriptInterface public void setWidgetVotes(String json) { QuoteWidget.setVotes(a, json); }

    /** Что открыть, если приложение запущено из виджета или уведомления: "m" | "e" | "go:<раздел>". Читается один раз. */
    @JavascriptInterface public String takeLaunch() { return a.takeLaunch(); }

    /** Есть ли виджет «Прогресс» на экране */
    @JavascriptInterface
    public boolean hasWidget() {
        int[] ids = android.appwidget.AppWidgetManager.getInstance(a)
                .getAppWidgetIds(new android.content.ComponentName(a, QuoteWidget.class));
        return ids != null && ids.length > 0;
    }

    /** Просит лаунчер добавить виджет «Прогресс» (старое имя метода) */
    @JavascriptInterface
    public boolean requestPinWidget() { return pinWidget("progress"); }

    // ---------- вспомогательное ----------

    private boolean granted(String p) {
        return a.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
    }

    private void safeStart(Intent i) {
        try {
            a.startActivity(i);
        } catch (Exception e) {
            a.callback("error", "'no_app'");
        }
    }

    private static ArrayList<Integer> calendarDays(String days) {
        ArrayList<Integer> out = new ArrayList<>();
        if (days == null || days.isEmpty()) return out;
        int[] map = {0, Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY,
                Calendar.FRIDAY, Calendar.SATURDAY, Calendar.SUNDAY};
        for (String s : days.split(",")) {
            try { out.add(map[Integer.parseInt(s.trim())]); } catch (Exception ignored) {}
        }
        return out;
    }

    private static String rrule(String days) {
        if (days == null || days.isEmpty()) return "FREQ=DAILY";
        String[] code = {"", "MO", "TU", "WE", "TH", "FR", "SA", "SU"};
        StringBuilder b = new StringBuilder();
        for (String s : days.split(",")) {
            try {
                if (b.length() > 0) b.append(',');
                b.append(code[Integer.parseInt(s.trim())]);
            } catch (Exception ignored) {}
        }
        return b.length() == 0 ? null : "FREQ=WEEKLY;BYDAY=" + b;
    }
}
