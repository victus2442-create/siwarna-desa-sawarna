package org.sosalerter.app.util;

import android.app.Activity;
import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.content.pm.PackageManager;
import android.location.GnssStatus;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import com.google.android.gms.common.api.ResolvableApiException;
import com.google.android.gms.location.CurrentLocationRequest;
import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.Granularity;
import com.google.android.gms.location.LocationCallback;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationResult;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.LocationSettingsRequest;
import com.google.android.gms.location.Priority;
import com.google.android.gms.location.SettingsClient;
import com.google.android.gms.tasks.CancellationTokenSource;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * Mesin lokasi presisi tinggi setara Share-Lokasi WhatsApp (±3–5 meter):
 * - Menggabungkan FusedLocationProviderClient (WaitForAccurateLocation + Granularity.GRANULARITY_FINE)
 *   dengan GPS_PROVIDER perangkat keras multi-konstelasi (GPS, GLONASS, Galileo, BeiDou).
 * - Menolak cache basi (> 15 detik) dan menolak loncatan menara BTS seluler kasar (NETWORK_PROVIDER).
 * - Menerapkan penolakan outlier spasial + Inverse-Variance Weighted Centroid (1 / sigma^2) dengan
 *   pembobotan waktu eksponensial hingga konvergen tajam di atas titik bangunan (±3–5 m), lalu mengunci statis.
 */
public final class HighPrecisionLocationHelper {

    private static volatile Location sLastWarmPreciseFix;

    public interface LocationFixCallback {
        void onLocationUpdated(@NonNull Location location);
    }

    public interface ProgressiveLocationCallback {
        void onLocationProgress(@NonNull Location refinedLocation, boolean isFinalLocked, int satellitesUsed);
    }

    public interface LiveMapLocationCallback {
        void onLocationAndGnssUpdated(Location refinedLocation, int satellitesUsed, int satellitesVisible);
    }

    private HighPrecisionLocationHelper() {}

    public static boolean hasLocationPermission(Context context) {
        if (context == null) return false;
        return ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean hasFineLocationPermission(Context context) {
        if (context == null) return false;
        return ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    /**
     * Menghitung umur nyata sampel lokasi menggunakan jam monotonik perangkat keras (elapsedRealtimeNanos)
     * sehingga kebal terhadap selisih jam sistem.
     */
    public static long getFixAgeMs(Location loc) {
        if (loc == null) return Long.MAX_VALUE;
        try {
            long fixNanos = loc.getElapsedRealtimeNanos();
            if (fixNanos > 0L) {
                long nowNanos = SystemClock.elapsedRealtimeNanos();
                long diffMs = (nowNanos - fixNanos) / 1_000_000L;
                if (diffMs >= -2_000L) {
                    return Math.max(0L, diffMs);
                }
            }
        } catch (Exception ignored) {}
        long wallDiff = System.currentTimeMillis() - loc.getTime();
        return wallDiff >= 0L ? wallDiff : Math.abs(wallDiff);
    }

    public static void recordWarmPreciseFix(Location loc) {
        if (loc == null) return;
        if (loc.getLatitude() == 0.0 && loc.getLongitude() == 0.0) return;
        if (!loc.hasAccuracy() || loc.getAccuracy() > 22f) return;
        if (getFixAgeMs(loc) > 20_000L) return;

        Location current = sLastWarmPreciseFix;
        if (current == null || getFixAgeMs(current) > 15_000L || loc.getAccuracy() <= current.getAccuracy() + 1.5f) {
            sLastWarmPreciseFix = new Location(loc);
        }
    }

    /**
     * Mengambil titik hangat presisi tinggi yang baru saja dikunci di memori (mis. dari pemanasan Beranda).
     */
    public static Location getRecentWarmPreciseFix(long maxAgeMs, float maxAccuracyMeters) {
        Location snap = sLastWarmPreciseFix;
        if (snap == null) return null;
        if (getFixAgeMs(snap) <= maxAgeMs && snap.hasAccuracy() && snap.getAccuracy() <= maxAccuracyMeters) {
            return new Location(snap);
        }
        return null;
    }

    /**
     * Memeriksa pengaturan Akurasi Lokasi Google Play Services (GNSS + Wi-Fi Scanning) seperti WhatsApp.
     * Menampilkan dialog sistem 1-ketuk resmi bila GPS atau Akurasi Tinggi belum menyala.
     */
    public static void promptHighAccuracyLocationSettings(@NonNull Activity activity, int requestCode) {
        try {
            LocationRequest highAccReq = new LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L)
                    .setGranularity(Granularity.GRANULARITY_FINE)
                    .setWaitForAccurateLocation(true)
                    .build();
            LocationSettingsRequest settingsReq = new LocationSettingsRequest.Builder()
                    .addLocationRequest(highAccReq)
                    .setAlwaysShow(true)
                    .build();
            SettingsClient client = LocationServices.getSettingsClient(activity);
            client.checkLocationSettings(settingsReq).addOnFailureListener(e -> {
                if (e instanceof ResolvableApiException && !activity.isFinishing() && !activity.isDestroyed()) {
                    try {
                        ((ResolvableApiException) e).startResolutionForResult(activity, requestCode);
                    } catch (IntentSender.SendIntentException ignored) {}
                }
            });
        } catch (Exception ignored) {}
    }

    /**
     * Filter Konvergensi GNSS Multi-Sampel (Inverse-Variance Weighted Centroid + Penolak Outlier BTS/Multipath):
     * Menyaring umpan lokasi mentah sehingga koordinat mengerucut tajam hingga ±2.5–4.5 meter seperti WhatsApp.
     */
    public static final class GnssConvergenceFilter {
        private final List<Location> precisionSamples = new ArrayList<>();
        private final List<Long> sampleArrivalElapsedMs = new ArrayList<>();
        private Location bestRawOrRefined;
        private int consistentTightSampleCount = 0;

        public synchronized Location feed(Location candidate, long maxAllowedAgeMs) {
            if (candidate == null) return null;
            double lat = candidate.getLatitude();
            double lon = candidate.getLongitude();
            if ((lat == 0.0 && lon == 0.0) || Double.isNaN(lat) || Double.isNaN(lon)) {
                return null;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (candidate.isMock()) {
                    // Tetap izinkan hanya bila belum ada sampel lain sama sekali
                    if (bestRawOrRefined != null) return null;
                }
            }

            long ageMs = getFixAgeMs(candidate);
            if (ageMs > maxAllowedAgeMs) {
                return null;
            }
            // Jika kita sudah punya titik segar, tolak sampel cache yang berumur > 6 detik
            if (bestRawOrRefined != null && ageMs > 6_500L) {
                return null;
            }

            float candAcc = candidate.hasAccuracy() ? Math.max(1.8f, candidate.getAccuracy()) : 120f;
            String provider = candidate.getProvider() != null ? candidate.getProvider() : "";
            boolean isCoarseNetwork = LocationManager.NETWORK_PROVIDER.equalsIgnoreCase(provider)
                    || "network".equalsIgnoreCase(provider);

            // JANGAN PERNAH biarkan menara BTS / jaringan kasar menimpa titik GNSS/Fused yang sudah lebih tajam!
            if (bestRawOrRefined != null) {
                float curBestAcc = bestRawOrRefined.hasAccuracy() ? bestRawOrRefined.getAccuracy() : 120f;
                if (isCoarseNetwork && curBestAcc <= 40f) {
                    return null;
                }
                if (curBestAcc <= 18f && candAcc > curBestAcc * 1.65f + 4f) {
                    return null;
                }
                if (curBestAcc <= 35f && candAcc > 45f) {
                    return null;
                }
            }

            long nowElapsed = SystemClock.elapsedRealtime();

            // Masukkan sampel presisi tinggi (<= 18m) ke dalam jendela konvergensi centroid
            if (candAcc <= 18.0f && !isCoarseNetwork) {
                // Jika pengguna benar-benar berpindah tempat (> 16m dengan sinyal sama-sama tajam <= 8m),
                // bersihkan sampel lama agar titik tidak tertahan di posisi sebelumnya
                if (bestRawOrRefined != null && candAcc <= 8.5f
                        && bestRawOrRefined.hasAccuracy() && bestRawOrRefined.getAccuracy() <= 9.0f) {
                    float distMove = candidate.distanceTo(bestRawOrRefined);
                    if (distMove > Math.max(16f, candAcc + bestRawOrRefined.getAccuracy() + 4f)) {
                        precisionSamples.clear();
                        sampleArrivalElapsedMs.clear();
                    }
                }

                // Buang sampel yang sudah > 9 detik di dalam jendela
                for (int i = precisionSamples.size() - 1; i >= 0; i--) {
                    if ((nowElapsed - sampleArrivalElapsedMs.get(i)) > 9_000L) {
                        precisionSamples.remove(i);
                        sampleArrivalElapsedMs.remove(i);
                    }
                }

                precisionSamples.add(new Location(candidate));
                sampleArrivalElapsedMs.add(nowElapsed);
                while (precisionSamples.size() > 8) {
                    precisionSamples.remove(0);
                    sampleArrivalElapsedMs.remove(0);
                }

                // Cari sampel jangkar paling tajam di jendela saat ini untuk membuang pantulan dinding (multipath)
                Location sharpestAnchor = candidate;
                float minAcc = candAcc;
                for (Location s : precisionSamples) {
                    float a = s.hasAccuracy() ? Math.max(1.8f, s.getAccuracy()) : 18f;
                    if (a < minAcc) {
                        minAcc = a;
                        sharpestAnchor = s;
                    }
                }

                double sumW = 0.0;
                double sumLat = 0.0;
                double sumLon = 0.0;
                int usedCount = 0;
                int tightSub8Count = 0;
                float gateMeters = Math.max(11.0f, minAcc * 2.2f);

                for (int i = 0; i < precisionSamples.size(); i++) {
                    Location s = precisionSamples.get(i);
                    float a = s.hasAccuracy() ? Math.max(1.8f, s.getAccuracy()) : 18f;
                    if (s.distanceTo(sharpestAnchor) > gateMeters) {
                        continue; // abaikan pantulan multipath yang melenceng jauh dari jangkar
                    }
                    long sampleAge = Math.max(0L, nowElapsed - sampleArrivalElapsedMs.get(i));
                    double recencyFactor = Math.exp(-sampleAge / 7500.0);
                    double providerBonus = LocationManager.GPS_PROVIDER.equalsIgnoreCase(s.getProvider()) ? 1.22 : 1.0;
                    double w = (providerBonus * recencyFactor) / (a * a);

                    sumW += w;
                    sumLat += s.getLatitude() * w;
                    sumLon += s.getLongitude() * w;
                    usedCount++;
                    if (a <= 9.5f) {
                        tightSub8Count++;
                    }
                }

                consistentTightSampleCount = tightSub8Count;

                if (usedCount >= 2 && sumW > 0.0) {
                    Location converged = new Location(sharpestAnchor);
                    converged.setLatitude(sumLat / sumW);
                    converged.setLongitude(sumLon / sumW);
                    float estAcc = (float) Math.max(2.4, Math.min(minAcc, (1.0 / Math.sqrt(sumW)) * 1.25));
                    converged.setAccuracy(estAcc);
                    converged.setTime(System.currentTimeMillis());
                    try {
                        converged.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
                    } catch (Exception ignored) {}

                    bestRawOrRefined = converged;
                    recordWarmPreciseFix(converged);
                    return new Location(converged);
                }
            }

            // Bila baru 1 sampel atau akurasi masih menengah (> 18m), terima HANYA jika benar-benar lebih tajam!
            if (bestRawOrRefined == null) {
                bestRawOrRefined = new Location(candidate);
                recordWarmPreciseFix(bestRawOrRefined);
                return new Location(bestRawOrRefined);
            }

            float prevAcc = bestRawOrRefined.hasAccuracy() ? bestRawOrRefined.getAccuracy() : 120f;
            if (candAcc + 0.6f < prevAcc) {
                bestRawOrRefined = new Location(candidate);
                recordWarmPreciseFix(bestRawOrRefined);
                return new Location(bestRawOrRefined);
            }

            return null;
        }

        public synchronized Location getBestLocation() {
            return bestRawOrRefined != null ? new Location(bestRawOrRefined) : null;
        }

        /**
         * Menentukan apakah titik sudah mencapai konvergensi presisi tinggi setara WhatsApp Share Location
         * sehingga aman dikunci statis tanpa loncat lagi.
         */
        public synchronized boolean isConvergedLockReady(long elapsedSinceStartMs) {
            if (bestRawOrRefined == null || !bestRawOrRefined.hasAccuracy()) return false;
            float acc = bestRawOrRefined.getAccuracy();
            // Tingkat 1: Sangat tajam (<= 4.5 m dengan minimal 3 sampel satelit konsisten)
            if (acc <= 4.5f && consistentTightSampleCount >= 3) {
                return true;
            }
            // Tingkat 2: Tajam (<= 6.2 m dengan minimal 2 sampel konsisten setelah >= 5.5 detik)
            if (elapsedSinceStartMs >= 5_500L && acc <= 6.2f && consistentTightSampleCount >= 2) {
                return true;
            }
            // Tingkat 3: Di bawah atap/pepohonan (<= 9.5 m setelah >= 10 detik)
            return elapsedSinceStartMs >= 10_000L && acc <= 9.5f;
        }
    }

    /**
     * Pemanas GPS presisi tinggi untuk layar Beranda sehingga saat pengguna menekan SOS atau Cek Peta,
     * chip GNSS sudah panas dan memiliki koordinat <= 4.5 m di memori.
     */
    @SuppressLint("MissingPermission")
    public static Runnable requestQuickHighAccuracyLock(@NonNull Context context,
                                                        long maxDurationMs,
                                                        @NonNull LocationFixCallback callback) {
        return requestConvergedStaticLocation(
                context,
                Math.max(8_000L, maxDurationMs),
                (loc, locked, sats) -> callback.onLocationUpdated(loc)
        );
    }

    /**
     * Pengunci koordinat progresif setara "Bagikan Lokasi Terkini" WhatsApp:
     * - Menolak cache lama (> 15 detik) agar tidak pernah memakai lokasi menara BTS beberapa menit lalu.
     * - Menyalakan Fused HIGH_ACCURACY (400ms + WaitForAccurateLocation) DAN GPS_PROVIDER satelit langsung.
     * - Mempertajam titik hingga <= 4.5 meter (konvergen multi-sampel), lalu langsung MENGUNCI STATIS
     *   dan mematikan seluruh pemindaian agar pin tetap diam akurat di atas bangunan!
     */
    @SuppressLint("MissingPermission")
    public static Runnable requestConvergedStaticLocation(@NonNull Context context,
                                                          long maxConvergenceMs,
                                                          @NonNull ProgressiveLocationCallback callback) {
        if (!hasLocationPermission(context)) {
            return () -> {};
        }

        final Context appCtx = context.getApplicationContext();
        final Handler mainHandler = new Handler(Looper.getMainLooper());
        final FusedLocationProviderClient fusedClient = LocationServices.getFusedLocationProviderClient(appCtx);
        final LocationManager lm = (LocationManager) appCtx.getSystemService(Context.LOCATION_SERVICE);
        final CancellationTokenSource cts = new CancellationTokenSource();
        final GnssConvergenceFilter filter = new GnssConvergenceFilter();
        final boolean[] stopped = new boolean[]{false};
        final long startElapsedMs = SystemClock.elapsedRealtime();
        final int[] satsUsed = new int[]{0};
        final float[] lastEmittedAcc = new float[]{Float.MAX_VALUE};
        final Location[] lastEmittedLoc = new Location[1];

        final Runnable[] stopAllHolder = new Runnable[1];

        final GnssStatus.Callback gnssCallback = new GnssStatus.Callback() {
            @Override
            public void onSatelliteStatusChanged(@NonNull GnssStatus status) {
                if (stopped[0]) return;
                int total = status.getSatelliteCount();
                int used = 0;
                for (int i = 0; i < total; i++) {
                    if (status.usedInFix(i)) used++;
                }
                satsUsed[0] = used;
            }
        };

        final LocationFixCallback handleCandidate = raw -> {
            if (stopped[0] || raw == null) return;
            Location refined = filter.feed(raw, 15_000L);
            if (refined == null) return;

            long elapsed = SystemClock.elapsedRealtime() - startElapsedMs;
            boolean readyToLock = filter.isConvergedLockReady(elapsed);
            float acc = refined.hasAccuracy() ? refined.getAccuracy() : 99f;

            boolean significantImprovement = lastEmittedLoc[0] == null
                    || (acc + 1.2f < lastEmittedAcc[0])
                    || (acc <= 10f && lastEmittedLoc[0].distanceTo(refined) >= 3.5f);

            if (readyToLock) {
                lastEmittedAcc[0] = acc;
                lastEmittedLoc[0] = refined;
                if (stopAllHolder[0] != null) {
                    stopAllHolder[0].run();
                }
                callback.onLocationProgress(refined, true, satsUsed[0]);
            } else if (significantImprovement) {
                lastEmittedAcc[0] = acc;
                lastEmittedLoc[0] = refined;
                callback.onLocationProgress(refined, false, satsUsed[0]);
            }
        };

        // 0. Bila baru saja ada titik hangat sangat segar (< 10 detik & <= 8m) di memori, tampilkan awal sambil verifikasi
        Location warm = getRecentWarmPreciseFix(10_000L, 8.0f);
        if (warm != null) {
            handleCandidate.onLocationUpdated(warm);
        }

        if (lm != null && hasFineLocationPermission(appCtx)) {
            try {
                lm.registerGnssStatusCallback(gnssCallback, mainHandler);
            } catch (Exception ignored) {}
        }

        // 1. Cek lastLocation HANYA bila benar-benar segar (< 12 detik) & akurat (<= 15m), TIDAK menghentikan konvergensi!
        try {
            fusedClient.getLastLocation().addOnSuccessListener(loc -> {
                if (stopped[0] || loc == null) return;
                if (getFixAgeMs(loc) <= 12_000L && loc.hasAccuracy() && loc.getAccuracy() <= 15f) {
                    handleCandidate.onLocationUpdated(loc);
                }
            });
        } catch (Exception ignored) {}

        // 2. CurrentLocation segar dengan GRANULARITY_FINE (maks umur 2 detik)
        try {
            CurrentLocationRequest curReq = new CurrentLocationRequest.Builder()
                    .setPriority(Priority.PRIORITY_HIGH_ACCURACY)
                    .setGranularity(Granularity.GRANULARITY_FINE)
                    .setMaxUpdateAgeMillis(2_000L)
                    .setDurationMillis(Math.max(5_000L, maxConvergenceMs))
                    .build();
            fusedClient.getCurrentLocation(curReq, cts.getToken()).addOnSuccessListener(loc -> {
                if (!stopped[0] && loc != null) {
                    handleCandidate.onLocationUpdated(loc);
                }
            });
        } catch (Exception ignored) {}

        // 3A. Stream Fused cepat (400ms) untuk respons visual awal yang gesit
        final LocationCallback fastFusedCallback = new LocationCallback() {
            @Override
            public void onLocationResult(@NonNull LocationResult result) {
                if (stopped[0]) return;
                for (Location loc : result.getLocations()) {
                    handleCandidate.onLocationUpdated(loc);
                }
            }
        };

        // 3B. Stream Fused khusus presisi tinggi (WaitForAccurateLocation = true, persis mekanisme WhatsApp!)
        final LocationCallback accurateWaitCallback = new LocationCallback() {
            @Override
            public void onLocationResult(@NonNull LocationResult result) {
                if (stopped[0]) return;
                for (Location loc : result.getLocations()) {
                    handleCandidate.onLocationUpdated(loc);
                }
            }
        };

        // 3C. Stream perangkat keras GPS_PROVIDER langsung (memaksa chip GNSS RF langsung aktif penuh)
        final LocationListener rawGpsListener = new LocationListener() {
            @Override
            public void onLocationChanged(@NonNull Location loc) {
                handleCandidate.onLocationUpdated(loc);
            }
        };

        try {
            LocationRequest fastReq = new LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 450L)
                    .setMinUpdateIntervalMillis(220L)
                    .setMaxUpdateDelayMillis(0L)
                    .setGranularity(Granularity.GRANULARITY_FINE)
                    .setWaitForAccurateLocation(false)
                    .build();
            fusedClient.requestLocationUpdates(fastReq, fastFusedCallback, Looper.getMainLooper());
        } catch (Exception ignored) {}

        try {
            LocationRequest waitAccReq = new LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 500L)
                    .setMinUpdateIntervalMillis(250L)
                    .setMaxUpdateDelayMillis(0L)
                    .setGranularity(Granularity.GRANULARITY_FINE)
                    .setWaitForAccurateLocation(true)
                    .build();
            fusedClient.requestLocationUpdates(waitAccReq, accurateWaitCallback, Looper.getMainLooper());
        } catch (Exception ignored) {}

        if (lm != null && hasFineLocationPermission(appCtx)) {
            try {
                if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                    lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 500L, 0f, rawGpsListener, Looper.getMainLooper());
                }
            } catch (Exception ignored) {}
        }

        final Runnable finalizeOnTimeout = () -> {
            if (stopped[0]) return;
            Location best = filter.getBestLocation();
            if (best != null) {
                if (stopAllHolder[0] != null) stopAllHolder[0].run();
                callback.onLocationProgress(best, true, satsUsed[0]);
            } else {
                // Fallback ruangan tertutup tanpa sinyal satelit sama sekali: ambil lastLocation terbaik
                try {
                    fusedClient.getLastLocation().addOnSuccessListener(fallback -> {
                        if (stopped[0]) return;
                        if (stopAllHolder[0] != null) stopAllHolder[0].run();
                        if (fallback != null && (fallback.getLatitude() != 0.0 || fallback.getLongitude() != 0.0)) {
                            callback.onLocationProgress(fallback, true, satsUsed[0]);
                        }
                    });
                } catch (Exception ignored) {
                    if (stopAllHolder[0] != null) stopAllHolder[0].run();
                }
            }
        };

        final long safeTimeoutMs = Math.max(6_000L, maxConvergenceMs);
        mainHandler.postDelayed(finalizeOnTimeout, safeTimeoutMs);

        stopAllHolder[0] = () -> {
            if (stopped[0]) return;
            stopped[0] = true;
            mainHandler.removeCallbacks(finalizeOnTimeout);
            try { cts.cancel(); } catch (Exception ignored) {}
            try { fusedClient.removeLocationUpdates(fastFusedCallback); } catch (Exception ignored) {}
            try { fusedClient.removeLocationUpdates(accurateWaitCallback); } catch (Exception ignored) {}
            if (lm != null) {
                try { lm.removeUpdates(rawGpsListener); } catch (Exception ignored) {}
                try { lm.unregisterGnssStatusCallback(gnssCallback); } catch (Exception ignored) {}
            }
        };

        return stopAllHolder[0];
    }

    /**
     * Kompatibilitas snapshot 1x yang kini menunggu konvergensi presisi tinggi sebelum mengunci.
     */
    @SuppressLint("MissingPermission")
    public static Runnable requestSingleStaticSnapshot(@NonNull Context context,
                                                       @NonNull LocationFixCallback callback) {
        final boolean[] deliveredFinal = new boolean[]{false};
        return requestConvergedStaticLocation(context, 11_000L, (loc, isFinalLocked, sats) -> {
            if (isFinalLocked && !deliveredFinal[0]) {
                deliveredFinal[0] = true;
                callback.onLocationUpdated(loc);
            }
        });
    }

    public static boolean isBetterFix(Location candidate, Location currentBest) {
        if (candidate == null || (candidate.getLatitude() == 0.0 && candidate.getLongitude() == 0.0)) {
            return false;
        }
        if (currentBest == null) return true;

        long candAge = getFixAgeMs(candidate);
        long bestAge = getFixAgeMs(currentBest);
        if (bestAge > 30_000L && candAge < 10_000L) return true;
        if (candAge > 30_000L && bestAge < 15_000L) return false;

        float candAcc = candidate.hasAccuracy() ? candidate.getAccuracy() : 120f;
        float bestAcc = currentBest.hasAccuracy() ? currentBest.getAccuracy() : 120f;

        // Jangan pernah menurunkan akurasi dari titik tajam ke titik yang lebih kabur!
        return candAcc + 0.5f < bestAcc || (candAge + 4_000L < bestAge && candAcc <= bestAcc + 1.5f);
    }

    /**
     * Membagikan tautan Share-Lokasi presisi 7 desimal (~1,1 cm) setara WhatsApp & Google Maps.
     */
    public static void shareStaticLocationLink(Context context,
                                               double lat,
                                               double lon,
                                               float accuracyMeters,
                                               String title,
                                               String subtitle) {
        if (context == null) return;
        String coords = String.format(Locale.US, "%.7f,%.7f", lat, lon);
        String mapsUrl = "https://maps.google.com/maps?q=" + coords;
        StringBuilder msg = new StringBuilder();
        msg.append("[SIWARNA - Share Lokasi Presisi]\n");
        if (title != null && !title.trim().isEmpty()) {
            msg.append(title.trim()).append("\n");
        }
        if (subtitle != null && !subtitle.trim().isEmpty()) {
            msg.append(subtitle.trim()).append("\n");
        }
        if (accuracyMeters > 0f) {
            msg.append("Akurasi GPS: ±").append(Math.max(2, Math.round(accuracyMeters))).append(" meter\n");
        }
        msg.append("Koordinat: ").append(coords).append("\n");
        msg.append("Lokasi Google Maps: ").append(mapsUrl);

        try {
            Intent sendIntent = new Intent(Intent.ACTION_SEND);
            sendIntent.setType("text/plain");
            sendIntent.putExtra(Intent.EXTRA_TEXT, msg.toString());
            Intent chooser = Intent.createChooser(sendIntent, "Bagikan Titik Lokasi");
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(chooser);
        } catch (Exception e) {
            Toast.makeText(context, "Tidak dapat membuka menu bagikan.", Toast.LENGTH_SHORT).show();
        }
    }

    public static void shareStaticLocationLink(Context context,
                                               double lat,
                                               double lon,
                                               String title,
                                               String subtitle) {
        shareStaticLocationLink(context, lat, lon, 0f, title, subtitle);
    }

    /**
     * Membuka navigasi rute presisi 7 desimal langsung ke titik koordinat target.
     */
    public static void openGoogleMapsDirections(Context context, double lat, double lon, String label) {
        if (context == null) return;
        String coords = String.format(Locale.US, "%.7f,%.7f", lat, lon);
        try {
            String safeLabel = Uri.encode(label != null && !label.isEmpty() ? label : "Lokasi Darurat SIWARNA");
            Uri geoUri = Uri.parse("google.navigation:q=" + coords);
            Intent navIntent = new Intent(Intent.ACTION_VIEW, geoUri);
            navIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (navIntent.resolveActivity(context.getPackageManager()) != null) {
                context.startActivity(navIntent);
                return;
            }
            Uri universalGeo = Uri.parse("geo:" + coords + "?q=" + coords + "(" + safeLabel + ")");
            Intent fallbackIntent = new Intent(Intent.ACTION_VIEW, universalGeo);
            fallbackIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(fallbackIntent);
            return;
        } catch (Exception ignored) {}

        try {
            Uri browserUri = Uri.parse("https://www.google.com/maps/dir/?api=1&destination=" + coords + "&travelmode=driving");
            Intent browserIntent = new Intent(Intent.ACTION_VIEW, browserUri);
            browserIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(browserIntent);
        } catch (Exception ex) {
            Toast.makeText(context, "Aplikasi navigasi tidak ditemukan di perangkat ini.", Toast.LENGTH_SHORT).show();
        }
    }
}
