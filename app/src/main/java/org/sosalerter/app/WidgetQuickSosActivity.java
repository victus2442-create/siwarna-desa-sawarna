package org.sosalerter.app;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import org.sosalerter.app.service.EmergencyService;
import org.sosalerter.app.util.DeviceLockHelper;
import org.sosalerter.app.widget.SiwarnaWidgetUpdater;

/**
 * Jembatan aksi langsung Widget Layar Utama SIWARNA (menggunakan PendingIntent.getActivity
 * agar 100% berjalan di seluruh merek HP Android tanpa diblokir pembatasan broadcast OEM,
 * serta menunggu window focus sebelum memanggil BiometricPrompt pada Android 12–14).
 *
 * Catatan penting sistem Android:
 * Di layar beranda (Home Screen), gerakan tekan-tahan (hold) selalu dipakai Launcher HP untuk
 * memindahkan posisi widget. Karena itu khusus di widget, tombol SOS dan pilihan kategori
 * bekerja dengan KLIK 1x (tanpa hold & tanpa dialog kategori tambahan).
 */
public class WidgetQuickSosActivity extends AppCompatActivity {

    public static final String ACTION_WIDGET_SELECT_CATEGORY = "org.sosalerter.app.ACTION_WIDGET_SELECT_CATEGORY";
    public static final String ACTION_WIDGET_QUICK_SOS = "org.sosalerter.app.ACTION_WIDGET_QUICK_SOS";
    public static final String ACTION_WIDGET_STOP_SOS = "org.sosalerter.app.ACTION_WIDGET_STOP_SOS";
    public static final String EXTRA_CATEGORY = "EXTRA_CATEGORY";

    private static final int QUICK_LOCK_REQ_CODE = 778;

    private SessionManager sessionManager;
    private boolean waitingForWindowFocusAuth = false;
    private boolean authStarted = false;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        overridePendingTransition(0, 0);
        super.onCreate(savedInstanceState);
        sessionManager = new SessionManager(this);

        // Pasang permukaan transparan ringan agar BiometricPrompt memiliki window fokus valid di Android 12-14
        FrameLayout transparentRoot = new FrameLayout(this);
        transparentRoot.setBackgroundColor(Color.TRANSPARENT);
        setContentView(transparentRoot);

        handleIncomingWidgetIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingWidgetIntent(intent);
    }

    private void handleIncomingWidgetIntent(Intent intent) {
        String action = intent != null ? intent.getAction() : null;

        // 1. Klik pilihan kategori langsung pada widget (0ms ganti kategori tanpa dialog!)
        if (ACTION_WIDGET_SELECT_CATEGORY.equals(action)) {
            String chosen = intent.getStringExtra(EXTRA_CATEGORY);
            if (chosen != null && !chosen.trim().isEmpty()) {
                sessionManager.setEmergencyCategory(chosen);
                triggerShortHaptic(30L);
                SiwarnaWidgetUpdater.updateAllWidgets(this);
            }
            finishSilently();
            return;
        }

        // 2. Klik tombol hijau "SAYA SUDAH AMAN" pada widget -> matikan sirine & selesaikan darurat
        if (ACTION_WIDGET_STOP_SOS.equals(action)) {
            triggerShortHaptic(65L);
            stopActiveSosFromWidget();
            return;
        }

        // 3. Pastikan profil warga sudah terdaftar terlebih dahulu
        if (!sessionManager.isSetupCompleted()) {
            SiwarnaWidgetUpdater.updateAllWidgets(this);
            Intent setupIntent = new Intent(this, LandingActivity.class);
            setupIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(setupIntent);
            finishSilently();
            return;
        }

        // 3B. Blokir kirim SOS bila perangkat diban oleh Admin SIWARNA
        if (sessionManager.isDeviceBanned()) {
            SiwarnaWidgetUpdater.updateAllWidgets(this);
            Toast.makeText(this, "Akses perangkat dibatasi oleh Admin SIWARNA.", Toast.LENGTH_LONG).show();
            finishSilently();
            return;
        }

        // 4. Jika darurat sudah aktif dan tombol SOS terklik ganda, abaikan agar tidak membatalkan SOS sendiri!
        if (sessionManager.isWidgetEmergencyActive()) {
            SiwarnaWidgetUpdater.updateAllWidgets(this);
            finishSilently();
            return;
        }

        // 5. Klik 1x tombol SOS pada widget -> jalankan verifikasi sidik jari/PIN (bila aktif) atau langsung SOS!
        triggerShortHaptic(85L);
        if (sessionManager.isDeviceLockEnabled() && DeviceLockHelper.isDeviceSecure(this)) {
            waitingForWindowFocusAuth = true;
            authStarted = false;
            // Fallback bila window sudah memiliki fokus atau butuh pemicu setelah frame pertama
            mainHandler.postDelayed(() -> {
                if (!isFinishing() && !isDestroyed() && waitingForWindowFocusAuth && !authStarted) {
                    launchBiometricOrPinAuth();
                }
            }, 180L);
        } else {
            dispatchInstantEmergencyFromWidget();
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && waitingForWindowFocusAuth && !authStarted) {
            launchBiometricOrPinAuth();
        }
    }

    private void launchBiometricOrPinAuth() {
        if (authStarted || isFinishing() || isDestroyed()) return;
        authStarted = true;
        waitingForWindowFocusAuth = false;

        String cat = sessionManager.getEmergencyCategory();
        if (cat == null || cat.trim().isEmpty()) cat = "Darurat Umum";

        DeviceLockHelper.authenticate(
                this,
                "Konfirmasi SOS (" + cat + ")",
                "Pindai sidik jari atau masukkan PIN layar untuk mengirim SOS",
                new DeviceLockHelper.AuthCallback() {
                    @Override
                    public void onVerified() {
                        dispatchInstantEmergencyFromWidget();
                    }

                    @Override
                    public void onCancelledOrFailed(String reason) {
                        SiwarnaWidgetUpdater.updateAllWidgets(WidgetQuickSosActivity.this);
                        Toast.makeText(WidgetQuickSosActivity.this, "Pengiriman SOS dibatalkan", Toast.LENGTH_SHORT).show();
                        finishSilently();
                    }

                    @Override
                    public void onFallbackIntentRequired(Intent confirmCredentialIntent) {
                        try {
                            startActivityForResult(confirmCredentialIntent, QUICK_LOCK_REQ_CODE);
                        } catch (Exception e) {
                            SiwarnaWidgetUpdater.updateAllWidgets(WidgetQuickSosActivity.this);
                            Toast.makeText(WidgetQuickSosActivity.this, "Gagal membuka verifikasi kunci perangkat", Toast.LENGTH_SHORT).show();
                            finishSilently();
                        }
                    }
                }
        );
    }

    private void triggerShortHaptic(long ms) {
        try {
            Vibrator vib = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
            if (vib != null && vib.hasVibrator()) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vib.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
                } else {
                    //noinspection deprecation
                    vib.vibrate(ms);
                }
            }
        } catch (Exception ignored) {}
    }

    private void stopActiveSosFromWidget() {
        Intent stopIntent = new Intent(this, EmergencyService.class);
        stopIntent.setAction("ACTION_STOP_SOS");
        try {
            startService(stopIntent);
        } catch (Exception e) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    ContextCompat.startForegroundService(this, stopIntent);
                }
            } catch (Exception ignored) {}
        }
        sessionManager.setWidgetEmergencyActive(false);
        SiwarnaWidgetUpdater.updateAllWidgets(this);
        Toast.makeText(this, "Status darurat dihentikan. Sirine dimatikan.", Toast.LENGTH_SHORT).show();
        finishSilently();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == QUICK_LOCK_REQ_CODE) {
            if (resultCode == RESULT_OK) {
                dispatchInstantEmergencyFromWidget();
            } else {
                SiwarnaWidgetUpdater.updateAllWidgets(this);
                Toast.makeText(this, "Pengiriman SOS dibatalkan", Toast.LENGTH_SHORT).show();
                finishSilently();
            }
        }
    }

    private void dispatchInstantEmergencyFromWidget() {
        String activeCategory = sessionManager.getEmergencyCategory();
        if (activeCategory == null || activeCategory.trim().isEmpty()) {
            activeCategory = "Darurat Umum";
            sessionManager.setEmergencyCategory(activeCategory);
        }

        Intent svcIntent = new Intent(this, EmergencyService.class);
        svcIntent.setAction("ACTION_TRIGGER_SOS");
        svcIntent.putExtra("EXTRA_TRIGGER_SOURCE", "Widget Beranda (" + activeCategory + ")");
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ContextCompat.startForegroundService(this, svcIntent);
            } else {
                startService(svcIntent);
            }
        } catch (Exception e) {
            try {
                startService(svcIntent);
            } catch (Exception ignored) {}
        }

        sessionManager.setWidgetEmergencyActive(true);
        SiwarnaWidgetUpdater.updateAllWidgets(this);
        Toast.makeText(this, "SOS " + activeCategory + " diaktifkan!", Toast.LENGTH_SHORT).show();
        finishSilently();
    }

    private void finishSilently() {
        mainHandler.removeCallbacksAndMessages(null);
        finish();
        overridePendingTransition(0, 0);
    }
}
