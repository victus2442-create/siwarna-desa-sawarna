package org.sosalerter.app.widget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.net.Uri;
import android.os.Build;
import android.view.View;
import android.widget.RemoteViews;
import android.widget.Toast;

import androidx.annotation.ColorRes;
import androidx.core.content.ContextCompat;

import org.sosalerter.app.MainActivity;
import org.sosalerter.app.R;
import org.sosalerter.app.SessionManager;
import org.sosalerter.app.WidgetQuickSosActivity;

/**
 * Pengelola pembaruan real-time untuk seluruh Widget Layar Utama SIWARNA:
 * - Mendukung penuh Material You Dynamic Color (mengikuti warna Wallpaper HP pada Android 12+)
 *   serta transisi otomatis Mode Terang / Mode Gelap di seluruh versi Android.
 * - Seluruh tombol memakai PendingIntent.getActivity + Uri unik agar 100% tembus di semua merek HP.
 */
public final class SiwarnaWidgetUpdater {

    private SiwarnaWidgetUpdater() {}

    /**
     * Membuat Context yang selalu selaras dengan Mode Terang/Gelap sistem saat ini
     * (mencegah ApplicationContext tertinggal di warna lama saat pengguna mengganti tema HP).
     */
    private static Context createLiveSystemThemedContext(Context base) {
        try {
            Configuration cfg = new Configuration(base.getResources().getConfiguration());
            cfg.uiMode = Resources.getSystem().getConfiguration().uiMode;
            return base.createConfigurationContext(cfg);
        } catch (Exception e) {
            return base;
        }
    }

    public static void updateAllWidgets(Context context) {
        if (context == null) return;
        Context themedCtx = createLiveSystemThemedContext(context.getApplicationContext());
        AppWidgetManager manager = AppWidgetManager.getInstance(themedCtx);
        if (manager == null) return;

        int[] panelIds = manager.getAppWidgetIds(new ComponentName(themedCtx, SiwarnaWidgetProvider.class));
        if (panelIds != null && panelIds.length > 0) {
            updatePanelWidgets(themedCtx, manager, panelIds);
        }

        int[] compactIds = manager.getAppWidgetIds(new ComponentName(themedCtx, SiwarnaCompactWidgetProvider.class));
        if (compactIds != null && compactIds.length > 0) {
            updateCompactWidgets(themedCtx, manager, compactIds);
        }
    }

    public static void updatePanelWidgets(Context context, AppWidgetManager manager, int[] appWidgetIds) {
        Context themedCtx = createLiveSystemThemedContext(context);
        SessionManager sm = new SessionManager(themedCtx);
        boolean isActive = sm.isWidgetEmergencyActive();

        String name = sm.getUserName();
        String rt = sm.getUserRt();
        String rw = sm.getUserRw();
        String profileText = sm.isSetupCompleted()
                ? (name + " • RT " + rt + "/RW " + rw)
                : "Klik judul untuk mendaftar warga";

        String category = sm.getEmergencyCategory();
        if (category == null || category.trim().isEmpty()) {
            category = "Darurat Umum";
        }
        String shortCatUpper = toShortUpperCategory(category);

        boolean sGen = "Darurat Umum".equals(category);
        boolean sSec = "Keamanan & Kriminal".equals(category);
        boolean sMed = "Darurat Medis / Sakit".equals(category);
        boolean sFir = "Kebakaran".equals(category);
        boolean sDis = "Gempa Bumi & Tsunami".equals(category) || "Bencana Alam / Banjir".equals(category);
        if (!sGen && !sSec && !sMed && !sFir && !sDis) {
            sGen = true;
        }

        for (int widgetId : appWidgetIds) {
            RemoteViews views = new RemoteViews(themedCtx.getPackageName(), R.layout.widget_siwarna_panel);
            views.setTextViewText(R.id.tvWidgetProfileSub, profileText);

            // 1. Sorot kategori yang sedang dipilih dengan dukungan penuh Material You & Day/Night dinamis
            styleCategoryTile(themedCtx, views, R.id.btnWidgetCatGeneral, R.id.ivWCatGeneral, R.id.tvWCatGeneral,
                    sGen, R.drawable.bg_widget_cat_sel_general, R.color.cat_general);
            styleCategoryTile(themedCtx, views, R.id.btnWidgetCatSecurity, R.id.ivWCatSecurity, R.id.tvWCatSecurity,
                    sSec, R.drawable.bg_widget_cat_sel_security, R.color.cat_security);
            styleCategoryTile(themedCtx, views, R.id.btnWidgetCatMedical, R.id.ivWCatMedical, R.id.tvWCatMedical,
                    sMed, R.drawable.bg_widget_cat_sel_medical, R.color.cat_medical);
            styleCategoryTile(themedCtx, views, R.id.btnWidgetCatFire, R.id.ivWCatFire, R.id.tvWCatFire,
                    sFir, R.drawable.bg_widget_cat_sel_fire, R.color.cat_fire);
            styleCategoryTile(themedCtx, views, R.id.btnWidgetCatDisaster, R.id.ivWCatDisaster, R.id.tvWCatDisaster,
                    sDis, R.drawable.bg_widget_cat_sel_disaster, R.color.cat_disaster);

            views.setOnClickPendingIntent(R.id.btnWidgetCatGeneral,
                    buildCategorySelectAction(themedCtx, 4011, "Darurat Umum"));
            views.setOnClickPendingIntent(R.id.btnWidgetCatSecurity,
                    buildCategorySelectAction(themedCtx, 4012, "Keamanan & Kriminal"));
            views.setOnClickPendingIntent(R.id.btnWidgetCatMedical,
                    buildCategorySelectAction(themedCtx, 4013, "Darurat Medis / Sakit"));
            views.setOnClickPendingIntent(R.id.btnWidgetCatFire,
                    buildCategorySelectAction(themedCtx, 4014, "Kebakaran"));
            views.setOnClickPendingIntent(R.id.btnWidgetCatDisaster,
                    buildCategorySelectAction(themedCtx, 4015, "Gempa Bumi & Tsunami"));

            // 2. Tampilkan mode tombol utama (Darurat Aktif vs Siaga) dengan lencana bertema dinamis
            if (isActive) {
                views.setTextViewText(R.id.tvWidgetStatusBadge, "DARURAT");
                setDynamicTextColorRes(themedCtx, views, R.id.tvWidgetStatusBadge, R.color.widget_badge_active_text);
                views.setInt(R.id.tvWidgetStatusBadge, "setBackgroundResource", R.drawable.bg_widget_badge_active);

                views.setViewVisibility(R.id.widgetCategoryRow, View.GONE);
                views.setViewVisibility(R.id.widgetLayoutIdle, View.GONE);
                views.setViewVisibility(R.id.widgetLayoutActive, View.VISIBLE);
            } else {
                views.setTextViewText(R.id.tvWidgetStatusBadge, "SIAGA");
                setDynamicTextColorRes(themedCtx, views, R.id.tvWidgetStatusBadge, R.color.widget_badge_ready_text);
                views.setInt(R.id.tvWidgetStatusBadge, "setBackgroundResource", R.drawable.bg_widget_badge_ready);

                views.setViewVisibility(R.id.widgetCategoryRow, View.VISIBLE);
                views.setViewVisibility(R.id.widgetLayoutIdle, View.VISIBLE);
                views.setViewVisibility(R.id.widgetLayoutActive, View.GONE);

                views.setTextViewText(R.id.tvWidgetSosMainTitle, "KLIK SOS • " + shortCatUpper);
                views.setTextViewText(R.id.tvWidgetSosMainSub,
                        sm.isDeviceLockEnabled()
                                ? "Klik 1x lalu verifikasi sidik jari/PIN (jangan di-hold)"
                                : "Khusus widget cukup klik 1x (jangan di-hold)");
            }

            // 3. Pasang aksi tombol utama
            views.setOnClickPendingIntent(R.id.widgetHeaderOpenApp, buildOpenMainPendingIntent(themedCtx, 4001));
            views.setOnClickPendingIntent(R.id.btnWidgetSosMain,
                    buildDirectWidgetActionPendingIntent(themedCtx, 4020, WidgetQuickSosActivity.ACTION_WIDGET_QUICK_SOS));
            views.setOnClickPendingIntent(R.id.btnWidgetStopSafe,
                    buildDirectWidgetActionPendingIntent(themedCtx, 4030, WidgetQuickSosActivity.ACTION_WIDGET_STOP_SOS));

            manager.updateAppWidget(widgetId, views);
        }
    }

    private static void styleCategoryTile(Context themedCtx,
                                          RemoteViews views,
                                          int containerId,
                                          int iconId,
                                          int labelId,
                                          boolean selected,
                                          int selectedBgRes,
                                          @ColorRes int accentColorRes) {
        if (selected) {
            views.setInt(containerId, "setBackgroundResource", selectedBgRes);
            views.setInt(iconId, "setColorFilter", 0xFFFFFFFF);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                views.setColorStateList(labelId, "setTextColor", ColorStateList.valueOf(0xFFFFFFFF));
            } else {
                views.setTextColor(labelId, 0xFFFFFFFF);
            }
        } else {
            views.setInt(containerId, "setBackgroundResource", R.drawable.bg_widget_cat_tile);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // Gunakan binding resource ID asli Android 12+ agar Launcher otomatis menyesuaikan Terang/Gelap & Wallpaper!
                views.setColor(iconId, "setColorFilter", accentColorRes);
                views.setColorStateList(labelId, "setTextColor", R.color.widget_text_primary);
            } else {
                views.setInt(iconId, "setColorFilter", ContextCompat.getColor(themedCtx, accentColorRes));
                views.setTextColor(labelId, ContextCompat.getColor(themedCtx, R.color.widget_text_primary));
            }
        }
    }

    private static void setDynamicTextColorRes(Context themedCtx,
                                               RemoteViews views,
                                               int textViewId,
                                               @ColorRes int colorRes) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            views.setColorStateList(textViewId, "setTextColor", colorRes);
        } else {
            views.setTextColor(textViewId, ContextCompat.getColor(themedCtx, colorRes));
        }
    }

    private static String toShortUpperCategory(String cat) {
        if ("Keamanan & Kriminal".equals(cat)) return "KEAMANAN";
        if ("Darurat Medis / Sakit".equals(cat)) return "MEDIS";
        if ("Kebakaran".equals(cat)) return "KEBAKARAN";
        if ("Gempa Bumi & Tsunami".equals(cat) || "Bencana Alam / Banjir".equals(cat)) return "GEMPA/TSUNAMI";
        return "DARURAT UMUM";
    }

    public static void updateCompactWidgets(Context context, AppWidgetManager manager, int[] appWidgetIds) {
        Context themedCtx = createLiveSystemThemedContext(context);
        SessionManager sm = new SessionManager(themedCtx);
        boolean isActive = sm.isWidgetEmergencyActive();

        for (int widgetId : appWidgetIds) {
            RemoteViews views = new RemoteViews(themedCtx.getPackageName(), R.layout.widget_siwarna_compact);
            setDynamicTextColorRes(themedCtx, views, R.id.tvCompactFooter, R.color.widget_brand_title);
            if (isActive) {
                views.setInt(R.id.btnCompactCircle, "setBackgroundResource", R.drawable.bg_widget_safe_circle);
                views.setTextViewText(R.id.tvCompactMainTitle, "AMAN");
                views.setTextViewText(R.id.tvCompactSub, "Matikan");
                views.setTextViewText(R.id.tvCompactFooter, "Darurat Aktif");
                PendingIntent stopPi = buildDirectWidgetActionPendingIntent(
                        themedCtx, 4101, WidgetQuickSosActivity.ACTION_WIDGET_STOP_SOS);
                views.setOnClickPendingIntent(R.id.widgetCompactRoot, stopPi);
                views.setOnClickPendingIntent(R.id.btnCompactCircle, stopPi);
            } else {
                views.setInt(R.id.btnCompactCircle, "setBackgroundResource", R.drawable.bg_widget_sos_circle);
                views.setTextViewText(R.id.tvCompactMainTitle, "SOS");
                views.setTextViewText(R.id.tvCompactSub, "Klik 1x");
                views.setTextViewText(R.id.tvCompactFooter, "SIWARNA");
                PendingIntent startPi = buildDirectWidgetActionPendingIntent(
                        themedCtx, 4103, WidgetQuickSosActivity.ACTION_WIDGET_QUICK_SOS);
                views.setOnClickPendingIntent(R.id.widgetCompactRoot, startPi);
                views.setOnClickPendingIntent(R.id.btnCompactCircle, startPi);
            }
            manager.updateAppWidget(widgetId, views);
        }
    }

    private static PendingIntent buildCategorySelectAction(Context context, int reqCode, String category) {
        Intent intent = new Intent(context, WidgetQuickSosActivity.class);
        intent.setAction(WidgetQuickSosActivity.ACTION_WIDGET_SELECT_CATEGORY);
        intent.setData(Uri.parse("siwarna://widget/cat/" + reqCode));
        intent.putExtra(WidgetQuickSosActivity.EXTRA_CATEGORY, category);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        return PendingIntent.getActivity(
                context,
                reqCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
    }

    private static PendingIntent buildOpenMainPendingIntent(Context context, int reqCode) {
        Intent intent = new Intent(context, MainActivity.class);
        intent.putExtra("EXTRA_SHOW_SOS", true);
        intent.setData(Uri.parse("siwarna://widget/main/" + reqCode));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(
                context,
                reqCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
    }

    private static PendingIntent buildDirectWidgetActionPendingIntent(Context context, int reqCode, String action) {
        Intent intent = new Intent(context, WidgetQuickSosActivity.class);
        intent.setAction(action);
        intent.setData(Uri.parse("siwarna://widget/act/" + reqCode));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        return PendingIntent.getActivity(
                context,
                reqCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
    }

    /**
     * Meminta Launcher Android (Android 8.0+) memasang widget secara otomatis dalam 1 ketukan.
     */
    public static void requestPinWidgetToHomeScreen(Context context, boolean compactMode) {
        if (context == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            AppWidgetManager manager = context.getSystemService(AppWidgetManager.class);
            if (manager != null && manager.isRequestPinAppWidgetSupported()) {
                ComponentName provider = new ComponentName(
                        context,
                        compactMode ? SiwarnaCompactWidgetProvider.class : SiwarnaWidgetProvider.class
                );
                boolean requested = manager.requestPinAppWidget(provider, null, null);
                if (requested) {
                    return;
                }
            }
        }
        Toast.makeText(
                context,
                "Tekan lama area kosong di beranda HP, pilih menu 'Widget', lalu cari 'SIWARNA' untuk memasangnya.",
                Toast.LENGTH_LONG
        ).show();
    }
}
