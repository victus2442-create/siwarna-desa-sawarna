package org.sosalerter.app.receiver;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.util.Log;

import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import org.sosalerter.app.MainActivity;
import org.sosalerter.app.R;
import org.sosalerter.app.SessionManager;
import org.sosalerter.app.service.EmergencyService;
import org.sosalerter.app.widget.SiwarnaWidgetUpdater;

/**
 * Mengaktifkan kembali layanan Siaga Warga RT & menyegarkan Widget Beranda setelah reboot atau pembaruan APK.
 */
public class BootReceiver extends BroadcastReceiver {
    private static final String TAG = "BootReceiver";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) return;
        String action = intent.getAction();
        boolean isBoot = Intent.ACTION_BOOT_COMPLETED.equals(action)
                || "android.intent.action.QUICKBOOT_POWERON".equals(action)
                || "com.htc.intent.action.QUICKBOOT_POWERON".equals(action);
        boolean isPackageReplaced = Intent.ACTION_MY_PACKAGE_REPLACED.equals(action);

        if (!isBoot && !isPackageReplaced) {
            return;
        }

        // Segarkan seluruh widget beranda secara otomatis agar ID tampilan & PendingIntent selalu mutakhir
        SiwarnaWidgetUpdater.updateAllWidgets(context);

        SessionManager sessionManager = new SessionManager(context);
        if (!sessionManager.isSetupCompleted()) return;

        boolean shouldMonitor = sessionManager.isTriggerPowerTriple() ||
                sessionManager.isTriggerShake() ||
                sessionManager.isTriggerVolumeCombo() ||
                sessionManager.isFirebaseDataEnabled();

        if (!shouldMonitor) return;

        try {
            Intent serviceIntent = new Intent(context, EmergencyService.class);
            ContextCompat.startForegroundService(context, serviceIntent);
            Log.d(TAG, "Layanan Warga Siaga berhasil dilanjutkan setelah boot.");
        } catch (Exception e) {
            // Android 14/15 dapat membatasi start FGS tertentu saat BOOT_COMPLETED; tampilkan pengingat ramah.
            Log.w(TAG, "Start foreground service saat boot dibatasi OS, menampilkan pengingat: " + e.getMessage());
            showReactivateNotification(context);
        }
    }

    private void showReactivateNotification(Context context) {
        try {
            NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager == null) return;
            String channelId = "siwarna_monitor_v2";
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel channel = new NotificationChannel(
                        channelId,
                        "Status Siaga SIWARNA",
                        NotificationManager.IMPORTANCE_LOW
                );
                channel.setSound(null, null);
                channel.enableVibration(false);
                manager.createNotificationChannel(channel);
            }
            Intent mainIntent = new Intent(context, MainActivity.class);
            mainIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pi = PendingIntent.getActivity(
                    context, 201, mainIntent,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT
            );
            NotificationCompat.Builder builder = new NotificationCompat.Builder(context, channelId)
                    .setContentTitle("Aktifkan Kembali SIWARNA")
                    .setContentText("Perangkat baru dinyalakan ulang. Ketuk untuk melanjutkan layanan siaga darurat.")
                    .setSmallIcon(R.drawable.ic_shield)
                    .setContentIntent(pi)
                    .setSilent(true)
                    .setAutoCancel(true);
            manager.notify(445, builder.build());
        } catch (Exception ignored) {}
    }
}
