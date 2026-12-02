package app.imast;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import org.json.JSONObject;

/** Показывает уведомление и ставит следующее срабатывание. */
public class ReminderReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        String id = intent.getStringExtra("id");
        if (id == null) return;
        JSONObject o = Reminders.get(c, id);
        if (o == null) return;

        // на вопросы дня уже ответили или привычку уже отметили раньше назначенного времени — сегодня не напоминаем, ставим следующее
        String sess = "journal-m".equals(id) ? "m" : "journal-e".equals(id) ? "e" : null;
        if (sess != null ? QuoteWidget.answeredToday(c, sess) : Reminders.doneToday(c, id)) {
            Reminders.schedule(c, id, o);
            return;
        }

        Reminders.ensureChannel(c);
        Intent open = new Intent(c, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        // напоминание о дневнике открывает «Дневник» сразу с вопросами наверху (как кнопка «Ответить» в виджете)
        if (sess != null) open.putExtra("sess", sess);
        // свой requestCode у каждого напоминания, чтобы их PendingIntent не перезаписывали друг другу extras
        PendingIntent pi = PendingIntent.getActivity(c, id.hashCode(), open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(c, Reminders.CHANNEL)
                : new Notification.Builder(c);
        b.setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle(o.optString("title", "Imast"))
                .setContentText(o.optString("text", ""))
                .setContentIntent(pi)
                .setAutoCancel(true);

        try {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            nm.notify(id.hashCode(), b.build());
        } catch (SecurityException ignored) {
            // уведомления запрещены пользователем
        }
        Reminders.schedule(c, id, o);
    }
}
