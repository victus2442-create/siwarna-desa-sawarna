package org.sosalerter.app.util;

import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;

import java.util.concurrent.Executor;

/**
 * Helper verifikasi kunci layar bawaan perangkat secara ketat:
 * HANYA menerima Sidik Jari perangkat keras (BIOMETRIC_STRONG) atau Kunci Layar (PIN / Pola / Sandi),
 * serta menonaktifkan BIOMETRIC_WEAK (kamera Face Unlock pasif) + mewajibkan konfirmasi eksplisit
 * agar tidak pernah terverifikasi otomatis saat pengguna sedang menatap layar.
 */
public final class DeviceLockHelper {

    public interface AuthCallback {
        void onVerified();
        void onCancelledOrFailed(String reason);
        void onFallbackIntentRequired(Intent confirmCredentialIntent);
    }

    private DeviceLockHelper() {}

    public static boolean isDeviceSecure(Context context) {
        if (context == null) return false;
        KeyguardManager km = (KeyguardManager) context.getSystemService(Context.KEYGUARD_SERVICE);
        return km != null && km.isDeviceSecure();
    }

    public static boolean hasEnrolledStrongBiometric(Context context) {
        if (context == null) return false;
        try {
            BiometricManager bm = BiometricManager.from(context);
            int res = bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG);
            return res == BiometricManager.BIOMETRIC_SUCCESS;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Menghasilkan ringkasan jenis kunci layar eksplisit yang aktif pada perangkat saat ini.
     */
    public static String describeDeviceLockMethod(Context context) {
        if (!isDeviceSecure(context)) {
            return "Kunci layar HP belum diatur (Usap/Tidak ada). Atur Pola, PIN, Sandi, atau Sidik Jari di Pengaturan HP.";
        }
        if (hasEnrolledStrongBiometric(context)) {
            return "Terdeteksi: Sidik Jari & Kunci Layar HP (PIN / Pola / Sandi)";
        }
        return "Terdeteksi: Kunci Layar HP (PIN / Pola / Sandi sesuai pengaturan perangkat)";
    }

    /**
     * Memicu dialog verifikasi kunci layar eksplisit (tanpa auto-unlock kamera wajah 2D).
     */
    @SuppressWarnings("deprecation")
    public static void authenticate(@NonNull AppCompatActivity activity,
                                    @NonNull String title,
                                    @NonNull String subtitle,
                                    @NonNull AuthCallback callback) {
        if (!isDeviceSecure(activity)) {
            callback.onCancelledOrFailed("Kunci layar perangkat belum diatur di Pengaturan HP.");
            return;
        }

        final boolean hasStrongBio = hasEnrolledStrongBiometric(activity);

        // Pada Android < 11 tanpa sensor sidik jari kuat, langsung buka layar PIN/Pola/Sandi sistem
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R && !hasStrongBio) {
            Intent directCredential = createKeyguardFallbackIntent(activity, title, subtitle);
            if (directCredential != null) {
                callback.onFallbackIntentRequired(directCredential);
                return;
            }
        }

        Executor executor = ContextCompat.getMainExecutor(activity);
        BiometricPrompt biometricPrompt = new BiometricPrompt(activity, executor,
                new BiometricPrompt.AuthenticationCallback() {
                    @Override
                    public void onAuthenticationSucceeded(@NonNull BiometricPrompt.AuthenticationResult result) {
                        super.onAuthenticationSucceeded(result);
                        callback.onVerified();
                    }

                    @Override
                    public void onAuthenticationError(int errorCode, @NonNull CharSequence errString) {
                        super.onAuthenticationError(errorCode, errString);
                        if (errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON
                                || errorCode == BiometricPrompt.ERROR_HW_UNAVAILABLE
                                || errorCode == BiometricPrompt.ERROR_HW_NOT_PRESENT
                                || errorCode == BiometricPrompt.ERROR_NO_BIOMETRICS) {
                            Intent fallback = createKeyguardFallbackIntent(activity, title, subtitle);
                            if (fallback != null) {
                                callback.onFallbackIntentRequired(fallback);
                                return;
                            }
                        }
                        callback.onCancelledOrFailed(errString != null ? errString.toString() : "Verifikasi dibatalkan");
                    }

                    @Override
                    public void onAuthenticationFailed() {
                        super.onAuthenticationFailed();
                    }
                });

        try {
            BiometricPrompt.PromptInfo promptInfo;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                int allowedAuth = hasStrongBio
                        ? (BiometricManager.Authenticators.BIOMETRIC_STRONG
                                | BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                        : BiometricManager.Authenticators.DEVICE_CREDENTIAL;

                promptInfo = new BiometricPrompt.PromptInfo.Builder()
                        .setTitle(title)
                        .setSubtitle(subtitle)
                        .setConfirmationRequired(true)
                        .setAllowedAuthenticators(allowedAuth)
                        .build();
            } else {
                // Android 7–10 dengan sidik jari kuat: kunci ke BIOMETRIC_STRONG + tombol pindah ke PIN/Pola
                promptInfo = new BiometricPrompt.PromptInfo.Builder()
                        .setTitle(title)
                        .setSubtitle(subtitle)
                        .setConfirmationRequired(true)
                        .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                        .setNegativeButtonText("Gunakan PIN / Pola / Sandi")
                        .build();
            }
            biometricPrompt.authenticate(promptInfo);
        } catch (Exception e) {
            Intent fallback = createKeyguardFallbackIntent(activity, title, subtitle);
            if (fallback != null) {
                callback.onFallbackIntentRequired(fallback);
            } else {
                callback.onCancelledOrFailed("Gagal membuka kunci layar: " + e.getMessage());
            }
        }
    }

    @SuppressWarnings("deprecation")
    private static Intent createKeyguardFallbackIntent(Context context, String title, String subtitle) {
        try {
            KeyguardManager km = (KeyguardManager) context.getSystemService(Context.KEYGUARD_SERVICE);
            if (km != null && km.isDeviceSecure()) {
                return km.createConfirmDeviceCredentialIntent(title, subtitle);
            }
        } catch (Exception ignored) {}
        return null;
    }
}
