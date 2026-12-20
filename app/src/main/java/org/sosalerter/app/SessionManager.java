package org.sosalerter.app;

import android.content.Context;
import android.content.SharedPreferences;

public class SessionManager {
    private static final String PREF_NAME = "SOSAlerterPrefs";
    private static final String KEY_IS_LOGGED_IN = "isLoggedIn";
    
    private static final String KEY_USER_NAME = "userName";
    private static final String KEY_CUSTOM_MESSAGE = "customMessage";
    private static final String KEY_SMS_INTERVAL = "smsInterval";

    // Triggers
    private static final String KEY_TRIGGER_POWER_TRIPLE = "triggerPowerTriple";
    private static final String KEY_TRIGGER_LONG_PRESS = "triggerLongPressV2";
    private static final String KEY_TRIGGER_VOLUME_COMBO = "triggerVolumeCombo";
    private static final String KEY_TRIGGER_SHAKE = "triggerShake";
    private static final String KEY_TRIGGER_VOICE = "triggerVoice";
    private static final String KEY_DEVICE_LOCK_ENABLED = "deviceLockEnabled";

    // Alarm styles
    private static final String KEY_SIREN_ENABLED = "sirenEnabled";
    private static final String KEY_SIREN_TYPE = "sirenType";
    private static final String KEY_FLASHLIGHT_ENABLED = "flashlightEnabled";
    private static final String KEY_LOUD_MODE = "loudMode";

    // Profil Warga RT/RW KKN Sawarna & Firebase
    private static final String KEY_USER_PHONE = "userPhone";
    private static final String KEY_USER_RT = "userRt";
    private static final String KEY_USER_RW = "userRw";
    private static final String KEY_USER_DESA = "userDesa";
    private static final String KEY_USER_ADDRESS = "userAddress";
    private static final String KEY_USER_ROLE = "userRole";
    private static final String KEY_ACTIVE_FIREBASE_ID = "activeFirebaseId";
    private static final String KEY_FIREBASE_DATA_ENABLED = "firebaseDataEnabled";
    private static final String KEY_SMS_BACKUP_ENABLED = "smsBackupEnabled";
    private static final String KEY_EMERGENCY_CATEGORY = "emergencyCategory";
    private static final String KEY_FALLBACK_DEVICE_ID = "fallbackDeviceId";
    private static final String KEY_INSTALL_INSTANCE_ID = "installInstanceIdV2";
    private static final String KEY_HANDLED_INCIDENT_IDS = "handledIncomingIncidentIdsV2";
    private static final String KEY_WIDGET_EMERGENCY_ACTIVE = "widgetEmergencyActive";
    private static final String KEY_WIDGET_ARMED_UNTIL_MS = "widgetArmedUntilMs";
    private static final String KEY_PREFERRED_MAP_LAYER = "preferredMapLayerV3";
    private static final String KEY_DEVICE_BANNED = "deviceBanned";
    private static final String KEY_DEVICE_BAN_REASON = "deviceBanReason";
    private static final String KEY_LAST_UPDATE_CHECK_MS = "lastUpdateCheckMs";
    private static final String KEY_DISMISSED_UPDATE_CODE = "dismissedUpdateCode";
    private static final String KEY_ADMIN_BEARER_TOKEN = "adminBearerToken";
    private static final String KEY_ADMIN_EMAIL = "adminEmail";

    private SharedPreferences prefs;
    private SharedPreferences.Editor editor;

    public SessionManager(Context context) {
        prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        editor = prefs.edit();
    }

    public void setLoggedIn(boolean isLoggedIn) {
        editor.putBoolean(KEY_IS_LOGGED_IN, isLoggedIn);
        editor.apply();
    }

    public boolean isLoggedIn() {
        return prefs.getBoolean(KEY_IS_LOGGED_IN, false);
    }

    private static final String KEY_IS_SETUP_COMPLETED = "isSetupCompleted";

    public void setSetupCompleted(boolean completed) {
        editor.putBoolean(KEY_IS_SETUP_COMPLETED, completed);
        editor.apply();
    }

    public boolean isSetupCompleted() {
        return prefs.getBoolean(KEY_IS_SETUP_COMPLETED, false);
    }

    private static final String KEY_WELCOME_SHOWN = "welcomeShown";

    public void setWelcomeShown(boolean shown) {
        editor.putBoolean(KEY_WELCOME_SHOWN, shown);
        editor.apply();
    }

    public boolean isWelcomeShown() {
        return prefs.getBoolean(KEY_WELCOME_SHOWN, false);
    }

    private static final String KEY_EMERGENCY_CALLING_ENABLED = "emergencyCallingEnabled";
    private static final String KEY_EMERGENCY_CALL_PHONE = "emergencyCallPhone";
    private static final String KEY_EMERGENCY_CALL_DELAY = "emergencyCallDelay";

    public void setEmergencyCallingEnabled(boolean enabled) {
        editor.putBoolean(KEY_EMERGENCY_CALLING_ENABLED, enabled);
        editor.apply();
    }

    public boolean isEmergencyCallingEnabled() {
        return prefs.getBoolean(KEY_EMERGENCY_CALLING_ENABLED, false);
    }

    public void setEmergencyCallPhone(String phone) {
        editor.putString(KEY_EMERGENCY_CALL_PHONE, phone);
        editor.apply();
    }

    public String getEmergencyCallPhone() {
        return prefs.getString(KEY_EMERGENCY_CALL_PHONE, "");
    }

    public void setEmergencyCallDelay(int seconds) {
        editor.putInt(KEY_EMERGENCY_CALL_DELAY, seconds);
        editor.apply();
    }

    public int getEmergencyCallDelay() {
        return prefs.getInt(KEY_EMERGENCY_CALL_DELAY, 10);
    }

    public void saveUserName(String name) {
        editor.putString(KEY_USER_NAME, name);
        editor.apply();
    }

    public String getUserName() {
        return prefs.getString(KEY_USER_NAME, "Warga");
    }

    public void saveCustomMessage(String message) {
        editor.putString(KEY_CUSTOM_MESSAGE, message);
        editor.apply();
    }

    public String getCustomMessage() {
        return prefs.getString(KEY_CUSTOM_MESSAGE, "");
    }

    public void saveSmsIntervalSeconds(int seconds) {
        editor.putInt(KEY_SMS_INTERVAL, seconds);
        editor.apply();
    }

    public int getSmsIntervalSeconds() {
        return prefs.getInt(KEY_SMS_INTERVAL, 60); // default every 60 seconds
    }

    // TRIGGER SETTERS/GETTERS

    public void setTriggerPowerTriple(boolean enabled) {
        editor.putBoolean(KEY_TRIGGER_POWER_TRIPLE, enabled);
        editor.apply();
    }

    public boolean isTriggerPowerTriple() {
        return prefs.getBoolean(KEY_TRIGGER_POWER_TRIPLE, true); // default enabled
    }

    public void setTriggerLongPress(boolean enabled) {
        editor.putBoolean(KEY_TRIGGER_LONG_PRESS, enabled);
        editor.apply();
    }

    public boolean isTriggerLongPress() {
        return prefs.getBoolean(KEY_TRIGGER_LONG_PRESS, true);
    }

    public void setDeviceLockEnabled(boolean enabled) {
        editor.putBoolean(KEY_DEVICE_LOCK_ENABLED, enabled);
        editor.apply();
    }

    public boolean isDeviceLockEnabled() {
        return prefs.getBoolean(KEY_DEVICE_LOCK_ENABLED, false);
    }

    public void setWidgetEmergencyActive(boolean active) {
        editor.putBoolean(KEY_WIDGET_EMERGENCY_ACTIVE, active);
        editor.apply();
    }

    public boolean isWidgetEmergencyActive() {
        return prefs.getBoolean(KEY_WIDGET_EMERGENCY_ACTIVE, false);
    }

    public void setWidgetArmedUntilMs(long untilMs) {
        editor.putLong(KEY_WIDGET_ARMED_UNTIL_MS, untilMs);
        editor.apply();
    }

    public long getWidgetArmedUntilMs() {
        return prefs.getLong(KEY_WIDGET_ARMED_UNTIL_MS, 0L);
    }

    public boolean isWidgetCurrentlyArmed() {
        long until = getWidgetArmedUntilMs();
        return until > 0L && System.currentTimeMillis() < until;
    }

    public void setPreferredMapLayer(int layerMode) {
        editor.putInt(KEY_PREFERRED_MAP_LAYER, Math.max(0, Math.min(2, layerMode)));
        editor.apply();
    }

    public int getPreferredMapLayer() {
        return prefs.getInt(KEY_PREFERRED_MAP_LAYER, 0);
    }

    public void setTriggerVolumeCombo(boolean enabled) {
        editor.putBoolean(KEY_TRIGGER_VOLUME_COMBO, enabled);
        editor.apply();
    }

    public boolean isTriggerVolumeCombo() {
        return prefs.getBoolean(KEY_TRIGGER_VOLUME_COMBO, false);
    }

    public void setTriggerShake(boolean enabled) {
        editor.putBoolean(KEY_TRIGGER_SHAKE, enabled);
        editor.apply();
    }

    public boolean isTriggerShake() {
        return prefs.getBoolean(KEY_TRIGGER_SHAKE, true);
    }

    public void setTriggerVoice(boolean enabled) {
        editor.putBoolean(KEY_TRIGGER_VOICE, enabled);
        editor.apply();
    }

    public boolean isTriggerVoice() {
        return prefs.getBoolean(KEY_TRIGGER_VOICE, false);
    }

    // ALARM PROFILE SETTERS/GETTERS

    public void setSirenEnabled(boolean enabled) {
        editor.putBoolean(KEY_SIREN_ENABLED, enabled);
        editor.apply();
    }

    public boolean isSirenEnabled() {
        return prefs.getBoolean(KEY_SIREN_ENABLED, true);
    }

    public void setSirenType(int sirenType) {
        editor.putInt(KEY_SIREN_TYPE, Math.max(0, Math.min(4, sirenType)));
        editor.apply();
    }

    public int getSirenType() {
        return prefs.getInt(KEY_SIREN_TYPE, 0);
    }

    public void setFlashlightEnabled(boolean enabled) {
        editor.putBoolean(KEY_FLASHLIGHT_ENABLED, enabled);
        editor.apply();
    }

    public boolean isFlashlightEnabled() {
        return prefs.getBoolean(KEY_FLASHLIGHT_ENABLED, true);
    }

    public void setLoudMode(boolean enabled) {
        editor.putBoolean(KEY_LOUD_MODE, enabled);
        editor.apply();
    }

    public boolean isLoudMode() {
        return prefs.getBoolean(KEY_LOUD_MODE, true);
    }

    // GETTERS & SETTERS PROFIL WARGA RT/RW & FIREBASE

    public void saveUserPhone(String phone) {
        editor.putString(KEY_USER_PHONE, phone);
        editor.apply();
    }

    public String getUserPhone() {
        return prefs.getString(KEY_USER_PHONE, "");
    }

    public void saveUserRt(String rt) {
        editor.putString(KEY_USER_RT, org.sosalerter.app.util.FirebaseHelper.normalizeTwoDigitCode(rt));
        editor.apply();
    }

    public String getUserRt() {
        return org.sosalerter.app.util.FirebaseHelper.normalizeTwoDigitCode(prefs.getString(KEY_USER_RT, "01"));
    }

    public void saveUserRw(String rw) {
        editor.putString(KEY_USER_RW, org.sosalerter.app.util.FirebaseHelper.normalizeTwoDigitCode(rw));
        editor.apply();
    }

    public String getUserRw() {
        return org.sosalerter.app.util.FirebaseHelper.normalizeTwoDigitCode(prefs.getString(KEY_USER_RW, "05"));
    }

    public void saveUserDesa(String desa) {
        editor.putString(KEY_USER_DESA, desa);
        editor.apply();
    }

    public String getUserDesa() {
        return prefs.getString(KEY_USER_DESA, "Sawarna");
    }

    public void saveUserAddress(String address) {
        editor.putString(KEY_USER_ADDRESS, address);
        editor.apply();
    }

    public String getUserAddress() {
        return prefs.getString(KEY_USER_ADDRESS, "");
    }

    public void saveUserRole(String role) {
        editor.putString(KEY_USER_ROLE, role);
        editor.apply();
    }

    public String getUserRole() {
        return prefs.getString(KEY_USER_ROLE, "warga");
    }

    public void setActiveFirebaseId(String id) {
        editor.putString(KEY_ACTIVE_FIREBASE_ID, id);
        editor.apply();
    }

    public String getActiveFirebaseId() {
        return prefs.getString(KEY_ACTIVE_FIREBASE_ID, "");
    }

    public void setFirebaseDataEnabled(boolean enabled) {
        editor.putBoolean(KEY_FIREBASE_DATA_ENABLED, enabled);
        editor.apply();
    }

    public boolean isFirebaseDataEnabled() {
        return prefs.getBoolean(KEY_FIREBASE_DATA_ENABLED, true);
    }

    public void setSmsBackupEnabled(boolean enabled) {
        editor.putBoolean(KEY_SMS_BACKUP_ENABLED, enabled);
        editor.apply();
    }

    public boolean isSmsBackupEnabled() {
        return prefs.getBoolean(KEY_SMS_BACKUP_ENABLED, false);
    }

    public void setEmergencyCategory(String category) {
        editor.putString(KEY_EMERGENCY_CATEGORY, category);
        editor.apply();
    }

    public String getEmergencyCategory() {
        return prefs.getString(KEY_EMERGENCY_CATEGORY, "Darurat Umum");
    }

    public String getOrCreateDeviceId(Context context) {
        String installId = prefs.getString(KEY_INSTALL_INSTANCE_ID, "");
        if (installId == null || installId.isEmpty()) {
            installId = java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 8);
            editor.putString(KEY_INSTALL_INSTANCE_ID, installId);
            editor.apply();
        }
        try {
            String androidId = android.provider.Settings.Secure.getString(
                    context.getContentResolver(),
                    android.provider.Settings.Secure.ANDROID_ID
            );
            if (androidId != null && !androidId.trim().isEmpty()) {
                return androidId.trim() + "_" + installId;
            }
        } catch (Exception ignored) {}
        String cached = prefs.getString(KEY_FALLBACK_DEVICE_ID, "");
        if (cached == null || cached.isEmpty()) {
            cached = "siwarna_" + java.util.UUID.randomUUID().toString();
            editor.putString(KEY_FALLBACK_DEVICE_ID, cached);
            editor.apply();
        }
        return cached + "_" + installId;
    }

    public synchronized boolean isIncidentAlertHandled(String incidentId) {
        if (incidentId == null || incidentId.trim().isEmpty()) return false;
        String norm = org.sosalerter.app.util.FirebaseHelper.extractPushId(incidentId);
        if (norm.isEmpty()) return false;
        String raw = prefs.getString(KEY_HANDLED_INCIDENT_IDS, "");
        if (raw == null || raw.isEmpty()) return false;
        for (String token : raw.split("\\|")) {
            if (norm.equals(token)) return true;
        }
        return false;
    }

    public synchronized void markIncidentAlertHandled(String incidentId) {
        if (incidentId == null || incidentId.trim().isEmpty()) return;
        String norm = org.sosalerter.app.util.FirebaseHelper.extractPushId(incidentId);
        if (norm.isEmpty()) return;

        String raw = prefs.getString(KEY_HANDLED_INCIDENT_IDS, "");
        java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();
        if (raw != null && !raw.isEmpty()) {
            for (String token : raw.split("\\|")) {
                if (token != null && !token.isEmpty()) {
                    set.add(token);
                }
            }
        }
        set.remove(norm);
        set.add(norm);
        while (set.size() > 60) {
            java.util.Iterator<String> it = set.iterator();
            if (it.hasNext()) {
                it.next();
                it.remove();
            }
        }
        editor.putString(KEY_HANDLED_INCIDENT_IDS, android.text.TextUtils.join("|", set));
        editor.apply();
    }

    public void setDeviceBanned(boolean banned, String reason) {
        editor.putBoolean(KEY_DEVICE_BANNED, banned);
        editor.putString(KEY_DEVICE_BAN_REASON, reason != null ? reason.trim() : "");
        editor.apply();
    }

    public boolean isDeviceBanned() {
        return prefs.getBoolean(KEY_DEVICE_BANNED, false);
    }

    public String getDeviceBanReason() {
        return prefs.getString(KEY_DEVICE_BAN_REASON, "");
    }

    public void setLastUpdateCheckMs(long tsMs) {
        editor.putLong(KEY_LAST_UPDATE_CHECK_MS, tsMs);
        editor.apply();
    }

    public long getLastUpdateCheckMs() {
        return prefs.getLong(KEY_LAST_UPDATE_CHECK_MS, 0L);
    }

    public void setDismissedUpdateVersionCode(int versionCode) {
        editor.putInt(KEY_DISMISSED_UPDATE_CODE, versionCode);
        editor.apply();
    }

    public int getDismissedUpdateVersionCode() {
        return prefs.getInt(KEY_DISMISSED_UPDATE_CODE, 0);
    }

    public void saveAdminSession(String email, String token) {
        editor.putString(KEY_ADMIN_EMAIL, email != null ? email.trim() : "");
        editor.putString(KEY_ADMIN_BEARER_TOKEN, token != null ? token.trim() : "");
        editor.apply();
    }

    public String getAdminBearerToken() {
        return prefs.getString(KEY_ADMIN_BEARER_TOKEN, "");
    }

    public String getAdminEmail() {
        return prefs.getString(KEY_ADMIN_EMAIL, "");
    }

    public boolean isAdminLoggedIn() {
        return !getAdminBearerToken().isEmpty();
    }

    public void clearAdminSession() {
        editor.remove(KEY_ADMIN_BEARER_TOKEN);
        editor.apply();
    }
}
