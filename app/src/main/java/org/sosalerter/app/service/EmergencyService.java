package org.sosalerter.app.service;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.BitmapFactory;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.location.LocationManager;
import android.location.LocationListener;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.ToneGenerator;
import android.os.BatteryManager;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.Log;
import android.widget.Toast;
import android.net.Uri;
import android.Manifest;
import android.content.pm.PackageManager;

import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import androidx.annotation.NonNull;

import org.sosalerter.app.EmergencyMapActivity;
import org.sosalerter.app.MainActivity;
import org.sosalerter.app.R;
import org.sosalerter.app.SessionManager;
import org.sosalerter.app.data.db.entity.Contact;
import org.sosalerter.app.data.db.entity.EmergencySession;
import org.sosalerter.app.data.db.entity.LocationLog;
import org.sosalerter.app.data.db.entity.SmsLog;
import org.sosalerter.app.data.repository.EmergencyRepository;
import org.sosalerter.app.util.FirebaseHelper;
import org.sosalerter.app.util.HighPrecisionLocationHelper;
import org.sosalerter.app.util.OfflineResolveQueue;
import org.sosalerter.app.util.SirenSynthesizer;
import org.sosalerter.app.widget.SiwarnaWidgetUpdater;

import com.google.android.gms.location.CurrentLocationRequest;
import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.Granularity;
import com.google.android.gms.location.LocationCallback;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationResult;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.google.android.gms.tasks.CancellationTokenSource;

import android.net.ConnectivityManager;
import android.net.Network;
import android.os.PowerManager;
import org.json.JSONObject;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

public class EmergencyService extends Service implements SensorEventListener {
    private static final String TAG = "EmergencyService";
    private static final String LEGACY_CHANNEL_ID = "emergency_service_channel";
    private static final String LEGACY_ALERT_CHANNEL_ID = "siwarna_alert_v2";
    private static final String CHANNEL_MONITOR_ID = "siwarna_monitor_v2";
    private static final String CHANNEL_ALERT_ID = "siwarna_alert_v3_silent";
    private static final int NOTIFICATION_ID = 444;
    private static final int SMS_FAILURE_NOTIFICATION_ID = 555;
    private static final int SOS_COUNTDOWN_SECONDS = 3;

    private final IBinder binder = new LocalBinder();
    private ServiceListener listener;

    // Service state (volatile agar aman diakses dari thread sensor, lokasi, dan jaringan)
    private volatile boolean isMonitoring = false;
    private volatile boolean isEmergencyMode = false;
    private volatile boolean isCountdownCompleted = false;
    private volatile boolean isEmergencyTriggerPending = false;
    private final AtomicLong activeEmergencyToken = new AtomicLong(0);
    private long lastEmergencyStopTime = 0L;
    private volatile long lastHandledAdminSosStopAt = 0L;
    private volatile long baselineAdminSosStopAt = 0L;

    // Configurations
    private volatile boolean isLoudMode = true;
    private volatile boolean isSirenEnabled = true;
    private volatile boolean isFlashlightEnabled = true;
    private int countdownTime = SOS_COUNTDOWN_SECONDS;
    private String triggerSource = "Tombol SOS";

    // Single-instance Siren Engine (anti suara dobel / tumpang tindih)
    private final Object sirenLock = new Object();
    private final AtomicInteger sirenGeneration = new AtomicInteger(0);
    private volatile boolean isSirenRunning = false;
    private Thread sirenThread;
    private AudioTrack sirenAudioTrack;
    private int savedAlarmVolumeBeforeSiren = -1;

    // Subsystems
    private SensorManager sensorManager;
    private Vibrator vibrator;
    private CameraManager cameraManager;
    private String backCameraId;
    private ToneGenerator toneGenerator;
    private LocationManager locationManager;
    private FusedLocationProviderClient fusedLocationClient;
    private CancellationTokenSource fusedCancelToken;
    private EmergencyRepository repository;
    private SessionManager sessionManager;

    // Trigger state tracking (kalibrasi anti salah picu untuk guncangan & gyroscope)
    private final List<Long> screenPressTimes = new ArrayList<>();
    private final List<Long> volumePressTimes = new ArrayList<>();
    private boolean isPowerTriggerRegistered = false;
    private boolean isShakeTriggerRegistered = false;
    private boolean isVolumeTriggerRegistered = false;
    private boolean hasAccelerometerSensor = false;
    private long lastTriggerRegTime = 0;

    // High-pass gravity filter & hysteresis state untuk Accelerometer
    private final float[] gravityVec = new float[]{0f, 0f, 0f};
    private boolean gravityInitialized = false;
    private long lastAccelEventNs = 0L;
    private boolean accelValleyArmed = true;
    private long lastAccelShakePeakTime = 0L;
    private int accelShakeCount = 0;
    private float prevPeakLx = 0f, prevPeakLy = 0f, prevPeakLz = 0f;
    private long lastModerateLinearShakeTime = 0L;

    // Hysteresis & pembalikan arah untuk Gyroscope
    private boolean gyroValleyArmed = true;
    private long lastGyroPeakTime = 0L;
    private int gyroShakeCount = 0;
    private float prevPeakGx = 0f, prevPeakGy = 0f, prevPeakGz = 0f;

    // Execution handlers & runnables
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable countdownRunnable;
    private Runnable strobeRunnable;
    private Runnable sirenRunnable;
    private boolean strobeState = false;

    // Current emergency records
    private int currentSessionId = -1;
    private String currentSessionFirebaseKey = "";
    private final Set<BroadcastReceiver> pendingSmsReceivers = Collections.synchronizedSet(new HashSet<>());
    private final AtomicInteger smsRequestCodeSeq = new AtomicInteger(1000);
    private final java.util.Map<Integer, String> sessionFirebaseKeyMap = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.Map<Integer, Long> pendingEndedDurations = new java.util.concurrent.ConcurrentHashMap<>();
    private long emergencyStartTime = 0;

    private Location lastCapturedLocation = null;
    private HighPrecisionLocationHelper.GnssConvergenceFilter sosGnssFilter =
            new HighPrecisionLocationHelper.GnssConvergenceFilter();
    private volatile boolean sosLocationLocked = false;
    private Runnable sosLocationLockWindowRunnable;
    private long lastSmsSendTime = 0;
    private boolean initialSmsSentForSession = false;
    private double lastUploadedLat = 0.0;
    private double lastUploadedLng = 0.0;
    private float lastUploadedAcc = Float.MAX_VALUE;
    private android.os.CancellationSignal activeLocCancelSignal;
    private Runnable delayedSmsFallbackRunnable;
    private Runnable delayedEmergencyCallRunnable;
    private Runnable broadcastRetryRunnable;
    private volatile boolean cloudDeliveredForSession = false;
    private volatile String cloudDeliveryStatusText = "";

    // Firebase Community Monitoring
    private ScheduledExecutorService firebasePollingExecutor;
    private final AtomicBoolean pollInFlight = new AtomicBoolean(false);
    private final AtomicInteger policyCheckTicks = new AtomicInteger(0);
    private final Set<String> knownIncidentIds = Collections.synchronizedSet(new HashSet<>());
    private ConnectivityManager.NetworkCallback networkCallback;
    private volatile boolean isIncomingAlertActive = false;
    private String incomingAlertMessage = "";
    private String activeIncomingIncidentId = "";
    private String activeIncomingUserName = "";
    private String activeIncomingRtRw = "";
    private String activeIncomingAddress = "";
    private String activeIncomingCategory = "";
    private double activeIncomingLat = 0.0;
    private double activeIncomingLon = 0.0;
    private float activeIncomingAccuracy = 0f;

    public interface ServiceListener {
        void onCountdownTick(int secondsRemaining);
        void onEmergencyStateChanged(boolean isActive, boolean isCountdownCompleted);
        void onMonitoringStateChanged(boolean isMonitoring);
        default void onIncomingAlertStateChanged(boolean isIncomingActive, String alertSummary) {}
        default void onIncomingAlertDetails(String incidentId, String userName, String rtRw,
                                            String address, String category, double lat, double lon) {}
        default void onIncomingAlertLocationRefined(String incidentId, double lat, double lon, float accuracy) {}
        default void onCloudDeliveryStateChanged(boolean delivered, String statusMessage) {}
        default void onDeviceBanStateChanged(boolean isBanned, String banReason) {}
        default void onEmergencyStoppedByAdmin(String adminName) {}
    }

    public class LocalBinder extends Binder {
        public EmergencyService getService() {
            return EmergencyService.this;
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        repository = new EmergencyRepository(this);
        sessionManager = new SessionManager(this);
        locationManager = (LocationManager) getSystemService(LOCATION_SERVICE);
        vibrator = (Vibrator) getSystemService(VIBRATOR_SERVICE);
        cameraManager = (CameraManager) getSystemService(CAMERA_SERVICE);
        sensorManager = (SensorManager) getSystemService(SENSOR_SERVICE);

        try {
            if (cameraManager != null) {
                for (String id : cameraManager.getCameraIdList()) {
                    CameraCharacteristics chars = cameraManager.getCameraCharacteristics(id);
                    Boolean hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                    Integer facing = chars.get(CameraCharacteristics.LENS_FACING);
                    if (Boolean.TRUE.equals(hasFlash)) {
                        backCameraId = id;
                        if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) {
                            break;
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to get camera/flash list", e);
        }

        loadUserSettings();
        sessionManager.setWidgetEmergencyActive(false);
        SiwarnaWidgetUpdater.updateAllWidgets(this);
        try {
            fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);
        } catch (Exception e) {
            Log.w(TAG, "FusedLocationProviderClient tidak tersedia, menggunakan GPS_PROVIDER bawaan");
        }
        createNotificationChannel();
        registerNetworkReconnectCallback();
    }

    private void registerNetworkReconnectCallback() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                networkCallback = new ConnectivityManager.NetworkCallback() {
                    @Override
                    public void onAvailable(@NonNull Network network) {
                        OfflineResolveQueue.flushPendingQueue(EmergencyService.this);
                        if (isEmergencyMode && isCountdownCompleted && currentSessionFirebaseKey.isEmpty()) {
                            final long tok = activeEmergencyToken.get();
                            handler.post(() -> {
                                if (isEmergencyMode && activeEmergencyToken.get() == tok && currentSessionFirebaseKey.isEmpty()) {
                                    broadcastEmergencyToFirebase(tok);
                                }
                            });
                        } else if (isMonitoring && !isEmergencyMode && sessionManager.isFirebaseDataEnabled()) {
                            triggerImmediateCommunityPoll();
                        }
                    }
                };
                cm.registerDefaultNetworkCallback(networkCallback);
            }
        } catch (Exception e) {
            Log.w(TAG, "NetworkCallback tidak dapat didaftarkan: " + e.getMessage());
        }
    }

    private void unregisterNetworkReconnectCallback() {
        if (networkCallback == null) return;
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                cm.unregisterNetworkCallback(networkCallback);
            }
        } catch (Exception ignored) {}
        networkCallback = null;
    }

    private boolean isManualDirectTrigger(String src) {
        if (src == null) return true;
        String lower = src.toLowerCase(Locale.ROOT);
        return lower.contains("tombol sos") || lower.contains("widget");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && intent.getAction() != null) {
            String action = intent.getAction();
            if ("ACTION_TRIGGER_SOS".equals(action)) {
                String source = intent.getStringExtra("EXTRA_TRIGGER_SOURCE");
                if (source != null) triggerSource = source;
                startEmergency();
            } else if ("ACTION_STOP_SOS".equals(action)) {
                stopEmergency();
            } else if ("ACTION_STOP_INCOMING".equals(action)) {
                stopIncomingAlert();
            } else if ("ACTION_REFRESH_MONITOR".equals(action)) {
                syncServiceState();
                triggerImmediateCommunityPoll();
                return START_STICKY;
            }
        }

        // Keep service running in appropriate mode
        syncServiceState();

        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    public void setListener(ServiceListener listener) {
        this.listener = listener;
        // Immediate update to new client
        if (listener != null) {
            listener.onMonitoringStateChanged(isMonitoring);
            listener.onEmergencyStateChanged(isEmergencyMode, isCountdownCompleted);
            if (isEmergencyMode && !isCountdownCompleted) {
                listener.onCountdownTick(Math.max(1, countdownTime));
            }
            if (isEmergencyMode && isCountdownCompleted && !cloudDeliveryStatusText.isEmpty()) {
                listener.onCloudDeliveryStateChanged(cloudDeliveredForSession, cloudDeliveryStatusText);
            }
            listener.onIncomingAlertStateChanged(isIncomingAlertActive, incomingAlertMessage);
            if (isIncomingAlertActive && !activeIncomingIncidentId.isEmpty()) {
                listener.onIncomingAlertDetails(
                        activeIncomingIncidentId,
                        activeIncomingUserName,
                        activeIncomingRtRw,
                        activeIncomingAddress,
                        activeIncomingCategory,
                        activeIncomingLat,
                        activeIncomingLon
                );
            }
        }
    }

    public void startEmergency(String source) {
        if (source != null) {
            this.triggerSource = source;
        }
        startEmergency();
    }

    public void startEmergency() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            handler.post(this::startEmergency);
            return;
        }
        if (isEmergencyMode) return;
        if (sessionManager != null && sessionManager.isDeviceBanned()) {
            isEmergencyTriggerPending = false;
            Toast.makeText(this, "Akses perangkat dibatasi oleh Admin SIWARNA.", Toast.LENGTH_LONG).show();
            return;
        }
        // Cooldown singkat 500ms pasca berhenti agar tombol/guncangan sisa tidak memicu ulang
        if (System.currentTimeMillis() - lastEmergencyStopTime < 500L) {
            isEmergencyTriggerPending = false;
            return;
        }

        isEmergencyMode = true;
        sessionManager.setWidgetEmergencyActive(true);
        SiwarnaWidgetUpdater.updateAllWidgets(this);
        isEmergencyTriggerPending = false;
        final long sessionToken = activeEmergencyToken.incrementAndGet();
        final boolean instantDispatch = isManualDirectTrigger(triggerSource);
        isCountdownCompleted = instantDispatch;
        countdownTime = instantDispatch ? 0 : SOS_COUNTDOWN_SECONDS;
        emergencyStartTime = System.currentTimeMillis();
        baselineAdminSosStopAt = lastHandledAdminSosStopAt;
        currentSessionId = -1;
        currentSessionFirebaseKey = "";
        cloudDeliveredForSession = false;
        cloudDeliveryStatusText = "";
        lastCapturedLocation = null;
        sosGnssFilter = new HighPrecisionLocationHelper.GnssConvergenceFilter();
        sosLocationLocked = false;
        initialSmsSentForSession = false;
        lastUploadedLat = 0.0;
        lastUploadedLng = 0.0;
        lastUploadedAcc = Float.MAX_VALUE;
        sessionManager.setActiveFirebaseId("");

        // Hentikan alarm tetangga (jika sedang aktif) dan nonaktifkan sementara pemicu latar agar tidak memicu ganda
        stopIncomingAlert();
        unregisterBackgroundTriggers();
        resetShakeCounters();

        loadUserSettings();

        if (countdownRunnable != null) {
            handler.removeCallbacks(countdownRunnable);
            countdownRunnable = null;
        }
        if (broadcastRetryRunnable != null) {
            handler.removeCallbacks(broadcastRetryRunnable);
            broadcastRetryRunnable = null;
        }
        if (delayedSmsFallbackRunnable != null) {
            handler.removeCallbacks(delayedSmsFallbackRunnable);
            delayedSmsFallbackRunnable = null;
        }
        if (sosLocationLockWindowRunnable != null) {
            handler.removeCallbacks(sosLocationLockWindowRunnable);
            sosLocationLockWindowRunnable = null;
        }
        if (delayedEmergencyCallRunnable != null) {
            handler.removeCallbacks(delayedEmergencyCallRunnable);
            delayedEmergencyCallRunnable = null;
        }

        // Panaskan & kunci GPS presisi tinggi seketika
        warmUpPreciseLocation();
        if (firebasePollingExecutor == null) {
            startFirebaseCommunityPolling();
        }

        // Aktifkan sirine tunggal, getar, dan senter (bila mode bersuara)
        if (isLoudMode) {
            startVibration();
            if (isSirenEnabled) startSiren();
            if (isFlashlightEnabled) startStrobeFlashlight();
        }

        if (instantDispatch) {
            // Tombol SOS manual (sudah ditahan 1.2 detik) atau Widget: langsung kirim ke server warga saat ini juga (0 detik)!
            safeStartForeground(NOTIFICATION_ID, buildEmergencyNotification(
                    "Peringatan Darurat Aktif",
                    "Mengirim sinyal SOS ke jaringan warga RT " + sessionManager.getUserRt() + "/RW " + sessionManager.getUserRw() + "...",
                    false
            ));
            if (listener != null) {
                listener.onCountdownTick(0);
                listener.onEmergencyStateChanged(true, true);
            }
            executeEmergencyActions(sessionToken);
            return;
        }

        // Pemicu sensor otomatis (Guncangan / Tombol Daya / Volume): beri jeda 3 detik agar bisa dibatalkan jika tidak sengaja
        safeStartForeground(NOTIFICATION_ID, buildEmergencyNotification(
                "Hitung Mundur Darurat (" + countdownTime + " dtk)",
                "Pemicu: " + triggerSource + ". Sinyal dikirim dalam " + countdownTime + " detik.",
                true
        ));

        if (listener != null) {
            listener.onEmergencyStateChanged(true, false);
            listener.onCountdownTick(countdownTime);
        }

        countdownRunnable = new Runnable() {
            @Override
            public void run() {
                if (!isEmergencyMode || activeEmergencyToken.get() != sessionToken) return;
                countdownTime--;
                if (countdownTime > 0) {
                    safeStartForeground(NOTIFICATION_ID, buildEmergencyNotification(
                            "Hitung Mundur Darurat (" + countdownTime + " dtk)",
                            "Pemicu: " + triggerSource + ". Sinyal dikirim dalam " + countdownTime + " detik.",
                            true
                    ));
                    if (listener != null) {
                        listener.onCountdownTick(countdownTime);
                    }
                    handler.postDelayed(this, 1000);
                } else {
                    countdownTime = 0;
                    isCountdownCompleted = true;
                    if (listener != null) {
                        listener.onCountdownTick(0);
                        listener.onEmergencyStateChanged(true, true);
                    }
                    executeEmergencyActions(sessionToken);
                }
            }
        };
        handler.postDelayed(countdownRunnable, 1000);
    }

    public void stopEmergency() {
        stopEmergencyInternal(false, "");
    }

    private void stopEmergencyInternal(boolean stoppedByAdmin, String adminName) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            handler.post(() -> stopEmergencyInternal(stoppedByAdmin, adminName));
            return;
        }
        if (!isEmergencyMode && !isIncomingAlertActive) return;
        if (!isEmergencyMode) {
            stopIncomingAlert();
            return;
        }

        lastEmergencyStopTime = System.currentTimeMillis();
        // Invalidasi semua callback tertunda dari sesi yang berakhir
        activeEmergencyToken.incrementAndGet();

        // Hentikan alarm tetangga jika ada
        stopIncomingAlert();

        // Bersihkan seluruh timer & runnable tertunda
        if (countdownRunnable != null) {
            handler.removeCallbacks(countdownRunnable);
            countdownRunnable = null;
        }
        if (broadcastRetryRunnable != null) {
            handler.removeCallbacks(broadcastRetryRunnable);
            broadcastRetryRunnable = null;
        }
        if (delayedEmergencyCallRunnable != null) {
            handler.removeCallbacks(delayedEmergencyCallRunnable);
            delayedEmergencyCallRunnable = null;
        }
        if (delayedSmsFallbackRunnable != null) {
            handler.removeCallbacks(delayedSmsFallbackRunnable);
            delayedSmsFallbackRunnable = null;
        }
        if (sosLocationLockWindowRunnable != null) {
            handler.removeCallbacks(sosLocationLockWindowRunnable);
            sosLocationLockWindowRunnable = null;
        }

        // Hentikan sirine, senter, dan getaran seketika
        stopSiren();
        stopStrobeFlashlight();
        stopVibration();

        // Simpan penyelesaian sesi darurat
        if (isCountdownCompleted) {
            long endTime = System.currentTimeMillis();
            final long duration = Math.max(1, (endTime - emergencyStartTime) / 1000);
            final int endedSessionId = currentSessionId;
            String fbKeyCandidate = !currentSessionFirebaseKey.isEmpty() ? currentSessionFirebaseKey : sessionManager.getActiveFirebaseId();
            final String finalFbKey = fbKeyCandidate != null ? fbKeyCandidate : "";

            if (endedSessionId != -1) {
                repository.getSessionDetails(endedSessionId, (session, locations, smsLogs) -> {
                    if (session != null) {
                        session.setEndTime(endTime);
                        session.setDuration(duration);
                        session.setResolved(true);
                        repository.updateSession(session);
                    }
                });
                if (!stoppedByAdmin) {
                    sendSafeSMS(endedSessionId);
                }
            }

            // Selesaikan status darurat di server jika pengguna sendiri yang mengakhiri
            if (!stoppedByAdmin) {
                if (!finalFbKey.isEmpty()) {
                    sessionManager.setActiveFirebaseId("");
                    OfflineResolveQueue.enqueueAndFlush(this, finalFbKey, duration, endTime);
                    Log.d(TAG, "Status SOS dijadwalkan selesai (offline-safe) untuk key: " + finalFbKey);
                } else if (endedSessionId != -1 && sessionManager.isFirebaseDataEnabled()) {
                    pendingEndedDurations.put(endedSessionId, duration);
                }
            } else {
                sessionManager.setActiveFirebaseId("");
            }
        }

        isEmergencyMode = false;
        isEmergencyTriggerPending = false;
        isCountdownCompleted = false;
        countdownTime = SOS_COUNTDOWN_SECONDS;
        currentSessionId = -1;
        currentSessionFirebaseKey = "";
        cloudDeliveredForSession = false;
        cloudDeliveryStatusText = "";
        lastCapturedLocation = null;
        sosGnssFilter = new HighPrecisionLocationHelper.GnssConvergenceFilter();
        sosLocationLocked = false;
        initialSmsSentForSession = false;
        lastUploadedLat = 0.0;
        lastUploadedLng = 0.0;
        lastUploadedAcc = Float.MAX_VALUE;
        sessionManager.setActiveFirebaseId("");
        sessionManager.setWidgetEmergencyActive(false);
        SiwarnaWidgetUpdater.updateAllWidgets(this);
        resetShakeCounters();

        if (delayedSmsFallbackRunnable != null) {
            handler.removeCallbacks(delayedSmsFallbackRunnable);
            delayedSmsFallbackRunnable = null;
        }
        stopActiveSosLocationStreams();

        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.cancel(SMS_FAILURE_NOTIFICATION_ID);
        }

        if (listener != null) {
            listener.onEmergencyStateChanged(false, false);
            if (stoppedByAdmin) {
                listener.onEmergencyStoppedByAdmin(adminName);
            }
        }
        if (stoppedByAdmin) {
            android.widget.Toast.makeText(this, "Sinyal SOS Anda dihentikan oleh Admin Desa Sawarna.", android.widget.Toast.LENGTH_LONG).show();
        }

        syncServiceState();
    }

    private int getAvailableForegroundServiceTypes(boolean needLocationType) {
        int types = 0;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (needLocationType && (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                    ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED)) {
                types |= android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                types |= android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC;
            }
        }
        return types;
    }

    private void safeStartForeground(int id, Notification notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Saat mode siaga latar (!isEmergencyMode), hanya pakai DATA_SYNC agar tidak ditolak Android 14/15
            int preferredTypes = getAvailableForegroundServiceTypes(isEmergencyMode);
            if (preferredTypes != 0) {
                try {
                    startForeground(id, notification, preferredTypes);
                    return;
                } catch (Exception e) {
                    Log.w(TAG, "FGS tipe utama dibatasi OS, beralih ke DATA_SYNC: " + e.getMessage());
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                try {
                    startForeground(id, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
                    return;
                } catch (Exception e) {
                    Log.w(TAG, "FGS DATA_SYNC gagal: " + e.getMessage());
                }
            }
        }
        try {
            startForeground(id, notification);
        } catch (Exception e) {
            Log.e(TAG, "Failed to start foreground service safely", e);
        }
    }

    public void syncServiceState() {
        loadUserSettings();
        boolean shouldMonitor = sessionManager.isTriggerPowerTriple() ||
                sessionManager.isTriggerShake() ||
                sessionManager.isTriggerVolumeCombo() ||
                sessionManager.isFirebaseDataEnabled();

        if (sessionManager != null && sessionManager.isDeviceBanned()) {
            if (isIncomingAlertActive) {
                handler.post(this::stopIncomingAlert);
            }
            if (isEmergencyMode) {
                handler.post(() -> stopEmergency());
            }
            if (listener != null) {
                listener.onDeviceBanStateChanged(true, sessionManager.getDeviceBanReason());
            }
        }

        if (isEmergencyMode) {
            // Already running high-priority foreground emergency
            return;
        }

        if (shouldMonitor) {
            if (!isMonitoring) {
                isMonitoring = true;
                safeStartForeground(NOTIFICATION_ID, buildMonitorNotification());
                syncBackgroundTriggers();
                if (sessionManager.isFirebaseDataEnabled()) {
                    startFirebaseCommunityPolling();
                }
            } else {
                syncBackgroundTriggers();
                safeStartForeground(NOTIFICATION_ID, buildMonitorNotification());
                if (sessionManager.isFirebaseDataEnabled() && firebasePollingExecutor == null) {
                    startFirebaseCommunityPolling();
                } else if (sessionManager.isFirebaseDataEnabled()) {
                    triggerImmediateCommunityPoll();
                } else {
                    stopFirebaseCommunityPolling();
                }
            }
        } else {
            if (isMonitoring) {
                isMonitoring = false;
                unregisterBackgroundTriggers();
                stopFirebaseCommunityPolling();
                stopForeground(true);
                stopSelf();
            }
        }

        if (listener != null) {
            listener.onMonitoringStateChanged(isMonitoring);
        }
    }

    private void loadUserSettings() {
        isLoudMode = sessionManager.isLoudMode();
        isSirenEnabled = sessionManager.isSirenEnabled();
        isFlashlightEnabled = sessionManager.isFlashlightEnabled();
    }

    // BACKGROUND TRIGGER MANAGERS

    private void syncBackgroundTriggers() {
        boolean canMonitorTriggers = isMonitoring && !isEmergencyMode;

        // 1. Power Button Receiver (dynamic screen actions)
        boolean wantPower = canMonitorTriggers && sessionManager.isTriggerPowerTriple();
        if (wantPower && !isPowerTriggerRegistered) {
            IntentFilter screenFilter = new IntentFilter();
            screenFilter.addAction(Intent.ACTION_SCREEN_ON);
            screenFilter.addAction(Intent.ACTION_SCREEN_OFF);
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    registerReceiver(screenReceiver, screenFilter, Context.RECEIVER_EXPORTED);
                } else {
                    registerReceiver(screenReceiver, screenFilter);
                }
                isPowerTriggerRegistered = true;
            } catch (Exception e) {
                Log.w(TAG, "Failed to register screenReceiver", e);
            }
        } else if (!wantPower && isPowerTriggerRegistered) {
            try {
                unregisterReceiver(screenReceiver);
            } catch (Exception ignored) {}
            isPowerTriggerRegistered = false;
        }

        // 2. Shake & Gyroscope detection (terkalibrasi agar tidak salah picu saat jalan/pegang HP)
        boolean wantShake = canMonitorTriggers && sessionManager.isTriggerShake();
        if (wantShake && !isShakeTriggerRegistered && sensorManager != null) {
            resetShakeCounters();
            lastTriggerRegTime = System.currentTimeMillis();
            boolean registeredAny = false;
            Sensor accel = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            hasAccelerometerSensor = (accel != null);
            if (accel != null) {
                registeredAny |= sensorManager.registerListener(this, accel, SensorManager.SENSOR_DELAY_GAME);
            }
            Sensor gyro = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
            if (gyro != null) {
                registeredAny |= sensorManager.registerListener(this, gyro, SensorManager.SENSOR_DELAY_GAME);
            }
            isShakeTriggerRegistered = registeredAny;
        } else if (!wantShake && isShakeTriggerRegistered) {
            if (sensorManager != null) {
                sensorManager.unregisterListener(this);
            }
            resetShakeCounters();
            isShakeTriggerRegistered = false;
        }

        // 3. Volume combo listener
        boolean wantVolume = canMonitorTriggers && sessionManager.isTriggerVolumeCombo();
        if (wantVolume && !isVolumeTriggerRegistered) {
            IntentFilter volFilter = new IntentFilter("android.media.VOLUME_CHANGED_ACTION");
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    registerReceiver(volumeReceiver, volFilter, Context.RECEIVER_EXPORTED);
                } else {
                    registerReceiver(volumeReceiver, volFilter);
                }
                isVolumeTriggerRegistered = true;
            } catch (Exception e) {
                Log.w(TAG, "Failed to register volumeReceiver", e);
            }
        } else if (!wantVolume && isVolumeTriggerRegistered) {
            try {
                unregisterReceiver(volumeReceiver);
            } catch (Exception ignored) {}
            isVolumeTriggerRegistered = false;
        }
    }

    private void unregisterBackgroundTriggers() {
        if (isPowerTriggerRegistered) {
            try {
                unregisterReceiver(screenReceiver);
            } catch (Exception ignored) {}
            isPowerTriggerRegistered = false;
        } else {
            try {
                unregisterReceiver(screenReceiver);
            } catch (Exception ignored) {}
        }

        if (isVolumeTriggerRegistered) {
            try {
                unregisterReceiver(volumeReceiver);
            } catch (Exception ignored) {}
            isVolumeTriggerRegistered = false;
        } else {
            try {
                unregisterReceiver(volumeReceiver);
            } catch (Exception ignored) {}
        }

        if (sensorManager != null) {
            sensorManager.unregisterListener(this);
        }
        isShakeTriggerRegistered = false;
        resetShakeCounters();
    }

    private void resetShakeCounters() {
        gravityInitialized = false;
        lastAccelEventNs = 0L;
        accelValleyArmed = true;
        lastAccelShakePeakTime = 0L;
        accelShakeCount = 0;
        prevPeakLx = 0f;
        prevPeakLy = 0f;
        prevPeakLz = 0f;
        lastModerateLinearShakeTime = 0L;

        gyroValleyArmed = true;
        lastGyroPeakTime = 0L;
        gyroShakeCount = 0;
        prevPeakGx = 0f;
        prevPeakGy = 0f;
        prevPeakGz = 0f;
    }

    private void triggerEmergencyFromBackground(String source) {
        if (isEmergencyMode || isEmergencyTriggerPending) return;
        isEmergencyTriggerPending = true;
        resetShakeCounters();

        if (Looper.myLooper() == Looper.getMainLooper()) {
            startEmergency(source);
        } else {
            handler.post(() -> startEmergency(source));
        }

        // Buka tampilan MainActivity secara aman (SINGLE_TOP agar timer hitung mundur tetap sinkron mulus)
        try {
            Intent mainIntent = new Intent(this, MainActivity.class);
            mainIntent.putExtra("EXTRA_SHOW_SOS", true);
            mainIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            startActivity(mainIntent);
        } catch (Exception e) {
            Log.w(TAG, "Background activity launch dibatasi OS, pengguna tetap terlindungi lewat Foreground Notification.", e);
        }
    }

    // POWER BUTTON MONITORING
    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_SCREEN_ON.equals(intent.getAction()) || Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                long now = System.currentTimeMillis();
                screenPressTimes.add(now);

                // Filter out timestamps older than 3 seconds
                while (!screenPressTimes.isEmpty() && now - screenPressTimes.get(0) > 3000) {
                    screenPressTimes.remove(0);
                }

                if (screenPressTimes.size() >= 3) {
                    screenPressTimes.clear();
                    triggerEmergencyFromBackground("Power Button Triple Press");
                }
            }
        }
    };

    // VOLUME COMBO MONITORING
    private final BroadcastReceiver volumeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if ("android.media.VOLUME_CHANGED_ACTION".equals(intent.getAction())) {
                long now = System.currentTimeMillis();
                volumePressTimes.add(now);

                // Filter out timestamps older than 2.5 seconds
                while (!volumePressTimes.isEmpty() && now - volumePressTimes.get(0) > 2500) {
                    volumePressTimes.remove(0);
                }

                // If user clicks volume button multiple times rapidly in 2 seconds, trigger SOS
                if (volumePressTimes.size() >= 4 && sessionManager.isTriggerVolumeCombo()) {
                    volumePressTimes.clear();
                    triggerEmergencyFromBackground("Volume Buttons");
                }
            }
        }
    };

    // SHAKE & GYROSCOPE MONITORING (KALIBRASI ANTI SALAH PICU — WAJIB GUNCANGAN BOLAK-BALIK KUAT)
    @Override
    public void onSensorChanged(SensorEvent event) {
        if (!isMonitoring || isEmergencyMode || isEmergencyTriggerPending || !sessionManager.isTriggerShake()) {
            return;
        }
        long now = System.currentTimeMillis();
        // Abaikan pembacaan 800ms awal saat sensor baru aktif agar nilai gravitasi stabil dulu
        if ((now - lastTriggerRegTime) < 800L) {
            return;
        }

        int sensorType = event.sensor.getType();
        if (sensorType == Sensor.TYPE_ACCELEROMETER) {
            float ax = event.values[0];
            float ay = event.values[1];
            float az = event.values[2];

            // Pisahkan gravitasi bumi dengan low-pass adaptif berbasis dt agar akurat di semua merk HP
            if (!gravityInitialized) {
                gravityVec[0] = ax;
                gravityVec[1] = ay;
                gravityVec[2] = az;
                gravityInitialized = true;
                lastAccelEventNs = event.timestamp;
                return;
            }
            float dtSec = (lastAccelEventNs > 0 && event.timestamp > lastAccelEventNs)
                    ? ((event.timestamp - lastAccelEventNs) * 1e-9f)
                    : 0.02f;
            lastAccelEventNs = event.timestamp;
            if (dtSec <= 0f || dtSec > 0.5f) {
                dtSec = 0.02f;
            }
            final float tau = 0.18f;
            final float alpha = tau / (tau + dtSec);
            gravityVec[0] = alpha * gravityVec[0] + (1f - alpha) * ax;
            gravityVec[1] = alpha * gravityVec[1] + (1f - alpha) * ay;
            gravityVec[2] = alpha * gravityVec[2] + (1f - alpha) * az;

            // Akselerasi guncangan murni tanpa gravitasi (dalam satuan G)
            float lx = ax - gravityVec[0];
            float ly = ay - gravityVec[1];
            float lz = az - gravityVec[2];
            double linearG = Math.sqrt(lx * lx + ly * ly + lz * lz) / SensorManager.GRAVITY_EARTH;

            if (linearG >= 1.55) {
                lastModerateLinearShakeTime = now;
            }

            // Histeresis: wajib turun di bawah 0.90 G sebelum ayunan berikutnya dihitung
            if (linearG < 0.90) {
                accelValleyArmed = true;
                if (accelShakeCount > 0 && (now - lastAccelShakePeakTime) > 750L) {
                    accelShakeCount = 0;
                }
                return;
            }

            // Ambang puncak tegas (>= 2.35 G murni) + wajib berbalik arah ayunan minimal 4x berturut-turut
            if (accelValleyArmed && linearG >= 2.35) {
                long gapMs = now - lastAccelShakePeakTime;
                if (lastAccelShakePeakTime == 0L || gapMs > 750L) {
                    accelShakeCount = 1;
                    lastAccelShakePeakTime = now;
                    prevPeakLx = lx;
                    prevPeakLy = ly;
                    prevPeakLz = lz;
                    accelValleyArmed = false;
                } else if (gapMs >= 160L) {
                    float dot = (prevPeakLx * lx) + (prevPeakLy * ly) + (prevPeakLz * lz);
                    if (dot < 0f) {
                        accelShakeCount++;
                        lastAccelShakePeakTime = now;
                        prevPeakLx = lx;
                        prevPeakLy = ly;
                        prevPeakLz = lz;
                        accelValleyArmed = false;
                        if (accelShakeCount >= 4) {
                            resetShakeCounters();
                            triggerEmergencyFromBackground("Guncangan Ponsel");
                        }
                    }
                }
            }
        } else if (sensorType == Sensor.TYPE_GYROSCOPE) {
            float rx = event.values[0];
            float ry = event.values[1];
            float rz = event.values[2];
            double rotSpeed = Math.sqrt(rx * rx + ry * ry + rz * rz);

            // Histeresis lembah rotasi agar 1 kali memutar pergelangan tangan tidak dihitung berkali-kali
            if (rotSpeed < 3.0) {
                gyroValleyArmed = true;
                if (gyroShakeCount > 0 && (now - lastGyroPeakTime) > 650L) {
                    gyroShakeCount = 0;
                }
                return;
            }

            // Wajib guncangan pergelangan tangan kencang (>= 10.5 rad/s), bolak-balik berlawanan arah 5x,
            // dan disertai guncangan fisik nyata (mencegah salah picu saat sekadar membalik/mengantongi HP)
            boolean hasPhysicalShake = !hasAccelerometerSensor || (now - lastModerateLinearShakeTime) <= 500L;
            if (gyroValleyArmed && rotSpeed >= 10.5 && hasPhysicalShake) {
                long gapMs = now - lastGyroPeakTime;
                if (lastGyroPeakTime == 0L || gapMs > 650L) {
                    gyroShakeCount = 1;
                    lastGyroPeakTime = now;
                    prevPeakGx = rx;
                    prevPeakGy = ry;
                    prevPeakGz = rz;
                    gyroValleyArmed = false;
                } else if (gapMs >= 150L) {
                    float dot = (prevPeakGx * rx) + (prevPeakGy * ry) + (prevPeakGz * rz);
                    if (dot < 0f) {
                        gyroShakeCount++;
                        lastGyroPeakTime = now;
                        prevPeakGx = rx;
                        prevPeakGy = ry;
                        prevPeakGz = rz;
                        gyroValleyArmed = false;
                        if (gyroShakeCount >= 5) {
                            resetShakeCounters();
                            triggerEmergencyFromBackground("Guncangan Ponsel");
                        }
                    }
                }
            }
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    // SIREN SOUND GENERATOR (HIGH-OUTPUT 3-OPTION HARMONIC SIREN + MAX ALARM VOLUME BOOST)
    private void startSiren() {
        SirenSynthesizer.stopPreview();
        synchronized (sirenLock) {
            if (isSirenRunning && sirenThread != null && sirenThread.isAlive()) {
                return;
            }
            stopSirenLocked();

            // Naikkan volume STREAM_ALARM ke puncak saat darurat agar terdengar lantang
            try {
                AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
                if (am != null) {
                    savedAlarmVolumeBeforeSiren = am.getStreamVolume(AudioManager.STREAM_ALARM);
                    int maxVol = am.getStreamMaxVolume(AudioManager.STREAM_ALARM);
                    if (savedAlarmVolumeBeforeSiren < maxVol) {
                        am.setStreamVolume(AudioManager.STREAM_ALARM, maxVol, 0);
                    }
                }
            } catch (Exception ignored) {}

            final int myGen = sirenGeneration.incrementAndGet();
            final int chosenSirenType = sessionManager != null ? sessionManager.getSirenType() : SirenSynthesizer.TYPE_POLICE_STORM;
            isSirenRunning = true;

            sirenThread = new Thread(() -> runPcmSirenLoop(myGen, chosenSirenType), "SiwarnaSiren");
            sirenThread.start();
        }
    }

    private void runPcmSirenLoop(int myGen, int sirenType) {
        boolean playedOk = SirenSynthesizer.playBlockingLoop(
                this,
                sirenType,
                () -> isSirenRunning
                        && sirenGeneration.get() == myGen
                        && ((isEmergencyMode && isSirenEnabled && isLoudMode) || isIncomingAlertActive),
                new SirenSynthesizer.AudioTrackHolder() {
                    @Override
                    public boolean onTrackCreated(AudioTrack track) {
                        synchronized (sirenLock) {
                            if (!isSirenRunning || sirenGeneration.get() != myGen) {
                                return false;
                            }
                            sirenAudioTrack = track;
                            return true;
                        }
                    }

                    @Override
                    public void onTrackFinished(AudioTrack track) {
                        synchronized (sirenLock) {
                            if (sirenAudioTrack == track) {
                                sirenAudioTrack = null;
                            }
                            if (sirenGeneration.get() == myGen) {
                                isSirenRunning = false;
                            }
                        }
                    }
                }
        );

        if (!playedOk && isSirenRunning && sirenGeneration.get() == myGen) {
            handler.post(() -> startFallbackToneSiren(myGen));
        }
    }

    private void startFallbackToneSiren(int myGen) {
        synchronized (sirenLock) {
            if (sirenGeneration.get() != myGen) return;
            if (!((isEmergencyMode && isSirenEnabled && isLoudMode) || isIncomingAlertActive)) return;
            try {
                if (toneGenerator != null) {
                    try {
                        toneGenerator.stopTone();
                        toneGenerator.release();
                    } catch (Exception ignored) {}
                    toneGenerator = null;
                }
                if (sirenRunnable != null) {
                    handler.removeCallbacks(sirenRunnable);
                }
                toneGenerator = new ToneGenerator(AudioManager.STREAM_ALARM, 95);
                isSirenRunning = true;
                sirenRunnable = new Runnable() {
                    @Override
                    public void run() {
                        if (isSirenRunning
                                && sirenGeneration.get() == myGen
                                && ((isEmergencyMode && isSirenEnabled && isLoudMode) || isIncomingAlertActive)
                                && toneGenerator != null) {
                            try {
                                toneGenerator.stopTone();
                                toneGenerator.startTone(ToneGenerator.TONE_SUP_ERROR, 350);
                            } catch (Exception ignored) {}
                            handler.postDelayed(this, 650);
                        }
                    }
                };
                handler.post(sirenRunnable);
            } catch (Exception e) {
                Log.e(TAG, "Fallback siren gagal diinisialisasi", e);
            }
        }
    }

    private void stopSiren() {
        synchronized (sirenLock) {
            stopSirenLocked();
        }
    }

    private void stopSirenLocked() {
        isSirenRunning = false;
        sirenGeneration.incrementAndGet();

        if (sirenAudioTrack != null) {
            try {
                sirenAudioTrack.pause();
                sirenAudioTrack.flush();
                sirenAudioTrack.stop();
            } catch (Exception ignored) {}
            try {
                sirenAudioTrack.release();
            } catch (Exception ignored) {}
            sirenAudioTrack = null;
        }
        if (sirenThread != null) {
            Thread t = sirenThread;
            sirenThread = null;
            t.interrupt();
            try {
                t.join(120);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        if (sirenRunnable != null) {
            handler.removeCallbacks(sirenRunnable);
            sirenRunnable = null;
        }
        if (toneGenerator != null) {
            try {
                toneGenerator.stopTone();
                toneGenerator.release();
            } catch (Exception ignored) {}
            toneGenerator = null;
        }
        if (savedAlarmVolumeBeforeSiren >= 0) {
            try {
                AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
                if (am != null) {
                    am.setStreamVolume(AudioManager.STREAM_ALARM, savedAlarmVolumeBeforeSiren, 0);
                }
            } catch (Exception ignored) {}
            savedAlarmVolumeBeforeSiren = -1;
        }
    }

    // FLASHLIGHT STROBE
    private void startStrobeFlashlight() {
        if (backCameraId == null) return;
        if (strobeRunnable != null) {
            handler.removeCallbacks(strobeRunnable);
        }

        strobeRunnable = new Runnable() {
            @Override
            public void run() {
                // If camera photo capture is currently running, temporarily pause strobe to prevent hardware access lock
                if (isEmergencyMode && isFlashlightEnabled && !isSilentMode()) {
                    strobeState = !strobeState;
                    toggleFlashlight(strobeState);
                    handler.postDelayed(this, 200);
                } else {
                    toggleFlashlight(false);
                }
            }
        };
        handler.post(strobeRunnable);
    }

    private void stopStrobeFlashlight() {
        if (strobeRunnable != null) {
            handler.removeCallbacks(strobeRunnable);
            strobeRunnable = null;
        }
        toggleFlashlight(false);
    }

    private void toggleFlashlight(boolean on) {
        if (backCameraId != null) {
            try {
                cameraManager.setTorchMode(backCameraId, on);
            } catch (Exception ignored) {}
        }
    }

    // VIBRATOR
    private void startVibration() {
        try {
            if (vibrator != null && vibrator.hasVibrator()) {
                long[] pattern = {0, 500, 250, 500};
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(VibrationEffect.createWaveform(pattern, 0));
                } else {
                    vibrator.vibrate(pattern, 0);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Vibration not supported/failed", e);
        }
    }

    private void stopVibration() {
        if (vibrator != null) {
            try {
                vibrator.cancel();
            } catch (Exception ignored) {}
        }
    }

    private boolean isSilentMode() {
        return !isLoudMode;
    }

    // EMERGENCY MODE ACTIONS (COOLDOWN COMPLETED)

    private void executeEmergencyActions(long sessionToken) {
        if (!isEmergencyMode || activeEmergencyToken.get() != sessionToken) return;

        String category = sessionManager.getEmergencyCategory();
        String normRt = FirebaseHelper.normalizeTwoDigitCode(sessionManager.getUserRt());
        String normRw = FirebaseHelper.normalizeTwoDigitCode(sessionManager.getUserRw());

        cloudDeliveredForSession = false;
        cloudDeliveryStatusText = sessionManager.isFirebaseDataEnabled()
                ? ("Mengirim sinyal darurat ke jaringan warga RT " + normRt + "/RW " + normRw + "...")
                : "Jaringan server warga dinonaktifkan di Pengaturan.";
        if (listener != null) {
            listener.onCloudDeliveryStateChanged(false, cloudDeliveryStatusText);
        }

        // Ganti status notifikasi ke mode darurat aktif (tanpa suara notifikasi sistem agar tidak dobel dengan sirine)
        safeStartForeground(NOTIFICATION_ID, buildEmergencyNotification(
                "Peringatan Darurat Aktif",
                cloudDeliveryStatusText,
                false
        ));

        // 1. Kirim SEGERA ke Firebase tanpa menunggu proses SQLite lokal selesai agar 0ms tertunda!
        broadcastEmergencyToFirebase(sessionToken);

        // 2. Mulai penguncian titik lokasi GPS presisi secara paralel
        startLocationTracking();
        startEmergencyAfterLocationAvailable(sessionToken);

        if (sosLocationLockWindowRunnable != null) {
            handler.removeCallbacks(sosLocationLockWindowRunnable);
        }
        // Beri jendela hingga 35 detik agar konvergensi multi-satelit mencapai akurasi setara WhatsApp (<= 4.5 m),
        // dan hanya kunci bila benar-benar sudah punya titik GPS valid (<= 22 m), bukan menara BTS kasar!
        sosLocationLockWindowRunnable = () -> {
            if (!isEmergencyMode || activeEmergencyToken.get() != sessionToken) return;
            if (lastCapturedLocation != null && lastCapturedLocation.hasAccuracy()
                    && lastCapturedLocation.getAccuracy() <= 22f) {
                lockStaticSosShareLocation();
            }
        };
        handler.postDelayed(sosLocationLockWindowRunnable, 35_000L);

        // 3. Simpan Sesi Darurat ke database lokal dengan profil warga lengkap & kategori terpilih
        EmergencySession session = new EmergencySession(emergencyStartTime, triggerSource);
        session.setSenderName(sessionManager.getUserName());
        session.setSenderPhone(sessionManager.getUserPhone());
        session.setSenderRt(normRt + "/RW " + normRw);
        session.setSenderAddress(sessionManager.getUserAddress());
        session.setCategory(category);
        session.setIncoming(false);
        if (lastCapturedLocation != null) {
            session.setLatitude(lastCapturedLocation.getLatitude());
            session.setLongitude(lastCapturedLocation.getLongitude());
        }
        repository.insertSession(session, sessionId -> handler.post(() -> {
            if (!isEmergencyMode || activeEmergencyToken.get() != sessionToken) return;
            currentSessionId = sessionId;
            if (!currentSessionFirebaseKey.isEmpty()) {
                sessionFirebaseKeyMap.put(sessionId, currentSessionFirebaseKey);
                repository.updateSessionFirebaseKey(sessionId, currentSessionFirebaseKey);
            }
            if (lastCapturedLocation != null) {
                repository.updateSessionLocation(sessionId, lastCapturedLocation.getLatitude(), lastCapturedLocation.getLongitude());
                saveLocationLog(lastCapturedLocation);
            }
        }));
    }

    // LOCATION TRACKING & WHATSAPP-GRADE GNSS CONVERGENCE SELECTION
    @SuppressLint("MissingPermission")
    private void warmUpPreciseLocation() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        // 1. Pakai titik hangat presisi tinggi dari memori Beranda jika baru saja dikunci (< 18 detik & <= 18m)
        Location warmMemoryFix = HighPrecisionLocationHelper.getRecentWarmPreciseFix(18_000L, 18.0f);
        if (warmMemoryFix != null) {
            Location refinedWarm = sosGnssFilter.feed(warmMemoryFix, 18_000L);
            if (refinedWarm != null) {
                lastCapturedLocation = refinedWarm;
            }
        }
        // 2. Cek cache perangkat keras HANYA jika benar-benar segar (< 20 detik) & akurat (<= 25m), tolak BTS lama!
        Location freshCache = getBestLastKnownLocation();
        if (freshCache != null && HighPrecisionLocationHelper.getFixAgeMs(freshCache) <= 20_000L &&
                freshCache.hasAccuracy() && freshCache.getAccuracy() <= 25f) {
            acceptCandidateLocation(freshCache);
        }
        if (fusedLocationClient != null) {
            try {
                fusedLocationClient.getLastLocation().addOnSuccessListener(loc -> {
                    if (loc != null && isEmergencyMode
                            && HighPrecisionLocationHelper.getFixAgeMs(loc) <= 20_000L
                            && loc.hasAccuracy() && loc.getAccuracy() <= 28f) {
                        acceptCandidateLocation(loc);
                    }
                });
            } catch (Exception ignored) {}
        }
        startLocationTracking();
        requestConcurrentFreshFixes();
    }

    @SuppressLint("MissingPermission")
    private void requestConcurrentFreshFixes() {
        // 1. Google Play Services FusedLocation High-Accuracy dengan GRANULARITY_FINE (maks umur 2 detik)
        if (fusedLocationClient != null) {
            try {
                if (fusedCancelToken != null) {
                    fusedCancelToken.cancel();
                }
                fusedCancelToken = new CancellationTokenSource();
                CurrentLocationRequest curReq = new CurrentLocationRequest.Builder()
                        .setPriority(Priority.PRIORITY_HIGH_ACCURACY)
                        .setGranularity(Granularity.GRANULARITY_FINE)
                        .setMaxUpdateAgeMillis(2_000L)
                        .setDurationMillis(10_000L)
                        .build();
                fusedLocationClient.getCurrentLocation(curReq, fusedCancelToken.getToken())
                        .addOnSuccessListener(location -> {
                            if (location != null && isEmergencyMode) {
                                acceptCandidateLocation(location);
                            }
                        });
            } catch (Exception e) {
                Log.w(TAG, "Fused getCurrentLocation gagal: " + e.getMessage());
            }
        }

        // 2. Paralel: GNSS satelit langsung dari LocationManager (TANPA NETWORK_PROVIDER bila GPS aktif agar tidak loncat ke BTS!)
        if (locationManager == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                if (activeLocCancelSignal != null) {
                    activeLocCancelSignal.cancel();
                }
                activeLocCancelSignal = new android.os.CancellationSignal();
                List<String> providersToQuery = new ArrayList<>();
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    try {
                        if (locationManager.hasProvider(LocationManager.FUSED_PROVIDER)) {
                            providersToQuery.add(LocationManager.FUSED_PROVIDER);
                        }
                    } catch (Exception ignored) {}
                }
                boolean gpsOn = locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER);
                if (gpsOn) {
                    providersToQuery.add(LocationManager.GPS_PROVIDER);
                } else if (fusedLocationClient == null && locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                    providersToQuery.add(LocationManager.NETWORK_PROVIDER);
                }

                for (String prov : providersToQuery) {
                    try {
                        locationManager.getCurrentLocation(
                                prov,
                                activeLocCancelSignal,
                                ContextCompat.getMainExecutor(this),
                                location -> {
                                    if (location != null && isEmergencyMode) {
                                        acceptCandidateLocation(location);
                                    }
                                }
                        );
                    } catch (Exception e) {
                        Log.w(TAG, "getCurrentLocation failed for provider " + prov + ": " + e.getMessage());
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "Error requesting concurrent fixes: " + e.getMessage());
            }
        }
    }

    @SuppressLint("MissingPermission")
    private void startLocationTracking() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "Location permissions not granted. Cannot start location tracking.");
            return;
        }

        // 1A. Stream Fused cepat (400ms, GRANULARITY_FINE, tanpa batching delay)
        // 1B. Stream Fused khusus presisi tinggi (WaitForAccurateLocation = true, persis Share-Lokasi WhatsApp!)
        if (fusedLocationClient != null) {
            try {
                fusedLocationClient.removeLocationUpdates(fusedLocationCallback);
                fusedLocationClient.removeLocationUpdates(accurateWaitLocationCallback);

                LocationRequest fastReq = new LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 450L)
                        .setMinUpdateIntervalMillis(220L)
                        .setMaxUpdateDelayMillis(0L)
                        .setGranularity(Granularity.GRANULARITY_FINE)
                        .setWaitForAccurateLocation(false)
                        .build();
                fusedLocationClient.requestLocationUpdates(fastReq, fusedLocationCallback, Looper.getMainLooper());

                LocationRequest waitAccReq = new LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 500L)
                        .setMinUpdateIntervalMillis(250L)
                        .setMaxUpdateDelayMillis(0L)
                        .setGranularity(Granularity.GRANULARITY_FINE)
                        .setWaitForAccurateLocation(true)
                        .build();
                fusedLocationClient.requestLocationUpdates(waitAccReq, accurateWaitLocationCallback, Looper.getMainLooper());
            } catch (Exception e) {
                Log.w(TAG, "Fused requestLocationUpdates gagal: " + e.getMessage());
            }
        }

        if (locationManager == null) return;

        try {
            locationManager.removeUpdates(locationListener);
        } catch (Exception ignored) {}

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                if (locationManager.hasProvider(LocationManager.FUSED_PROVIDER)) {
                    locationManager.requestLocationUpdates(
                            LocationManager.FUSED_PROVIDER,
                            550,
                            0f,
                            locationListener,
                            Looper.getMainLooper()
                    );
                }
            } catch (Exception e) {
                Log.w(TAG, "Fused provider update failed: " + e.getMessage());
            }
        }

        boolean gpsEnabled = false;
        try {
            gpsEnabled = locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER);
            if (gpsEnabled) {
                // Interval 500ms memaksa chip satelit GNSS aktif penuh seperti aplikasi navigasi & WhatsApp
                locationManager.requestLocationUpdates(
                        LocationManager.GPS_PROVIDER,
                        500,
                        0f,
                        locationListener,
                        Looper.getMainLooper()
                );
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to request location updates from GPS provider", e);
        }

        // Hanya gunakan NETWORK_PROVIDER kasar apabila GPS mati DAN Fused Play Services tidak ada
        if (!gpsEnabled && fusedLocationClient == null) {
            try {
                if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                    locationManager.requestLocationUpdates(
                            LocationManager.NETWORK_PROVIDER,
                            2000,
                            0f,
                            locationListener,
                            Looper.getMainLooper()
                    );
                }
            } catch (Exception e) {
                Log.e(TAG, "Failed to request location updates from Network provider", e);
            }
        }
    }

    private final LocationCallback fusedLocationCallback = new LocationCallback() {
        @Override
        public void onLocationResult(@NonNull LocationResult result) {
            if (!isEmergencyMode) return;
            for (Location loc : result.getLocations()) {
                if (loc != null) {
                    acceptCandidateLocation(loc);
                }
            }
        }
    };

    private final LocationCallback accurateWaitLocationCallback = new LocationCallback() {
        @Override
        public void onLocationResult(@NonNull LocationResult result) {
            if (!isEmergencyMode) return;
            for (Location loc : result.getLocations()) {
                if (loc != null) {
                    acceptCandidateLocation(loc);
                }
            }
        }
    };

    private final LocationListener locationListener = new LocationListener() {
        @Override
        public void onLocationChanged(@NonNull Location location) {
            if (location != null && isEmergencyMode) {
                acceptCandidateLocation(location);
            }
        }

        @Override
        public void onStatusChanged(String provider, int status, Bundle extras) {}

        @Override
        public void onProviderEnabled(@NonNull String provider) {}

        @Override
        public void onProviderDisabled(@NonNull String provider) {}
    };

    private void stopActiveSosLocationStreams() {
        if (sosLocationLockWindowRunnable != null) {
            handler.removeCallbacks(sosLocationLockWindowRunnable);
            sosLocationLockWindowRunnable = null;
        }
        if (activeLocCancelSignal != null) {
            try { activeLocCancelSignal.cancel(); } catch (Exception ignored) {}
            activeLocCancelSignal = null;
        }
        if (fusedCancelToken != null) {
            try { fusedCancelToken.cancel(); } catch (Exception ignored) {}
            fusedCancelToken = null;
        }
        if (fusedLocationClient != null) {
            try { fusedLocationClient.removeLocationUpdates(fusedLocationCallback); } catch (Exception ignored) {}
            try { fusedLocationClient.removeLocationUpdates(accurateWaitLocationCallback); } catch (Exception ignored) {}
        }
        if (locationManager != null) {
            try { locationManager.removeUpdates(locationListener); } catch (Exception ignored) {}
        }
    }

    private void lockStaticSosShareLocation() {
        if (sosLocationLocked) return;
        if (lastCapturedLocation != null) {
            sosLocationLocked = true;
            syncLocationToFirebaseIfNeeded(lastCapturedLocation, true);
            stopActiveSosLocationStreams();
            updateCloudStatusWithGpsAccuracy(lastCapturedLocation, true);
            Log.d(TAG, "Titik Share-Lokasi SOS dikunci presisi tinggi pada: "
                    + lastCapturedLocation.getLatitude() + ", " + lastCapturedLocation.getLongitude()
                    + " (±" + lastCapturedLocation.getAccuracy() + "m)");
        }
    }

    private void updateCloudStatusWithGpsAccuracy(Location loc, boolean locked) {
        if (!cloudDeliveredForSession || loc == null) return;
        String normRt = FirebaseHelper.normalizeTwoDigitCode(sessionManager.getUserRt());
        String normRw = FirebaseHelper.normalizeTwoDigitCode(sessionManager.getUserRw());
        String scopeText = FirebaseHelper.isVillageWideCategory(sessionManager.getEmergencyCategory())
                ? "Seluruh Desa Sawarna"
                : ("Warga RT " + normRt + "/RW " + normRw);
        int accMeters = loc.hasAccuracy() ? Math.max(2, Math.round(loc.getAccuracy())) : 10;
        if (locked || accMeters <= 5) {
            cloudDeliveryStatusText = "Terkirim ke " + scopeText + " • Lokasi Presisi Terkunci (±" + accMeters + " m)";
        } else {
            cloudDeliveryStatusText = "Terkirim ke " + scopeText + " • Mempertajam titik GPS (±" + accMeters + " m)...";
        }
        if (listener != null) {
            listener.onCloudDeliveryStateChanged(true, cloudDeliveryStatusText);
        }
    }

    private void acceptCandidateLocation(Location candidate) {
        if (sosLocationLocked) return;
        if (candidate == null || (candidate.getLatitude() == 0.0 && candidate.getLongitude() == 0.0)) return;

        Location refined = sosGnssFilter.feed(candidate, 20_000L);
        if (refined == null) {
            return;
        }

        lastCapturedLocation = refined;
        Log.d(TAG, "Koordinat konvergensi diterima [" + refined.getProvider() + "]: "
                + String.format(Locale.US, "%.7f, %.7f", refined.getLatitude(), refined.getLongitude())
                + " (±" + refined.getAccuracy() + "m)");

        if (isCountdownCompleted) {
            if (currentSessionId != -1) {
                repository.updateSessionLocation(currentSessionId, refined.getLatitude(), refined.getLongitude());
                saveLocationLog(refined);
            }

            long elapsedMs = Math.max(0L, System.currentTimeMillis() - emergencyStartTime);
            boolean readyToLock = sosGnssFilter.isConvergedLockReady(elapsedMs);
            syncLocationToFirebaseIfNeeded(refined, readyToLock);
            updateCloudStatusWithGpsAccuracy(refined, readyToLock);

            // Kirim SMS begitu akurasi tajam (<= 10m) tercapai tanpa perlu menunggu timer habis
            if (!initialSmsSentForSession && isHighPrecisionLocation(refined)) {
                if (delayedSmsFallbackRunnable != null) {
                    handler.removeCallbacks(delayedSmsFallbackRunnable);
                    delayedSmsFallbackRunnable = null;
                }
                sendInitialSMS(refined);
            }

            // Kunci statis HANYA setelah konvergensi tajam setara WhatsApp (<= 4.5m multi-sampel) tercapai & terkirim ke server!
            if (readyToLock && !currentSessionFirebaseKey.isEmpty()) {
                lockStaticSosShareLocation();
            }
        }
    }

    private boolean isHighPrecisionLocation(Location loc) {
        if (loc == null || !loc.hasAccuracy()) return false;
        return loc.getAccuracy() <= 10.5f;
    }

    private void syncLocationToFirebaseIfNeeded(Location loc) {
        long elapsedMs = Math.max(0L, System.currentTimeMillis() - emergencyStartTime);
        syncLocationToFirebaseIfNeeded(loc, sosGnssFilter.isConvergedLockReady(elapsedMs));
    }

    private void syncLocationToFirebaseIfNeeded(Location loc, boolean isFinalLocked) {
        String activeFbKey = !currentSessionFirebaseKey.isEmpty() ? currentSessionFirebaseKey : sessionManager.getActiveFirebaseId();
        if (activeFbKey == null || activeFbKey.isEmpty() || loc == null) return;
        if (loc.getLatitude() == 0.0 && loc.getLongitude() == 0.0) return;

        float newAcc = loc.hasAccuracy() ? loc.getAccuracy() : 50f;
        boolean movedSignificantly = lastUploadedLat == 0.0 ||
                Math.abs(lastUploadedLat - loc.getLatitude()) > 0.000008 ||
                Math.abs(lastUploadedLng - loc.getLongitude()) > 0.000008;
        boolean precisionImproved = newAcc + 0.8f < lastUploadedAcc;

        if (movedSignificantly || precisionImproved || isFinalLocked) {
            lastUploadedLat = loc.getLatitude();
            lastUploadedLng = loc.getLongitude();
            lastUploadedAcc = Math.min(lastUploadedAcc, newAcc);
            long pointTs = loc.getTime() > 0 ? loc.getTime() : System.currentTimeMillis();
            FirebaseHelper.updateEmergencyLocation(activeFbKey, lastUploadedLat, lastUploadedLng, newAcc, isFinalLocked);
            FirebaseHelper.appendLocationPoint(activeFbKey, lastUploadedLat, lastUploadedLng, newAcc, pointTs);
        }
    }

    @SuppressLint("MissingPermission")
    private Location getBestLastKnownLocation() {
        Location warm = HighPrecisionLocationHelper.getRecentWarmPreciseFix(25_000L, 25f);
        if (warm != null) return warm;

        if (locationManager == null) return null;
        Location bestLocation = null;
        try {
            List<String> providers = locationManager.getProviders(true);
            if (providers == null) return null;
            for (String provider : providers) {
                // Jangan ambil cache menara BTS kasar (NETWORK_PROVIDER) jika berumur tua atau akurasi > 45m
                try {
                    Location l = locationManager.getLastKnownLocation(provider);
                    if (l != null && (l.getLatitude() != 0.0 || l.getLongitude() != 0.0)) {
                        long ageMs = HighPrecisionLocationHelper.getFixAgeMs(l);
                        float acc = l.hasAccuracy() ? l.getAccuracy() : 150f;
                        if (ageMs > 45_000L || acc > 45f) {
                            continue;
                        }
                        if (bestLocation == null || HighPrecisionLocationHelper.isBetterFix(l, bestLocation)) {
                            bestLocation = l;
                        }
                    }
                } catch (Exception ignored) {}
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to get last known location", e);
        }
        return bestLocation;
    }

    private void saveLocationLog(Location location) {
        if (currentSessionId == -1 || location == null) return;
        final int sessionIdSnap = currentSessionId;
        final double lat = location.getLatitude();
        final double lon = location.getLongitude();
        final float acc = location.getAccuracy();
        final long ts = System.currentTimeMillis();
        final int batteryLevel = getBatteryLevel();
        repository.executor.execute(() -> {
            String address = getAddressFromLatLng(lat, lon);
            LocationLog log = new LocationLog(sessionIdSnap, lat, lon, acc, address, batteryLevel, ts);
            repository.insertLocationLog(log);
        });
    }

    private String getAddressFromLatLng(double lat, double lng) {
        Geocoder geocoder = new Geocoder(this, Locale.getDefault());
        try {
            List<Address> addresses = geocoder.getFromLocation(lat, lng, 1);
            if (addresses != null && !addresses.isEmpty()) {
                Address addr = addresses.get(0);
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i <= addr.getMaxAddressLineIndex(); i++) {
                    sb.append(addr.getAddressLine(i));
                    if (i < addr.getMaxAddressLineIndex()) sb.append(", ");
                }
                return sb.toString();
            }
        } catch (IOException e) {
            Log.e(TAG, "Geocoder failed", e);
        }
        return "Unknown address";
    }

    private int getBatteryLevel() {
        try {
            BatteryManager bm = (BatteryManager) getSystemService(BATTERY_SERVICE);
            return bm != null ? bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) : -1;
        } catch (Exception e) {
            return -1;
        }
    }

    // ALERTS DISPATCH (SMS CADANGAN / MODE PULSA)

    private void sendInitialSMS(Location location) {
        if (location == null) return;
        initialSmsSentForSession = true;
        // Sinkronkan lokasi GPS ke Firebase & Room DB lokal
        if (currentSessionId != -1) {
            repository.updateSessionLocation(currentSessionId, location.getLatitude(), location.getLongitude());
        }
        syncLocationToFirebaseIfNeeded(location);

        if (!sessionManager.isSmsBackupEnabled()) return;

        String userName = sessionManager.getUserName();
        if (userName == null || userName.trim().isEmpty()) {
            userName = "Warga";
        }
        String rt = sessionManager.getUserRt();
        String rw = sessionManager.getUserRw();
        String desa = sessionManager.getUserDesa();
        String address = sessionManager.getUserAddress();

        String coords = String.format(Locale.US, "%.7f,%.7f", location.getLatitude(), location.getLongitude());
        String mapsUrl = "https://maps.google.com/maps?q=" + coords;
        String accLine = location.hasAccuracy()
                ? ("Akurasi GPS: ±" + Math.max(2, Math.round(location.getAccuracy())) + " m\n")
                : "";
        String timestamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(new Date(location.getTime()));

        String customMsg = sessionManager.getCustomMessage();
        String customPart = (customMsg != null && !customMsg.trim().isEmpty()) ? ("Catatan: " + customMsg.trim() + "\n") : "";
        String category = sessionManager.getEmergencyCategory();
        String message = "PERINGATAN DARURAT SIWARNA\n" +
                "Kategori: " + category + "\n" +
                "Pelapor: " + userName + " (RT " + rt + "/RW " + rw + ", Desa " + desa + ")\n" +
                "Alamat: " + address + "\n" +
                customPart +
                accLine +
                "Lokasi: " + mapsUrl + "\n" +
                "Waktu: " + timestamp;

        dispatchSMSToContacts(message, currentSessionId, false);
        lastSmsSendTime = System.currentTimeMillis();
    }

    private void sendFallbackSMS() {
        if (!sessionManager.isSmsBackupEnabled()) return;

        String userName = sessionManager.getUserName();
        if (userName == null || userName.trim().isEmpty()) {
            userName = "Warga";
        }
        String rt = sessionManager.getUserRt();
        String rw = sessionManager.getUserRw();
        String desa = sessionManager.getUserDesa();
        String address = sessionManager.getUserAddress();
        String timestamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(new Date());

        String customMsg = sessionManager.getCustomMessage();
        String customPart = (customMsg != null && !customMsg.trim().isEmpty()) ? ("Catatan: " + customMsg.trim() + "\n") : "";
        String category = sessionManager.getEmergencyCategory();
        String message = "PERINGATAN DARURAT SIWARNA\n" +
                "Kategori: " + category + "\n" +
                "Pelapor: " + userName + " (RT " + rt + "/RW " + rw + ", Desa " + desa + ")\n" +
                "Alamat: " + address + "\n" +
                customPart +
                "Lokasi GPS belum terkunci.\n" +
                "Waktu: " + timestamp;

        dispatchSMSToContacts(message, currentSessionId, false);
        lastSmsSendTime = System.currentTimeMillis();
    }

    private void sendPeriodicSMS(Location location) {
        if (!sessionManager.isSmsBackupEnabled() || location == null) return;

        String userName = sessionManager.getUserName();
        String rt = sessionManager.getUserRt();
        String coords = String.format(Locale.US, "%.7f,%.7f", location.getLatitude(), location.getLongitude());
        String mapsUrl = "https://maps.google.com/maps?q=" + coords;
        String timestamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(new Date(location.getTime()));

        String message = "PEMBARUAN LOKASI SIWARNA\n" +
                userName + " (RT " + rt + ")\n" +
                "Lokasi: " + mapsUrl + "\n" +
                "Waktu: " + timestamp;

        dispatchSMSToContacts(message, currentSessionId, false);
        lastSmsSendTime = System.currentTimeMillis();
    }

    private void sendSafeSMS(int sessionId) {
        if (!sessionManager.isSmsBackupEnabled()) return;

        String userName = sessionManager.getUserName();
        String rt = sessionManager.getUserRt();
        String message = "SITUASI AMAN - SIWARNA\n" +
                "Keadaan darurat a.n. " + userName + " (RT " + rt + ") telah selesai dan kondisi sudah aman.";
        dispatchSMSToContacts(message, sessionId, true);
    }

    private void dispatchSMSToContacts(String message, int sessionId, boolean isSafeMessage) {
        if (!sessionManager.isSmsBackupEnabled()) {
            Log.d(TAG, "Mode Pulsa (SMS) tidak aktif. SMS dilewati (Mode Paket Data Cloud aktif).");
            return;
        }
        if (!getPackageManager().hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) {
            Log.w(TAG, "Perangkat tidak memiliki modul seluler/SMS (mis. tablet WiFi). SMS dilewati.");
            return;
        }

        repository.executor.execute(() -> {
            List<Contact> contacts = repository.getAllContactsSync();
            if (contacts == null || contacts.isEmpty()) {
                Log.w(TAG, "Tidak ada nomor kontak darurat keluarga/RT yang terdaftar untuk SMS.");
                return;
            }

            List<String> validPhones = new ArrayList<>();
            for (Contact c : contacts) {
                final String phone = c.getPhoneNumber();
                if (phone == null || phone.trim().isEmpty() || phone.contains("112") || phone.trim().length() < 5) {
                    continue;
                }
                validPhones.add(phone.trim());
                saveSmsLog(sessionId, phone.trim(), message, "SIAP DIKIRIM");
            }

            if (validPhones.isEmpty()) return;

            final String joinedRecipients = android.text.TextUtils.join(";", validPhones);
            handler.post(() -> launchSafeSmsComposerAndNotification(joinedRecipients, message, isSafeMessage));
        });
    }

    /**
     * Membuka aplikasi SMS resmi perangkat (Intent.ACTION_SENDTO smsto:) + menampilkan notifikasi 1-ketuk
     * TANPA izin sensitif SEND_SMS / SmsManager agar 100% lolos Google Play Protect Fraud Protection.
     */
    private void launchSafeSmsComposerAndNotification(String recipients, String message, boolean isSafeMessage) {
        try {
            Intent smsIntent = new Intent(Intent.ACTION_SENDTO);
            smsIntent.setData(Uri.parse("smsto:" + Uri.encode(recipients)));
            smsIntent.putExtra("sms_body", message);
            smsIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

            PendingIntent smsPi = PendingIntent.getActivity(
                    this,
                    556,
                    smsIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
            );

            NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (manager != null) {
                Notification notif = new NotificationCompat.Builder(this, CHANNEL_ALERT_ID)
                        .setContentTitle(isSafeMessage ? "Kirim Kabar Aman via SMS" : "Kirim SMS Darurat ke Keluarga")
                        .setContentText("Ketuk untuk mengirim pesan & titik lokasi ke kontak keluarga.")
                        .setSmallIcon(org.sosalerter.app.R.drawable.ic_sos)
                        .setLargeIcon(BitmapFactory.decodeResource(getResources(), org.sosalerter.app.R.drawable.ic_siwarna_logo))
                        .setContentIntent(smsPi)
                        .setPriority(NotificationCompat.PRIORITY_HIGH)
                        .setSilent(true)
                        .setOnlyAlertOnce(true)
                        .setAutoCancel(true)
                        .addAction(android.R.drawable.ic_menu_send, "Buka Pesan SMS", smsPi)
                        .build();
                manager.notify(SMS_FAILURE_NOTIFICATION_ID, notif);
            }

            if (!isSafeMessage) {
                try {
                    startActivity(smsIntent);
                } catch (Exception ignored) {
                    // Jika dipicu dari latar belakang pada Android 12+, notifikasi 1-ketuk di atas siap digunakan
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Tidak dapat menyiapkan aplikasi SMS: " + e.getMessage());
        }
    }

    private void saveSmsLog(int sessionId, String contactPhone, String message, String status) {
        if (sessionId != -1) {
            SmsLog log = new SmsLog(sessionId, contactPhone, message, System.currentTimeMillis(), status);
            repository.insertSmsLog(log);
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager == null) return;

            // Hapus channel lama yang mungkin masih menyimpan bunyi notifikasi sistem bawaan HP agar 100% bebas bentrok sirine
            try {
                manager.deleteNotificationChannel(LEGACY_CHANNEL_ID);
            } catch (Exception ignored) {}
            try {
                manager.deleteNotificationChannel(LEGACY_ALERT_CHANNEL_ID);
            } catch (Exception ignored) {}

            NotificationChannel monitorChannel = new NotificationChannel(
                    CHANNEL_MONITOR_ID,
                    "Status Siaga SIWARNA",
                    NotificationManager.IMPORTANCE_LOW
            );
            monitorChannel.setDescription("Status layanan siaga darurat Desa Sawarna yang berjalan di latar belakang.");
            monitorChannel.setSound(null, null);
            monitorChannel.enableVibration(false);
            manager.createNotificationChannel(monitorChannel);

            NotificationChannel alertChannel = new NotificationChannel(
                    CHANNEL_ALERT_ID,
                    "Peringatan Darurat Warga",
                    NotificationManager.IMPORTANCE_HIGH
            );
            alertChannel.setDescription("Pemberitahuan darurat saat ada warga yang membutuhkan bantuan.");
            alertChannel.setSound(null, null);
            alertChannel.enableVibration(false);
            manager.createNotificationChannel(alertChannel);
        }
    }

    private Notification buildMonitorNotification() {
        Intent notificationIntent = new Intent(this, MainActivity.class);
        notificationIntent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pendingIntent = PendingIntent.getActivity(
                this, 0, notificationIntent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT
        );

        String modeDesc = sessionManager.isSmsBackupEnabled()
                ? "Terhubung ke jaringan warga dan SMS cadangan aktif"
                : "Siaga darurat warga Desa Sawarna aktif";

        return new NotificationCompat.Builder(this, CHANNEL_MONITOR_ID)
                .setContentTitle("SIWARNA Siaga Aktif")
                .setContentText(modeDesc)
                .setSmallIcon(org.sosalerter.app.R.drawable.ic_shield)
                .setLargeIcon(BitmapFactory.decodeResource(getResources(), org.sosalerter.app.R.drawable.ic_siwarna_logo))
                .setContentIntent(pendingIntent)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setSilent(true)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .build();
    }

    private Notification buildEmergencyNotification(String title, String content, boolean isCountdown) {
        Intent notificationIntent = new Intent(this, MainActivity.class);
        notificationIntent.putExtra("EXTRA_SHOW_SOS", true);
        notificationIntent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pendingIntent = PendingIntent.getActivity(
                this, 0, notificationIntent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT
        );

        Intent cancelIntent = new Intent(this, EmergencyService.class);
        cancelIntent.setAction("ACTION_STOP_SOS");
        PendingIntent pendingCancel;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            pendingCancel = PendingIntent.getForegroundService(
                    this, 1, cancelIntent,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT
            );
        } else {
            pendingCancel = PendingIntent.getService(
                    this, 1, cancelIntent,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT
            );
        }

        String actionLabel = isCountdown ? "Batalkan" : "Saya Sudah Aman";
        return new NotificationCompat.Builder(this, CHANNEL_MONITOR_ID)
                .setContentTitle(title)
                .setContentText(content)
                .setSmallIcon(org.sosalerter.app.R.drawable.ic_sos)
                .setLargeIcon(BitmapFactory.decodeResource(getResources(), org.sosalerter.app.R.drawable.ic_siwarna_logo))
                .setContentIntent(pendingIntent)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .setSilent(true)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, actionLabel, pendingCancel)
                .build();
    }

    @SuppressLint("MissingPermission")
    private void startEmergencyAfterLocationAvailable(long sessionToken) {
        if (!isEmergencyMode || activeEmergencyToken.get() != sessionToken) return;
        if (locationManager == null ||
            (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED)) {
            Log.w(TAG, "Location permissions not granted. Falling back to default message dispatch.");
            sendFallbackSMS();
            triggerCallIfEnabled(sessionToken);
            return;
        }

        // Pastikan seluruh penyedia lokasi (Fused/GPS/Network) sedang dicoba bersamaan
        requestConcurrentFreshFixes();

        if (lastCapturedLocation != null && isHighPrecisionLocation(lastCapturedLocation)) {
            sendInitialSMS(lastCapturedLocation);
            triggerCallIfEnabled(sessionToken);
            return;
        }

        // Beri jeda 4.8 detik agar konvergensi multi-satelit mengunci titik tajam (<= 5m) sebelum SMS dibuka
        if (delayedSmsFallbackRunnable != null) {
            handler.removeCallbacks(delayedSmsFallbackRunnable);
        }
        delayedSmsFallbackRunnable = () -> {
            if (!isEmergencyMode || activeEmergencyToken.get() != sessionToken || initialSmsSentForSession) return;
            Location best = lastCapturedLocation != null ? lastCapturedLocation : getBestLastKnownLocation();
            if (best != null && HighPrecisionLocationHelper.getFixAgeMs(best) <= 60_000L) {
                lastCapturedLocation = best;
                sendInitialSMS(best);
            } else {
                sendFallbackSMS();
            }
        };
        handler.postDelayed(delayedSmsFallbackRunnable, 4800L);
        triggerCallIfEnabled(sessionToken);
    }

    @SuppressLint("MissingPermission")
    private void fallbackToLastKnownLocation() {
        Location bestLoc = getBestLastKnownLocation();
        if (bestLoc != null) {
            acceptCandidateLocation(bestLoc);
            if (!initialSmsSentForSession) {
                sendInitialSMS(bestLoc);
            }
        } else {
            sendFallbackSMS();
        }
    }

    private void triggerCallIfEnabled(long sessionToken) {
        if (delayedEmergencyCallRunnable != null) {
            handler.removeCallbacks(delayedEmergencyCallRunnable);
            delayedEmergencyCallRunnable = null;
        }
        if (sessionManager.isEmergencyCallingEnabled()) {
            String phone = sessionManager.getEmergencyCallPhone();
            if (phone != null && !phone.trim().isEmpty() && !phone.contains("112")) {
                int delaySeconds = sessionManager.getEmergencyCallDelay();
                delayedEmergencyCallRunnable = () -> {
                    if (isEmergencyMode && activeEmergencyToken.get() == sessionToken) {
                        makeEmergencyCall(phone.trim());
                    }
                };
                handler.postDelayed(delayedEmergencyCallRunnable, delaySeconds * 1000L);
            }
        }
    }

    private void makeEmergencyCall(String phone) {
        if (!getPackageManager().hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) {
            Log.w(TAG, "Perangkat tidak mendukung panggilan seluler.");
            return;
        }
        try {
            Intent intent = new Intent(Intent.ACTION_DIAL);
            intent.setData(Uri.parse("tel:" + phone));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Exception e) {
            Log.e(TAG, "Gagal membuka panggilan darurat", e);
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        unregisterNetworkReconnectCallback();
        unregisterBackgroundTriggers();
        if (broadcastRetryRunnable != null) {
            handler.removeCallbacks(broadcastRetryRunnable);
            broadcastRetryRunnable = null;
        }
        stopSiren();
        stopStrobeFlashlight();
        stopVibration();
        stopFirebaseCommunityPolling();
        List<BroadcastReceiver> receiversToUnregister;
        synchronized (pendingSmsReceivers) {
            receiversToUnregister = new ArrayList<>(pendingSmsReceivers);
            pendingSmsReceivers.clear();
        }
        for (BroadcastReceiver r : receiversToUnregister) {
            try {
                unregisterReceiver(r);
            } catch (Exception ignored) {}
        }
    }

    // =========================================================================
    // INTEGRASI FIREBASE REALTIME DATABASE VIA PAKETAN DATA (BEBAS PULSA SMS)
    // =========================================================================

    private void broadcastEmergencyToFirebase(final long sessionToken) {
        if (!sessionManager.isFirebaseDataEnabled()) return;
        if (!isEmergencyMode || activeEmergencyToken.get() != sessionToken || !currentSessionFirebaseKey.isEmpty()) {
            return;
        }
        if (broadcastRetryRunnable != null) {
            handler.removeCallbacks(broadcastRetryRunnable);
            broadcastRetryRunnable = null;
        }

        final long sessionStartSnap = emergencyStartTime;
        final String normRt = FirebaseHelper.normalizeTwoDigitCode(sessionManager.getUserRt());
        final String normRw = FirebaseHelper.normalizeTwoDigitCode(sessionManager.getUserRw());

        try {
            JSONObject data = new JSONObject();
            data.put("userId", sessionManager.getOrCreateDeviceId(this));
            data.put("userName", sessionManager.getUserName());
            data.put("userPhone", sessionManager.getUserPhone());
            data.put("rt", normRt);
            data.put("rw", normRw);
            data.put("desa", sessionManager.getUserDesa());
            data.put("userAddress", sessionManager.getUserAddress());

            Location seed = lastCapturedLocation != null ? lastCapturedLocation : getBestLastKnownLocation();
            final boolean hasFreshRealCoord = seed != null
                    && (seed.getLatitude() != 0.0 || seed.getLongitude() != 0.0)
                    && HighPrecisionLocationHelper.getFixAgeMs(seed) <= 30_000L;
            // JANGAN PERNAH kirim koordinat dummy palsu (-6.9833)! Jika GPS belum mengunci di 0ms pertama,
            // kirim 0.0 dengan gpsLocked=false lalu segera PATCH titik satelit nyata begitu terkunci 1-3 detik kemudian!
            double lat = hasFreshRealCoord ? seed.getLatitude() : 0.0;
            double lng = hasFreshRealCoord ? seed.getLongitude() : 0.0;
            if (hasFreshRealCoord) {
                lastCapturedLocation = seed;
                lastUploadedLat = lat;
                lastUploadedLng = lng;
                lastUploadedAcc = seed.hasAccuracy() ? seed.getAccuracy() : 35f;
                if (currentSessionId != -1) {
                    repository.updateSessionLocation(currentSessionId, lat, lng);
                }
                data.put("accuracy", lastUploadedAcc);
                data.put("gpsLocked", lastUploadedAcc <= 5.0f);
            } else {
                data.put("accuracy", 999f);
                data.put("gpsLocked", false);
            }
            data.put("latitude", lat);
            data.put("longitude", lng);
            data.put("category", sessionManager.getEmergencyCategory());
            data.put("triggerType", triggerSource);
            data.put("message", sessionManager.getCustomMessage());
            data.put("status", "aktif");
            data.put("timestamp", sessionStartSnap > 0 ? sessionStartSnap : System.currentTimeMillis());

            FirebaseHelper.broadcastEmergency(data, new FirebaseHelper.SendCallback() {
                @Override
                public void onSuccess(String firebaseKey) {
                    // Jika pengguna sudah menekan "Saya Sudah Aman" saat request baru selesai, langsung tandai selesai di server!
                    if (!isEmergencyMode || activeEmergencyToken.get() != sessionToken) {
                        long endedDur = Math.max(1L, (System.currentTimeMillis() - sessionStartSnap) / 1000L);
                        OfflineResolveQueue.enqueueAndFlush(EmergencyService.this, firebaseKey, endedDur, System.currentTimeMillis());
                        Log.d(TAG, "SOS cepat dihentikan saat kirim, langsung diselesaikan ke server: " + firebaseKey);
                        return;
                    }

                    currentSessionFirebaseKey = firebaseKey;
                    sessionManager.setActiveFirebaseId(firebaseKey);
                    sessionManager.markIncidentAlertHandled(firebaseKey);
                    cloudDeliveredForSession = true;

                    String scopeText = FirebaseHelper.isVillageWideCategory(sessionManager.getEmergencyCategory())
                            ? "Seluruh Desa Sawarna"
                            : ("Warga RT " + normRt + "/RW " + normRw);
                    if (lastCapturedLocation != null && lastCapturedLocation.hasAccuracy()) {
                        int accDisp = Math.max(2, Math.round(lastCapturedLocation.getAccuracy()));
                        cloudDeliveryStatusText = accDisp <= 5
                                ? ("Terkirim ke " + scopeText + " • Lokasi Presisi Terkunci (±" + accDisp + " m)")
                                : ("Terkirim ke " + scopeText + " • Mempertajam titik GPS (±" + accDisp + " m)...");
                    } else {
                        cloudDeliveryStatusText = "Terkirim ke " + scopeText + " • Mengunci satelit GPS presisi...";
                    }

                    safeStartForeground(NOTIFICATION_ID, buildEmergencyNotification(
                            "Peringatan Darurat Terkirim",
                            cloudDeliveryStatusText,
                            false
                    ));
                    if (listener != null) {
                        listener.onCloudDeliveryStateChanged(true, cloudDeliveryStatusText);
                    }

                    int dbId = currentSessionId;
                    if (dbId != -1) {
                        sessionFirebaseKeyMap.put(dbId, firebaseKey);
                        repository.updateSessionFirebaseKey(dbId, firebaseKey);
                        Long earlyEndedDuration = pendingEndedDurations.remove(dbId);
                        if (earlyEndedDuration != null) {
                            OfflineResolveQueue.enqueueAndFlush(EmergencyService.this, firebaseKey, earlyEndedDuration, System.currentTimeMillis());
                            return;
                        }
                    }

                    if (lastCapturedLocation != null) {
                        long elapsedMs = Math.max(0L, System.currentTimeMillis() - emergencyStartTime);
                        boolean readyToLock = sosGnssFilter.isConvergedLockReady(elapsedMs);
                        FirebaseHelper.appendLocationPoint(
                                firebaseKey,
                                lastCapturedLocation.getLatitude(),
                                lastCapturedLocation.getLongitude(),
                                lastCapturedLocation.hasAccuracy() ? lastCapturedLocation.getAccuracy() : 35f,
                                lastCapturedLocation.getTime() > 0 ? lastCapturedLocation.getTime() : System.currentTimeMillis()
                        );
                        syncLocationToFirebaseIfNeeded(lastCapturedLocation, readyToLock);
                        if (readyToLock) {
                            lockStaticSosShareLocation();
                        }
                    }
                    Log.d(TAG, "Berhasil disiarkan ke server: " + firebaseKey);
                }

                @Override
                public void onError(Exception e) {
                    Log.e(TAG, "Gagal siarkan ke Firebase: " + e.getMessage());
                    if (!isEmergencyMode || activeEmergencyToken.get() != sessionToken || !currentSessionFirebaseKey.isEmpty()) {
                        return;
                    }
                    cloudDeliveredForSession = false;
                    cloudDeliveryStatusText = "Sinyal internet lemah — mencoba mengirim ulang otomatis ke warga...";
                    if (listener != null) {
                        listener.onCloudDeliveryStateChanged(false, cloudDeliveryStatusText);
                    }
                    scheduleBroadcastRetry(sessionToken);
                }
            });
        } catch (Exception e) {
            Log.e(TAG, "Error broadcast to Firebase: " + e.getMessage());
            scheduleBroadcastRetry(sessionToken);
        }
    }

    private void scheduleBroadcastRetry(final long sessionToken) {
        if (!isEmergencyMode || activeEmergencyToken.get() != sessionToken || !currentSessionFirebaseKey.isEmpty()) {
            return;
        }
        if (broadcastRetryRunnable != null) {
            handler.removeCallbacks(broadcastRetryRunnable);
        }
        broadcastRetryRunnable = () -> {
            if (isEmergencyMode && activeEmergencyToken.get() == sessionToken && currentSessionFirebaseKey.isEmpty()) {
                broadcastEmergencyToFirebase(sessionToken);
            }
        };
        handler.postDelayed(broadcastRetryRunnable, 2500L);
    }

    public void triggerImmediateCommunityPoll() {
        if (sessionManager == null || !sessionManager.isFirebaseDataEnabled()) return;
        OfflineResolveQueue.flushPendingQueue(this);
        if (!isEmergencyMode) {
            checkIncomingFirebaseEmergencies();
        }
    }

    private void startFirebaseCommunityPolling() {
        if (firebasePollingExecutor != null) {
            firebasePollingExecutor.shutdownNow();
        }
        policyCheckTicks.set(0);
        if (sessionManager != null) {
            FirebaseHelper.syncDeviceHeartbeat(
                    sessionManager.getOrCreateDeviceId(this),
                    FirebaseHelper.buildDeviceHeartbeatPayload(this, sessionManager),
                    (isBanned, banReason) -> applyDeviceBanStateFromServer(isBanned, banReason)
            );
        }
        firebasePollingExecutor = Executors.newSingleThreadScheduledExecutor();
        firebasePollingExecutor.scheduleWithFixedDelay(() -> {
            try {
                if (sessionManager != null) {
                    boolean emergencyOngoing = isEmergencyMode || isEmergencyTriggerPending;
                    if (emergencyOngoing || policyCheckTicks.incrementAndGet() >= 2) {
                        policyCheckTicks.set(0);
                        FirebaseHelper.fetchDeviceBanStatus(
                                sessionManager.getOrCreateDeviceId(EmergencyService.this),
                                new FirebaseHelper.DevicePolicyCallback() {
                                    @Override
                                    public void onPolicyChecked(boolean isBanned, String banReason) {
                                        applyDeviceBanStateFromServer(isBanned, banReason);
                                    }

                                    @Override
                                    public void onSosForceStopped(long sosStoppedAt, String stoppedByAdmin) {
                                        applyAdminForceStopSos(sosStoppedAt, stoppedByAdmin);
                                    }
                                }
                        );
                    }
                    if (isEmergencyMode && !currentSessionFirebaseKey.isEmpty()) {
                        FirebaseHelper.fetchEmergencyByKey(currentSessionFirebaseKey, new FirebaseHelper.FetchSingleCallback() {
                            @Override
                            public void onData(JSONObject item) {
                                if (item != null && "selesai".equalsIgnoreCase(item.optString("status", ""))) {
                                    String byAdmin = item.optString("resolvedByAdmin", "").trim();
                                    boolean byAdminFlag = item.optBoolean("stoppedByAdmin", false) || !byAdmin.isEmpty();
                                    long stoppedTs = item.optLong("resolvedAt", System.currentTimeMillis());
                                    if (byAdminFlag) {
                                        lastHandledAdminSosStopAt = Math.max(lastHandledAdminSosStopAt, stoppedTs);
                                        handler.post(() -> stopEmergencyInternal(true, byAdmin.isEmpty() ? "Admin" : byAdmin));
                                    } else {
                                        handler.post(() -> stopEmergencyInternal(false, ""));
                                    }
                                }
                            }

                            @Override
                            public void onError(Exception e) {}
                        });
                    }
                    if (sessionManager.isFirebaseDataEnabled()) {
                        OfflineResolveQueue.flushPendingQueue(EmergencyService.this);
                        if (isMonitoring && !isEmergencyMode && !sessionManager.isDeviceBanned()) {
                            checkIncomingFirebaseEmergencies();
                        }
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "Polling cycle error: " + t.getMessage());
            }
        }, 200L, 2500L, TimeUnit.MILLISECONDS);
    }

    public void notifyAdminForceStopFromUi(long sosStoppedAt, String stoppedByAdmin) {
        applyAdminForceStopSos(sosStoppedAt, stoppedByAdmin);
    }

    private void applyAdminForceStopSos(long sosStoppedAt, String stoppedByAdmin) {
        if (sosStoppedAt <= 0L) return;
        if (!isEmergencyMode && !isEmergencyTriggerPending) {
            if (sosStoppedAt > lastHandledAdminSosStopAt) {
                lastHandledAdminSosStopAt = sosStoppedAt;
            }
            return;
        }
        if (sosStoppedAt <= lastHandledAdminSosStopAt || sosStoppedAt <= baselineAdminSosStopAt) {
            return;
        }
        if (baselineAdminSosStopAt == 0L && emergencyStartTime > 0L && sosStoppedAt < (emergencyStartTime - 120_000L)) {
            lastHandledAdminSosStopAt = sosStoppedAt;
            return;
        }
        lastHandledAdminSosStopAt = sosStoppedAt;
        handler.post(() -> stopEmergencyInternal(true, stoppedByAdmin));
    }

    private void applyDeviceBanStateFromServer(boolean isBanned, String banReason) {
        if (sessionManager == null) return;
        boolean changed = (sessionManager.isDeviceBanned() != isBanned)
                || (isBanned && !java.util.Objects.equals(sessionManager.getDeviceBanReason(), banReason != null ? banReason : ""));
        sessionManager.setDeviceBanned(isBanned, banReason);
        if (isBanned) {
            if (isIncomingAlertActive) {
                handler.post(this::stopIncomingAlert);
            }
            if (isEmergencyMode) {
                handler.post(() -> stopEmergency());
            }
        }
        if (changed && listener != null) {
            listener.onDeviceBanStateChanged(isBanned, banReason);
        }
    }

    private void stopFirebaseCommunityPolling() {
        if (firebasePollingExecutor != null) {
            firebasePollingExecutor.shutdownNow();
            firebasePollingExecutor = null;
        }
        pollInFlight.set(false);
    }

    private void checkIncomingFirebaseEmergencies() {
        if (!pollInFlight.compareAndSet(false, true)) {
            return;
        }
        final String myRt = sessionManager.getUserRt();
        final String myRw = sessionManager.getUserRw();
        final String myRole = sessionManager.getUserRole();
        final String myUserId = sessionManager.getOrCreateDeviceId(EmergencyService.this);

        FirebaseHelper.fetchScopedActiveEmergencies(myRw, myRole, new FirebaseHelper.FetchCallback() {
            @Override
            public void onData(List<JSONObject> activeList) {
                try {
                    long now = System.currentTimeMillis();

                    Set<String> currentActiveIds = new HashSet<>();
                    for (JSONObject item : activeList) {
                        String id = item.optString("_id", "");
                        if (!id.isEmpty()) {
                            currentActiveIds.add(id);
                        }
                    }

                    // Cek apakah ada insiden aktif sebelumnya yang baru saja diselesaikan
                    boolean anyIncidentEnded = false;
                    synchronized (knownIncidentIds) {
                        for (String prevId : knownIncidentIds) {
                            if (!currentActiveIds.contains(prevId)) {
                                anyIncidentEnded = true;
                                break;
                            }
                        }
                    }

                    boolean hasActiveForMe = false;
                    boolean triggeredAlertInPoll = false;
                    for (JSONObject item : activeList) {
                        String incId = item.optString("_id", "");
                        if (incId.isEmpty()) continue;

                        String incUserId = item.optString("userId", "");
                        String incRt = FirebaseHelper.normalizeTwoDigitCode(item.optString("rt", "01"));
                        String incRw = FirebaseHelper.normalizeTwoDigitCode(item.optString("rw", "05"));
                        String incUserName = item.optString("userName", "Warga");
                        String incAddress = item.optString("userAddress", "");
                        String incCategory = item.optString("category", "Darurat Umum");
                        String incScope = item.optString("scope", "");
                        long incTs = item.optLong("timestamp", 0);
                        double incLat = item.optDouble("latitude", 0.0);
                        double incLon = item.optDouble("longitude", 0.0);
                        float incAcc = (float) item.optDouble("accuracy", 0.0);

                        // Validasi jangkauan cerdas: 1 RW yang sama untuk darurat lokal, atau 1 Desa untuk Kebakaran/Bencana
                        boolean allowedForMe = FirebaseHelper.isOfficialVillageRole(myRole)
                                || "desa".equalsIgnoreCase(incScope)
                                || FirebaseHelper.isVillageWideCategory(incCategory)
                                || FirebaseHelper.isSameRw(incRw, myRw);
                        if (!allowedForMe) {
                            continue;
                        }

                        // Sinkronkan ke database Linimasa lokal sesuai lingkup wilayah
                        repository.syncFirebaseEmergencyItem(item, myUserId, myRt, myRole);

                        // Tahan selisih jam antar-HP warga (hanya abaikan bila sudah > 6 jam basi)
                        boolean isWithinActiveWindow = incTs <= 0 || (now - incTs) < 21_600_000L;
                        if (!isEmergencyMode && isWithinActiveWindow && !incUserId.isEmpty() && !incUserId.equals(myUserId)) {
                            hasActiveForMe = true;
                            boolean alreadyHandledOnThisPhone = sessionManager.isIncidentAlertHandled(incId);
                            if (!triggeredAlertInPoll && !alreadyHandledOnThisPhone) {
                                triggeredAlertInPoll = true;
                                sessionManager.markIncidentAlertHandled(incId);
                                String areaBadge = incRt + "/RW " + incRw;
                                handler.post(() -> triggerIncomingCommunityAlert(
                                        incId, incUserName, areaBadge, incAddress, incCategory, incLat, incLon, incAcc));
                            } else if (isIncomingAlertActive && incId.equals(activeIncomingIncidentId)
                                    && (incLat != 0.0 || incLon != 0.0)) {
                                // Perbarui koordinat notifikasi & dialog otomatis begitu GPS pengirim makin tajam (±3-5 m)
                                boolean coordImproved = (activeIncomingLat == 0.0 && activeIncomingLon == 0.0)
                                        || Math.abs(incLat - activeIncomingLat) > 0.000008
                                        || Math.abs(incLon - activeIncomingLon) > 0.000008
                                        || (incAcc > 0f && activeIncomingAccuracy > 0f && incAcc + 0.8f < activeIncomingAccuracy);
                                if (coordImproved) {
                                    handler.post(() -> applyRefinedIncomingLocation(incId, incLat, incLon, incAcc));
                                }
                            }
                        }
                    }

                    // Jika darurat sudah selesai dari pengirim, hentikan sirine penerima otomatis & perbarui Linimasa
                    if (isIncomingAlertActive && !hasActiveForMe) {
                        handler.post(() -> stopIncomingAlert());
                    }
                    if (anyIncidentEnded || (isIncomingAlertActive && !hasActiveForMe)) {
                        FirebaseHelper.fetchScopedAllEmergencies(myRw, myRole, allList -> {
                            if (allList != null) {
                                for (JSONObject allItem : allList) {
                                    repository.syncFirebaseEmergencyItem(allItem, myUserId, myRt, myRole);
                                }
                            }
                        });
                    }

                    synchronized (knownIncidentIds) {
                        knownIncidentIds.clear();
                        knownIncidentIds.addAll(currentActiveIds);
                    }
                } finally {
                    pollInFlight.set(false);
                }
            }

            @Override
            public void onError(Exception e) {
                pollInFlight.set(false);
            }
        });
    }

    private boolean isRtMatching(String incRt, String myRt) {
        if (incRt == null || myRt == null) return false;
        String cleanInc = incRt.replaceAll("[^0-9]", "").trim();
        String cleanMy = myRt.replaceAll("[^0-9]", "").trim();
        if (!cleanInc.isEmpty() && !cleanMy.isEmpty()) {
            try {
                return Integer.parseInt(cleanInc) == Integer.parseInt(cleanMy);
            } catch (Exception ignored) {}
        }
        return incRt.trim().equalsIgnoreCase(myRt.trim());
    }

    private boolean isOfficialRole(String role) {
        return "rw".equalsIgnoreCase(role) || "satpam".equalsIgnoreCase(role) || "admin".equalsIgnoreCase(role);
    }

    private void triggerIncomingCommunityAlert(String incidentId, String userName, String rt, String address,
                                               String category, double lat, double lon, float accuracy) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            handler.post(() -> triggerIncomingCommunityAlert(incidentId, userName, rt, address, category, lat, lon, accuracy));
            return;
        }
        // Jangan pernah membunyikan alarm masuk jika pengguna sendiri sedang menjalankan SOS
        if (isEmergencyMode) return;
        if (isIncomingAlertActive && incidentId != null && !incidentId.isEmpty() && incidentId.equals(activeIncomingIncidentId)) {
            return;
        }

        Log.w(TAG, "MEMBUNYIKAN ALARM DARURAT WARGA RT: " + rt + " - " + userName);
        if (incidentId != null && !incidentId.isEmpty()) {
            sessionManager.markIncidentAlertHandled(incidentId);
        }
        isIncomingAlertActive = true;
        activeIncomingIncidentId = incidentId != null ? incidentId : "";
        activeIncomingUserName = userName != null ? userName : "Warga";
        activeIncomingRtRw = rt != null ? rt : "";
        activeIncomingAddress = address != null ? address : "";
        activeIncomingCategory = category != null ? category : "Darurat Umum";
        activeIncomingLat = lat;
        activeIncomingLon = lon;
        activeIncomingAccuracy = accuracy;

        String rtPart = (rt != null && !rt.isEmpty()) ? ("RT " + rt + " - ") : "";
        incomingAlertMessage = rtPart + activeIncomingUserName +
                ((address != null && !address.isEmpty()) ? (" (" + address + ")") : "") +
                ((category != null && !category.isEmpty()) ? (" • " + category) : "");

        if (listener != null) {
            listener.onIncomingAlertStateChanged(true, incomingAlertMessage);
            listener.onIncomingAlertDetails(
                    activeIncomingIncidentId,
                    activeIncomingUserName,
                    activeIncomingRtRw,
                    activeIncomingAddress,
                    activeIncomingCategory,
                    activeIncomingLat,
                    activeIncomingLon
            );
        }

        // 1. Bangunkan Layar Ponsel
        wakeUpScreen();

        // 2. Mainkan Getar + Sirine Tunggal (otomatis menyimpan & menaikkan STREAM_ALARM saja tanpa menyentuh STREAM_RING)
        startVibration();
        startSiren();

        // 3. Tampilkan Notifikasi Darurat Hening dengan Tombol Rute Peta & Matikan Sirine
        showIncomingEmergencyNotification(activeIncomingIncidentId, activeIncomingUserName, rt, address, category, lat, lon, accuracy);
    }

    private void applyRefinedIncomingLocation(String incidentId, double lat, double lon, float accuracy) {
        if (!isIncomingAlertActive || !incidentId.equals(activeIncomingIncidentId)) return;
        activeIncomingLat = lat;
        activeIncomingLon = lon;
        if (accuracy > 0f) {
            activeIncomingAccuracy = accuracy;
        }
        if (listener != null) {
            listener.onIncomingAlertLocationRefined(incidentId, lat, lon, activeIncomingAccuracy);
        }
        showIncomingEmergencyNotification(
                activeIncomingIncidentId,
                activeIncomingUserName,
                activeIncomingRtRw,
                activeIncomingAddress,
                activeIncomingCategory,
                activeIncomingLat,
                activeIncomingLon,
                activeIncomingAccuracy
        );
    }

    public void stopIncomingAlert() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            handler.post(this::stopIncomingAlert);
            return;
        }
        boolean wasActive = isIncomingAlertActive;
        if (!activeIncomingIncidentId.isEmpty()) {
            sessionManager.markIncidentAlertHandled(activeIncomingIncidentId);
        }
        isIncomingAlertActive = false;
        incomingAlertMessage = "";
        activeIncomingIncidentId = "";
        activeIncomingUserName = "";
        activeIncomingRtRw = "";
        activeIncomingAddress = "";
        activeIncomingCategory = "";
        activeIncomingLat = 0.0;
        activeIncomingLon = 0.0;
        activeIncomingAccuracy = 0f;

        if (!isEmergencyMode && (wasActive || isSirenRunning || toneGenerator != null)) {
            stopSiren();
            stopVibration();
        }
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager != null) {
            manager.cancel(9992);
        }
        if (listener != null) {
            listener.onIncomingAlertStateChanged(false, "");
        }
        Log.d(TAG, "Incoming community alert stopped.");
    }

    private void wakeUpScreen() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null) {
                @SuppressWarnings("deprecation")
                PowerManager.WakeLock wakeLock = pm.newWakeLock(
                        PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP | PowerManager.ON_AFTER_RELEASE,
                        "wargasiaga:incoming_sos"
                );
                wakeLock.acquire(15000);
            }
        } catch (Exception e) {
            Log.e(TAG, "Error wakeUpScreen: " + e.getMessage());
        }
    }

    private void showIncomingEmergencyNotification(String incidentId, String userName, String rt, String address,
                                                   String category, double lat, double lon, float accuracy) {
        try {
            Intent mainIntent = new Intent(this, MainActivity.class);
            mainIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP
                    | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            PendingIntent pi = PendingIntent.getActivity(this, 100, mainIntent, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

            Intent stopIntent = new Intent(this, EmergencyService.class);
            stopIntent.setAction("ACTION_STOP_INCOMING");
            PendingIntent stopPi;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                stopPi = PendingIntent.getForegroundService(this, 102, stopIntent, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            } else {
                stopPi = PendingIntent.getService(this, 102, stopIntent, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            }

            String rtSuffix = (rt != null && !rt.isEmpty()) ? (" (RT " + rt + ")") : "";
            String addressPart = (address != null && !address.isEmpty()) ? " di " + address : "";
            String headerPrefix = FirebaseHelper.isVillageWideCategory(category) ? "SIAGA DESA: " : "Darurat Warga: ";
            NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ALERT_ID)
                    .setContentTitle(headerPrefix + userName + rtSuffix)
                    .setContentText("Membutuhkan bantuan" + addressPart + " (" + category + ")")
                    .setSmallIcon(org.sosalerter.app.R.drawable.ic_sos)
                    .setLargeIcon(BitmapFactory.decodeResource(getResources(), org.sosalerter.app.R.drawable.ic_siwarna_logo))
                    .setPriority(NotificationCompat.PRIORITY_MAX)
                    .setCategory(Notification.CATEGORY_ALARM)
                    .setSilent(true)
                    .setOnlyAlertOnce(true)
                    .setContentIntent(pi)
                    .setFullScreenIntent(pi, true)
                    .setAutoCancel(true)
                    .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Matikan Sirine", stopPi);

            if ((lat != 0.0 && lon != 0.0) || (incidentId != null && !incidentId.isEmpty())) {
                Intent mapIntent = new Intent(this, EmergencyMapActivity.class);
                mapIntent.putExtra(EmergencyMapActivity.EXTRA_LAT, lat);
                mapIntent.putExtra(EmergencyMapActivity.EXTRA_LON, lon);
                mapIntent.putExtra(EmergencyMapActivity.EXTRA_ACCURACY, accuracy);
                mapIntent.putExtra(EmergencyMapActivity.EXTRA_FIREBASE_KEY, incidentId != null ? incidentId : "");
                mapIntent.putExtra(EmergencyMapActivity.EXTRA_TITLE, userName + rtSuffix);
                String sub = (category != null ? category : "Darurat Warga")
                        + ((address != null && !address.isEmpty()) ? (" • " + address) : "");
                mapIntent.putExtra(EmergencyMapActivity.EXTRA_SUBTITLE, sub);
                mapIntent.putExtra(EmergencyMapActivity.EXTRA_IS_SELF_PREVIEW, false);
                mapIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                PendingIntent mapPi = PendingIntent.getActivity(this, 103, mapIntent, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
                builder.addAction(android.R.drawable.ic_menu_directions, "Lihat Jalur", mapPi);
            }

            NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (manager != null) {
                manager.notify(9992, builder.build());
            }
        } catch (Exception e) {
            Log.e(TAG, "Error show incoming notif: " + e.getMessage());
        }
    }
}
