package app.imast;

import android.app.AlarmManager;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.util.SizeF;
import android.util.TypedValue;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Виджет «Imast · прогресс» (решение Марка 07.12.2026). Раньше здесь был виджет цитат.
 * Имя класса не меняем: по нему лаунчер находит уже поставленный виджет, и он остаётся на экране после обновления.
 *
 * Что показывать, по важности:
 *  1. Ж «Вопрос» — ровно час после утреннего и вечернего времени, если на вопросы ещё не ответили;
 *  2. веха («100 дней без!», рекорд серии) — сразу и на весь день;
 *  3. закреплённая карточка (настройки виджета в приложении);
 *  4. карточка, которую только что изменило действие человека (отметил привычку — дерево), до следующей смены;
 *  5. иначе карточки А «Дерево», В «Дни без», Г «Серия» по очереди, смена в 9:00, 13:00, 17:00 и 21:30.
 * Скрытая в настройках карточка (например, «Дни без алкоголя») не показывается нигде, и её вехи тоже.
 */
public class QuoteWidget extends AppWidgetProvider {
    static final String PREFS = "imast_widget";
    private static final String A_TICK = "app.imast.W_TICK";
    /** Действия старого виджета цитат: кнопки на экране до первого обновления просто перерисовывают виджет */
    private static final String A_ROTATE = "app.imast.W_ROTATE";
    private static final int WINDOW_MIN = 60;
    /** Смена карточек 3–4 раза в день, а не каждые 5 минут */
    static final int[] SLOTS = {9 * 60, 13 * 60, 17 * 60, 21 * 60 + 30};
    /** Ступени размеров для Android 12+ (ширина, высота в dp): узкие 2×2–3×2, ходовые 4×1–4×2, большие до растянутого на весь экран */
    // ступени с запасом: лаунчер отдаёт размер за вычетом своих отступов и с дробной частью (≈ на 10–16 dp меньше клеток)
    static final float[][] SIZES_31 = {
            {110, 56}, {110, 96}, {110, 126},
            {180, 56}, {180, 96}, {180, 126}, {180, 186},
            {280, 70}, {280, 90}, {280, 110}, {280, 130}, {280, 150}, {280, 170}, {280, 210}, {280, 290}, {280, 410}};
    /** Что рисовать сверху на большом виджете */
    static final int HERO_NONE = 0, HERO_IMG = 1, HERO_RING = 2, HERO_GRID = 3;

    static final int GOLD = 0xFFD4AE5A;
    static final int TEXT = 0xFFEDE6D6;
    static final int MUTED = 0xFFB8B0A0;
    static final int DARK = 0xFF0E1526;

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        updateAll(c);
    }

    @Override
    public void onEnabled(Context c) {
        updateAll(c);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, Bundle o) {
        updateAll(c);
    }

    @Override
    public void onDisabled(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        am.cancel(tickIntent(c));
        am.cancel(legacyRotateIntent(c));
    }

    @Override
    public void onReceive(Context c, Intent intent) {
        super.onReceive(c, intent);
        String a = intent.getAction();
        if (a != null && a.startsWith("app.imast.W_")) updateAll(c);
    }

    // ---------- обновление ----------

    /** Перерисовать оба виджета: «Прогресс» и «Сегодня» */
    static void refreshAll(Context c) {
        updateAll(c);
        TodayWidget.updateAll(c);
    }

    static void updateAll(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        // старый виджет цитат менял цитату каждые 5 минут — этот будильник больше не нужен
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            if (am != null) am.cancel(legacyRotateIntent(c));
        } catch (Exception ignored) {}
        int[] ids = m.getAppWidgetIds(new ComponentName(c, QuoteWidget.class));
        if (ids == null || ids.length == 0) return;
        Card k = pick(c);
        for (int id : ids) {
            try {
                m.updateAppWidget(id, views(c, m, id, k));
            } catch (Exception e) {
                // на случай ошибки в данных — хотя бы рабочий виджет, а не «Не удалось загрузить»
                m.updateAppWidget(id, render(c, nodata(c), 250, 110));
            }
        }
        scheduleNext(c);
    }

    /** Android 12+: несколько вариантов под размеры, лаунчер выбирает сам. Раньше — по размеру из настроек виджета. */
    private static RemoteViews views(Context c, AppWidgetManager m, int id, Card k) {
        if (Build.VERSION.SDK_INT >= 31) {
            Map<SizeF, RemoteViews> map = new HashMap<>();
            // лаунчер берёт самый крупный вариант, который помещается; размер виджета бывает дробным (149,7 dp),
            // поэтому ступени частые в ходовых размерах и редкие в больших. Не больше 16 вариантов (ограничение Android).
            for (float[] sz : SIZES_31) map.put(new SizeF(sz[0], sz[1]), render(c, k, sz[0], sz[1]));
            return new RemoteViews(map);
        }
        Bundle o = m.getAppWidgetOptions(id);
        int w = o == null ? 0 : o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH);
        int h = o == null ? 0 : o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT);
        return render(c, k, w > 0 ? w : 250, h > 0 ? h : 110);
    }

    // ---------- выбор карточки ----------

    /** Что показывать сейчас */
    static Card pick(Context c) {
        SharedPreferences p = prefs(c);
        String sess = session(p);
        if (sess != null) return question(c, p, sess);
        if (!WState.hasState(c)) return nodata(c);

        JSONObject s = WState.load(c);
        JSONArray hide = s.optJSONArray("hide");
        String td = WState.today();
        int slot = slotIndex();

        // вехи сегодняшнего дня — вне очереди и на весь день
        List<JSONObject> vh = new ArrayList<>();
        JSONArray va = s.optJSONArray("vh");
        if (va != null) for (int i = 0; i < va.length(); i++) {
            JSONObject v = va.optJSONObject(i);
            if (v != null && td.equals(v.optString("d")) && !WState.has(hide, v.optString("c"))) vh.add(v);
        }
        if (!vh.isEmpty()) return prepared(vh.get(Math.floorMod(slot, vh.size())), "veha");

        List<String> keys = available(s);
        if (keys.isEmpty()) return hide != null && hide.length() > 0 ? allHidden(c) : tree(c, s);
        String pin = s.optString("pin", "");
        String key;
        JSONObject f = WState.focus(c, s);
        if (keys.contains(pin)) key = pin;
        else if (f != null && f.optLong("ts") >= slotStart() && keys.contains(f.optString("k"))) key = f.optString("k");
        else key = keys.get(Math.floorMod(slot, keys.size()));
        return card(c, s, key);
    }

    /** Карточки, которые сейчас можно показать, по порядку ротации */
    static List<String> available(JSONObject s) {
        List<String> out = new ArrayList<>();
        JSONArray hide = s.optJSONArray("hide");
        JSONArray order = s.optJSONArray("cards");
        if (order == null) return out;
        for (int i = 0; i < order.length(); i++) {
            JSONObject o = order.optJSONObject(i);
            String k = o == null ? "" : o.optString("k");
            if (k.isEmpty() || WState.has(hide, k)) continue;
            if (k.equals("streak") && s.optJSONObject("st") == null) continue;
            if (k.startsWith("ab:") && abCard(s, k) == null) continue;
            out.add(k);
        }
        return out;
    }

    private static Card card(Context c, JSONObject s, String key) {
        if (key.equals("tree")) return tree(c, s);
        if (key.equals("streak")) return streak(c, s);
        JSONObject ab = abCard(s, key);
        return ab != null ? prepared(ab, "abst") : tree(c, s);
    }

    private static JSONObject abCard(JSONObject s, String key) {
        JSONArray a = s.optJSONArray("ab");
        if (a == null) return null;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && key.equals(o.optString("k"))) return o;
        }
        return null;
    }

    /** Номер смены: растёт на 1 в 9:00, 13:00, 17:00 и 21:30. До 9:00 — последняя смена вчерашнего дня. */
    static int slotIndex() {
        Calendar cal = Calendar.getInstance();
        long local = cal.getTimeInMillis() + cal.get(Calendar.ZONE_OFFSET) + cal.get(Calendar.DST_OFFSET);
        int day = (int) Math.floorDiv(local, 86400000L);
        int now = WState.nowMin(), n = 0;
        for (int t : SLOTS) if (now >= t) n++;
        return day * SLOTS.length + n - 1;
    }

    /** Когда началась текущая смена (мс) */
    static long slotStart() {
        int now = WState.nowMin(), start = -1;
        for (int t : SLOTS) if (now >= t) start = t;
        Calendar cal = Calendar.getInstance();
        if (start < 0) { cal.add(Calendar.DAY_OF_MONTH, -1); start = SLOTS[SLOTS.length - 1]; }
        cal.set(Calendar.HOUR_OF_DAY, start / 60);
        cal.set(Calendar.MINUTE, start % 60);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        return cal.getTimeInMillis();
    }

    /** Какие вопросы дня сейчас показывать: "m", "e" или null */
    static String session(SharedPreferences p) {
        String day = WState.today();
        int now = WState.nowMin();
        int wm = p.getInt("wm", 8 * 60), we = p.getInt("we", 20 * 60 + 30);
        boolean doneM = day.equals(p.getString("doneM", "")), doneE = day.equals(p.getString("doneE", ""));
        if (inWindow(now, wm) && !doneM) return "m";
        if (inWindow(now, we) && !doneE) return "e";
        return null;
    }

    // ---------- карточки ----------

    /** Содержимое одной карточки */
    static final class Card {
        String kind = "";
        String label = "", big = "", sub = "", barText = "", qtext = "", cd = "";
        String go = "", sess = "";
        int icon = 0;
        int[] bar;
        String strip;
        /** Кружки серии рисуются один раз на карточку: варианты под размеры (Android 12+) делят одну картинку */
        Bitmap stripBmp;
        int hero = HERO_NONE, heroRes = 0;
        /** картинка стоит внизу (дерево на земле), а не по центру */
        boolean heroBottom;
        String qrest = "";
        final List<String> extra = new ArrayList<>();
    }

    private static Card question(Context c, SharedPreferences p, String sess) {
        boolean m = sess.equals("m");
        int start = p.getInt(m ? "wm" : "we", m ? 8 * 60 : 20 * 60 + 30);
        Card k = new Card();
        k.kind = "q";
        k.sess = sess;
        k.label = (m ? tr(p, "УТРО · 1 ИЗ 3", "MORNING · 1/3") : tr(p, "ВЕЧЕР · 1 ИЗ 3", "EVENING · 1/3"))
                + " · " + tr(p, "ДО ", "BY ") + hhmm(start + WINDOW_MIN);
        String full = m ? tr(p, "Утро, вопрос 1 из 3, ответить до ", "Morning, question 1 of 3, answer until ")
                : tr(p, "Вечер, вопрос 1 из 3, ответить до ", "Evening, question 1 of 3, answer until ");
        String all = p.getString(m ? "qm" : "qe", m ? tr(p, "Что сегодня главное?", "What matters most today?") : tr(p, "Что получилось?", "What went well?"));
        String[] qs = all.split("\n");
        k.qtext = qs[0];
        StringBuilder rest = new StringBuilder();
        for (int i = 1; i < qs.length && i < 3; i++) rest.append(rest.length() > 0 ? "\n" : "").append(i + 1).append(". ").append(qs[i]);
        k.qrest = rest.toString();
        k.cd = full + hhmm(start + WINDOW_MIN) + ". " + all.replace("\n", ". ");
        return k;
    }

    static Card nodata(Context c) {
        SharedPreferences p = prefs(c);
        Card k = new Card();
        k.kind = "empty";
        k.label = tr(p, "IMAST · ПРОГРЕСС", "IMAST · PROGRESS");
        k.icon = R.drawable.widget_tree;
        k.sub = tr(p, "Откройте Imast, чтобы увидеть прогресс", "Open Imast to see your progress");
        k.hero = HERO_IMG;
        k.heroRes = R.drawable.ic_launcher_fg;
        k.go = "open";
        k.cd = k.label + ". " + k.sub;
        return k;
    }

    private static Card allHidden(Context c) {
        SharedPreferences p = prefs(c);
        Card k = new Card();
        k.kind = "empty";
        k.label = tr(p, "IMAST · ПРОГРЕСС", "IMAST · PROGRESS");
        k.sub = tr(p, "Все карточки скрыты", "All cards are hidden");
        k.extra.add(tr(p, "Нажмите, чтобы выбрать, что показывать", "Tap to choose what to show"));
        k.go = "wcards";
        k.hero = HERO_IMG;
        k.heroRes = R.drawable.ic_launcher_fg;
        k.cd = k.sub + ". " + k.extra.get(0);
        return k;
    }

    /** А «Дерево привычек»: высота за все отметки, 20 см каждая */
    private static Card tree(Context c, JSONObject s) {
        SharedPreferences p = prefs(c);
        JSONObject t = s.optJSONObject("tree");
        int n = t == null ? 0 : t.optInt("n");
        JSONArray tiers = t == null ? null : t.optJSONArray("tiers");
        double m = n * 0.2;
        String cur = "", next = "";
        double t0 = 0, t1 = -1;
        if (tiers != null) for (int i = 0; i < tiers.length(); i++) {
            JSONArray x = tiers.optJSONArray(i);
            if (x == null) continue;
            double h = x.optDouble(0);
            if (m >= h) { cur = x.optString(1); t0 = h; }
            else if (t1 < 0) { t1 = h; next = x.optString(1); }
        }
        int today = 0;
        JSONArray due = WState.dueToday(s);
        for (int i = 0; i < due.length(); i++) if (due.optJSONObject(i).optBoolean("done")) today++;

        Card k = new Card();
        k.kind = "tree";
        k.go = "habits";
        k.icon = R.drawable.widget_tree;
        k.label = tr(p, "ДЕРЕВО ПРИВЫЧЕК", "HABIT TREE");
        k.big = meters(p, m);
        k.hero = HERO_IMG;
        k.heroBottom = true;
        k.heroRes = m < 0.5 ? R.drawable.widget_tree_1 : m < 1.7 ? R.drawable.widget_tree_2 : m < 6 ? R.drawable.widget_tree_3
                : m < 15 ? R.drawable.widget_tree_4 : R.drawable.widget_tree_5;
        k.sub = cur;
        if (t1 > 0) {
            int left = (int) Math.ceil((t1 - m) / 0.2 - 1e-9);
            int span = Math.max(1, (int) Math.round((t1 - t0) / 0.2));
            k.bar = new int[]{Math.max(0, span - left), span};
            k.barText = en(p) ? left + (left == 1 ? " more check-in to “" : " more check-ins to “") + next + "”"
                    : "до «" + next + "» — ещё " + left + " " + plural(left, "отметка", "отметки", "отметок");
        }
        k.extra.add(today > 0 ? tr(p, "Сегодня +", "Today +") + (today * 20) + tr(p, " см", " cm")
                : tr(p, "Каждая отметка привычки — +20 см", "Every habit check-in adds 20 cm"));
        k.cd = k.label + ": " + k.big + ", " + cur + ". " + k.extra.get(0);
        return k;
    }

    /** Г «Серия» лучшей привычки; пунктирный кружок — прощённый пропуск */
    private static Card streak(Context c, JSONObject s) {
        SharedPreferences p = prefs(c);
        JSONObject st = s.optJSONObject("st");
        Card k = new Card();
        if (st == null) return tree(c, s);
        int run = st.optInt("run"), best = Math.max(st.optInt("bb"), run);
        String strip = st.optString("strip", "");
        if (st.optBoolean("due") && !strip.isEmpty()) strip = strip.substring(0, strip.length() - 1) + (st.optBoolean("dn") ? "d" : "t");
        if (strip.length() > 28) strip = strip.substring(strip.length() - 28);
        k.kind = "streak";
        k.go = "habits";
        k.label = tr(p, "СЕРИЯ ПРИВЫЧКИ", "HABIT STREAK");
        k.big = en(p) ? run + " in a row" : run + " " + plural(run, "раз", "раза", "раз") + " подряд";
        k.sub = st.optString("n");
        k.strip = strip;
        k.hero = HERO_GRID;
        boolean rec = run > st.optInt("bb") && run >= 3;
        k.extra.add(rec ? tr(p, "Новый рекорд серии!", "New streak record!") : tr(p, "Лучшая серия: ", "Best streak: ") + best);
        if (strip.indexOf('f') >= 0) k.extra.add(tr(p, "Пунктир — прощённый пропуск: один пропуск серию не обнуляет",
                "Dashed circle: a forgiven miss. One miss does not break the streak"));
        k.cd = k.label + ". " + k.sub + ": " + k.big + ". " + k.extra.get(0);
        return k;
    }

    /** В «Дни без» и вехи: тексты готовит страница (склонения, ВОЗ, деньги) */
    private static Card prepared(JSONObject o, String kind) {
        Card k = new Card();
        k.kind = kind;
        k.go = o.optString("go", kind.equals("abst") ? "abst" : "habits");
        k.label = o.optString("l");
        k.big = o.optString("big");
        k.sub = o.optString("sub");
        k.icon = "star".equals(o.optString("ic")) ? R.drawable.widget_star : kind.equals("abst") ? R.drawable.widget_leaf : 0;
        JSONArray bar = o.optJSONArray("bar");
        if (bar != null && bar.length() == 2 && bar.optInt(1) > 0) k.bar = new int[]{bar.optInt(0), bar.optInt(1)};
        k.barText = o.optString("bt");
        // кольцо — когда есть путь до следующей вехи; после срыва и до старта — лист под звёздами
        if (kind.equals("abst")) { if (k.bar != null) k.hero = HERO_RING; else { k.hero = HERO_IMG; k.heroRes = R.drawable.widget_leaf; } }
        else if (k.icon == R.drawable.widget_star) { k.hero = HERO_IMG; k.heroRes = R.drawable.widget_laurel; }
        JSONArray ex = o.optJSONArray("ex");
        if (ex != null) for (int i = 0; i < ex.length(); i++) if (!ex.optString(i).isEmpty()) k.extra.add(ex.optString(i));
        k.cd = o.optString("cd", k.label + ". " + k.big + " " + k.sub);
        return k;
    }

    // ---------- отрисовка ----------

    /**
     * Раскладка под размер — алгоритм, а не набор макетов:
     *  1) вопрос дня — своя раскладка; на высоком виджете ниже видны два остальных вопроса;
     *  2) если после всех строк остаётся место под картинку (от ~90 dp), виджет «большой»: сверху картинка карточки
     *     (дерево по ступени роста, кольцо «Дней без» до вехи, сетка серии за 28 дней, венок вехи, знак Imast),
     *     она занимает всё свободное место — чем сильнее растянут виджет, тем она крупнее;
     *  3) иначе обычная раскладка: подпись, число и строка под ним, дальше — полоса, кружки серии, пояснения,
     *     пока хватает высоты с учётом системного масштаба шрифта (130–150% тоже).
     * Ничего не обрезается посередине; число подбирается под ширину и высоту, значок и текст стоят по центру.
     */
    static RemoteViews render(Context c, Card k, float w, float h) {
        float fs = c.getResources().getConfiguration().fontScale;
        if (k.kind.equals("q")) return renderQ(c, k, w, h, fs);
        if (k.hero != HERO_NONE) {
            RemoteViews t = renderTall(c, k, w, h, fs);
            if (t != null) return t;
        }
        return renderNormal(c, k, w, h, fs);
    }

    private static RemoteViews renderQ(Context c, Card k, float w, float h, float fs) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_progress_q);
        float avail = h - 24 - 17 * fs - 4;
        boolean low = avail < 36;
        if (low) avail = compact(c, v, R.id.body, h, fs);
        v.setTextViewText(R.id.label, k.label);
        v.setContentDescription(R.id.root, k.cd);
        v.setTextViewText(R.id.qtext, k.qtext);
        // кнопка 48 dp — когда рядом остаётся место вопросу; иначе кнопка — вся карточка
        // кнопка шире при крупном шрифте: вопросу рядом должно остаться ≥ 110 dp
        boolean btn = !low && avail >= 48 && w - 28 - (32 + 65 * fs) >= 110;
        v.setViewVisibility(R.id.answer, btn ? View.VISIBLE : View.GONE);
        if (btn) v.setTextViewText(R.id.answer, tr(prefs(c), "Ответить", "Answer"));
        // остальные вопросы дня — если под ними остаётся место первому вопросу и кнопке
        int lines = k.qrest.isEmpty() ? 0 : k.qrest.split("\n").length;
        float restH = lines == 0 ? 0 : 10 + lines * (15 * fs * 1.25f + 6) + (w < 300 ? lines * 15 * fs * 1.25f : 0);
        boolean rest = lines > 0 && avail - restH >= 110;
        v.setViewVisibility(R.id.qrest, rest ? View.VISIBLE : View.GONE);
        v.setViewVisibility(R.id.sky, avail - restH >= 200 ? View.VISIBLE : View.GONE);
        if (rest) v.setTextViewText(R.id.qrest, k.qrest);
        PendingIntent ans = open(c, k.sess, k.sess.equals("m") ? 101 : 102);
        v.setOnClickPendingIntent(R.id.root, ans);
        v.setOnClickPendingIntent(R.id.answer, ans);
        return v;
    }

    /** Большой виджет: картинка сверху на всё свободное место. null — если места под картинку мало. */
    /** Подпись не влезает в одну строку узкого виджета (заглавные 12 sp с разрядкой ≈ 8 dp на букву) */
    static boolean label2(Card k, float w, float fs) {
        return w < 230 && k.label.length() * 8 * fs > w - 28;
    }

    private static RemoteViews renderTall(Context c, Card k, float w, float h, float fs) {
        boolean ring = k.hero == HERO_RING;
        boolean l2 = label2(k, w, fs);
        float avail = h - 24 - 17 * fs * (l2 ? 2 : 1) - 8;
        float used = 0;
        boolean hasBig = !ring && !k.big.isEmpty();
        float bigSize = hasBig ? Math.max(14, Math.min(30 * Math.min(fs, 1.3f), fitWidth(k.big, w - 30))) : 0;
        if (hasBig) used += bigSize * 1.2f + 8;
        boolean sub = !ring && !k.sub.isEmpty();
        if (sub) used += 19 * fs + 2;
        boolean bar = !ring && k.bar != null;
        if (bar) used += 14;
        boolean barText = !k.barText.isEmpty() && (bar || ring);
        if (barText) used += 17 * fs + (bar ? 3 : 11);
        float heroMin = ring ? (Build.VERSION.SDK_INT >= 31 ? 100 : 148) : 90;
        if (k.hero == HERO_GRID) heroMin = 4 * Math.min((w - 28) / 7f, 40) + 8;
        // большой вид — когда все строки обычного вида уже помещаются и под картинку остаётся место;
        // на очень высоком виджете (от ~300 dp) ради картинки можно убрать пояснения
        int extras = Math.min(2, k.extra.size());
        while (extras > 0 && avail - used - extras * (18 * fs + 4) < heroMin && h >= 290) extras--;
        used += extras * (18 * fs + 4);
        if (avail - used < heroMin) return null;
        int[] exLines = {1, 1};
        for (int i = 0; i < extras; i++) if (avail - used - 18 * fs >= heroMin + 60) { used += 18 * fs; exLines[i] = 2; }
        float heroH = avail - used;

        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_progress_tall);
        v.setTextViewText(R.id.label, k.label);
        v.setInt(R.id.label, "setMaxLines", l2 ? 2 : 1);
        v.setContentDescription(R.id.root, k.cd);
        v.setViewVisibility(R.id.big, hasBig ? View.VISIBLE : View.GONE);
        if (hasBig) {
            v.setTextViewText(R.id.big, k.big);
            v.setTextColor(R.id.big, k.kind.equals("veha") ? GOLD : TEXT);
            v.setTextViewTextSize(R.id.big, TypedValue.COMPLEX_UNIT_DIP, bigSize);
        }
        v.setViewVisibility(R.id.sub, sub ? View.VISIBLE : View.GONE);
        if (sub) { v.setTextViewText(R.id.sub, k.sub); v.setInt(R.id.sub, "setMaxLines", 1); }
        v.setViewVisibility(R.id.bar, bar ? View.VISIBLE : View.GONE);
        if (bar) v.setProgressBar(R.id.bar, k.bar[1], Math.min(k.bar[0], k.bar[1]), false);
        v.setViewVisibility(R.id.barText, barText ? View.VISIBLE : View.GONE);
        if (barText) v.setTextViewText(R.id.barText, k.barText);
        int[] ex = {R.id.extra1, R.id.extra2};
        for (int i = 0; i < 2; i++) {
            boolean on = i < extras;
            v.setViewVisibility(ex[i], on ? View.VISIBLE : View.GONE);
            if (on) { v.setTextViewText(ex[i], k.extra.get(i)); v.setInt(ex[i], "setMaxLines", exLines[i]); }
        }

        boolean img = k.hero == HERO_IMG;
        // небо — за картинками и кольцом; за сеткой серии звёзды мешали бы точкам
        v.setViewVisibility(R.id.sky, k.hero == HERO_GRID ? View.GONE : View.VISIBLE);
        // картинка не больше своей доли свободного места: дерево — во всю высоту, венок — 90%, лист и знак Imast — половина
        if (img && !k.heroBottom) {
            float share = k.heroRes == R.drawable.widget_laurel ? 0.9f : 0.5f;
            float box = Math.min(heroH, w - 28), size = box * share;
            int px = Math.round((w - 28 - size) / 2 * c.getResources().getDisplayMetrics().density);
            int py = Math.round(Math.max(0, heroH - size) / 2 * c.getResources().getDisplayMetrics().density);
            v.setViewPadding(R.id.heroImg, px, py, px, py);
        }
        v.setViewVisibility(R.id.heroImg, img && !k.heroBottom ? View.VISIBLE : View.GONE);
        v.setViewVisibility(R.id.heroEnd, img && k.heroBottom ? View.VISIBLE : View.GONE);
        v.setViewVisibility(R.id.ringBox, ring ? View.VISIBLE : View.GONE);
        v.setViewVisibility(R.id.grid, k.hero == HERO_GRID ? View.VISIBLE : View.GONE);
        if (img) v.setImageViewResource(k.heroBottom ? R.id.heroEnd : R.id.heroImg, k.heroRes);
        if (k.hero == HERO_GRID) fillGrid(v, k.strip == null ? "" : k.strip);
        if (ring) {
            float size = 140;
            if (Build.VERSION.SDK_INT >= 31) {
                size = Math.max(96, Math.min(Math.min(heroH - 4, w - 28), 260));
                v.setViewLayoutWidth(R.id.ringBox, size, TypedValue.COMPLEX_UNIT_DIP);
                v.setViewLayoutHeight(R.id.ringBox, size, TypedValue.COMPLEX_UNIT_DIP);
            }
            int[] b = k.bar != null ? k.bar : new int[]{0, 1};
            v.setProgressBar(R.id.ring, b[1], Math.min(b[0], b[1]), false);
            v.setTextViewText(R.id.ringBig, k.big.isEmpty() ? "—" : k.big);
            v.setTextViewTextSize(R.id.ringBig, TypedValue.COMPLEX_UNIT_DIP, Math.max(16, Math.min(size * 0.3f, fitWidth(k.big.isEmpty() ? "—" : k.big, size * 0.6f))));
            v.setTextViewText(R.id.ringSub, k.sub);
            v.setInt(R.id.ringSub, "setMaxWidth", Math.round(size * 0.72f * c.getResources().getDisplayMetrics().density));
        }
        v.setOnClickPendingIntent(R.id.root, open(c, k.go, routeCode(k.go)));
        return v;
    }

    /** Сетка серии 4×7: последние 28 дней по расписанию, слева направо, сверху вниз; пустые клетки не видны */
    private static void fillGrid(RemoteViews v, String code) {
        String s = code.length() > 28 ? code.substring(code.length() - 28) : code;
        for (int i = 0; i < 28; i++) {
            int id = GRID[i];
            if (i >= s.length()) { v.setViewVisibility(id, View.INVISIBLE); continue; }
            char ch = s.charAt(i);
            v.setViewVisibility(id, View.VISIBLE);
            v.setImageViewResource(id, ch == 'd' ? R.drawable.widget_dot_d : ch == 'f' ? R.drawable.widget_dot_f
                    : ch == 't' ? R.drawable.widget_dot_t : R.drawable.widget_dot_x);
        }
    }

    static final int[] GRID = {R.id.g0, R.id.g1, R.id.g2, R.id.g3, R.id.g4, R.id.g5, R.id.g6, R.id.g7, R.id.g8, R.id.g9,
            R.id.g10, R.id.g11, R.id.g12, R.id.g13, R.id.g14, R.id.g15, R.id.g16, R.id.g17, R.id.g18, R.id.g19,
            R.id.g20, R.id.g21, R.id.g22, R.id.g23, R.id.g24, R.id.g25, R.id.g26, R.id.g27};

    /** Обычная раскладка: подпись, число и строка под ним; ниже — что поместится */
    /**
     * Низкий виджет (4×1, особенно при шрифте 130–150%): обычные поля и подпись съедают высоту, и число
     * обрезается посередине. Поля сверху и снизу — 4 dp, подпись — 10 sp. Возвращает высоту под остальное.
     */
    static float compact(Context c, RemoteViews v, int box, float h, float fs) {
        float d = c.getResources().getDisplayMetrics().density;
        int px = Math.round(14 * d), py = Math.round(4 * d);
        v.setViewPadding(box, px, py, px, py);
        v.setTextViewTextSize(R.id.label, TypedValue.COMPLEX_UNIT_DIP, 10 * fs);
        return h - 8 - 12 * fs - 2;
    }

    private static RemoteViews renderNormal(Context c, Card k, float w, float h, float fs) {
        float avail = h - 24 - 17 * fs - 4;
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_progress);
        if (avail < (k.big.isEmpty() ? 19 * fs : 26)) avail = compact(c, v, R.id.root, h, fs);
        v.setTextViewText(R.id.label, k.label);
        // узкий виджет (2×2): длинная подпись — в две строки, если по высоте есть место
        boolean l2 = label2(k, w, fs) && avail - 17 * fs >= 60;
        v.setInt(R.id.label, "setMaxLines", l2 ? 2 : 1);
        if (l2) avail -= 17 * fs;
        v.setContentDescription(R.id.root, k.cd);
        for (int id : new int[]{R.id.bar, R.id.barText, R.id.strip, R.id.extra1, R.id.extra2, R.id.big, R.id.sub, R.id.icon})
            v.setViewVisibility(id, View.GONE);

        boolean hasBig = !k.big.isEmpty();
        // число — главное на карточке: строка под ним (14 sp) не должна быть крупнее его
        final float BIG_MIN = Math.max(22, 21 * fs);
        int ic = k.icon;
        boolean icon = ic != 0 && w >= 230 && avail >= 40;
        float textW = w - 28 - (icon ? 52 : 0) - 2;
        String big = k.big, sub = k.sub;
        // «12 раз подряд» в узком виджете (2×2) выходит заметно мельче строки под ним — крупно только число, слова — строкой ниже
        // (только если эта строка поместится; иначе фраза остаётся целиком, пусть и мельче)
        int sp = big.indexOf(' ');
        if (hasBig && sp > 0 && big.length() - sp > 3 && Character.isDigit(big.charAt(0))
                && fitWidth(big, textW) < 14 * fs * 0.85f && avail - BIG_MIN >= 19 * fs) {
            String rest = big.substring(sp + 1);
            sub = sub.isEmpty() ? rest : rest + (Character.isUpperCase(sub.charAt(0)) ? " · " : " ") + sub;
            big = big.substring(0, sp);
        }
        float rem = avail - (hasBig ? BIG_MIN : 0);
        if (!sub.isEmpty() && (!hasBig || rem >= 19 * fs)) {
            v.setViewVisibility(R.id.sub, View.VISIBLE);
            v.setTextViewText(R.id.sub, sub);
            v.setInt(R.id.sub, "setMaxLines", 1);
            rem -= 19 * fs + 2;
        }
        if (icon) {
            v.setViewVisibility(R.id.icon, View.VISIBLE);
            v.setImageViewResource(R.id.icon, ic);
        }
        if (k.bar != null) {
            // полоса — и без пояснения, если на него не хватает места
            boolean bt = !k.barText.isEmpty() && rem >= 14 + 17 * fs + 3;
            float need = 14 + (bt ? 17 * fs + 3 : 0);
            if (rem >= need) {
                rem -= need;
                v.setViewVisibility(R.id.bar, View.VISIBLE);
                v.setProgressBar(R.id.bar, k.bar[1], Math.min(k.bar[0], k.bar[1]), false);
                if (bt) {
                    v.setViewVisibility(R.id.barText, View.VISIBLE);
                    v.setTextViewText(R.id.barText, k.barText);
                }
            }
        }
        if (k.strip != null && !k.strip.isEmpty() && rem >= 26) {
            rem -= 26;
            v.setViewVisibility(R.id.strip, View.VISIBLE);
            if (k.stripBmp == null) k.stripBmp = stripBitmap(c, k.strip);
            v.setImageViewBitmap(R.id.strip, k.stripBmp);
        }
        int[] ex = {R.id.extra1, R.id.extra2};
        for (int i = 0; i < Math.min(2, k.extra.size()); i++) {
            float line = 18 * fs;
            if (rem < line + 4) break;
            rem -= line + 4;
            v.setViewVisibility(ex[i], View.VISIBLE);
            v.setTextViewText(ex[i], k.extra.get(i));
            int lines = rem >= line + 18 * fs + 30 ? 2 : 1;
            if (lines == 2) rem -= line;
            v.setInt(ex[i], "setMaxLines", lines);
        }
        if (!sub.isEmpty() && rem >= 19 * fs + 30) { v.setInt(R.id.sub, "setMaxLines", 2); rem -= 19 * fs; }

        if (hasBig) {
            v.setViewVisibility(R.id.big, View.VISIBLE);
            v.setTextViewText(R.id.big, big);
            v.setTextColor(R.id.big, k.kind.equals("veha") ? GOLD : TEXT);
            // высота строки ≈ 1,2 размера; сверху — не крупнее 40 dp × масштаб шрифта (до 1,3), по ширине — чтобы влезло целиком
            // rem < 0 — места меньше BIG_MIN: число занимает всю оставшуюся высоту
            float byH = (BIG_MIN + rem) / 1.2f;
            v.setTextViewTextSize(R.id.big, TypedValue.COMPLEX_UNIT_DIP, Math.max(14, Math.min(Math.min(byH, 40 * Math.min(fs, 1.3f)), fitWidth(big, textW))));
        }

        v.setOnClickPendingIntent(R.id.root, open(c, k.go, routeCode(k.go)));
        return v;
    }

    /** Самый крупный размер (dp), при котором текст шрифтом serif влезает в ширину widthDp одной строкой */
    static float fitWidth(String text, float widthDp) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(Typeface.SERIF);
        p.setTextSize(100);
        float w100 = p.measureText(text);
        if (w100 <= 0) return 40;
        return 100 * widthDp / w100 * 0.96f;
    }

    /** Кружки серии: золотой — отмечено, пунктир — прощённый пропуск, тусклый — пропуск, кольцо — сегодня ещё можно */
    static Bitmap stripBitmap(Context c, String code) {
        float dp = c.getResources().getDisplayMetrics().density;
        int n = Math.min(code.length(), 14);
        float r = 6 * dp, gap = 6 * dp, sw = 1.6f * dp;
        int wpx = (int) Math.ceil(n * (2 * r + gap) + sw * 2), hpx = (int) Math.ceil(2 * r + sw * 2);
        Bitmap b = Bitmap.createBitmap(Math.max(1, wpx), Math.max(1, hpx), Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setStyle(Paint.Style.FILL);
        Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(sw);
        String s = code.substring(code.length() - n);
        for (int i = 0; i < n; i++) {
            float cx = sw + r + i * (2 * r + gap), cy = sw + r;
            char ch = s.charAt(i);
            ring.setPathEffect(null);
            if (ch == 'd') { fill.setColor(GOLD); cv.drawCircle(cx, cy, r, fill); }
            else if (ch == 'f') { ring.setColor(GOLD); ring.setPathEffect(new DashPathEffect(new float[]{2.2f * dp, 2.2f * dp}, 0)); cv.drawCircle(cx, cy, r - sw / 2, ring); }
            else if (ch == 't') { ring.setColor(GOLD); cv.drawCircle(cx, cy, r - sw / 2, ring); }
            else { ring.setColor(0x59EDE6D6); cv.drawCircle(cx, cy, r - sw / 2, ring); }
        }
        return b;
    }

    private static int routeCode(String go) {
        switch (go) {
            case "abst": return 111;
            case "wcards": return 112;
            case "open": return 113;
            default: return 110;
        }
    }

    /** Открыть приложение: "m" / "e" — сразу вопросы дня, иначе раздел (habits, abst, wcards) */
    static PendingIntent open(Context c, String route, int code) {
        Intent i = new Intent(c, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if ("m".equals(route) || "e".equals(route)) i.putExtra("sess", route);
        else if (route != null && !route.isEmpty() && !route.equals("open")) i.putExtra("go", route);
        return PendingIntent.getActivity(c, code, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    // ---------- расписание: вопросы, смены карточек, полночь ----------

    static void scheduleNext(Context c) {
        SharedPreferences p = prefs(c);
        int wm = p.getInt("wm", 8 * 60), we = p.getInt("we", 20 * 60 + 30);
        int now = WState.nowMin();
        int[] points = {wm, wm + WINDOW_MIN, we, we + WINDOW_MIN, SLOTS[0], SLOTS[1], SLOTS[2], SLOTS[3], 24 * 60};
        int best = 24 * 60 + Math.min(wm, SLOTS[0]);
        for (int t : points) if (t > now && t < best) best = t;

        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 1);
        cal.set(Calendar.MILLISECOND, 0);
        cal.add(Calendar.MINUTE, best);

        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        PendingIntent pi = tickIntent(c);
        boolean exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms();
        if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.getTimeInMillis(), pi);
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.getTimeInMillis(), pi);
    }

    // ---------- данные от страницы ----------

    /** Старый мост виджета цитат: цитаты больше не показываем, первые вопросы дня берём. */
    static void setData(Context c, String quotesJson, String qm, String qe) {
        prefs(c).edit().putString("qm", qm).putString("qe", qe).apply();
        updateAll(c);
    }

    /** Первые вопросы утра и вечера на языке приложения */
    static void setQuestions(Context c, String qm, String qe) {
        prefs(c).edit().putString("qm", qm).putString("qe", qe).apply();
    }

    static void setTimes(Context c, int wm, int we) {
        prefs(c).edit().putInt("wm", wm).putInt("we", we).apply();
        updateAll(c);
    }

    static void markAnswered(Context c, String sess, String date) {
        prefs(c).edit().putString("m".equals(sess) ? "doneM" : "doneE", date).apply();
        // ответили сегодня — уже показанное напоминание о дневнике больше не нужно
        if (date != null && date.equals(WState.today())) {
            try {
                NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
                nm.cancel(("m".equals(sess) ? "journal-m" : "journal-e").hashCode());
            } catch (Exception ignored) {}
        }
        updateAll(c);
    }

    /** Ответили ли сегодня на утренние ("m") или вечерние ("e") вопросы — по отметке, которую ставит страница. */
    static boolean answeredToday(Context c, String sess) {
        return WState.today().equals(prefs(c).getString("m".equals(sess) ? "doneM" : "doneE", ""));
    }

    /** Оценки цитат из старого виджета: страница их больше не меняет, но и не теряет */
    static String votesJson(Context c) {
        try { return new JSONObject(prefs(c).getString("votes", "{}")).toString(); } catch (Exception e) { return "{}"; }
    }

    static void setVotes(Context c, String json) {
        prefs(c).edit().putString("votes", json).apply();
    }

    // ---------- вспомогательное ----------

    private static boolean inWindow(int now, int start) {
        return now >= start && now < start + WINDOW_MIN;
    }

    private static String hhmm(int min) {
        min = min % (24 * 60);
        return String.format(Locale.US, "%d:%02d", min / 60, min % 60);
    }

    private static String meters(SharedPreferences p, double m) {
        String s = String.format(Locale.US, "%.1f", Math.round(m * 10) / 10.0);
        if (s.endsWith(".0")) s = s.substring(0, s.length() - 2);
        return en(p) ? s + " m" : s.replace('.', ',') + " м";
    }

    static String plural(int n, String one, String few, String many) {
        int a = Math.abs(n) % 100, b = a % 10;
        if (a > 10 && a < 20) return many;
        if (b == 1) return one;
        if (b >= 2 && b <= 4) return few;
        return many;
    }

    private static PendingIntent tickIntent(Context c) {
        Intent i = new Intent(c, QuoteWidget.class).setAction(A_TICK);
        return PendingIntent.getBroadcast(c, 9, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** Тот же PendingIntent, что ставил виджет цитат (код 10), — чтобы отменить его будильник */
    private static PendingIntent legacyRotateIntent(Context c) {
        Intent i = new Intent(c, QuoteWidget.class).setAction(A_ROTATE);
        return PendingIntent.getBroadcast(c, 10, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** Язык виджетов: "ru" или "en" (его присылает приложение) */
    static boolean en(SharedPreferences p) {
        String l = p.getString("lang", "");
        if (!l.isEmpty()) return "en".equals(l);
        // приложение ещё ни разу не открывали — язык как у приложения по умолчанию (по языку системы)
        String sys = Locale.getDefault().getLanguage();
        return !java.util.Arrays.asList("ru", "uk", "be", "kk", "ky", "hy", "az", "ka", "uz", "tg", "tk").contains(sys);
    }
    static String tr(SharedPreferences p, String ru, String en) { return en(p) ? en : ru; }

    static void setLang(Context c, String lang) {
        if (!"ru".equals(lang) && !"en".equals(lang)) return;
        SharedPreferences p = prefs(c);
        if (lang.equals(p.getString("lang", ""))) return;
        p.edit().putString("lang", lang).apply();
        refreshAll(c);
    }

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
