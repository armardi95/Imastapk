package app.imast;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;

/**
 * Данные для виджетов «Imast · прогресс» и «Сегодня» (с 07.12.2026).
 *
 * Страница присылает снимок через NativeBridge.setWidgetState(json): привычки, дерево, серию лучшей привычки,
 * карточки «Дней без», вехи, какие карточки скрыты и какая закреплена.
 *
 * Отметки, сделанные в виджете «Сегодня», пишутся в журнал (log). Страница забирает журнал при запуске и возвращении
 * (NativeBridge.widgetLog) и помнит, до какой отметки уже применила его (ack). Пока страница не применила отметку,
 * виджет показывает её поверх снимка — поэтому дерево растёт сразу после касания.
 * Журнал не стирается при чтении: онлайн-версия и встроенная копия хранят данные раздельно, и каждая должна получить отметку.
 */
final class WState {
    static final String PREFS = QuoteWidget.PREFS;
    private static final String K_STATE = "state";
    private static final String K_LOG = "wlog";
    private static final String K_NFOCUS = "nfocus";
    private static final long LOG_KEEP_MS = 30L * 24 * 3600 * 1000;

    private WState() {}

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Снимок от страницы. Сохраняем как есть; разбор — при отрисовке. */
    static void set(Context c, String json) {
        try { new JSONObject(json); } catch (Exception e) { return; }
        prefs(c).edit().putString(K_STATE, json).apply();
    }

    static boolean hasState(Context c) {
        return prefs(c).contains(K_STATE);
    }

    /** Снимок с наложенными отметками из журнала, которые страница ещё не применила. Никогда не null. */
    static JSONObject load(Context c) {
        SharedPreferences p = prefs(c);
        JSONObject s;
        try { s = new JSONObject(p.getString(K_STATE, "{}")); } catch (Exception e) { s = new JSONObject(); }
        try { overlay(s, log(c)); } catch (Exception ignored) {}
        return s;
    }

    private static void overlay(JSONObject s, JSONArray log) throws Exception {
        long ack = s.optLong("ack", 0);
        String td = today();
        JSONArray hb = s.optJSONArray("hb");
        JSONObject tree = s.optJSONObject("tree");
        JSONObject st = s.optJSONObject("st");
        for (int i = 0; i < log.length(); i++) {
            JSONObject e = log.getJSONObject(i);
            if (e.optLong("ts") <= ack) continue;
            String id = e.optString("id"), d = e.optString("d");
            boolean v = e.optInt("v") == 1;
            JSONObject h = habit(hb, id);
            if (h == null) continue;
            boolean was = has(h.optJSONArray("dn"), d);
            if (was == v) continue;
            h.put("dn", v ? add(h.optJSONArray("dn"), d) : remove(h.optJSONArray("dn"), d));
            if (tree != null) tree.put("n", Math.max(0, tree.optInt("n") + (v ? 1 : -1)));
            if (st != null && id.equals(st.optString("id")) && d.equals(td) && st.optBoolean("due")) {
                st.put("run", Math.max(0, st.optInt("run") + (v ? 1 : -1)));
                st.put("dn", v);
            }
        }
    }

    // ---------- отметка из виджета «Сегодня» ----------

    /** Переключает отметку привычки на сегодня. Возвращает новое состояние (true = отмечено). */
    static boolean toggle(Context c, String id) {
        String td = today();
        JSONObject s = load(c);
        JSONObject h = habit(s.optJSONArray("hb"), id);
        if (h == null) return false;
        boolean v = !has(h.optJSONArray("dn"), td);
        JSONArray log = log(c);
        long ts = Math.max(System.currentTimeMillis(), lastTs(log) + 1);
        try {
            log.put(new JSONObject().put("id", id).put("d", td).put("v", v ? 1 : 0).put("ts", ts));
        } catch (Exception ignored) {}
        saveLog(c, prune(log));
        try {
            prefs(c).edit().putString(K_NFOCUS, new JSONObject().put("k", "tree").put("ts", ts).toString()).apply();
        } catch (Exception ignored) {}
        Reminders.markDone(c, id, v ? td : "");
        return v;
    }

    static JSONArray log(Context c) {
        try { return new JSONArray(prefs(c).getString(K_LOG, "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    static String logJson(Context c) {
        return prune(log(c)).toString();
    }

    private static void saveLog(Context c, JSONArray a) {
        prefs(c).edit().putString(K_LOG, a.toString()).apply();
    }

    private static JSONArray prune(JSONArray a) {
        JSONArray out = new JSONArray();
        long min = System.currentTimeMillis() - LOG_KEEP_MS;
        int from = Math.max(0, a.length() - 300);
        for (int i = from; i < a.length(); i++) {
            JSONObject e = a.optJSONObject(i);
            if (e != null && e.optLong("ts") >= min) out.put(e);
        }
        return out;
    }

    private static long lastTs(JSONArray a) {
        long m = 0;
        for (int i = 0; i < a.length(); i++) { JSONObject e = a.optJSONObject(i); if (e != null) m = Math.max(m, e.optLong("ts")); }
        return m;
    }

    /** Последнее действие: от страницы (focus) или из виджета. {k, ts} или null */
    static JSONObject focus(Context c, JSONObject s) {
        JSONObject a = s.optJSONObject("focus"), b = null;
        try { b = new JSONObject(prefs(c).getString(K_NFOCUS, "{}")); } catch (Exception ignored) {}
        if (b != null && !b.has("ts")) b = null;
        if (a == null) return b;
        if (b == null) return a;
        return a.optLong("ts") >= b.optLong("ts") ? a : b;
    }

    // ---------- привычки на сегодня ----------

    /** Привычки, которые сегодня по расписанию: [{id, n, t, done}] */
    static JSONArray dueToday(JSONObject s) {
        JSONArray out = new JSONArray();
        JSONArray hb = s.optJSONArray("hb");
        if (hb == null) return out;
        String td = today();
        int wd = weekday();
        for (int i = 0; i < hb.length(); i++) {
            JSONObject h = hb.optJSONObject(i);
            if (h == null) continue;
            if (td.compareTo(h.optString("s", "")) < 0) continue;
            if (!has(h.optJSONArray("days"), wd)) continue;
            try {
                out.put(new JSONObject().put("id", h.optString("id")).put("n", h.optString("n"))
                        .put("t", h.optString("t", "")).put("done", has(h.optJSONArray("dn"), td)));
            } catch (Exception ignored) {}
        }
        return out;
    }

    static int habitCount(JSONObject s) {
        JSONArray hb = s.optJSONArray("hb");
        return hb == null ? 0 : hb.length();
    }

    // ---------- вспомогательное ----------

    private static JSONObject habit(JSONArray hb, String id) {
        if (hb == null || id == null) return null;
        for (int i = 0; i < hb.length(); i++) {
            JSONObject h = hb.optJSONObject(i);
            if (h != null && id.equals(h.optString("id"))) return h;
        }
        return null;
    }

    static boolean has(JSONArray a, String v) {
        if (a == null) return false;
        for (int i = 0; i < a.length(); i++) if (v.equals(a.optString(i))) return true;
        return false;
    }

    private static boolean has(JSONArray a, int v) {
        if (a == null) return false;
        for (int i = 0; i < a.length(); i++) if (a.optInt(i, -1) == v) return true;
        return false;
    }

    private static JSONArray add(JSONArray a, String v) {
        JSONArray out = a == null ? new JSONArray() : a;
        out.put(v);
        return out;
    }

    private static JSONArray remove(JSONArray a, String v) {
        JSONArray out = new JSONArray();
        if (a != null) for (int i = 0; i < a.length(); i++) if (!v.equals(a.optString(i))) out.put(a.optString(i));
        return out;
    }

    static String today() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().getTime());
    }

    /** 1 = понедельник … 7 = воскресенье, как в приложении */
    static int weekday() {
        int d = Calendar.getInstance().get(Calendar.DAY_OF_WEEK); // 1 = воскресенье
        return d == Calendar.SUNDAY ? 7 : d - 1;
    }

    static int nowMin() {
        Calendar c = Calendar.getInstance();
        return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
    }

    static boolean en(Context c) {
        return QuoteWidget.en(prefs(c));
    }
}
