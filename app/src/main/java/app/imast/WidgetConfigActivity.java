package app.imast;

import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.Intent;
import android.os.Bundle;

/**
 * Настройка виджета «Прогресс» из лаунчера (долгое нажатие → «Настроить» на Android 12+).
 * Своего экрана нет: сразу подтверждаем лаунчеру, что виджет можно ставить, и открываем в приложении
 * «Настройки → Карточки виджета» — что показывать, что закрепить, что убрать.
 * На Android 11 и старше лаунчер открывает эту настройку сразу при добавлении виджета: человек ещё до первого показа
 * может убрать, например, «Дни без».
 */
public class WidgetConfigActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        int id = getIntent() == null ? AppWidgetManager.INVALID_APPWIDGET_ID
                : getIntent().getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        setResult(RESULT_OK, new Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id));
        try {
            startActivity(new Intent(this, MainActivity.class)
                    .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .putExtra("go", "wcards"));
        } catch (Exception ignored) {}
        QuoteWidget.updateAll(this);
        finish();
    }
}
