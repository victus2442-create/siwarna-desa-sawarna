package org.sosalerter.app.widget;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;

/**
 * Widget Layar Utama SIWARNA Ukuran 2x2 Kompak (Tombol Bulat SOS Cepat).
 */
public class SiwarnaCompactWidgetProvider extends AppWidgetProvider {

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        SiwarnaWidgetUpdater.updateCompactWidgets(context, appWidgetManager, appWidgetIds);
    }

    @Override
    public void onEnabled(Context context) {
        super.onEnabled(context);
        SiwarnaWidgetUpdater.updateAllWidgets(context);
    }
}
