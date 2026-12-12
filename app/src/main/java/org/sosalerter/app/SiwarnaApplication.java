package org.sosalerter.app;

import android.app.Application;
import android.content.res.Configuration;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatDelegate;

import com.google.android.material.color.DynamicColors;

import org.sosalerter.app.widget.SiwarnaWidgetUpdater;

/**
 * Application entrypoint yang mengaktifkan tema sistem (Terang/Gelap),
 * Material You Dynamic Colors, serta menyinkronkan warna Widget Layar Utama saat tema perangkat berubah.
 */
public class SiwarnaApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
        DynamicColors.applyToActivitiesIfAvailable(this);
        SiwarnaWidgetUpdater.updateAllWidgets(this);
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        SiwarnaWidgetUpdater.updateAllWidgets(this);
    }
}
