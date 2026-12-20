package org.sosalerter.app;

import android.Manifest;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.view.animation.OvershootInterpolator;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;
import org.sosalerter.app.util.DeviceLockHelper;
import org.sosalerter.app.util.FirebaseHelper;
import org.sosalerter.app.util.HighPrecisionLocationHelper;
import org.sosalerter.app.util.OfflineResolveQueue;
import org.sosalerter.app.util.SirenSynthesizer;
import org.sosalerter.app.widget.SiwarnaWidgetUpdater;
import android.widget.Spinner;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;
import androidx.core.widget.ImageViewCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.sosalerter.app.data.db.entity.Contact;
import org.sosalerter.app.data.repository.EmergencyRepository;
import org.sosalerter.app.service.EmergencyService;
import org.sosalerter.app.ui.ContactsAdapter;
import org.sosalerter.app.ui.HistoryAdapter;
import org.sosalerter.app.ui.MainViewModel;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;

import android.database.Cursor;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.location.LocationManager;
import android.net.Uri;
import android.os.PowerManager;
import android.provider.ContactsContract;
import android.provider.Settings;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends AppCompatActivity implements EmergencyService.ServiceListener {

    private static final int PERMISSIONS_REQUEST_CODE = 999;
    private static final int CONTACT_PICK_REQUEST_CODE = 888;
    private static final int DEVICE_LOCK_REQUEST_CODE = 777;
    private static final long SOS_HOLD_DURATION_MS = 1200L;

    private MainViewModel viewModel;
    private SessionManager sessionManager;

    // Service binding
    private EmergencyService emergencyService;
    private boolean isBound = false;

    // UI Panels & Floating Capsule Navigation
    private View panelSos;
    private View panelHistory;
    private View panelSettings;
    private View navTabSos, navTabHistory, navTabSettings, navTabAbout;
    private View flNavCircleSos, flNavCircleHistory, flNavCircleSettings, flNavCircleAbout;
    private ImageView ivNavIconSos, ivNavIconHistory, ivNavIconSettings, ivNavIconAbout;
    private TextView tvNavLabelSos, tvNavLabelHistory, tvNavLabelSettings, tvNavLabelAbout;
    private int selectedNavTabId = R.id.nav_sos;

    // SOS Panel UI
    private View btnPanicContainer;
    private ImageView ivSosGlow;
    private View panicRipple;
    private ImageView ivStatusIcon;
    private TextView tvUserProfileBadge;
    private TextView tvPanicTitle;
    private TextView tvPanicSubtitle;
    private TextView tvStatus, tvTimer;
    private ProgressBar panicProgress;
    private MaterialButton btnCancel, btnSafe;
    private View cardActiveTracking;
    private TextView tvActiveTitle;
    private MaterialButton btnViewIncomingTimeline;

    // Cloud, Jalur Alarm & Grid Kategori Kejadian UI elements
    private MaterialSwitch switchSmsBackup, switchCloudData;
    private TextView tvSmsSwitchStatus, tvCloudSwitchStatus;
    private TextView tvSelectedCategoryHint;
    private MaterialCardView cardCatGeneral, cardCatSecurity, cardCatMedical, cardCatFire, cardCatDisaster;
    private View flBadgeCatGeneral, flBadgeCatSecurity, flBadgeCatMedical, flBadgeCatFire, flBadgeCatDisaster;
    private ImageView ivIconCatGeneral, ivIconCatSecurity, ivIconCatMedical, ivIconCatFire, ivIconCatDisaster;
    private TextView tvLabelCatGeneral, tvLabelCatSecurity, tvLabelCatMedical, tvLabelCatFire, tvLabelCatDisaster;

    // SOS Panel Readiness UI elements
    private View rowGpsStatus;
    private MaterialButton btnPreviewMyMap;
    private android.location.Location lastDashboardLocation;
    private Runnable stopDashboardGpsTask;
    private TextView tvPrimaryContactDisplay;
    private View layoutPrimaryContactEdit;
    private EditText etPrimaryName, etPrimaryPhone;
    private MaterialButton btnEditPrimary, btnSavePrimary;
    private TextView tvGpsStatus, tvLastEmergency;
    private MaterialButton btnEditFullProfile;

    // History Panel UI
    private RecyclerView rvHistory;
    private HistoryAdapter historyAdapter;
    private TextView tvTimelineTitle, tvTimelineSubtitle, tvTimelineEmpty;
    private MaterialButton btnSyncTimeline;

    // Settings Panel UI
    private EditText etUserNameSetting, etMessageSetting, etSmsInterval;
    private MaterialSwitch cbPowerTriple, cbLongPress, cbVolumeCombo, cbShakeTrigger;
    private MaterialSwitch switchDeviceLock;
    private TextView tvDeviceLockStatus;
    private MaterialButton btnTestDeviceLock;
    private RadioGroup rgAlertVolume;
    private RadioGroup rgSirenType;
    private MaterialButton btnPreviewSiren;
    private MaterialSwitch cbSiren, cbFlashlight;
    private EditText etNewContactName, etNewContactPhone;
    private EditText etNewContactPriority;
    private MaterialButton btnAddContact, btnImportContact;
    private RecyclerView rvContacts;
    private ContactsAdapter contactsAdapter;

    // State
    private Contact currentPrimaryContact;
    private int editingContactId = -1;
    private boolean isEmergencyActive = false;
    private boolean isIncomingAlertActive = false;
    private String incomingAlertSummary = "";
    private String latestCloudDeliveryStatus = "";
    private String shownDialogIncidentId = "";
    private double latestIncomingLat = 0.0;
    private double latestIncomingLon = 0.0;
    private float latestIncomingAcc = 0f;
    private androidx.appcompat.app.AlertDialog activeIncomingAlertDialog;
    private androidx.appcompat.app.AlertDialog activeBanDialog;
    private String activeBanDialogReason = "";
    private androidx.appcompat.app.AlertDialog activeUpdateDialog;
    private String activeUpdateSignature = "";
    private int sessionDismissedUpdateCode = 0;
    private final Handler policyWatchHandler = new Handler(Looper.getMainLooper());
    private boolean isPolicyWatchRunning = false;
    private int policyWatchTickCount = 0;
    private final Runnable policyWatchRunnable = new Runnable() {
        @Override
        public void run() {
            if (!isPolicyWatchRunning || isFinishing() || isDestroyed() || sessionManager == null) {
                return;
            }
            policyWatchTickCount++;
            FirebaseHelper.fetchDeviceBanStatus(
                    sessionManager.getOrCreateDeviceId(MainActivity.this),
                    new FirebaseHelper.DevicePolicyCallback() {
                        @Override
                        public void onPolicyChecked(boolean isBanned, String banReason) {
                            if (isFinishing() || isDestroyed() || sessionManager == null) return;
                            boolean wasBanned = sessionManager.isDeviceBanned();
                            sessionManager.setDeviceBanned(isBanned, banReason);
                            if (isBanned) {
                                if (isBound && emergencyService != null) {
                                    emergencyService.syncServiceState();
                                }
                                showBannedDeviceDialog(banReason);
                            } else if (wasBanned || (activeBanDialog != null && activeBanDialog.isShowing())) {
                                dismissBannedDeviceDialog();
                                Toast.makeText(MainActivity.this, "Akses perangkat telah diaktifkan kembali oleh Admin.", Toast.LENGTH_SHORT).show();
                            }
                        }

                        @Override
                        public void onSosForceStopped(long sosStoppedAt, String stoppedByAdmin) {
                            if (isFinishing() || isDestroyed()) return;
                            if (isBound && emergencyService != null) {
                                emergencyService.notifyAdminForceStopFromUi(sosStoppedAt, stoppedByAdmin);
                            }
                        }
                    }
            );
            if (!sessionManager.isDeviceBanned() && (policyWatchTickCount % 2 == 0)) {
                checkAppUpdateNow(false);
            }
            policyWatchHandler.postDelayed(this, 3000L);
        }
    };
    private long lastSosClickTime = 0L;
    private long lastShortTapHintTime = 0L;
    private boolean isActivityResumed = false;
    private boolean isSosPressed = false;
    private boolean sosHoldTriggeredCurrentTouch = false;
    private boolean isSettingsSessionUnlocked = false;
    private boolean isAuthenticatingDeviceLock = false;
    private boolean suppressDeviceLockSwitchCallback = false;
    private Runnable pendingDeviceLockSuccessAction;
    private Runnable pendingDeviceLockCancelAction;
    private ValueAnimator sosHoldProgressAnimator;
    private ValueAnimator sosIdleBreathingAnimator;
    private ValueAnimator sosActivePulseAnimator;

    private View cardBatteryOptimization;
    private TextView tvBatteryStatus;
    private TextView tvActiveStats;

    private final ServiceConnection serviceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            EmergencyService.LocalBinder binder = (EmergencyService.LocalBinder) service;
            emergencyService = binder.getService();
            isBound = true;
            emergencyService.setListener(MainActivity.this);
            emergencyService.syncServiceState();
            if (sessionManager != null && sessionManager.isDeviceBanned()) {
                showBannedDeviceDialog(sessionManager.getDeviceBanReason());
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            isBound = false;
            emergencyService = null;
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        sessionManager = new SessionManager(this);
        viewModel = new ViewModelProvider(this).get(MainViewModel.class);

        // Bersihkan kontak '112' lama jika ada di database
        viewModel.deleteContactByPhone("112");

        // Bind Foreground Service
        Intent serviceIntent = new Intent(this, EmergencyService.class);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ContextCompat.startForegroundService(this, serviceIntent);
            } else {
                startService(serviceIntent);
            }
        } catch (Exception e) {
            try {
                startService(serviceIntent);
            } catch (Exception ignored) {}
        }
        bindService(serviceIntent, serviceConnection, Context.BIND_AUTO_CREATE);

        if (savedInstanceState != null) {
            selectedNavTabId = savedInstanceState.getInt("SELECTED_NAV_TAB", R.id.nav_sos);
        }

        initializeUI();
        setupNavigation();
        setupSosPanel();
        setupHistoryPanel();
        setupSettingsPanel();
        handleSosLaunchIntent(getIntent());
        checkEssentialRuntimePermissions();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt("SELECTED_NAV_TAB", selectedNavTabId);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleSosLaunchIntent(intent);
    }

    private void handleSosLaunchIntent(Intent intent) {
        if (intent != null && intent.getBooleanExtra("EXTRA_SHOW_SOS", false)) {
            if (selectedNavTabId != R.id.nav_sos) {
                selectNavTab(R.id.nav_sos, false);
            }
            if (isBound && emergencyService != null) {
                emergencyService.setListener(this);
            }
        }
    }

    private void initializeUI() {
        // Toolbar with 3-dots overflow menu
        com.google.android.material.appbar.MaterialToolbar toolbar = findViewById(R.id.toolbar);
        if (toolbar != null) {
            toolbar.inflateMenu(R.menu.main_top_menu);
            toolbar.setOnMenuItemClickListener(item -> {
                int id = item.getItemId();
                if (id == R.id.menu_sync_timeline) {
                    syncCloudTimeline(true);
                    return true;
                } else if (id == R.id.menu_test_cloud) {
                    testServerConnection();
                    return true;
                } else if (id == R.id.menu_setup_profil) {
                    startActivity(new Intent(this, SetupActivity.class));
                    return true;
                } else if (id == R.id.menu_admin_panel) {
                    startActivity(new Intent(this, AdminActivity.class));
                    return true;
                } else if (id == R.id.menu_about) {
                    Intent intent = new Intent(this, AboutActivity.class);
                    startActivity(intent);
                    return true;
                }
                return false;
            });
        }

        // Tab layouts & Floating Capsule Navigation
        panelSos = findViewById(R.id.panel_sos);
        panelHistory = findViewById(R.id.panel_history);
        panelSettings = findViewById(R.id.panel_settings);

        navTabSos = findViewById(R.id.nav_sos);
        navTabHistory = findViewById(R.id.nav_history);
        navTabSettings = findViewById(R.id.nav_settings);
        navTabAbout = findViewById(R.id.nav_about);

        flNavCircleSos = findViewById(R.id.flNavCircleSos);
        flNavCircleHistory = findViewById(R.id.flNavCircleHistory);
        flNavCircleSettings = findViewById(R.id.flNavCircleSettings);
        flNavCircleAbout = findViewById(R.id.flNavCircleAbout);

        ivNavIconSos = findViewById(R.id.ivNavIconSos);
        ivNavIconHistory = findViewById(R.id.ivNavIconHistory);
        ivNavIconSettings = findViewById(R.id.ivNavIconSettings);
        ivNavIconAbout = findViewById(R.id.ivNavIconAbout);

        tvNavLabelSos = findViewById(R.id.tvNavLabelSos);
        tvNavLabelHistory = findViewById(R.id.tvNavLabelHistory);
        tvNavLabelSettings = findViewById(R.id.tvNavLabelSettings);
        tvNavLabelAbout = findViewById(R.id.tvNavLabelAbout);

        // Category Grid Dashboard
        tvSelectedCategoryHint = findViewById(R.id.tvSelectedCategoryHint);
        cardCatGeneral = findViewById(R.id.cardCatGeneral);
        cardCatSecurity = findViewById(R.id.cardCatSecurity);
        cardCatMedical = findViewById(R.id.cardCatMedical);
        cardCatFire = findViewById(R.id.cardCatFire);
        cardCatDisaster = findViewById(R.id.cardCatDisaster);

        flBadgeCatGeneral = findViewById(R.id.flBadgeCatGeneral);
        flBadgeCatSecurity = findViewById(R.id.flBadgeCatSecurity);
        flBadgeCatMedical = findViewById(R.id.flBadgeCatMedical);
        flBadgeCatFire = findViewById(R.id.flBadgeCatFire);
        flBadgeCatDisaster = findViewById(R.id.flBadgeCatDisaster);

        ivIconCatGeneral = findViewById(R.id.ivIconCatGeneral);
        ivIconCatSecurity = findViewById(R.id.ivIconCatSecurity);
        ivIconCatMedical = findViewById(R.id.ivIconCatMedical);
        ivIconCatFire = findViewById(R.id.ivIconCatFire);
        ivIconCatDisaster = findViewById(R.id.ivIconCatDisaster);

        tvLabelCatGeneral = findViewById(R.id.tvLabelCatGeneral);
        tvLabelCatSecurity = findViewById(R.id.tvLabelCatSecurity);
        tvLabelCatMedical = findViewById(R.id.tvLabelCatMedical);
        tvLabelCatFire = findViewById(R.id.tvLabelCatFire);
        tvLabelCatDisaster = findViewById(R.id.tvLabelCatDisaster);

        // SOS tab UI
        btnPanicContainer = findViewById(R.id.btnPanicContainer);
        ivSosGlow = findViewById(R.id.ivSosGlow);
        panicRipple = findViewById(R.id.panic_ripple);
        ivStatusIcon = findViewById(R.id.ivStatusIcon);
        tvUserProfileBadge = findViewById(R.id.tvUserProfileBadge);
        tvPanicTitle = findViewById(R.id.tvPanicTitle);
        tvPanicSubtitle = findViewById(R.id.tvPanicSubtitle);
        tvStatus = findViewById(R.id.tvStatus);
        tvTimer = findViewById(R.id.tvTimer);
        panicProgress = findViewById(R.id.panic_progress);
        btnCancel = findViewById(R.id.btnCancel);
        btnSafe = findViewById(R.id.btnSafe);
        cardActiveTracking = findViewById(R.id.cardActiveTracking);
        tvActiveTitle = findViewById(R.id.tvActiveTitle);
        tvActiveStats = findViewById(R.id.tvActiveStats);
        btnViewIncomingTimeline = findViewById(R.id.btnViewIncomingTimeline);

        cardBatteryOptimization = findViewById(R.id.cardBatteryOptimization);
        tvBatteryStatus = findViewById(R.id.tvBatteryStatus);

        // Readiness card UI elements
        rowGpsStatus = findViewById(R.id.rowGpsStatus);
        btnPreviewMyMap = findViewById(R.id.btnPreviewMyMap);
        tvPrimaryContactDisplay = findViewById(R.id.tvPrimaryContactDisplay);
        layoutPrimaryContactEdit = findViewById(R.id.layoutPrimaryContactEdit);
        etPrimaryName = findViewById(R.id.etPrimaryName);
        etPrimaryPhone = findViewById(R.id.etPrimaryPhone);
        btnEditPrimary = findViewById(R.id.btnEditPrimary);
        btnSavePrimary = findViewById(R.id.btnSavePrimary);
        tvGpsStatus = findViewById(R.id.tvGpsStatus);
        tvLastEmergency = findViewById(R.id.tvLastEmergency);
        btnEditFullProfile = findViewById(R.id.btnEditFullProfile);

        // History tab UI
        rvHistory = findViewById(R.id.rvHistory);
        tvTimelineTitle = findViewById(R.id.tvTimelineTitle);
        tvTimelineSubtitle = findViewById(R.id.tvTimelineSubtitle);
        tvTimelineEmpty = findViewById(R.id.tvTimelineEmpty);
        btnSyncTimeline = findViewById(R.id.btnSyncTimeline);

        // Settings tab UI - Jalur Alarm Switches
        switchSmsBackup = findViewById(R.id.switchSmsBackup);
        switchCloudData = findViewById(R.id.switchCloudData);
        tvSmsSwitchStatus = findViewById(R.id.tvSmsSwitchStatus);
        tvCloudSwitchStatus = findViewById(R.id.tvCloudSwitchStatus);

        etUserNameSetting = findViewById(R.id.etUserNameSetting);
        etMessageSetting = findViewById(R.id.etMessageSetting);
        etSmsInterval = findViewById(R.id.etSmsInterval);

        cbPowerTriple = findViewById(R.id.cbPowerTriple);
        cbLongPress = findViewById(R.id.cbLongPress);
        cbVolumeCombo = findViewById(R.id.cbVolumeCombo);
        cbShakeTrigger = findViewById(R.id.cbShakeTrigger);

        switchDeviceLock = findViewById(R.id.switchDeviceLock);
        tvDeviceLockStatus = findViewById(R.id.tvDeviceLockStatus);
        btnTestDeviceLock = findViewById(R.id.btnTestDeviceLock);

        rgAlertVolume = findViewById(R.id.rgAlertVolume);
        rgSirenType = findViewById(R.id.rgSirenType);
        btnPreviewSiren = findViewById(R.id.btnPreviewSiren);
        cbSiren = findViewById(R.id.cbSiren);
        cbFlashlight = findViewById(R.id.cbFlashlight);

        etNewContactName = findViewById(R.id.etNewContactName);
        etNewContactPhone = findViewById(R.id.etNewContactPhone);
        etNewContactPriority = findViewById(R.id.etNewContactPriority);
        btnAddContact = findViewById(R.id.btnAddContact);
        btnImportContact = findViewById(R.id.btnImportContact);
        rvContacts = findViewById(R.id.rvContacts);
    }

    // TAB NAVIGATION (FLOATING CAPSULE BAR)
    private void setupNavigation() {
        View.OnClickListener navClickListener = v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            int id = v.getId();
            if (id == R.id.nav_about) {
                if (flNavCircleAbout != null) {
                    flNavCircleAbout.animate().cancel();
                    flNavCircleAbout.setScaleX(0.88f);
                    flNavCircleAbout.setScaleY(0.88f);
                    flNavCircleAbout.animate()
                            .scaleX(1f)
                            .scaleY(1f)
                            .setDuration(180)
                            .setInterpolator(new OvershootInterpolator(1.2f))
                            .start();
                }
                startActivity(new Intent(MainActivity.this, AboutActivity.class));
                return;
            }
            if (id != selectedNavTabId) {
                selectNavTab(id, true);
            } else if (id == R.id.nav_sos) {
                if (flNavCircleSos != null) {
                    flNavCircleSos.animate().cancel();
                    flNavCircleSos.setScaleX(0.86f);
                    flNavCircleSos.setScaleY(0.86f);
                    flNavCircleSos.animate()
                            .scaleX(1f)
                            .scaleY(1f)
                            .setDuration(220)
                            .setInterpolator(new OvershootInterpolator(1.25f))
                            .start();
                }
                playSosButtonSpringPop();
            } else if (id == R.id.nav_history) {
                syncCloudTimeline(false);
            }
        };

        if (navTabSos != null) navTabSos.setOnClickListener(navClickListener);
        if (navTabHistory != null) navTabHistory.setOnClickListener(navClickListener);
        if (navTabSettings != null) navTabSettings.setOnClickListener(navClickListener);
        if (navTabAbout != null) navTabAbout.setOnClickListener(navClickListener);

        selectNavTab(selectedNavTabId, false);
    }

    private void selectNavTab(int tabId, boolean animate) {
        if (tabId == R.id.nav_about) {
            startActivity(new Intent(MainActivity.this, AboutActivity.class));
            return;
        }
        if (tabId != R.id.nav_sos && tabId != R.id.nav_history && tabId != R.id.nav_settings) {
            tabId = R.id.nav_sos;
        }
        selectedNavTabId = tabId;

        if (panelSos != null) panelSos.setVisibility(tabId == R.id.nav_sos ? View.VISIBLE : View.GONE);
        if (panelHistory != null) panelHistory.setVisibility(tabId == R.id.nav_history ? View.VISIBLE : View.GONE);
        if (panelSettings != null) panelSettings.setVisibility(tabId == R.id.nav_settings ? View.VISIBLE : View.GONE);

        applyNavItemState(flNavCircleSos, ivNavIconSos, tvNavLabelSos, tabId == R.id.nav_sos, animate);
        applyNavItemState(flNavCircleHistory, ivNavIconHistory, tvNavLabelHistory, tabId == R.id.nav_history, animate);
        applyNavItemState(flNavCircleSettings, ivNavIconSettings, tvNavLabelSettings, tabId == R.id.nav_settings, animate);
        applyNavItemState(flNavCircleAbout, ivNavIconAbout, tvNavLabelAbout, false, false);

        if (tabId == R.id.nav_sos) {
            if (animate) {
                playSosButtonSpringPop();
            } else {
                syncSosButtonAmbientAnimation();
            }
        } else {
            stopSosIdleBreathing();
        }

        if (tabId == R.id.nav_history) {
            syncCloudTimeline(false);
        }
    }

    private void applyNavItemState(View circleView, ImageView iconView,
                                   TextView labelView, boolean isSelected, boolean animate) {
        if (circleView == null || iconView == null || labelView == null) return;

        int colorOnPrimaryContainer = MaterialColors.getColor(
                circleView, com.google.android.material.R.attr.colorOnPrimaryContainer,
                ContextCompat.getColor(this, R.color.m3_on_primary_container));
        int colorOnSurface = MaterialColors.getColor(
                circleView, com.google.android.material.R.attr.colorOnSurface,
                ContextCompat.getColor(this, R.color.m3_on_surface));
        int colorOnSurfaceVariant = MaterialColors.getColor(
                circleView, com.google.android.material.R.attr.colorOnSurfaceVariant,
                ContextCompat.getColor(this, R.color.m3_on_surface_variant));

        float density = getResources().getDisplayMetrics().density;
        float activeTranslationY = -15f * density;
        float targetTranslationY = isSelected ? activeTranslationY : 0f;
        float targetElevation = isSelected ? (3f * density) : 0f;

        if (isSelected) {
            circleView.setBackgroundResource(R.drawable.bg_nav_active_circle);
        } else {
            circleView.setBackground(null);
        }
        circleView.setElevation(targetElevation);

        ImageViewCompat.setImageTintList(iconView,
                ColorStateList.valueOf(isSelected ? colorOnPrimaryContainer : colorOnSurfaceVariant));
        labelView.setTextColor(isSelected ? colorOnSurface : colorOnSurfaceVariant);
        labelView.setTypeface(null, isSelected ? Typeface.BOLD : Typeface.NORMAL);

        circleView.animate().cancel();

        if (animate) {
            if (isSelected) {
                circleView.setScaleX(0.88f);
                circleView.setScaleY(0.88f);
                circleView.animate()
                        .translationY(targetTranslationY)
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(200)
                        .setInterpolator(new OvershootInterpolator(1.12f))
                        .start();
            } else {
                circleView.animate()
                        .translationY(0f)
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(180)
                        .setInterpolator(new DecelerateInterpolator())
                        .start();
            }
        } else {
            circleView.setTranslationY(targetTranslationY);
            circleView.setScaleX(1f);
            circleView.setScaleY(1f);
        }
    }

    // SOS BUTTON WORKFLOW
    private void setupSosPanel() {
        attachSosButtonTouchAnimation();

        // Tap handler: bila mode tahan aktif (bawaan), ketukan singkat hanya menampilkan pengingat
        btnPanicContainer.setOnClickListener(v -> {
            if (isEmergencyActive || sosHoldTriggeredCurrentTouch) return;

            if (sessionManager.isTriggerLongPress()) {
                long now = System.currentTimeMillis();
                if (now - lastShortTapHintTime > 1800L) {
                    lastShortTapHintTime = now;
                    Toast.makeText(this, "Tekan dan tahan tombol SOS (1,2 detik) agar tidak terpencet tidak sengaja", Toast.LENGTH_SHORT).show();
                }
                return;
            }

            long now = System.currentTimeMillis();
            if (now - lastSosClickTime < 600L) return;
            lastSosClickTime = now;

            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            triggerSosWithOptionalDeviceLock("Tombol SOS");
        });

        // Cancel Active countdown (langsung tanpa verifikasi kunci layar, aman meski service belum selesai bind)
        btnCancel.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            if (isBound && emergencyService != null) {
                emergencyService.stopEmergency();
            } else {
                sendServiceActionDirect("ACTION_STOP_SOS", null);
            }
            Toast.makeText(this, "Pengiriman SOS dibatalkan", Toast.LENGTH_SHORT).show();
        });

        // Resolve Safe button (langsung tanpa verifikasi kunci layar, aman meski service belum selesai bind)
        btnSafe.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            if (isBound && emergencyService != null) {
                if (isEmergencyActive) {
                    emergencyService.stopEmergency();
                    Toast.makeText(this, "Status darurat selesai. Sirine dimatikan.", Toast.LENGTH_SHORT).show();
                } else if (isIncomingAlertActive) {
                    emergencyService.stopIncomingAlert();
                    Toast.makeText(this, "Sirine peringatan warga dimatikan", Toast.LENGTH_SHORT).show();
                } else {
                    emergencyService.stopEmergency();
                }
            } else {
                sendServiceActionDirect(isIncomingAlertActive ? "ACTION_STOP_INCOMING" : "ACTION_STOP_SOS", null);
                Toast.makeText(this, "Status darurat selesai. Sirine dimatikan.", Toast.LENGTH_SHORT).show();
            }
        });

        if (btnViewIncomingTimeline != null) {
            btnViewIncomingTimeline.setOnClickListener(v -> selectNavTab(R.id.nav_history, true));
        }

        if (tvUserProfileBadge != null) {
            tvUserProfileBadge.setOnClickListener(v -> startActivity(new Intent(this, SetupActivity.class)));
        }

        // Klik Status GPS untuk memperbaiki izin atau mengaktifkan GPS perangkat
        if (rowGpsStatus != null) {
            rowGpsStatus.setOnClickListener(v -> handleGpsStatusClick());
        } else if (tvGpsStatus != null) {
            tvGpsStatus.setOnClickListener(v -> handleGpsStatusClick());
        }
        if (btnPreviewMyMap != null) {
            btnPreviewMyMap.setOnClickListener(v -> openSelfMapPreview());
        }

        // Edit Primary Contact
        btnEditPrimary.setOnClickListener(v -> {
            if (layoutPrimaryContactEdit.getVisibility() == View.GONE) {
                layoutPrimaryContactEdit.setVisibility(View.VISIBLE);
                btnSavePrimary.setVisibility(View.VISIBLE);
                btnEditPrimary.setText("Batal");
                if (currentPrimaryContact != null) {
                    etPrimaryName.setText(currentPrimaryContact.getName());
                    etPrimaryPhone.setText(currentPrimaryContact.getPhoneNumber());
                } else {
                    etPrimaryName.setText("");
                    etPrimaryPhone.setText("");
                }
            } else {
                layoutPrimaryContactEdit.setVisibility(View.GONE);
                btnSavePrimary.setVisibility(View.GONE);
                btnEditPrimary.setText("Ubah");
            }
        });

        // Save Primary Contact
        btnSavePrimary.setOnClickListener(v -> {
            String name = etPrimaryName.getText().toString().trim();
            String phone = etPrimaryPhone.getText().toString().trim();

            if (name.isEmpty() || phone.isEmpty()) {
                Toast.makeText(this, "Mohon isi nama dan nomor HP kontak", Toast.LENGTH_SHORT).show();
                return;
            }
            if (phone.contains("112") || phone.length() < 5) {
                Toast.makeText(this, "Gunakan nomor HP keluarga/pengurus RT (minimal 5 digit), bukan 112", Toast.LENGTH_LONG).show();
                return;
            }

            if (currentPrimaryContact != null) {
                currentPrimaryContact.setName(name);
                currentPrimaryContact.setPhoneNumber(phone);
                viewModel.updateContact(currentPrimaryContact);
                Toast.makeText(this, "Kontak keluarga diperbarui", Toast.LENGTH_SHORT).show();
            } else {
                Contact newPrimary = new Contact(name, phone, 1);
                viewModel.insertContact(newPrimary);
                Toast.makeText(this, "Kontak keluarga disimpan", Toast.LENGTH_SHORT).show();
            }

            layoutPrimaryContactEdit.setVisibility(View.GONE);
            btnSavePrimary.setVisibility(View.GONE);
            btnEditPrimary.setText("Ubah");
        });

        // Observe latest session for timestamp
        viewModel.getLatestSession().observe(this, session -> {
            if (session != null) {
                String time = new SimpleDateFormat("dd MMM yyyy, HH:mm", new Locale("id", "ID")).format(new Date(session.getStartTime()));
                String label = session.isIncoming() && session.getSenderName() != null && !session.getSenderName().isEmpty()
                        ? session.getSenderName()
                        : "Laporan Anda";
                tvLastEmergency.setText(time + " • " + label);
            } else {
                tvLastEmergency.setText("Belum pernah ada laporan");
            }
        });

        // Mode, Category & Profile badge
        updateModeDisplayUi();
        updateUserProfileBadge();
        updateAdminShortcutUi();
        updatePanicSubtitleIdle();
        setupCategorySelector();
    }

    private void updateUserProfileBadge() {
        if (tvUserProfileBadge == null) return;
        String name = sessionManager.getUserName();
        if (name == null || name.trim().isEmpty()) name = "Warga";
        String rt = sessionManager.getUserRt();
        String rw = sessionManager.getUserRw();
        tvUserProfileBadge.setText(name + " • RT " + rt + "/RW " + rw);
    }

    private void updateAdminShortcutUi() {
        TextView tvSub = findViewById(R.id.tvAdminPanelSubtitle);
        if (tvSub == null || sessionManager == null) return;
        if (sessionManager.isAdminLoggedIn()) {
            String em = sessionManager.getAdminEmail();
            tvSub.setText("Masuk sebagai " + (em.isEmpty() ? "Admin" : em) + " • Ketuk untuk buka kontrol");
        } else {
            tvSub.setText("Masuk admin langsung di aplikasi (kelola warga & hentikan SOS)");
        }
    }

    private void updatePanicSubtitleIdle() {
        if (tvPanicSubtitle == null || isEmergencyActive) return;
        tvPanicSubtitle.setText(sessionManager.isTriggerLongPress()
                ? "Tahan untuk bantuan"
                : "Tekan untuk bantuan");
    }

    private void testServerConnection() {
        Toast.makeText(this, "Memeriksa koneksi server...", Toast.LENGTH_SHORT).show();
        FirebaseHelper.testCloudConnection((ok, ms, msg) -> {
            if (ok) {
                Toast.makeText(this, "Server terhubung normal (" + ms + " ms)", Toast.LENGTH_LONG).show();
            } else {
                Toast.makeText(this, "Koneksi server bermasalah: " + msg, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void setupCategorySelector() {
        View.OnClickListener catClickListener = v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            int id = v.getId();
            String chosen = "Darurat Umum";
            if (id == R.id.cardCatSecurity) chosen = "Keamanan & Kriminal";
            else if (id == R.id.cardCatMedical) chosen = "Darurat Medis / Sakit";
            else if (id == R.id.cardCatFire) chosen = "Kebakaran";
            else if (id == R.id.cardCatDisaster) chosen = "Gempa Bumi & Tsunami";

            sessionManager.setEmergencyCategory(chosen);
            updateCategoryGridSelection(chosen, v);
            SiwarnaWidgetUpdater.updateAllWidgets(this);
        };

        if (cardCatGeneral != null) cardCatGeneral.setOnClickListener(catClickListener);
        if (cardCatSecurity != null) cardCatSecurity.setOnClickListener(catClickListener);
        if (cardCatMedical != null) cardCatMedical.setOnClickListener(catClickListener);
        if (cardCatFire != null) cardCatFire.setOnClickListener(catClickListener);
        if (cardCatDisaster != null) cardCatDisaster.setOnClickListener(catClickListener);

        updateCategoryGridSelection(sessionManager.getEmergencyCategory(), null);
    }

    private void updateCategoryGridSelection(String selectedCategory, View bouncedTile) {
        if (selectedCategory == null || selectedCategory.isEmpty()) {
            selectedCategory = "Darurat Umum";
        } else if ("Bencana Alam / Banjir".equals(selectedCategory)) {
            selectedCategory = "Gempa Bumi & Tsunami";
        }

        boolean selGeneral = "Darurat Umum".equals(selectedCategory)
                || (!"Keamanan & Kriminal".equals(selectedCategory)
                && !"Darurat Medis / Sakit".equals(selectedCategory)
                && !"Kebakaran".equals(selectedCategory)
                && !"Gempa Bumi & Tsunami".equals(selectedCategory));
        boolean selSecurity = "Keamanan & Kriminal".equals(selectedCategory);
        boolean selMedical = "Darurat Medis / Sakit".equals(selectedCategory);
        boolean selFire = "Kebakaran".equals(selectedCategory);
        boolean selDisaster = "Gempa Bumi & Tsunami".equals(selectedCategory);

        int colGeneral = ContextCompat.getColor(this, R.color.cat_general);
        int colSecurity = ContextCompat.getColor(this, R.color.cat_security);
        int colMedical = ContextCompat.getColor(this, R.color.cat_medical);
        int colFire = ContextCompat.getColor(this, R.color.cat_fire);
        int colDisaster = ContextCompat.getColor(this, R.color.cat_disaster);

        applyCategoryTileStyle(cardCatGeneral, flBadgeCatGeneral, ivIconCatGeneral, tvLabelCatGeneral, colGeneral, 0xFFDC2626, selGeneral);
        applyCategoryTileStyle(cardCatSecurity, flBadgeCatSecurity, ivIconCatSecurity, tvLabelCatSecurity, colSecurity, 0xFF2563EB, selSecurity);
        applyCategoryTileStyle(cardCatMedical, flBadgeCatMedical, ivIconCatMedical, tvLabelCatMedical, colMedical, 0xFF059669, selMedical);
        applyCategoryTileStyle(cardCatFire, flBadgeCatFire, ivIconCatFire, tvLabelCatFire, colFire, 0xFFEA580C, selFire);
        applyCategoryTileStyle(cardCatDisaster, flBadgeCatDisaster, ivIconCatDisaster, tvLabelCatDisaster, colDisaster, 0xFF0284C7, selDisaster);

        if (tvSelectedCategoryHint != null) {
            tvSelectedCategoryHint.setText(selectedCategory);
            int activeHintColor = colGeneral;
            if (selSecurity) activeHintColor = colSecurity;
            else if (selMedical) activeHintColor = colMedical;
            else if (selFire) activeHintColor = colFire;
            else if (selDisaster) activeHintColor = colDisaster;
            tvSelectedCategoryHint.setTextColor(activeHintColor);
        }

        if (bouncedTile != null) {
            bouncedTile.animate().cancel();
            bouncedTile.setScaleX(0.92f);
            bouncedTile.setScaleY(0.92f);
            bouncedTile.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(180)
                    .setInterpolator(new OvershootInterpolator(1.3f))
                    .start();
        }
    }

    private void applyCategoryTileStyle(MaterialCardView card, View badgeView, ImageView iconView,
                                        TextView labelView, int accentColor, int solidBadgeFill,
                                        boolean isSelected) {
        if (card == null || badgeView == null || iconView == null || labelView == null) return;

        boolean isNight = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        float density = getResources().getDisplayMetrics().density;

        int surfaceContainer = MaterialColors.getColor(
                card, com.google.android.material.R.attr.colorSurfaceContainer,
                ContextCompat.getColor(this, R.color.card_bg));
        int outlineVariant = MaterialColors.getColor(
                card, com.google.android.material.R.attr.colorOutlineVariant,
                ContextCompat.getColor(this, R.color.m3_outline_variant));
        int onSurface = MaterialColors.getColor(
                card, com.google.android.material.R.attr.colorOnSurface,
                ContextCompat.getColor(this, R.color.m3_on_surface));
        int onSurfaceVariant = MaterialColors.getColor(
                card, com.google.android.material.R.attr.colorOnSurfaceVariant,
                ContextCompat.getColor(this, R.color.m3_on_surface_variant));

        if (isSelected) {
            int tintedCardBg = ColorUtils.compositeColors(
                    ColorUtils.setAlphaComponent(accentColor, isNight ? 52 : 32),
                    surfaceContainer);
            card.setCardBackgroundColor(tintedCardBg);
            card.setStrokeWidth(Math.max(2, Math.round(2f * density)));
            card.setStrokeColor(accentColor);

            ViewCompat.setBackgroundTintList(badgeView, ColorStateList.valueOf(solidBadgeFill));
            ImageViewCompat.setImageTintList(iconView, ColorStateList.valueOf(0xFFFFFFFF));
            labelView.setTextColor(onSurface);
            labelView.setTypeface(null, Typeface.BOLD);
        } else {
            card.setCardBackgroundColor(surfaceContainer);
            card.setStrokeWidth(Math.max(1, Math.round(1f * density)));
            card.setStrokeColor(outlineVariant);

            int softBadgeBg = ColorUtils.setAlphaComponent(accentColor, isNight ? 42 : 28);
            ViewCompat.setBackgroundTintList(badgeView, ColorStateList.valueOf(softBadgeBg));
            ImageViewCompat.setImageTintList(iconView, ColorStateList.valueOf(accentColor));
            labelView.setTextColor(onSurfaceVariant);
            labelView.setTypeface(null, Typeface.NORMAL);
        }
    }

    private void updateModeDisplayUi() {
        boolean fb = sessionManager.isFirebaseDataEnabled();
        boolean sms = sessionManager.isSmsBackupEnabled();
        if (tvSmsSwitchStatus != null) {
            tvSmsSwitchStatus.setText(sms
                    ? "Aktif. Mengirim SMS ke kontak keluarga (menggunakan pulsa SIM)."
                    : "Nonaktif. Peringatan dikirim melalui koneksi internet.");
        }
        if (tvCloudSwitchStatus != null) {
            tvCloudSwitchStatus.setText(fb
                    ? "Aktif. Terhubung langsung dengan jaringan warga Desa Sawarna."
                    : "Nonaktif. Peringatan melalui jaringan internet dimatikan.");
        }
    }

    // COMMUNITY EMERGENCY HISTORY TIMELINE
    private void setupHistoryPanel() {
        rvHistory.setLayoutManager(new LinearLayoutManager(this));
        
        // Pass repository to adapter so it can run details loading
        EmergencyRepository repo = new EmergencyRepository(this);
        historyAdapter = new HistoryAdapter(repo);
        rvHistory.setAdapter(historyAdapter);

        if (tvTimelineTitle != null) {
            String rwDisp = FirebaseHelper.normalizeTwoDigitCode(sessionManager.getUserRw());
            tvTimelineTitle.setText("Linimasa • RW " + rwDisp + " & Siaga Desa");
        }

        if (btnSyncTimeline != null) {
            btnSyncTimeline.setOnClickListener(v -> syncCloudTimeline(true));
        }

        // Observe emergency logs
        viewModel.getAllSessions().observe(this, sessions -> {
            if (sessions != null) {
                historyAdapter.setSessions(sessions);
                if (tvTimelineEmpty != null) {
                    tvTimelineEmpty.setVisibility(sessions.isEmpty() ? View.VISIBLE : View.GONE);
                }
            }
        });

        // Sinkronisasi otomatis saat pertama kali dibuka
        syncCloudTimeline(false);
    }

    public void syncCloudTimeline(boolean showToast) {
        if (sessionManager == null || !sessionManager.isFirebaseDataEnabled()) return;

        String myRt = sessionManager.getUserRt();
        String myRw = sessionManager.getUserRw();
        String myRole = sessionManager.getUserRole();
        String myUserId = sessionManager.getOrCreateDeviceId(this);

        if (showToast) {
            Toast.makeText(this, "Menyegarkan linimasa wilayah RW " + FirebaseHelper.normalizeTwoDigitCode(myRw) + "...", Toast.LENGTH_SHORT).show();
        }

        OfflineResolveQueue.flushPendingQueue(this);

        FirebaseHelper.fetchScopedAllEmergencies(myRw, myRole, new FirebaseHelper.FetchAllCallback() {
            @Override
            public void onData(java.util.List<org.json.JSONObject> allList) {
                if (allList == null) return;
                EmergencyRepository repo = new EmergencyRepository(MainActivity.this);
                for (org.json.JSONObject item : allList) {
                    repo.syncFirebaseEmergencyItem(item, myUserId, myRt, myRole);
                }
                if (showToast) {
                    Toast.makeText(MainActivity.this, "Linimasa diperbarui (" + allList.size() + " laporan)", Toast.LENGTH_SHORT).show();
                }
            }

            @Override
            public void onError(Exception e) {
                if (showToast) {
                    Toast.makeText(MainActivity.this, "Gagal menyegarkan linimasa: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                }
            }
        });
    }

    // CONFIGURATION PANEL SETUP
    private void setupSettingsPanel() {
        // Pengaturan Bebas SMS Cadangan (Bebas diatur user kapan saja)
        if (switchSmsBackup != null) {
            switchSmsBackup.setChecked(sessionManager.isSmsBackupEnabled());
            switchSmsBackup.setOnCheckedChangeListener((buttonView, isChecked) -> {
                if (isChecked) {
                    if (!getPackageManager().hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) {
                        switchSmsBackup.setChecked(false);
                        sessionManager.setSmsBackupEnabled(false);
                        Toast.makeText(this, "Perangkat ini tidak memiliki fitur SMS seluler.", Toast.LENGTH_LONG).show();
                        return;
                    }
                    sessionManager.setSmsBackupEnabled(true);
                    Toast.makeText(this, "Pintasan SMS Keluarga Diaktifkan (aman tanpa izin SMS latar belakang)", Toast.LENGTH_LONG).show();
                } else {
                    sessionManager.setSmsBackupEnabled(false);
                    Toast.makeText(this, "Pintasan SMS Keluarga Dinonaktifkan", Toast.LENGTH_SHORT).show();
                }
                updateModeDisplayUi();
                syncServiceSettings();
            });
        }

        // Pengaturan Siaga Server Global
        if (switchCloudData != null) {
            switchCloudData.setChecked(sessionManager.isFirebaseDataEnabled());
            switchCloudData.setOnCheckedChangeListener((buttonView, isChecked) -> {
                sessionManager.setFirebaseDataEnabled(isChecked);
                if (isChecked) {
                    Toast.makeText(this, "Siaga Server Global Diaktifkan", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, "Siaga Server Global Dinonaktifkan", Toast.LENGTH_SHORT).show();
                }
                updateModeDisplayUi();
                syncServiceSettings();
            });
        }

        // Profile fields
        if (etUserNameSetting != null) {
            etUserNameSetting.setText(sessionManager.getUserName());
            etUserNameSetting.addTextChangedListener(new SimpleTextWatcher() {
                @Override
                public void afterTextChanged(Editable s) {
                    sessionManager.saveUserName(s.toString().trim());
                }
            });
        }

        if (etMessageSetting != null) {
            etMessageSetting.setText(sessionManager.getCustomMessage());
            etMessageSetting.addTextChangedListener(new SimpleTextWatcher() {
                @Override
                public void afterTextChanged(Editable s) {
                    sessionManager.saveCustomMessage(s.toString().trim());
                }
            });
        }

        if (etSmsInterval != null) {
            etSmsInterval.setText(String.valueOf(sessionManager.getSmsIntervalSeconds()));
            etSmsInterval.addTextChangedListener(new SimpleTextWatcher() {
                @Override
                public void afterTextChanged(Editable s) {
                    try {
                        int val = Integer.parseInt(s.toString().trim());
                        if (val > 5) {
                            sessionManager.saveSmsIntervalSeconds(val);
                        }
                    } catch (NumberFormatException ignored) {}
                }
            });
        }

        // Activation Checkboxes
        if (cbPowerTriple != null) {
            cbPowerTriple.setChecked(sessionManager.isTriggerPowerTriple());
            cbPowerTriple.setOnCheckedChangeListener((bView, checked) -> {
                sessionManager.setTriggerPowerTriple(checked);
                syncServiceSettings();
            });
        }

        if (btnEditFullProfile != null) {
            btnEditFullProfile.setOnClickListener(v -> startActivity(new Intent(this, SetupActivity.class)));
        }

        if (cbLongPress != null) {
            cbLongPress.setChecked(sessionManager.isTriggerLongPress());
            cbLongPress.setOnCheckedChangeListener((bView, checked) -> {
                sessionManager.setTriggerLongPress(checked);
                updatePanicSubtitleIdle();
            });
        }

        setupDeviceLockSettingsCard();

        if (cbVolumeCombo != null) {
            cbVolumeCombo.setChecked(sessionManager.isTriggerVolumeCombo());
            cbVolumeCombo.setOnCheckedChangeListener((bView, checked) -> {
                sessionManager.setTriggerVolumeCombo(checked);
                syncServiceSettings();
            });
        }

        if (cbShakeTrigger != null) {
            cbShakeTrigger.setChecked(sessionManager.isTriggerShake());
            cbShakeTrigger.setOnCheckedChangeListener((bView, checked) -> {
                if (checked) {
                    SensorManager sm = (SensorManager) getSystemService(SENSOR_SERVICE);
                    boolean hasAccel = sm != null && sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null;
                    boolean hasGyro = sm != null && sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null;
                    if (!hasAccel && !hasGyro) {
                        cbShakeTrigger.setChecked(false);
                        sessionManager.setTriggerShake(false);
                        Toast.makeText(this, "Perangkat ini tidak memiliki sensor goyang maupun gyroscope.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                }
                sessionManager.setTriggerShake(checked);
                syncServiceSettings();
            });
        }

        // Siren and Flash Options
        if (cbSiren != null) {
            cbSiren.setChecked(sessionManager.isSirenEnabled());
            cbSiren.setOnCheckedChangeListener((bView, checked) -> {
                sessionManager.setSirenEnabled(checked);
                syncServiceSettings();
            });
        }

        if (rgSirenType != null) {
            int savedType = sessionManager.getSirenType();
            if (savedType == SirenSynthesizer.TYPE_FAST_RESCUE_YELP) {
                rgSirenType.check(R.id.rbSirenCivil);
            } else if (savedType == SirenSynthesizer.TYPE_MORSE_SOS_BEACON) {
                rgSirenType.check(R.id.rbSirenPiercing);
            } else if (savedType == SirenSynthesizer.TYPE_AMBULANCE_HILO) {
                rgSirenType.check(R.id.rbSirenHiLo);
            } else if (savedType == SirenSynthesizer.TYPE_SYSTEM_ALARM) {
                rgSirenType.check(R.id.rbSirenSystem);
            } else {
                rgSirenType.check(R.id.rbSirenPolice);
            }

            rgSirenType.setOnCheckedChangeListener((group, checkedId) -> {
                int newType = SirenSynthesizer.TYPE_CLASSIC_ORIGINAL;
                if (checkedId == R.id.rbSirenCivil) {
                    newType = SirenSynthesizer.TYPE_FAST_RESCUE_YELP;
                } else if (checkedId == R.id.rbSirenPiercing) {
                    newType = SirenSynthesizer.TYPE_MORSE_SOS_BEACON;
                } else if (checkedId == R.id.rbSirenHiLo) {
                    newType = SirenSynthesizer.TYPE_AMBULANCE_HILO;
                } else if (checkedId == R.id.rbSirenSystem) {
                    newType = SirenSynthesizer.TYPE_SYSTEM_ALARM;
                }
                sessionManager.setSirenType(newType);
                syncServiceSettings();
                if (SirenSynthesizer.isPreviewPlaying()) {
                    startSirenPreviewUi(newType);
                }
            });
        }

        if (btnPreviewSiren != null) {
            btnPreviewSiren.setOnClickListener(v -> {
                if (SirenSynthesizer.isPreviewPlaying()) {
                    SirenSynthesizer.stopPreview();
                    btnPreviewSiren.setText("Dengar Contoh Sirine");
                } else {
                    startSirenPreviewUi(sessionManager.getSirenType());
                }
            });
        }

        if (cbFlashlight != null) {
            cbFlashlight.setChecked(sessionManager.isFlashlightEnabled());
            cbFlashlight.setOnCheckedChangeListener((bView, checked) -> {
                if (checked && !getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)) {
                    cbFlashlight.setChecked(false);
                    sessionManager.setFlashlightEnabled(false);
                    Toast.makeText(this, "Perangkat ini tidak memiliki lampu flash kamera.", Toast.LENGTH_SHORT).show();
                    return;
                }
                sessionManager.setFlashlightEnabled(checked);
                syncServiceSettings();
            });
        }

        // Loud/Silent selection
        if (rgAlertVolume != null) {
            if (sessionManager.isLoudMode()) {
                rgAlertVolume.check(R.id.rbLoud);
            } else {
                rgAlertVolume.check(R.id.rbSilent);
            }
            rgAlertVolume.setOnCheckedChangeListener((group, checkedId) -> {
                sessionManager.setLoudMode(checkedId == R.id.rbLoud);
                syncServiceSettings();
            });
        }

        // Contacts list management
        if (rvContacts != null) {
            rvContacts.setLayoutManager(new LinearLayoutManager(this));
            contactsAdapter = new ContactsAdapter(
                contact -> {
                    viewModel.deleteContact(contact);
                    if (editingContactId == contact.getId()) {
                        editingContactId = -1;
                        if (etNewContactName != null) etNewContactName.setText("");
                        if (etNewContactPhone != null) etNewContactPhone.setText("");
                        if (etNewContactPriority != null) etNewContactPriority.setText("");
                        if (btnAddContact != null) btnAddContact.setIcon(ContextCompat.getDrawable(this, R.drawable.ic_add));
                    }
                },
                contact -> {
                    editingContactId = contact.getId();
                    if (etNewContactName != null) etNewContactName.setText(contact.getName());
                    if (etNewContactPhone != null) etNewContactPhone.setText(contact.getPhoneNumber());
                    if (etNewContactPriority != null) etNewContactPriority.setText(String.valueOf(contact.getPriority()));
                    if (btnAddContact != null) btnAddContact.setIcon(ContextCompat.getDrawable(this, R.drawable.ic_shield));
                    Toast.makeText(this, "Mengubah kontak: " + contact.getName(), Toast.LENGTH_SHORT).show();
                }
            );
            rvContacts.setAdapter(contactsAdapter);
            attachContactsNestedScrollFix();
        }

        // Observe contacts list
        viewModel.getAllContacts().observe(this, contacts -> {
            if (contacts != null) {
                contactsAdapter.setContacts(contacts);
                
                // Update primary contact display
                Contact primary = null;
                for (Contact c : contacts) {
                    if (c.getPriority() == 1) {
                        primary = c;
                        break;
                    }
                }
                
                // Fallback to first contact if no priority 1
                if (primary == null && !contacts.isEmpty()) {
                    primary = contacts.get(0);
                }

                if (primary != null) {
                    currentPrimaryContact = primary;
                    tvPrimaryContactDisplay.setText(primary.getName() + "\n" + primary.getPhoneNumber());
                } else {
                    currentPrimaryContact = null;
                    tvPrimaryContactDisplay.setText("Belum diatur (opsional)");
                }
                
                // Pre-populate priority hint if adding new contact
                if (editingContactId == -1) {
                    int nextPriority = 1;
                    for (Contact c : contacts) {
                        if (c.getPriority() >= nextPriority) {
                            nextPriority = c.getPriority() + 1;
                        }
                    }
                    etNewContactPriority.setText(String.valueOf(nextPriority));
                }
            }
        });

        // Add / Update contact action
        btnAddContact.setOnClickListener(v -> {
            String name = etNewContactName.getText().toString().trim();
            String phone = etNewContactPhone.getText().toString().trim();
            String priStr = etNewContactPriority.getText().toString().trim();

            if (name.isEmpty() || phone.isEmpty()) {
                Toast.makeText(this, "Mohon isi nama dan nomor HP kontak", Toast.LENGTH_SHORT).show();
                return;
            }
            if (phone.contains("112") || phone.length() < 5) {
                Toast.makeText(this, "Gunakan nomor HP keluarga/warga yang aktif (minimal 5 digit), bukan 112", Toast.LENGTH_LONG).show();
                return;
            }

            int priority = 1;
            if (!priStr.isEmpty()) {
                try {
                    priority = Integer.parseInt(priStr);
                } catch (NumberFormatException ignored) {}
            }

            if (editingContactId != -1) {
                Contact contact = new Contact(name, phone, priority);
                contact.setId(editingContactId);
                viewModel.updateContact(contact);
                editingContactId = -1;
                btnAddContact.setIcon(ContextCompat.getDrawable(this, R.drawable.ic_add));
                Toast.makeText(this, "Kontak berhasil diperbarui", Toast.LENGTH_SHORT).show();
            } else {
                Contact contact = new Contact(name, phone, priority);
                viewModel.insertContact(contact);
                Toast.makeText(this, "Kontak berhasil ditambahkan", Toast.LENGTH_SHORT).show();
            }

            etNewContactName.setText("");
            etNewContactPhone.setText("");
            etNewContactPriority.setText("");
        });

        // Import Contact Action (tanpa izin READ_CONTACTS penuh; memakai System Contact Picker resmi)
        btnImportContact.setOnClickListener(v -> pickContact());

        // Admin Panel shortcut inside app (no need to open browser)
        View cardAdminPanel = findViewById(R.id.cardAdminPanel);
        if (cardAdminPanel != null) {
            cardAdminPanel.setOnClickListener(v ->
                    startActivity(new Intent(MainActivity.this, AdminActivity.class)));
        }
        updateAdminShortcutUi();

        // About SIWARNA button click listener
        View cardAboutApp = findViewById(R.id.cardAboutApp);
        if (cardAboutApp != null) {
            cardAboutApp.setOnClickListener(v -> {
                Intent intent = new Intent(MainActivity.this, AboutActivity.class);
                startActivity(intent);
            });
        }

        // Pin Home Screen Widget shortcuts
        MaterialButton btnPinPanelWidget = findViewById(R.id.btnPinPanelWidget);
        if (btnPinPanelWidget != null) {
            btnPinPanelWidget.setOnClickListener(v ->
                    SiwarnaWidgetUpdater.requestPinWidgetToHomeScreen(this, false));
        }
        MaterialButton btnPinCompactWidget = findViewById(R.id.btnPinCompactWidget);
        if (btnPinCompactWidget != null) {
            btnPinCompactWidget.setOnClickListener(v ->
                    SiwarnaWidgetUpdater.requestPinWidgetToHomeScreen(this, true));
        }

        // Battery Optimization card for 24h reliability
        if (cardBatteryOptimization != null) {
            cardBatteryOptimization.setOnClickListener(v -> requestBatteryOptimizationExemption());
            updateBatteryOptimizationUi();
        }

        // Emergency Calling controls setup
        MaterialSwitch cbEnableCalling = findViewById(R.id.cbEnableCalling);
        Spinner spCallingContact = findViewById(R.id.spCallingContact);
        Spinner spCallingDelay = findViewById(R.id.spCallingDelay);

        if (cbEnableCalling != null && spCallingContact != null && spCallingDelay != null) {
            cbEnableCalling.setChecked(sessionManager.isEmergencyCallingEnabled());
            cbEnableCalling.setOnCheckedChangeListener((buttonView, isChecked) -> {
                if (isChecked) {
                    if (!getPackageManager().hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) {
                        cbEnableCalling.setChecked(false);
                        sessionManager.setEmergencyCallingEnabled(false);
                        Toast.makeText(this, "Perangkat ini tidak mendukung panggilan telepon seluler.", Toast.LENGTH_LONG).show();
                        return;
                    }
                    sessionManager.setEmergencyCallingEnabled(true);
                } else {
                    sessionManager.setEmergencyCallingEnabled(false);
                }
            });

            // Populate Call Delay Spinner
            String[] delays = {"5 Detik", "10 Detik", "15 Detik", "30 Detik"};
            ArrayAdapter<String> delayAdapter = new ArrayAdapter<>(this,
                    android.R.layout.simple_spinner_item, delays);
            delayAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            spCallingDelay.setAdapter(delayAdapter);

            int savedDelay = sessionManager.getEmergencyCallDelay();
            if (savedDelay == 5) spCallingDelay.setSelection(0);
            else if (savedDelay == 10) spCallingDelay.setSelection(1);
            else if (savedDelay == 15) spCallingDelay.setSelection(2);
            else if (savedDelay == 30) spCallingDelay.setSelection(3);

            spCallingDelay.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override
                public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                    int delay = 10;
                    if (position == 0) delay = 5;
                    else if (position == 1) delay = 10;
                    else if (position == 2) delay = 15;
                    else if (position == 3) delay = 30;
                    sessionManager.setEmergencyCallDelay(delay);
                }
                @Override
                public void onNothingSelected(AdapterView<?> parent) {}
            });

            // Populate spCallingContact dynamically from live contacts list
            viewModel.getAllContacts().observe(this, contacts -> {
                if (contacts != null) {
                    List<String> contactNames = new ArrayList<>();
                    for (Contact c : contacts) {
                        contactNames.add(c.getName() + " (" + c.getPhoneNumber() + ")");
                    }

                    if (contactNames.isEmpty()) {
                        contactNames.add("Belum Ada Kontak Tersedia");
                        spCallingContact.setEnabled(false);
                        cbEnableCalling.setEnabled(false);
                        cbEnableCalling.setChecked(false);
                        sessionManager.setEmergencyCallingEnabled(false);
                    } else {
                        spCallingContact.setEnabled(true);
                        cbEnableCalling.setEnabled(true);
                    }

                    ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                            android.R.layout.simple_spinner_item, contactNames);
                    adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
                    spCallingContact.setAdapter(adapter);

                    String savedPhone = sessionManager.getEmergencyCallPhone();
                    if (savedPhone != null && savedPhone.contains("112")) {
                        sessionManager.setEmergencyCallPhone("");
                        savedPhone = "";
                    }
                    boolean matched = false;
                    if (savedPhone != null && !savedPhone.isEmpty()) {
                        for (int i = 0; i < contacts.size(); i++) {
                            if (contacts.get(i).getPhoneNumber().equals(savedPhone)) {
                                spCallingContact.setSelection(i);
                                matched = true;
                                break;
                            }
                        }
                    }
                    if (!matched && !contacts.isEmpty()) {
                        sessionManager.setEmergencyCallPhone(contacts.get(0).getPhoneNumber());
                        spCallingContact.setSelection(0);
                    }
                }
            });

            spCallingContact.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override
                public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                    List<Contact> currentContacts = viewModel.getAllContacts().getValue();
                    if (currentContacts != null && position < currentContacts.size()) {
                        Contact selected = currentContacts.get(position);
                        sessionManager.setEmergencyCallPhone(selected.getPhoneNumber());
                    }
                }
                @Override
                public void onNothingSelected(AdapterView<?> parent) {}
            });
        }
    }

    private void handleGpsStatusClick() {
        boolean hasFine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        boolean hasCoarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        if (!hasFine) {
            if (hasCoarse && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                        .setTitle("Aktifkan Lokasi Presisi (Tepat)")
                        .setMessage("Saat ini HP hanya mengizinkan 'Lokasi Perkiraan' (bisa meleset 1-3 km). Untuk titik koordinat rumah yang akurat saat darurat, mohon pilih 'Tepat / Presisi' pada permintaan izin atau Pengaturan Izin Aplikasi.")
                        .setPositiveButton("Pilih Izin Presisi", (d, w) -> ActivityCompat.requestPermissions(this,
                                new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, 105))
                        .setNeutralButton("Buka Pengaturan App", (d, w) -> openAppLocationSettings())
                        .setNegativeButton("Tutup", null)
                        .show();
            } else {
                ActivityCompat.requestPermissions(this,
                        new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION},
                        105);
            }
            return;
        }
        LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
        boolean gpsEnabled = false;
        try {
            gpsEnabled = lm != null && lm.isProviderEnabled(LocationManager.GPS_PROVIDER);
        } catch (Exception ignored) {}
        // Tampilkan dialog 1-ketuk Google Play Services Akurasi Lokasi Tinggi (GNSS + Wi-Fi) seperti WhatsApp
        HighPrecisionLocationHelper.promptHighAccuracyLocationSettings(this, 109);
        if (!gpsEnabled) {
            Toast.makeText(this, "Aktifkan Akurasi Lokasi perangkat agar titik GPS tajam (±3-5 m).", Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, "Mempertajam kunci satelit GPS presisi...", Toast.LENGTH_SHORT).show();
            warmUpDashboardGps(lm);
        }
    }

    private void openAppLocationSettings() {
        try {
            Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            intent.setData(Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        } catch (Exception ignored) {}
    }

    @android.annotation.SuppressLint("MissingPermission")
    private void warmUpDashboardGps(LocationManager lm) {
        if (!HighPrecisionLocationHelper.hasFineLocationPermission(this)) return;
        if (stopDashboardGpsTask != null) {
            stopDashboardGpsTask.run();
        }
        stopDashboardGpsTask = HighPrecisionLocationHelper.requestQuickHighAccuracyLock(
                this,
                12_000L,
                loc -> {
                    if (!isFinishing() && !isDestroyed()) {
                        lastDashboardLocation = loc;
                        updateGpsStatusWithLocation(loc);
                    }
                }
        );
    }

    private void openSelfMapPreview() {
        if (!HighPrecisionLocationHelper.hasFineLocationPermission(this)) {
            handleGpsStatusClick();
            return;
        }
        // Hanya kirim titik awal jika baru saja dikunci (< 18 detik & <= 20m); selebihnya biarkan peta mengunci satelit segar!
        boolean hasFreshSharpFix = lastDashboardLocation != null
                && HighPrecisionLocationHelper.getFixAgeMs(lastDashboardLocation) <= 18_000L
                && lastDashboardLocation.hasAccuracy()
                && lastDashboardLocation.getAccuracy() <= 20f;
        double lat = hasFreshSharpFix ? lastDashboardLocation.getLatitude() : 0.0;
        double lon = hasFreshSharpFix ? lastDashboardLocation.getLongitude() : 0.0;
        float acc = hasFreshSharpFix ? lastDashboardLocation.getAccuracy() : 0f;
        String name = sessionManager.getUserName();
        String rt = sessionManager.getUserRt();
        String rw = sessionManager.getUserRw();
        String addr = sessionManager.getUserAddress();
        String sub = "RT " + rt + "/RW " + rw + ((addr != null && !addr.isEmpty()) ? (" • " + addr) : " • Desa Sawarna");
        EmergencyMapActivity.start(this, lat, lon, acc, "Titik GPS: " + name, sub, true, "");
    }

    private void requestBatteryOptimizationExemption() {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm != null && pm.isIgnoringBatteryOptimizations(getPackageName())) {
            Toast.makeText(this, "Aplikasi sudah bebas pembatasan baterai (optimal untuk siaga 24 jam).", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            intent.setData(Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Exception ex) {
                Toast.makeText(this, "Atur penggunaan baterai ke 'Tidak Dibatasi' pada pengaturan perangkat.", Toast.LENGTH_LONG).show();
            }
        }
    }

    private void updateBatteryOptimizationUi() {
        if (tvBatteryStatus == null) return;
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null && pm.isIgnoringBatteryOptimizations(getPackageName())) {
                tvBatteryStatus.setText("Optimal. Aplikasi diizinkan berjalan di latar belakang tanpa pembatasan baterai.");
                tvBatteryStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_green));
            } else {
                tvBatteryStatus.setText("Disarankan: ketuk untuk menonaktifkan pembatasan baterai agar peringatan selalu masuk tepat waktu.");
                int secondaryColor = com.google.android.material.color.MaterialColors.getColor(
                        tvBatteryStatus,
                        com.google.android.material.R.attr.colorOnSurfaceVariant,
                        ContextCompat.getColor(this, R.color.text_secondary)
                );
                tvBatteryStatus.setTextColor(secondaryColor);
            }
        } catch (Exception ignored) {}
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateCategoryGridSelection(sessionManager.getEmergencyCategory(), null);
        updateGpsStatus();
        updateBatteryOptimizationUi();
        updateModeDisplayUi();
        updateUserProfileBadge();
        updateAdminShortcutUi();
        updatePanicSubtitleIdle();
        if (tvTimelineTitle != null) {
            String rwDisp = FirebaseHelper.normalizeTwoDigitCode(sessionManager.getUserRw());
            tvTimelineTitle.setText("Linimasa • RW " + rwDisp + " & Siaga Desa");
        }
        if (etUserNameSetting != null && !etUserNameSetting.hasFocus()) {
            String currentName = etUserNameSetting.getText() != null ? etUserNameSetting.getText().toString() : "";
            if (!currentName.equals(sessionManager.getUserName())) {
                etUserNameSetting.setText(sessionManager.getUserName());
            }
        }

        MaterialSwitch cbEnableCalling = findViewById(R.id.cbEnableCalling);
        if (cbEnableCalling != null) {
            cbEnableCalling.setChecked(sessionManager.isEmergencyCallingEnabled());
        }
        if (cbShakeTrigger != null) {
            cbShakeTrigger.setChecked(sessionManager.isTriggerShake());
        }
        updateDeviceLockSettingsUi();
        isActivityResumed = true;
        ensureMonitoringServiceConnected();
        syncServiceSettings();
        syncDevicePolicyAndUpdateCheck(false);
        if (isBound && emergencyService != null) {
            emergencyService.triggerImmediateCommunityPoll();
        }
        SiwarnaWidgetUpdater.updateAllWidgets(this);
        startForegroundPolicyWatcher();
        if (selectedNavTabId == R.id.nav_sos) {
            playSosButtonSpringPop();
        } else if (selectedNavTabId == R.id.nav_history) {
            syncCloudTimeline(false);
        }
    }

    private void ensureMonitoringServiceConnected() {
        Intent serviceIntent = new Intent(this, EmergencyService.class);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ContextCompat.startForegroundService(this, serviceIntent);
            } else {
                startService(serviceIntent);
            }
        } catch (Exception e) {
            try {
                startService(serviceIntent);
            } catch (Exception ignored) {}
        }
        if (!isBound || emergencyService == null) {
            try {
                bindService(serviceIntent, serviceConnection, Context.BIND_AUTO_CREATE);
            } catch (Exception ignored) {}
        }
    }

    private void sendServiceActionDirect(String action, String triggerSource) {
        Intent intent = new Intent(this, EmergencyService.class);
        intent.setAction(action);
        if (triggerSource != null) {
            intent.putExtra("EXTRA_TRIGGER_SOURCE", triggerSource);
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ContextCompat.startForegroundService(this, intent);
            } else {
                startService(intent);
            }
        } catch (Exception e) {
            try {
                startService(intent);
            } catch (Exception ignored) {}
        }
        if (!isBound || emergencyService == null) {
            try {
                bindService(new Intent(this, EmergencyService.class), serviceConnection, Context.BIND_AUTO_CREATE);
            } catch (Exception ignored) {}
        }
    }

    private void dispatchEmergencyTriggerNow(String triggerSource) {
        if (isBound && emergencyService != null) {
            emergencyService.startEmergency(triggerSource);
        } else {
            sendServiceActionDirect("ACTION_TRIGGER_SOS", triggerSource);
        }
    }

    private void triggerSosWithOptionalDeviceLock(String triggerSource) {
        if (isEmergencyActive) return;
        if (sessionManager != null && sessionManager.isDeviceBanned()) {
            showBannedDeviceDialog(sessionManager.getDeviceBanReason());
            return;
        }
        if (sessionManager != null
                && sessionManager.isDeviceLockEnabled()
                && DeviceLockHelper.isDeviceSecure(this)) {
            if (tvPanicSubtitle != null) {
                tvPanicSubtitle.setText("Verifikasi kunci layar...");
            }
            verifyDeviceScreenLock(
                    "Konfirmasi Sinyal Darurat SOS",
                    "Verifikasi kunci layar HP Anda untuk mengirim sinyal darurat",
                    () -> dispatchEmergencyTriggerNow(triggerSource),
                    () -> {
                        updatePanicSubtitleIdle();
                        syncSosButtonAmbientAnimation();
                        Toast.makeText(MainActivity.this, "Pengiriman SOS dibatalkan (verifikasi kunci layar belum selesai)", Toast.LENGTH_SHORT).show();
                    }
            );
        } else {
            dispatchEmergencyTriggerNow(triggerSource);
        }
    }

    private void startSirenPreviewUi(int sirenType) {
        if (isEmergencyActive || isIncomingAlertActive) {
            Toast.makeText(this, "Sirine darurat sedang aktif.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (btnPreviewSiren != null) {
            btnPreviewSiren.setText("Hentikan Contoh Suara");
        }
        SirenSynthesizer.startPreview(this, sirenType, () -> {
            if (!isFinishing() && !isDestroyed() && btnPreviewSiren != null) {
                btnPreviewSiren.setText("Dengar Contoh Sirine");
            }
        });
    }

    @Override
    protected void onPause() {
        isActivityResumed = false;
        stopForegroundPolicyWatcher();
        SirenSynthesizer.stopPreview();
        if (btnPreviewSiren != null) {
            btnPreviewSiren.setText("Dengar Contoh Sirine");
        }
        if (stopDashboardGpsTask != null) {
            stopDashboardGpsTask.run();
            stopDashboardGpsTask = null;
        }
        stopAllSosAnimators();
        super.onPause();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (!isChangingConfigurations()) {
            sessionDismissedUpdateCode = 0;
        }
    }

    // DEVICE SCREEN LOCK VERIFICATION (BIOMETRIC / PIN / PATTERN / PASSWORD)
    private void setupDeviceLockSettingsCard() {
        updateDeviceLockSettingsUi();

        if (switchDeviceLock != null) {
            switchDeviceLock.setOnCheckedChangeListener((buttonView, isChecked) -> {
                if (suppressDeviceLockSwitchCallback) return;

                if (!DeviceLockHelper.isDeviceSecure(this)) {
                    setDeviceLockSwitchSilently(false);
                    sessionManager.setDeviceLockEnabled(false);
                    updateDeviceLockSettingsUi();
                    showNoDeviceLockDialog();
                    return;
                }

                if (isChecked) {
                    verifyDeviceScreenLock(
                            "Aktifkan Verifikasi Kunci Layar",
                            "Gunakan kunci layar HP Anda untuk mengaktifkan perlindungan SIWARNA",
                            () -> {
                                sessionManager.setDeviceLockEnabled(true);
                                isSettingsSessionUnlocked = true;
                                setDeviceLockSwitchSilently(true);
                                updateDeviceLockSettingsUi();
                                Toast.makeText(this, "Verifikasi kunci layar HP diaktifkan", Toast.LENGTH_SHORT).show();
                            },
                            () -> {
                                setDeviceLockSwitchSilently(false);
                                updateDeviceLockSettingsUi();
                            }
                    );
                } else {
                    verifyDeviceScreenLock(
                            "Nonaktifkan Verifikasi Kunci Layar",
                            "Verifikasi kunci layar HP Anda untuk mematikan perlindungan ini",
                            () -> {
                                sessionManager.setDeviceLockEnabled(false);
                                setDeviceLockSwitchSilently(false);
                                updateDeviceLockSettingsUi();
                                Toast.makeText(this, "Verifikasi kunci layar HP dinonaktifkan", Toast.LENGTH_SHORT).show();
                            },
                            () -> {
                                setDeviceLockSwitchSilently(true);
                                updateDeviceLockSettingsUi();
                            }
                    );
                }
            });
        }

        if (btnTestDeviceLock != null) {
            btnTestDeviceLock.setOnClickListener(v -> {
                if (!DeviceLockHelper.isDeviceSecure(this)) {
                    showNoDeviceLockDialog();
                    return;
                }
                verifyDeviceScreenLock(
                        "Uji Kunci Layar Perangkat",
                        "Memastikan kunci layar HP Anda berfungsi pada SIWARNA",
                        () -> Toast.makeText(this, "Verifikasi kunci layar berhasil.", Toast.LENGTH_SHORT).show(),
                        null
                );
            });
        }
    }

    private void setDeviceLockSwitchSilently(boolean checked) {
        if (switchDeviceLock == null) return;
        suppressDeviceLockSwitchCallback = true;
        switchDeviceLock.setChecked(checked);
        suppressDeviceLockSwitchCallback = false;
    }

    private void updateDeviceLockSettingsUi() {
        boolean deviceSecure = DeviceLockHelper.isDeviceSecure(this);
        if (!deviceSecure && sessionManager != null && sessionManager.isDeviceLockEnabled()) {
            sessionManager.setDeviceLockEnabled(false);
        }
        boolean enabled = deviceSecure && sessionManager != null && sessionManager.isDeviceLockEnabled();
        setDeviceLockSwitchSilently(enabled);

        if (tvDeviceLockStatus != null) {
            String methodDesc = DeviceLockHelper.describeDeviceLockMethod(this);
            if (!deviceSecure) {
                tvDeviceLockStatus.setText(methodDesc);
                tvDeviceLockStatus.setTextColor(ContextCompat.getColor(this, R.color.panic_red));
            } else if (enabled) {
                tvDeviceLockStatus.setText("Aktif • " + methodDesc);
                tvDeviceLockStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_green));
            } else {
                tvDeviceLockStatus.setText("Nonaktif • " + methodDesc);
                int mutedColor = MaterialColors.getColor(
                        tvDeviceLockStatus,
                        com.google.android.material.R.attr.colorOnSurfaceVariant,
                        ContextCompat.getColor(this, R.color.m3_on_surface_variant));
                tvDeviceLockStatus.setTextColor(mutedColor);
            }
        }

        if (btnTestDeviceLock != null) {
            btnTestDeviceLock.setText(deviceSecure
                    ? "Uji Verifikasi Kunci Layar"
                    : "Atur Kunci Layar di Pengaturan HP");
        }
    }

    private void showNoDeviceLockDialog() {
        new MaterialAlertDialogBuilder(this)
                .setTitle("Kunci Layar HP Belum Diatur")
                .setMessage("Perangkat ini belum menggunakan kunci layar yang aman (masih Usap/Tidak ada).\n\nSilakan atur Pola, PIN, Sandi, Sidik Jari, atau Wajah di Pengaturan Keamanan HP terlebih dahulu agar fitur ini dapat mengikuti kunci HP Anda.")
                .setPositiveButton("Buka Pengaturan HP", (d, w) -> {
                    try {
                        startActivity(new Intent(Settings.ACTION_SECURITY_SETTINGS));
                    } catch (Exception e) {
                        try {
                            startActivity(new Intent(Settings.ACTION_SETTINGS));
                        } catch (Exception ignored) {}
                    }
                })
                .setNegativeButton("Tutup", null)
                .show();
    }

    private void verifyDeviceScreenLock(String title, String subtitle,
                                        Runnable onVerified, Runnable onCancelled) {
        if (!DeviceLockHelper.isDeviceSecure(this)) {
            showNoDeviceLockDialog();
            if (onCancelled != null) onCancelled.run();
            return;
        }

        isAuthenticatingDeviceLock = true;
        pendingDeviceLockSuccessAction = onVerified;
        pendingDeviceLockCancelAction = onCancelled;

        DeviceLockHelper.authenticate(this, title, subtitle, new DeviceLockHelper.AuthCallback() {
            @Override
            public void onVerified() {
                isAuthenticatingDeviceLock = false;
                isSettingsSessionUnlocked = true;
                Runnable action = pendingDeviceLockSuccessAction;
                pendingDeviceLockSuccessAction = null;
                pendingDeviceLockCancelAction = null;
                if (action != null) action.run();
            }

            @Override
            public void onCancelledOrFailed(String reason) {
                isAuthenticatingDeviceLock = false;
                Runnable cancelAction = pendingDeviceLockCancelAction;
                pendingDeviceLockSuccessAction = null;
                pendingDeviceLockCancelAction = null;
                if (cancelAction != null) cancelAction.run();
            }

            @Override
            public void onFallbackIntentRequired(Intent confirmCredentialIntent) {
                try {
                    startActivityForResult(confirmCredentialIntent, DEVICE_LOCK_REQUEST_CODE);
                } catch (Exception e) {
                    isAuthenticatingDeviceLock = false;
                    Runnable cancelAction = pendingDeviceLockCancelAction;
                    pendingDeviceLockSuccessAction = null;
                    pendingDeviceLockCancelAction = null;
                    if (cancelAction != null) cancelAction.run();
                    Toast.makeText(MainActivity.this, "Tidak dapat membuka layar verifikasi perangkat", Toast.LENGTH_SHORT).show();
                }
            }
        });
    }

    @SuppressLint("ClickableViewAccessibility")
    private void attachContactsNestedScrollFix() {
        if (rvContacts == null) return;
        rvContacts.setOnTouchListener((v, event) -> {
            if (v.getParent() != null) {
                boolean keepScrollingInside = event.getAction() != MotionEvent.ACTION_UP
                        && event.getAction() != MotionEvent.ACTION_CANCEL;
                v.getParent().requestDisallowInterceptTouchEvent(keepScrollingInside);
            }
            return false;
        });
    }

    private void updateGpsStatus() {
        if (tvGpsStatus == null) return;
        boolean hasFine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        boolean hasCoarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
        boolean gpsEnabled = false;
        try {
            gpsEnabled = lm != null && lm.isProviderEnabled(LocationManager.GPS_PROVIDER);
        } catch (Exception ignored) {}

        if (!hasFine && hasCoarse) {
            tvGpsStatus.setText("Lokasi perkiraan (kurang akurat). Ketuk untuk ubah ke Lokasi Tepat.");
            tvGpsStatus.setTextColor(ContextCompat.getColor(this, R.color.panic_red));
        } else if (!hasFine) {
            tvGpsStatus.setText("Izin lokasi belum diberikan (ketuk untuk mengizinkan)");
            tvGpsStatus.setTextColor(ContextCompat.getColor(this, R.color.panic_red));
        } else if (!gpsEnabled) {
            tvGpsStatus.setText("GPS nonaktif (ketuk untuk menyalakan)");
            tvGpsStatus.setTextColor(ContextCompat.getColor(this, R.color.panic_red));
        } else {
            android.location.Location best = getBestCachedLocation(lm);
            if (best != null) {
                lastDashboardLocation = best;
                updateGpsStatusWithLocation(best);
            } else {
                tvGpsStatus.setText("Aktif • Mengunci sinyal satelit presisi...");
                tvGpsStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_green));
            }
            warmUpDashboardGps(lm);
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private android.location.Location getBestCachedLocation(LocationManager lm) {
        android.location.Location warm = HighPrecisionLocationHelper.getRecentWarmPreciseFix(20_000L, 20f);
        if (warm != null) return warm;
        if (lm == null) return null;
        android.location.Location best = null;
        try {
            for (String p : lm.getProviders(true)) {
                if (LocationManager.NETWORK_PROVIDER.equalsIgnoreCase(p)) continue;
                android.location.Location loc = lm.getLastKnownLocation(p);
                if (loc != null && (loc.getLatitude() != 0.0 || loc.getLongitude() != 0.0)) {
                    if (HighPrecisionLocationHelper.getFixAgeMs(loc) > 25_000L) continue;
                    if (!loc.hasAccuracy() || loc.getAccuracy() > 25f) continue;
                    if (HighPrecisionLocationHelper.isBetterFix(loc, best)) {
                        best = loc;
                    }
                }
            }
        } catch (Exception ignored) {}
        return best;
    }

    private void updateGpsStatusWithLocation(android.location.Location loc) {
        if (tvGpsStatus == null || loc == null) return;
        if (!loc.hasAccuracy()) {
            tvGpsStatus.setText("Aktif dan siap");
            tvGpsStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_green));
            return;
        }
        int acc = Math.max(2, Math.round(loc.getAccuracy()));
        if (acc <= 6) {
            tvGpsStatus.setText("Presisi tinggi terkunci (±" + acc + " m)");
            tvGpsStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_green));
        } else if (acc <= 18) {
            tvGpsStatus.setText("Akurat (±" + acc + " m)");
            tvGpsStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_green));
        } else {
            tvGpsStatus.setText("Mempertajam titik satelit (±" + acc + " m)...");
            tvGpsStatus.setTextColor(ContextCompat.getColor(this, R.color.cat_fire));
        }
    }

    private void pickContact() {
        try {
            Intent intent = new Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI);
            startActivityForResult(intent, CONTACT_PICK_REQUEST_CODE);
        } catch (Exception e) {
            Toast.makeText(this, "Aplikasi Buku Telepon tidak tersedia di perangkat ini.", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 109) {
            updateGpsStatus();
            return;
        }
        if (requestCode == DEVICE_LOCK_REQUEST_CODE) {
            isAuthenticatingDeviceLock = false;
            Runnable okAction = pendingDeviceLockSuccessAction;
            Runnable cancelAction = pendingDeviceLockCancelAction;
            pendingDeviceLockSuccessAction = null;
            pendingDeviceLockCancelAction = null;
            if (resultCode == RESULT_OK) {
                isSettingsSessionUnlocked = true;
                if (okAction != null) okAction.run();
            } else {
                if (cancelAction != null) cancelAction.run();
            }
            return;
        }
        if (requestCode == CONTACT_PICK_REQUEST_CODE && resultCode == RESULT_OK && data != null) {
            Uri contactUri = data.getData();
            if (contactUri != null) {
                String[] projection = new String[]{
                        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                        ContactsContract.CommonDataKinds.Phone.NUMBER
                };
                try (Cursor cursor = getContentResolver().query(contactUri, projection, null, null, null)) {
                    if (cursor != null && cursor.moveToFirst()) {
                        int nameIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME);
                        int phoneIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER);
                        String name = nameIndex >= 0 ? cursor.getString(nameIndex) : "";
                        String phone = phoneIndex >= 0 ? cursor.getString(phoneIndex) : "";

                        etNewContactName.setText(name);
                        etNewContactPhone.setText(phone);
                        etNewContactPriority.requestFocus();
                    }
                } catch (Exception e) {
                    Toast.makeText(this, "Gagal membaca rincian kontak", Toast.LENGTH_SHORT).show();
                }
            }
        }
    }

    private void syncServiceSettings() {
        if (isBound) {
            emergencyService.syncServiceState();
        }
    }

    // EMERGENCY SERVICE EVENT LISTENERS

    @Override
    public void onCountdownTick(int secondsRemaining) {
        runOnUiThread(() -> {
            int clamped = Math.max(0, secondsRemaining);
            tvTimer.setText(String.valueOf(clamped));
            int progress = Math.min(100, Math.max(0, ((3 - clamped) * 100) / 3));
            panicProgress.setProgress(progress);
        });
    }

    private void setStatusBadge(String text, int colorRes, int iconRes) {
        int color = ContextCompat.getColor(this, colorRes);
        if (tvStatus != null) {
            tvStatus.setText(text);
            tvStatus.setTextColor(color);
        }
        if (ivStatusIcon != null) {
            ivStatusIcon.setImageResource(iconRes);
            ivStatusIcon.setColorFilter(color);
        }
    }

    @Override
    public void onEmergencyStateChanged(boolean isActive, boolean isCountdownCompleted) {
        runOnUiThread(() -> {
            isEmergencyActive = isActive;
            if (isActive) {
                if (selectedNavTabId != R.id.nav_sos) {
                    selectNavTab(R.id.nav_sos, true);
                }
                setStatusBadge(
                        isCountdownCompleted ? "Peringatan Darurat Aktif" : "Mengirim Peringatan...",
                        R.color.panic_red,
                        isCountdownCompleted ? R.drawable.ic_sos : R.drawable.ic_warning
                );
                btnCancel.setVisibility(isCountdownCompleted ? View.GONE : View.VISIBLE);
                btnSafe.setText("Saya Sudah Aman");
                btnSafe.setVisibility(isCountdownCompleted ? View.VISIBLE : View.GONE);
                if (btnViewIncomingTimeline != null) {
                    btnViewIncomingTimeline.setVisibility(View.GONE);
                }

                if (!isCountdownCompleted) {
                    CharSequence curTimer = tvTimer.getText();
                    String s = curTimer != null ? curTimer.toString() : "";
                    if (!"3".equals(s) && !"2".equals(s) && !"1".equals(s)) {
                        tvTimer.setText("3");
                        panicProgress.setProgress(0);
                    }
                }
                tvTimer.setVisibility(isCountdownCompleted ? View.GONE : View.VISIBLE);
                panicProgress.setVisibility(isCountdownCompleted ? View.GONE : View.VISIBLE);
                cardActiveTracking.setVisibility(isCountdownCompleted ? View.VISIBLE : View.GONE);
                if (tvActiveTitle != null) {
                    tvActiveTitle.setText("Peringatan Darurat Aktif");
                }
                if (tvActiveStats != null) {
                    tvActiveStats.setText(latestCloudDeliveryStatus.isEmpty()
                            ? ("Mengirim sinyal darurat ke jaringan warga RT " + sessionManager.getUserRt() + "/RW " + sessionManager.getUserRw() + "...")
                            : latestCloudDeliveryStatus);
                }
                
                tvPanicTitle.setText("SOS");
                tvPanicSubtitle.setText(isCountdownCompleted
                        ? sessionManager.getEmergencyCategory()
                        : "Menghitung mundur...");

                startRippleAnimation();
            } else if (isIncomingAlertActive) {
                latestCloudDeliveryStatus = "";
                showIncomingAlertBannerUi();
            } else {
                latestCloudDeliveryStatus = "";
                setStatusBadge("Siaga Aktif", R.color.accent_green, R.drawable.ic_check_circle);
                
                btnCancel.setVisibility(View.GONE);
                btnSafe.setText("Saya Sudah Aman");
                btnSafe.setVisibility(View.GONE);
                if (btnViewIncomingTimeline != null) {
                    btnViewIncomingTimeline.setVisibility(View.GONE);
                }
                tvTimer.setText("3");
                panicProgress.setProgress(0);
                tvTimer.setVisibility(View.GONE);
                panicProgress.setVisibility(View.GONE);
                cardActiveTracking.setVisibility(View.GONE);
                
                tvPanicTitle.setText("SOS");
                updatePanicSubtitleIdle();
                stopRippleAnimation();
            }
        });
    }

    @Override
    public void onCloudDeliveryStateChanged(boolean delivered, String statusMessage) {
        runOnUiThread(() -> {
            latestCloudDeliveryStatus = statusMessage != null ? statusMessage : "";
            if (isEmergencyActive && tvActiveStats != null && !latestCloudDeliveryStatus.isEmpty()) {
                tvActiveStats.setText(latestCloudDeliveryStatus);
            }
        });
    }

    @Override
    public void onDeviceBanStateChanged(boolean isBanned, String banReason) {
        runOnUiThread(() -> {
            if (isBanned) {
                showBannedDeviceDialog(banReason);
            } else {
                dismissBannedDeviceDialog();
                Toast.makeText(MainActivity.this, "Akses perangkat telah diaktifkan kembali oleh Admin.", Toast.LENGTH_SHORT).show();
            }
        });
    }

    @Override
    public void onEmergencyStoppedByAdmin(String adminName) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed() || !isActivityResumed) return;
            String who = (adminName != null && !adminName.trim().isEmpty()) ? adminName.trim() : "Admin Desa Sawarna";
            new MaterialAlertDialogBuilder(MainActivity.this)
                    .setTitle("SOS Dihentikan Admin")
                    .setMessage("Sinyal darurat SOS pada perangkat Anda dihentikan oleh " + who + ". Gunakan tombol SOS hanya untuk keadaan darurat yang sebenarnya.")
                    .setPositiveButton("Mengerti", null)
                    .show();
        });
    }

    private void syncDevicePolicyAndUpdateCheck(boolean forceUpdateCheck) {
        if (sessionManager == null) return;
        if (sessionManager.isDeviceBanned()) {
            showBannedDeviceDialog(sessionManager.getDeviceBanReason());
        }
        FirebaseHelper.syncDeviceHeartbeat(
                sessionManager.getOrCreateDeviceId(this),
                FirebaseHelper.buildDeviceHeartbeatPayload(this, sessionManager),
                new FirebaseHelper.DevicePolicyCallback() {
                    @Override
                    public void onPolicyChecked(boolean isBanned, String banReason) {
                        sessionManager.setDeviceBanned(isBanned, banReason);
                        if (isBanned) {
                            showBannedDeviceDialog(banReason);
                        } else {
                            dismissBannedDeviceDialog();
                        }
                    }
                }
        );

        checkAppUpdateNow(forceUpdateCheck);
    }

    private void checkAppUpdateNow(boolean ignoreDismissedCache) {
        if (sessionManager == null || sessionManager.isDeviceBanned()) return;
        sessionManager.setLastUpdateCheckMs(System.currentTimeMillis());
        FirebaseHelper.fetchAppUpdateConfig((updateEnabled, forceUpdate, latestVersionCode, latestVersionName, apkUrl, releasePageUrl, releaseNotes) -> {
            if (isFinishing() || isDestroyed() || !isActivityResumed || sessionManager == null) return;
            int currentCode = FirebaseHelper.getAppVersionCode(MainActivity.this);
            if (!updateEnabled || latestVersionCode <= currentCode) {
                dismissAppUpdateDialog();
                return;
            }
            if (sessionManager.isDeviceBanned()) return;
            if (!forceUpdate && !ignoreDismissedCache && sessionDismissedUpdateCode == latestVersionCode) {
                return;
            }
            showAppUpdateDialog(forceUpdate, latestVersionCode, latestVersionName, apkUrl, releasePageUrl, releaseNotes);
        });
    }

    private void dismissAppUpdateDialog() {
        if (activeUpdateDialog != null && activeUpdateDialog.isShowing()) {
            try {
                activeUpdateDialog.dismiss();
            } catch (Exception ignored) {}
            activeUpdateDialog = null;
        }
        activeUpdateSignature = "";
    }

    private void startForegroundPolicyWatcher() {
        policyWatchHandler.removeCallbacks(policyWatchRunnable);
        policyWatchTickCount = 0;
        isPolicyWatchRunning = true;
        policyWatchHandler.postDelayed(policyWatchRunnable, 3000L);
    }

    private void stopForegroundPolicyWatcher() {
        isPolicyWatchRunning = false;
        policyWatchHandler.removeCallbacks(policyWatchRunnable);
    }

    private void dismissBannedDeviceDialog() {
        if (activeBanDialog != null && activeBanDialog.isShowing()) {
            try {
                activeBanDialog.dismiss();
            } catch (Exception ignored) {}
            activeBanDialog = null;
        }
        activeBanDialogReason = "";
    }

    private void showBannedDeviceDialog(String banReason) {
        if (isFinishing() || isDestroyed()) return;
        String cleanReasonText = banReason != null ? banReason.trim() : "";
        if (activeBanDialog != null && activeBanDialog.isShowing()) {
            if (cleanReasonText.equals(activeBanDialogReason)) {
                return;
            }
            dismissBannedDeviceDialog();
        }
        activeBanDialogReason = cleanReasonText;
        String cleanReason = !cleanReasonText.isEmpty()
                ? ("\n\nAlasan dari Admin:\n" + cleanReasonText)
                : "";
        activeBanDialog = new MaterialAlertDialogBuilder(this)
                .setTitle("Akses Perangkat Dibatasi")
                .setMessage("Perangkat Anda dinonaktifkan sementara oleh Admin SIWARNA Desa Sawarna sehingga fitur SOS dan alarm tidak dapat digunakan." + cleanReason)
                .setCancelable(false)
                .setPositiveButton("Periksa Ulang Status", (dialog, which) -> {
                    dialog.dismiss();
                    activeBanDialog = null;
                    activeBanDialogReason = "";
                    FirebaseHelper.fetchDeviceBanStatus(
                            sessionManager.getOrCreateDeviceId(MainActivity.this),
                            (isBanned, newReason) -> {
                                sessionManager.setDeviceBanned(isBanned, newReason);
                                if (isBanned) {
                                    showBannedDeviceDialog(newReason);
                                } else {
                                    Toast.makeText(MainActivity.this, "Akses perangkat kembali aktif.", Toast.LENGTH_SHORT).show();
                                }
                            }
                    );
                })
                .setNegativeButton("Keluar", (dialog, which) -> {
                    dialog.dismiss();
                    activeBanDialog = null;
                    activeBanDialogReason = "";
                    finishAffinity();
                })
                .show();
    }

    private void showAppUpdateDialog(boolean forceUpdate,
                                     int latestVersionCode,
                                     String latestVersionName,
                                     String apkUrl,
                                     String releasePageUrl,
                                     String releaseNotes) {
        if (isFinishing() || isDestroyed() || !isActivityResumed) return;
        String safeNotes = releaseNotes != null ? releaseNotes.trim() : "";
        String safeApkUrl = apkUrl != null ? apkUrl.trim() : "";
        String safeReleaseUrl = releasePageUrl != null ? releasePageUrl.trim() : "";
        String signature = latestVersionCode + "|" + forceUpdate + "|" + safeNotes + "|" + safeApkUrl;
        if (activeUpdateDialog != null && activeUpdateDialog.isShowing()) {
            if (signature.equals(activeUpdateSignature)) {
                return;
            }
            dismissAppUpdateDialog();
        }
        String targetUrl = !safeApkUrl.isEmpty()
                ? safeApkUrl
                : (!safeReleaseUrl.isEmpty() ? safeReleaseUrl : "https://siwarna-desa-sawarna.vercel.app");
        String verLabel = (latestVersionName != null && !latestVersionName.trim().isEmpty())
                ? latestVersionName.trim()
                : ("Build " + latestVersionCode);
        StringBuilder msg = new StringBuilder();
        msg.append("Versi terbaru aplikasi SIWARNA (").append(verLabel).append(") sudah tersedia untuk diunduh.");
        if (!safeNotes.isEmpty()) {
            msg.append("\n\nCatatan Pembaruan:\n").append(safeNotes);
        }

        activeUpdateSignature = signature;
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this)
                .setTitle("Pembaruan SIWARNA Tersedia")
                .setMessage(msg.toString())
                .setCancelable(!forceUpdate)
                .setOnCancelListener(dialog -> {
                    sessionDismissedUpdateCode = latestVersionCode;
                    activeUpdateDialog = null;
                    activeUpdateSignature = "";
                })
                .setPositiveButton("Unduh Update Sekarang", (dialog, which) -> {
                    try {
                        Intent browserIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl));
                        startActivity(browserIntent);
                    } catch (Exception e) {
                        Toast.makeText(MainActivity.this, "Gagal membuka tautan pembaruan.", Toast.LENGTH_SHORT).show();
                    }
                    activeUpdateDialog = null;
                    activeUpdateSignature = "";
                    if (forceUpdate) {
                        showAppUpdateDialog(true, latestVersionCode, latestVersionName, safeApkUrl, safeReleaseUrl, safeNotes);
                    }
                });
        if (!forceUpdate) {
            builder.setNegativeButton("Nanti", (dialog, which) -> {
                sessionDismissedUpdateCode = latestVersionCode;
                activeUpdateDialog = null;
                activeUpdateSignature = "";
                dialog.dismiss();
            });
        }
        try {
            androidx.appcompat.app.AlertDialog dialog = builder.show();
            dialog.setOnDismissListener(d -> {
                if (activeUpdateDialog == d) {
                    activeUpdateDialog = null;
                    activeUpdateSignature = "";
                }
            });
            activeUpdateDialog = dialog;
        } catch (Exception ignored) {}
    }

    @Override
    public void onIncomingAlertStateChanged(boolean isIncomingActive, String alertSummary) {
        runOnUiThread(() -> {
            this.isIncomingAlertActive = isIncomingActive;
            this.incomingAlertSummary = alertSummary != null ? alertSummary : "";
            if (!isIncomingActive) {
                shownDialogIncidentId = "";
                if (activeIncomingAlertDialog != null && activeIncomingAlertDialog.isShowing()) {
                    try {
                        activeIncomingAlertDialog.dismiss();
                    } catch (Exception ignored) {}
                    activeIncomingAlertDialog = null;
                }
            }
            if (!isEmergencyActive) {
                if (isIncomingActive) {
                    if (selectedNavTabId != R.id.nav_sos) {
                        selectNavTab(R.id.nav_sos, true);
                    }
                    showIncomingAlertBannerUi();
                } else {
                    onEmergencyStateChanged(false, false);
                }
            }
        });
    }

    @Override
    public void onIncomingAlertLocationRefined(String incidentId, double lat, double lon, float accuracy) {
        runOnUiThread(() -> {
            if (incidentId != null && incidentId.equals(shownDialogIncidentId)) {
                latestIncomingLat = lat;
                latestIncomingLon = lon;
                if (accuracy > 0f) {
                    latestIncomingAcc = accuracy;
                }
            }
        });
    }

    @Override
    public void onIncomingAlertDetails(String incidentId, String userName, String rtRw,
                                       String address, String category, double lat, double lon) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed() || isEmergencyActive) return;
            if (incidentId != null && !incidentId.isEmpty() && incidentId.equals(shownDialogIncidentId)) {
                if (lat != 0.0 || lon != 0.0) {
                    latestIncomingLat = lat;
                    latestIncomingLon = lon;
                }
                return;
            }
            shownDialogIncidentId = incidentId != null ? incidentId : "";
            latestIncomingLat = lat;
            latestIncomingLon = lon;
            latestIncomingAcc = 0f;

            if (activeIncomingAlertDialog != null && activeIncomingAlertDialog.isShowing()) {
                try {
                    activeIncomingAlertDialog.dismiss();
                } catch (Exception ignored) {}
            }

            boolean villageWide = FirebaseHelper.isVillageWideCategory(category);
            String title = (villageWide ? "SIAGA DESA: " : "DARURAT WARGA: ")
                    + (userName != null && !userName.isEmpty() ? userName : "Warga");
            StringBuilder msg = new StringBuilder();
            msg.append("Kategori: ").append(category != null && !category.isEmpty() ? category : "Darurat Umum").append("\n");
            if (rtRw != null && !rtRw.isEmpty()) {
                msg.append("Wilayah: RT ").append(rtRw).append("\n");
            }
            if (address != null && !address.isEmpty()) {
                msg.append("Alamat: ").append(address).append("\n");
            }
            msg.append("\nSegera periksa lokasi warga atau matikan sirine bila Anda sudah mengetahuinya.");

            MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this)
                    .setTitle(title)
                    .setMessage(msg.toString())
                    .setCancelable(true)
                    .setNegativeButton("Matikan Sirine", (d, w) -> {
                        if (isBound && emergencyService != null) {
                            emergencyService.stopIncomingAlert();
                        } else {
                            sendServiceActionDirect("ACTION_STOP_INCOMING", null);
                        }
                    });

            if ((lat != 0.0 && lon != 0.0) || !shownDialogIncidentId.isEmpty()) {
                final String targetFbKey = shownDialogIncidentId;
                builder.setPositiveButton("Lihat Lokasi & Rute", (d, w) -> {
                    if (isBound && emergencyService != null) {
                        emergencyService.stopIncomingAlert();
                    } else {
                        sendServiceActionDirect("ACTION_STOP_INCOMING", null);
                    }
                    String sub = (category != null ? category : "Darurat Warga")
                            + ((address != null && !address.isEmpty()) ? (" • " + address) : "");
                    EmergencyMapActivity.start(
                            MainActivity.this,
                            latestIncomingLat,
                            latestIncomingLon,
                            latestIncomingAcc,
                            userName + (rtRw != null && !rtRw.isEmpty() ? (" (RT " + rtRw + ")") : ""),
                            sub,
                            false,
                            targetFbKey
                    );
                });
            } else {
                builder.setPositiveButton("Buka Linimasa", (d, w) -> selectNavTab(R.id.nav_history, true));
            }

            try {
                activeIncomingAlertDialog = builder.show();
            } catch (Exception ignored) {}
        });
    }

    private void showIncomingAlertBannerUi() {
        setStatusBadge("Warga Membutuhkan Bantuan", R.color.panic_red, R.drawable.ic_sos);
        btnCancel.setVisibility(View.GONE);
        btnSafe.setText("Matikan Sirine");
        btnSafe.setVisibility(View.VISIBLE);
        tvTimer.setVisibility(View.GONE);
        panicProgress.setVisibility(View.GONE);
        cardActiveTracking.setVisibility(View.VISIBLE);
        if (tvActiveTitle != null) {
            tvActiveTitle.setText("Peringatan Darurat Tetangga");
        }
        if (tvActiveStats != null) {
            tvActiveStats.setText(incomingAlertSummary.isEmpty()
                    ? "Buka tab Linimasa untuk melihat alamat dan titik peta warga."
                    : incomingAlertSummary);
        }
        if (btnViewIncomingTimeline != null) {
            btnViewIncomingTimeline.setVisibility(View.VISIBLE);
        }
        stopRippleAnimation();
    }

    @Override
    public void onMonitoringStateChanged(boolean isMonitoring) {
        runOnUiThread(() -> {
            if (isEmergencyActive || isIncomingAlertActive) return;
            if (isMonitoring) {
                setStatusBadge("Siaga Aktif", R.color.accent_green, R.drawable.ic_check_circle);
            } else {
                setStatusBadge("Siaga Nonaktif", R.color.panic_red, R.drawable.ic_warning);
            }
        });
    }

    // ANIMATIONS (ACTION-BUTTON-STYLE SPRING, GLOW, 1.2s HOLD RING & PULSE FOR SOS BUTTON)
    @SuppressLint("ClickableViewAccessibility")
    private void attachSosButtonTouchAnimation() {
        if (btnPanicContainer == null) return;
        final float pressTranslatePx = 4f * getResources().getDisplayMetrics().density;
        final float touchSlopPx = 28f * getResources().getDisplayMetrics().density;

        btnPanicContainer.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                isSosPressed = true;
                sosHoldTriggeredCurrentTouch = false;
                stopSosIdleBreathing();
                cancelSosHoldProgress(false);

                if (v.getParent() != null) {
                    v.getParent().requestDisallowInterceptTouchEvent(true);
                }

                v.animate().cancel();
                v.animate()
                        .scaleX(0.91f)
                        .scaleY(0.91f)
                        .translationY(pressTranslatePx)
                        .setDuration(110)
                        .setInterpolator(new DecelerateInterpolator())
                        .start();
                if (ivSosGlow != null) {
                    ivSosGlow.animate().cancel();
                    ivSosGlow.animate()
                            .scaleX(1.12f)
                            .scaleY(1.12f)
                            .alpha(1.0f)
                            .translationY(pressTranslatePx)
                            .setDuration(110)
                            .setInterpolator(new DecelerateInterpolator())
                            .start();
                }

                if (!isEmergencyActive && sessionManager != null && sessionManager.isTriggerLongPress()) {
                    v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    startSosHoldProgress(v);
                }
            } else if (action == MotionEvent.ACTION_MOVE) {
                if (isSosPressed && !sosHoldTriggeredCurrentTouch) {
                    float x = event.getX();
                    float y = event.getY();
                    if (x < -touchSlopPx || x > v.getWidth() + touchSlopPx
                            || y < -touchSlopPx || y > v.getHeight() + touchSlopPx) {
                        releaseSosButtonPress(v, true);
                    }
                }
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                if (v.getParent() != null) {
                    v.getParent().requestDisallowInterceptTouchEvent(false);
                }
                if (isSosPressed) {
                    releaseSosButtonPress(v, !sosHoldTriggeredCurrentTouch);
                }
            }
            return false;
        });
    }

    private void startSosHoldProgress(View buttonView) {
        if (panicProgress != null) {
            panicProgress.setProgress(0);
            panicProgress.setVisibility(View.VISIBLE);
        }
        if (tvPanicSubtitle != null) {
            tvPanicSubtitle.setText("Tahan terus...");
        }

        sosHoldProgressAnimator = ValueAnimator.ofInt(0, 100);
        sosHoldProgressAnimator.setDuration(SOS_HOLD_DURATION_MS);
        sosHoldProgressAnimator.setInterpolator(new LinearInterpolator());
        sosHoldProgressAnimator.addUpdateListener(anim -> {
            if (!isSosPressed || isEmergencyActive || sosHoldTriggeredCurrentTouch) return;
            int progress = (int) anim.getAnimatedValue();
            if (panicProgress != null) {
                panicProgress.setProgress(progress);
            }
            if (progress >= 100) {
                sosHoldTriggeredCurrentTouch = true;
                isSosPressed = false;
                lastSosClickTime = System.currentTimeMillis();

                boolean lockRequired = sessionManager != null
                        && sessionManager.isDeviceLockEnabled()
                        && DeviceLockHelper.isDeviceSecure(MainActivity.this);
                cancelSosHoldProgress(lockRequired);

                buttonView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                buttonView.animate().cancel();
                buttonView.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .translationY(0f)
                        .setDuration(260)
                        .setInterpolator(new OvershootInterpolator(1.4f))
                        .start();
                if (ivSosGlow != null) {
                    ivSosGlow.animate().cancel();
                    ivSosGlow.animate()
                            .scaleX(1f)
                            .scaleY(1f)
                            .alpha(getBaseSosGlowAlpha())
                            .translationY(0f)
                            .setDuration(240)
                            .setInterpolator(new DecelerateInterpolator())
                            .start();
                }

                triggerSosWithOptionalDeviceLock("Tahan Tombol SOS");
            }
        });
        sosHoldProgressAnimator.start();
    }

    private void cancelSosHoldProgress(boolean resetVisuals) {
        if (sosHoldProgressAnimator != null) {
            sosHoldProgressAnimator.cancel();
            sosHoldProgressAnimator = null;
        }
        if (resetVisuals && !isEmergencyActive) {
            if (panicProgress != null) {
                panicProgress.setProgress(0);
                panicProgress.setVisibility(View.GONE);
            }
            updatePanicSubtitleIdle();
        }
    }

    private void releaseSosButtonPress(View v, boolean resetHoldRing) {
        isSosPressed = false;
        cancelSosHoldProgress(resetHoldRing);

        v.animate().cancel();
        v.animate()
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(260)
                .setInterpolator(new OvershootInterpolator(1.38f))
                .withEndAction(this::syncSosButtonAmbientAnimation)
                .start();
        if (ivSosGlow != null) {
            ivSosGlow.animate().cancel();
            ivSosGlow.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .alpha(getBaseSosGlowAlpha())
                    .translationY(0f)
                    .setDuration(240)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }
    }

    private float getBaseSosGlowAlpha() {
        boolean isNight = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        return isNight ? 0.78f : 0.48f;
    }

    private void playSosButtonSpringPop() {
        if (btnPanicContainer == null) return;
        stopSosIdleBreathing();

        float startOffsetPx = 14f * getResources().getDisplayMetrics().density;
        btnPanicContainer.animate().cancel();
        btnPanicContainer.setScaleX(0.86f);
        btnPanicContainer.setScaleY(0.86f);
        btnPanicContainer.setTranslationY(startOffsetPx);
        btnPanicContainer.animate()
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(280)
                .setInterpolator(new OvershootInterpolator(1.25f))
                .withEndAction(this::syncSosButtonAmbientAnimation)
                .start();

        if (ivSosGlow != null) {
            ivSosGlow.animate().cancel();
            ivSosGlow.setScaleX(0.80f);
            ivSosGlow.setScaleY(0.80f);
            ivSosGlow.setAlpha(0.15f);
            ivSosGlow.setTranslationY(startOffsetPx);
            ivSosGlow.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .alpha(getBaseSosGlowAlpha())
                    .translationY(0f)
                    .setDuration(280)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }
    }

    private void syncSosButtonAmbientAnimation() {
        if (!isActivityResumed || selectedNavTabId != R.id.nav_sos || isSosPressed) {
            stopSosIdleBreathing();
            return;
        }
        if (isEmergencyActive) {
            startRippleAnimation();
        } else {
            startSosIdleBreathing();
        }
    }

    private void startSosIdleBreathing() {
        if (sosIdleBreathingAnimator != null && sosIdleBreathingAnimator.isRunning()) return;
        if (btnPanicContainer == null || ivSosGlow == null) return;

        boolean isNight = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        final float minGlowAlpha = isNight ? 0.52f : 0.30f;
        final float maxGlowAlpha = isNight ? 0.90f : 0.60f;
        final float floatLiftPx = -2.5f * getResources().getDisplayMetrics().density;

        sosIdleBreathingAnimator = ValueAnimator.ofFloat(0f, 1f);
        sosIdleBreathingAnimator.setDuration(2000);
        sosIdleBreathingAnimator.setRepeatMode(ValueAnimator.REVERSE);
        sosIdleBreathingAnimator.setRepeatCount(ValueAnimator.INFINITE);
        sosIdleBreathingAnimator.setInterpolator(new AccelerateDecelerateInterpolator());
        sosIdleBreathingAnimator.addUpdateListener(anim -> {
            if (isSosPressed || isEmergencyActive) return;
            float f = (float) anim.getAnimatedValue();
            if (ivSosGlow != null) {
                float glowScale = 0.95f + (0.11f * f);
                ivSosGlow.setScaleX(glowScale);
                ivSosGlow.setScaleY(glowScale);
                ivSosGlow.setAlpha(minGlowAlpha + ((maxGlowAlpha - minGlowAlpha) * f));
                ivSosGlow.setTranslationY(floatLiftPx * f);
            }
            if (btnPanicContainer != null) {
                float btnScale = 1.0f + (0.022f * f);
                btnPanicContainer.setScaleX(btnScale);
                btnPanicContainer.setScaleY(btnScale);
                btnPanicContainer.setTranslationY(floatLiftPx * f);
            }
        });
        sosIdleBreathingAnimator.start();
    }

    private void stopSosIdleBreathing() {
        if (sosIdleBreathingAnimator != null) {
            sosIdleBreathingAnimator.cancel();
            sosIdleBreathingAnimator = null;
        }
    }

    private void startRippleAnimation() {
        stopSosIdleBreathing();
        if (sosActivePulseAnimator != null && sosActivePulseAnimator.isRunning()) return;
        if (panicRipple != null) {
            panicRipple.setVisibility(View.VISIBLE);
        }

        sosActivePulseAnimator = ValueAnimator.ofFloat(0f, 1f);
        sosActivePulseAnimator.setDuration(950);
        sosActivePulseAnimator.setRepeatMode(ValueAnimator.RESTART);
        sosActivePulseAnimator.setRepeatCount(ValueAnimator.INFINITE);
        sosActivePulseAnimator.setInterpolator(new DecelerateInterpolator());
        sosActivePulseAnimator.addUpdateListener(anim -> {
            float f = (float) anim.getAnimatedValue();
            if (panicRipple != null) {
                float ringScale = 0.88f + (0.34f * f);
                panicRipple.setScaleX(ringScale);
                panicRipple.setScaleY(ringScale);
                panicRipple.setAlpha(0.95f * (1f - f));
            }
            float wave = (float) Math.sin(Math.PI * f);
            if (ivSosGlow != null && !isSosPressed) {
                float glowScale = 1.0f + (0.14f * wave);
                ivSosGlow.setScaleX(glowScale);
                ivSosGlow.setScaleY(glowScale);
                ivSosGlow.setAlpha(0.65f + (0.35f * wave));
            }
            if (btnPanicContainer != null && !isSosPressed) {
                float btnScale = 1.0f + (0.035f * wave);
                btnPanicContainer.setScaleX(btnScale);
                btnPanicContainer.setScaleY(btnScale);
            }
        });
        sosActivePulseAnimator.start();
    }

    private void stopRippleAnimation() {
        if (sosActivePulseAnimator != null) {
            sosActivePulseAnimator.cancel();
            sosActivePulseAnimator = null;
        }
        if (panicRipple != null) {
            panicRipple.clearAnimation();
            panicRipple.setScaleX(1f);
            panicRipple.setScaleY(1f);
            panicRipple.setAlpha(0f);
            panicRipple.setVisibility(View.INVISIBLE);
        }
        if (btnPanicContainer != null && !isSosPressed) {
            btnPanicContainer.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .translationY(0f)
                    .setDuration(220)
                    .setInterpolator(new OvershootInterpolator(1.2f))
                    .withEndAction(this::syncSosButtonAmbientAnimation)
                    .start();
        } else {
            syncSosButtonAmbientAnimation();
        }
    }

    private void stopAllSosAnimators() {
        isSosPressed = false;
        cancelSosHoldProgress(true);
        stopSosIdleBreathing();
        if (sosActivePulseAnimator != null) {
            sosActivePulseAnimator.cancel();
            sosActivePulseAnimator = null;
        }
        if (btnPanicContainer != null) {
            btnPanicContainer.animate().cancel();
            btnPanicContainer.setScaleX(1f);
            btnPanicContainer.setScaleY(1f);
            btnPanicContainer.setTranslationY(0f);
        }
        if (ivSosGlow != null) {
            ivSosGlow.animate().cancel();
            ivSosGlow.setScaleX(1f);
            ivSosGlow.setScaleY(1f);
            ivSosGlow.setTranslationY(0f);
            ivSosGlow.setAlpha(getBaseSosGlowAlpha());
        }
    }

    // RUNTIME PERMISSIONS

    private void checkEssentialRuntimePermissions() {
        List<String> needed = new ArrayList<>();
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.ACCESS_FINE_LOCATION);
            needed.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (!needed.isEmpty() && !sessionManager.isWelcomeShown()) {
            sessionManager.setWelcomeShown(true);
            ActivityCompat.requestPermissions(this, needed.toArray(new String[0]), PERMISSIONS_REQUEST_CODE);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == PERMISSIONS_REQUEST_CODE) {
            boolean someDenied = false;
            for (int result : grantResults) {
                if (result == PackageManager.PERMISSION_DENIED) {
                    someDenied = true;
                    break;
                }
            }
            updateGpsStatus();
            if (someDenied) {
                Toast.makeText(this, "Sebagian izin belum diberikan. Fitur tetap berjalan sesuai izin yang tersedia.", Toast.LENGTH_LONG).show();
            } else {
                Toast.makeText(this, "Sistem Siaga Warga RT terlindungi penuh.", Toast.LENGTH_SHORT).show();
            }
            syncServiceSettings();
        } else if (requestCode == 105) {
            updateGpsStatus();
            syncServiceSettings();
        }
    }

    @Override
    protected void onDestroy() {
        stopForegroundPolicyWatcher();
        stopAllSosAnimators();
        if (activeIncomingAlertDialog != null && activeIncomingAlertDialog.isShowing()) {
            try {
                activeIncomingAlertDialog.dismiss();
            } catch (Exception ignored) {}
            activeIncomingAlertDialog = null;
        }
        dismissBannedDeviceDialog();
        if (activeUpdateDialog != null && activeUpdateDialog.isShowing()) {
            try {
                activeUpdateDialog.dismiss();
            } catch (Exception ignored) {}
            activeUpdateDialog = null;
        }
        super.onDestroy();
        if (isBound) {
            emergencyService.setListener(null);
            unbindService(serviceConnection);
            isBound = false;
        }
    }

    private static abstract class SimpleTextWatcher implements TextWatcher {
        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {}
    }
}
