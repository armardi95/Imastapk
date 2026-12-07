package app.imast;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Только для сборки widgetcheck: кладёт в виджеты тестовый снимок (как его собрала бы страница) и перерисовывает их.
 * am start -n app.imast.demo/app.imast.WidgetCheckActivity --es sc tree --es lang ru
 * Сценарии: tree, ab, abslip, streak, veha, record, question, hidden, nodata, nohabits.
 */
public class WidgetCheckActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String sc = getIntent().getStringExtra("sc"), lang = getIntent().getStringExtra("lang");
        if (sc == null) sc = "tree";
        boolean en = "en".equals(lang);
        SharedPreferences p = QuoteWidget.prefs(this);
        SharedPreferences.Editor e = p.edit().putString("lang", en ? "en" : "ru").remove("nfocus").remove("wlog")
                .putString("doneM", WState.today()).putString("doneE", WState.today())
                .putString("qm", en ? "What matters most today, and what is in my control?\nWhat might go wrong, and how will I respond?\nWhat do I want to be like today?" : "Что сегодня главное и что из этого в моей власти?\nЧто может пойти не так и как я отвечу?\nКаким я хочу быть сегодня?")
                .putString("qe", en ? "What went well?" : "Что получилось?");
        int now = WState.nowMin();
        if (sc.equals("question")) e.putInt("wm", Math.max(0, now - 5)).putString("doneM", "").putInt("we", (now + 600) % 1440);
        else e.putInt("wm", (now + 300) % 1440).putInt("we", (now + 600) % 1440);
        if (sc.equals("nodata")) e.remove("state");
        e.apply();
        try {
            if (!sc.equals("nodata")) WState.set(this, state(sc, en).toString());
        } catch (Exception x) { Log.e("WIDGETCHECK", "state", x); }
        QuoteWidget.refreshAll(this);
        Log.i("WIDGETCHECK", "scenario " + sc + " " + lang + " picked " + QuoteWidget.pick(this).kind);
        finish();
    }

    static JSONObject state(String sc, boolean en) throws Exception {
        String td = WState.today();
        JSONObject s = new JSONObject();
        s.put("v", 2).put("ack", 0).put("day", td);
        JSONArray hb = new JSONArray();
        if (!sc.equals("nohabits")) {
            hb.put(h("h1", en ? "Morning exercise" : "Зарядка", "7:30", td, true));
            hb.put(h("h2", en ? "Reading" : "Чтение", "", td, false));
            hb.put(h("h3", en ? "Meditate before sleep without the phone or any screen" : "Медитация перед сном без телефона и любых экранов", "22:30", td, false));
            hb.put(h("h4", en ? "Walk" : "Прогулка", "18:00", td, true));
        }
        s.put("hb", hb);
        JSONArray tiers = new JSONArray();
        String[][] t = en ? new String[][]{{"0", "a boot-sized sprout"}, {"0.5", "knee-high"}, {"1", "waist-high"}, {"1.7", "your height"}, {"3", "a one-storey house"}, {"6", "a two-storey house"}, {"15", "a 5-storey building"}, {"30", "a 10-storey building"}}
                : new String[][]{{"0", "пока росток размером с ботинок"}, {"0.5", "по колено"}, {"1", "до пояса"}, {"1.7", "с вас ростом"}, {"3", "как одноэтажный дом"}, {"6", "как двухэтажный дом"}, {"15", "как 5-этажный дом"}, {"30", "как 10-этажный дом"}};
        for (String[] x : t) tiers.put(new JSONArray().put(Double.parseDouble(x[0])).put(x[1]));
        s.put("tree", new JSONObject().put("n", sc.equals("nohabits") ? 0 : 62).put("tiers", tiers));
        s.put("st", sc.equals("nohabits") ? JSONObject.NULL : new JSONObject().put("id", "h1").put("n", en ? "Morning exercise" : "Зарядка")
                .put("run", 12).put("bb", 21).put("due", true).put("dn", true).put("strip", "dddxxddddddfddddddddfdddddddt"));
        JSONArray ab = new JSONArray();
        JSONObject a = new JSONObject().put("k", "ab:a1").put("l", en ? "DAYS WITHOUT SMOKING" : "ДНИ БЕЗ КУРЕНИЯ").put("go", "abst");
        if (sc.equals("abslip")) {
            a.put("big", "23").put("sub", en ? "in total · record 16" : "всего · рекорд 16")
                    .put("ex", new JSONArray().put(en ? "There was a slip today. The streak starts over, but everything you have saved stays with you."
                            : "Сегодня был срыв. Серия начнётся заново, а всё сэкономленное останется с вами.")
                            .put(en ? "You did not smoke 345 cigarettes: that is 17.3 packs and $155." : "Вы не выкурили 345 сигарет: это 17,3 пачки и 4 313 ₽."));
        } else {
            a.put("big", "143").put("sub", en ? "days in a row" : "дня подряд").put("bar", new JSONArray().put(43).put(80))
                    .put("bt", en ? "37 more to 180 days" : "до 180 дней — ещё 37")
                    .put("ex", new JSONArray().put(en ? "You did not smoke 2,145 cigarettes: that is 107.3 packs and $965." : "Вы не выкурили 2 145 сигарет: это 107,3 пачки и 26 813 ₽.")
                            .put(en ? "After 1–9 months: less coughing and shortness of breath" : "Через 1–9 месяцев: становится меньше кашля и одышки"));
        }
        ab.put(a);
        s.put("ab", ab);
        JSONArray vh = new JSONArray();
        if (sc.equals("veha")) vh.put(new JSONObject().put("k", "v:ab:a1:100").put("c", "ab:a1")
                .put("l", en ? "MILESTONE" : "ВЕХА").put("big", en ? "100 days" : "100 дней")
                .put("sub", en ? "without smoking!" : "без курения!").put("d", td).put("ic", "star").put("go", "abst")
                .put("ex", new JSONArray().put(en ? "You did not smoke 1,500 cigarettes: that is 75 packs and $675." : "Вы не выкурили 1 500 сигарет: это 75 пачек и 18 750 ₽.")));
        if (sc.equals("record")) vh.put(new JSONObject().put("k", "v:rec:h1").put("c", "streak")
                .put("l", en ? "NEW STREAK RECORD" : "НОВЫЙ РЕКОРД СЕРИИ").put("big", en ? "4 in a row" : "4 раза подряд")
                .put("sub", en ? "Work on Imast" : "Заниматься imast").put("d", td).put("ic", "star").put("go", "habits")
                .put("ex", new JSONArray().put(en ? "Previous record: 3" : "Прошлый рекорд: 3")));
        s.put("vh", vh);
        s.put("cards", new JSONArray().put(new JSONObject().put("k", "tree")).put(new JSONObject().put("k", "ab:a1")).put(new JSONObject().put("k", "streak")));
        JSONArray hide = new JSONArray();
        if (sc.equals("hidden")) hide.put("tree").put("ab:a1").put("streak");
        s.put("hide", hide);
        String pin = sc.equals("ab") || sc.equals("abslip") ? "ab:a1" : sc.equals("streak") ? "streak" : "tree";
        s.put("pin", pin);
        return s;
    }

    static JSONObject h(String id, String n, String time, String td, boolean done) throws Exception {
        JSONArray days = new JSONArray();
        for (int i = 1; i <= 7; i++) days.put(i);
        return new JSONObject().put("id", id).put("n", n).put("t", time).put("days", days).put("s", "2026-11-01")
                .put("dn", done ? new JSONArray().put(td) : new JSONArray());
    }
}
