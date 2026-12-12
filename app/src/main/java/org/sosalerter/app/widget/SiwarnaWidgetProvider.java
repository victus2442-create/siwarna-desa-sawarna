package org.sosalerter.app.widget;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;

/**
 * Widget Layar Utama SIWARNA Ukuran 4x2:
 * Menampilkan 5 kategori interaktif langsung di atas widget serta tombol SOS 1-klik instan
 * (tanpa perlu tekan-tahan agar tidak menggeser posisi widget di layar beranda Android).
 */
public class SiwarnaWidgetProvider extends AppWidgetProvider {

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        SiwarnaWidgetUpdater.updatePanelWidgets(context, appWidgetManager, appWidgetIds);
    }

    @Override
    public void onEnabled(Context context) {
        super.onEnabled(context);
        SiwarnaWidgetUpdater.updateAllWidgets(context);
    }
}
