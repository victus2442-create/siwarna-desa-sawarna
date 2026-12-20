package org.sosalerter.app;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Patterns;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.TextInputEditText;

import org.json.JSONArray;
import org.json.JSONObject;
import org.sosalerter.app.util.AdminApiHelper;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Panel Admin SIWARNA langsung di dalam aplikasi Android agar pengelola/admin
 * dapat memantau statistik, menghentikan SOS pengguna, memblokir perangkat,
 * mengelola update APK, dan menambah akun admin tanpa perlu membuka website.
 */
public class AdminActivity extends AppCompatActivity {

    private static final int TAB_DEVICES = 0;
    private static final int TAB_SOS = 1;
    private static final int TAB_UPDATE = 2;
    private static final int TAB_ADMINS = 3;

    private SessionManager sessionManager;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private Runnable activeCooldownTask;

    private View layoutAdminLogin;
    private View layoutAdminLoading;
    private View layoutAdminDashboard;

    private TextInputEditText etAdminEmail;
    private TextInputEditText etAdminPassword;
    private TextView tvAdminLoginStatus;
    private MaterialButton btnAdminLogin;
    private MaterialButton btnAdminForgotPassword;

    private TextView tvAdminSessionEmail;
    private TextView tvKpiVisits;
    private TextView tvKpiVisitsSub;
    private TextView tvKpiDownloads;
    private TextView tvKpiDownloadsSub;
    private TextView tvKpiDevices;
    private TextView tvKpiDevicesSub;
    private TextView tvKpiSos;
    private TextView tvKpiUpdateVer;

    private MaterialButton btnAdminTabDevices;
    private MaterialButton btnAdminTabSos;
    private MaterialButton btnAdminTabUpdate;
    private MaterialButton btnAdminTabAdmins;

    private View panelAdminDevices;
    private View panelAdminSos;
    private View panelAdminUpdate;
    private View panelAdminAdmins;

    private TextInputEditText etAdminDeviceSearch;
    private LinearLayout containerAdminDevices;
    private LinearLayout containerAdminSos;
    private LinearLayout containerAdminAccounts;

    private TextView tvAdminGithubSummary;
    private MaterialButton btnCopyGithubToForm;
    private MaterialSwitch swAdminUpdateEnabled;
    private MaterialSwitch swAdminForceUpdate;
    private TextView tvAdminUpdateHint;
    private TextInputEditText etAdminVerName;
    private TextInputEditText etAdminVerCode;
    private TextInputEditText etAdminApkUrl;
    private TextInputEditText etAdminReleaseUrl;
    private TextInputEditText etAdminReleaseNotes;
    private MaterialButton btnAdminSaveUpdate;

    private TextInputEditText etNewAdminEmail;
    private TextInputEditText etNewAdminPassword;
    private MaterialButton btnAddAdminAccount;

    private JSONObject currentDashboardData;
    private int currentTab = TAB_DEVICES;
    private final SimpleDateFormat timeFmt = new SimpleDateFormat("dd MMM yyyy, HH:mm", new Locale("id", "ID"));

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_admin);

        sessionManager = new SessionManager(this);

        MaterialToolbar toolbar = findViewById(R.id.toolbarAdmin);
        if (toolbar != null) {
            toolbar.setNavigationOnClickListener(v -> finish());
        }

        bindViews();
        setupListeners();
        selectTab(TAB_DEVICES);

        String savedEmail = sessionManager.getAdminEmail();
        if (!savedEmail.isEmpty() && etAdminEmail != null) {
            etAdminEmail.setText(savedEmail);
        }

        if (sessionManager.isAdminLoggedIn()) {
            loadDashboardData(false);
        } else {
            showLoginView(null);
        }
    }

    @Override
    protected void onDestroy() {
        stopActiveCooldownTask();
        super.onDestroy();
    }

    private void bindViews() {
        layoutAdminLogin = findViewById(R.id.layoutAdminLogin);
        layoutAdminLoading = findViewById(R.id.layoutAdminLoading);
        layoutAdminDashboard = findViewById(R.id.layoutAdminDashboard);

        etAdminEmail = findViewById(R.id.etAdminEmail);
        etAdminPassword = findViewById(R.id.etAdminPassword);
        tvAdminLoginStatus = findViewById(R.id.tvAdminLoginStatus);
        btnAdminLogin = findViewById(R.id.btnAdminLogin);
        btnAdminForgotPassword = findViewById(R.id.btnAdminForgotPassword);

        tvAdminSessionEmail = findViewById(R.id.tvAdminSessionEmail);
        tvKpiVisits = findViewById(R.id.tvKpiVisits);
        tvKpiVisitsSub = findViewById(R.id.tvKpiVisitsSub);
        tvKpiDownloads = findViewById(R.id.tvKpiDownloads);
        tvKpiDownloadsSub = findViewById(R.id.tvKpiDownloadsSub);
        tvKpiDevices = findViewById(R.id.tvKpiDevices);
        tvKpiDevicesSub = findViewById(R.id.tvKpiDevicesSub);
        tvKpiSos = findViewById(R.id.tvKpiSos);
        tvKpiUpdateVer = findViewById(R.id.tvKpiUpdateVer);

        btnAdminTabDevices = findViewById(R.id.btnAdminTabDevices);
        btnAdminTabSos = findViewById(R.id.btnAdminTabSos);
        btnAdminTabUpdate = findViewById(R.id.btnAdminTabUpdate);
        btnAdminTabAdmins = findViewById(R.id.btnAdminTabAdmins);

        panelAdminDevices = findViewById(R.id.panelAdminDevices);
        panelAdminSos = findViewById(R.id.panelAdminSos);
        panelAdminUpdate = findViewById(R.id.panelAdminUpdate);
        panelAdminAdmins = findViewById(R.id.panelAdminAdmins);

        etAdminDeviceSearch = findViewById(R.id.etAdminDeviceSearch);
        containerAdminDevices = findViewById(R.id.containerAdminDevices);
        containerAdminSos = findViewById(R.id.containerAdminSos);
        containerAdminAccounts = findViewById(R.id.containerAdminAccounts);

        tvAdminGithubSummary = findViewById(R.id.tvAdminGithubSummary);
        btnCopyGithubToForm = findViewById(R.id.btnCopyGithubToForm);
        swAdminUpdateEnabled = findViewById(R.id.swAdminUpdateEnabled);
        swAdminForceUpdate = findViewById(R.id.swAdminForceUpdate);
        tvAdminUpdateHint = findViewById(R.id.tvAdminUpdateHint);
        etAdminVerName = findViewById(R.id.etAdminVerName);
        etAdminVerCode = findViewById(R.id.etAdminVerCode);
        etAdminApkUrl = findViewById(R.id.etAdminApkUrl);
        etAdminReleaseUrl = findViewById(R.id.etAdminReleaseUrl);
        etAdminReleaseNotes = findViewById(R.id.etAdminReleaseNotes);
        btnAdminSaveUpdate = findViewById(R.id.btnAdminSaveUpdate);

        etNewAdminEmail = findViewById(R.id.etNewAdminEmail);
        etNewAdminPassword = findViewById(R.id.etNewAdminPassword);
        btnAddAdminAccount = findViewById(R.id.btnAddAdminAccount);
    }

    private void setupListeners() {
        btnAdminLogin.setOnClickListener(v -> performLogin());
        btnAdminForgotPassword.setOnClickListener(v -> performForgotPassword());

        findViewById(R.id.btnAdminRefresh).setOnClickListener(v -> loadDashboardData(true));
        findViewById(R.id.btnAdminLogout).setOnClickListener(v -> {
            sessionManager.clearAdminSession();
            currentDashboardData = null;
            showLoginView("Anda telah keluar dari Panel Admin.");
        });

        btnAdminTabDevices.setOnClickListener(v -> selectTab(TAB_DEVICES));
        btnAdminTabSos.setOnClickListener(v -> selectTab(TAB_SOS));
        btnAdminTabUpdate.setOnClickListener(v -> selectTab(TAB_UPDATE));
        btnAdminTabAdmins.setOnClickListener(v -> selectTab(TAB_ADMINS));

        etAdminDeviceSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                renderDevicesList();
            }
        });

        btnCopyGithubToForm.setOnClickListener(v -> copyLatestGithubToUpdateForm());
        swAdminUpdateEnabled.setOnCheckedChangeListener((buttonView, isChecked) -> refreshUpdateHint());
        etAdminVerCode.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                refreshUpdateHint();
            }
        });
        btnAdminSaveUpdate.setOnClickListener(v -> saveUpdateConfig());
        btnAddAdminAccount.setOnClickListener(v -> addAdminAccount());
    }

    private void showLoginView(String statusMsg) {
        layoutAdminLogin.setVisibility(View.VISIBLE);
        layoutAdminLoading.setVisibility(View.GONE);
        layoutAdminDashboard.setVisibility(View.GONE);
        if (statusMsg != null && !statusMsg.trim().isEmpty()) {
            tvAdminLoginStatus.setText(statusMsg);
            tvAdminLoginStatus.setVisibility(View.VISIBLE);
        } else {
            tvAdminLoginStatus.setVisibility(View.GONE);
        }
    }

    private void showLoadingView() {
        layoutAdminLogin.setVisibility(View.GONE);
        layoutAdminLoading.setVisibility(View.VISIBLE);
        layoutAdminDashboard.setVisibility(View.GONE);
    }

    private void showDashboardView() {
        layoutAdminLogin.setVisibility(View.GONE);
        layoutAdminLoading.setVisibility(View.GONE);
        layoutAdminDashboard.setVisibility(View.VISIBLE);
    }

    private void performLogin() {
        String email = textOf(etAdminEmail);
        String password = etAdminPassword.getText() != null ? etAdminPassword.getText().toString() : "";

        if (email.isEmpty()) {
            tvAdminLoginStatus.setText("Mohon isi email admin.");
            tvAdminLoginStatus.setVisibility(View.VISIBLE);
            return;
        }
        if (password.isEmpty()) {
            tvAdminLoginStatus.setText("Mohon isi kata sandi admin.");
            tvAdminLoginStatus.setVisibility(View.VISIBLE);
            return;
        }

        tvAdminLoginStatus.setVisibility(View.GONE);
        btnAdminLogin.setEnabled(false);
        btnAdminLogin.setText("Memeriksa...");

        AdminApiHelper.login(email, password, new AdminApiHelper.LoginCallback() {
            @Override
            public void onSuccess(String resolvedEmail, String token) {
                btnAdminLogin.setEnabled(true);
                btnAdminLogin.setText("Masuk ke Panel Admin");
                etAdminPassword.setText("");
                sessionManager.saveAdminSession(resolvedEmail, token);
                Toast.makeText(AdminActivity.this, "Berhasil masuk sebagai " + resolvedEmail, Toast.LENGTH_SHORT).show();
                loadDashboardData(false);
            }

            @Override
            public void onError(String message) {
                btnAdminLogin.setEnabled(true);
                btnAdminLogin.setText("Masuk ke Panel Admin");
                tvAdminLoginStatus.setText(message);
                tvAdminLoginStatus.setVisibility(View.VISIBLE);
            }
        });
    }

    private void performForgotPassword() {
        String email = textOf(etAdminEmail);
        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            tvAdminLoginStatus.setText("Masukkan alamat email admin yang valid untuk mengirim tautan reset sandi.");
            tvAdminLoginStatus.setVisibility(View.VISIBLE);
            return;
        }
        btnAdminForgotPassword.setEnabled(false);
        AdminApiHelper.sendResetPassword(email, new AdminApiHelper.ActionCallback() {
            @Override
            public void onSuccess(String message, JSONObject response) {
                btnAdminForgotPassword.setEnabled(true);
                tvAdminLoginStatus.setText(message);
                tvAdminLoginStatus.setVisibility(View.VISIBLE);
            }

            @Override
            public void onError(String message, boolean unauthorized) {
                btnAdminForgotPassword.setEnabled(true);
                tvAdminLoginStatus.setText(message);
                tvAdminLoginStatus.setVisibility(View.VISIBLE);
            }
        });
    }

    private void loadDashboardData(boolean showToastOnDone) {
        String token = sessionManager.getAdminBearerToken();
        if (token.isEmpty()) {
            showLoginView(null);
            return;
        }
        if (currentDashboardData == null) {
            showLoadingView();
        }
        AdminApiHelper.fetchDashboard(token, new AdminApiHelper.DashboardCallback() {
            @Override
            public void onSuccess(JSONObject data) {
                currentDashboardData = data;
                showDashboardView();
                renderDashboard();
                if (showToastOnDone) {
                    Toast.makeText(AdminActivity.this, "Data admin disegarkan.", Toast.LENGTH_SHORT).show();
                }
            }

            @Override
            public void onError(String message, boolean unauthorized) {
                if (unauthorized) {
                    sessionManager.clearAdminSession();
                    currentDashboardData = null;
                    showLoginView(message);
                } else {
                    if (currentDashboardData != null) {
                        showDashboardView();
                    } else {
                        showLoginView(message);
                    }
                    Toast.makeText(AdminActivity.this, message, Toast.LENGTH_LONG).show();
                }
            }
        });
    }

    private void renderDashboard() {
        if (currentDashboardData == null) return;
        String adminUser = currentDashboardData.optString("username", sessionManager.getAdminEmail());
        tvAdminSessionEmail.setText(adminUser.isEmpty() ? "admin" : adminUser);

        JSONObject summary = currentDashboardData.optJSONObject("summary");
        if (summary == null) summary = new JSONObject();
        JSONObject appUpdate = currentDashboardData.optJSONObject("appUpdate");
        if (appUpdate == null) appUpdate = new JSONObject();

        tvKpiVisits.setText(String.valueOf(summary.optInt("totalVisits", 0)));
        tvKpiVisitsSub.setText(summary.optInt("uniqueVisitors", 0) + " pengunjung unik");
        tvKpiDownloads.setText(String.valueOf(summary.optInt("totalDownloads", 0)));
        long lastDl = summary.optLong("lastDownloadAt", 0L);
        tvKpiDownloadsSub.setText(lastDl > 0 ? ("Terakhir: " + formatTs(lastDl)) : "Belum ada klik");
        tvKpiDevices.setText(String.valueOf(summary.optInt("totalDevices", 0)));
        tvKpiDevicesSub.setText(summary.optInt("bannedDevices", 0) + " diblokir");

        int activeSos = summary.optInt("activeSosCount", 0);
        tvKpiSos.setText(activeSos + " Aktif");
        btnAdminTabSos.setText(activeSos > 0 ? ("Pantauan SOS (" + activeSos + ")") : "Pantauan SOS");

        String updVer = appUpdate.optString("latestVersionName", "1.9.14");
        boolean updEnabled = appUpdate.optBoolean("updateEnabled", false);
        tvKpiUpdateVer.setText("v" + updVer + " • " + (updEnabled ? "Aktif" : "Nonaktif"));

        renderDevicesList();
        renderEmergenciesList();
        renderUpdateSection(appUpdate, currentDashboardData.optJSONObject("github"));
        renderAdminsList();
    }

    private void selectTab(int tabIndex) {
        currentTab = tabIndex;
        panelAdminDevices.setVisibility(tabIndex == TAB_DEVICES ? View.VISIBLE : View.GONE);
        panelAdminSos.setVisibility(tabIndex == TAB_SOS ? View.VISIBLE : View.GONE);
        panelAdminUpdate.setVisibility(tabIndex == TAB_UPDATE ? View.VISIBLE : View.GONE);
        panelAdminAdmins.setVisibility(tabIndex == TAB_ADMINS ? View.VISIBLE : View.GONE);

        styleTabButton(btnAdminTabDevices, tabIndex == TAB_DEVICES);
        styleTabButton(btnAdminTabSos, tabIndex == TAB_SOS);
        styleTabButton(btnAdminTabUpdate, tabIndex == TAB_UPDATE);
        styleTabButton(btnAdminTabAdmins, tabIndex == TAB_ADMINS);
    }

    private void styleTabButton(MaterialButton btn, boolean active) {
        int primary = MaterialColors.getColor(btn, com.google.android.material.R.attr.colorPrimary);
        int onPrimary = MaterialColors.getColor(btn, com.google.android.material.R.attr.colorOnPrimary);
        int onSurface = MaterialColors.getColor(btn, com.google.android.material.R.attr.colorOnSurface);
        int outline = MaterialColors.getColor(btn, com.google.android.material.R.attr.colorOutlineVariant);
        if (active) {
            btn.setBackgroundTintList(ColorStateList.valueOf(primary));
            btn.setTextColor(onPrimary);
            btn.setStrokeWidth(0);
        } else {
            btn.setBackgroundTintList(ColorStateList.valueOf(Color.TRANSPARENT));
            btn.setTextColor(onSurface);
            btn.setStrokeColor(ColorStateList.valueOf(outline));
            btn.setStrokeWidth(dp(1));
        }
    }

    private Map<String, Integer> buildActiveSosMap() {
        Map<String, Integer> map = new HashMap<>();
        if (currentDashboardData == null) return map;
        JSONArray list = currentDashboardData.optJSONArray("emergencies");
        if (list == null) return map;
        for (int i = 0; i < list.length(); i++) {
            JSONObject e = list.optJSONObject(i);
            if (e == null) continue;
            if ("aktif".equalsIgnoreCase(e.optString("status", ""))) {
                String uid = e.optString("userId", "");
                if (!uid.isEmpty()) {
                    Integer prev = map.get(uid);
                    map.put(uid, (prev != null ? prev : 0) + 1);
                }
            }
        }
        return map;
    }

    private void renderDevicesList() {
        containerAdminDevices.removeAllViews();
        if (currentDashboardData == null) return;
        JSONArray devices = currentDashboardData.optJSONArray("devices");
        String query = textOf(etAdminDeviceSearch).toLowerCase(Locale.ROOT);
        Map<String, Integer> activeSosMap = buildActiveSosMap();

        int rendered = 0;
        if (devices != null) {
            for (int i = 0; i < devices.length(); i++) {
                JSONObject d = devices.optJSONObject(i);
                if (d == null) continue;
                String devId = d.optString("deviceId", d.optString("key", ""));
                String userName = d.optString("userName", "Warga");
                String rt = d.optString("rt", "01");
                String rw = d.optString("rw", "05");
                String model = d.optString("deviceModel", "Perangkat Android");
                if (!query.isEmpty()) {
                    String hay = (userName + " " + rt + " " + rw + " " + model + " " + devId).toLowerCase(Locale.ROOT);
                    if (!hay.contains(query)) continue;
                }
                containerAdminDevices.addView(createDeviceCard(d, devId, activeSosMap.containsKey(devId)));
                rendered++;
            }
        }
        if (rendered == 0) {
            containerAdminDevices.addView(createEmptyText("Belum ada perangkat terdaftar atau cocok dengan pencarian."));
        }
    }

    private View createDeviceCard(JSONObject d, String devId, boolean hasActiveSos) {
        MaterialCardView card = createBaseCard();
        LinearLayout box = createCardInnerLayout();

        String userName = d.optString("userName", "Warga");
        String rt = d.optString("rt", "01");
        String rw = d.optString("rw", "05");
        String desa = d.optString("desa", "Sawarna");
        String model = d.optString("deviceModel", "Perangkat Android");
        String verName = d.optString("appVersionName", "-");
        int verCode = d.optInt("appVersionCode", 0);
        long lastSeen = d.optLong("lastSeenAt", 0L);
        boolean banned = d.optBoolean("banned", false);
        String banReason = d.optString("banReason", "").trim();

        box.addView(createTitleText(userName + " • RT " + rt + "/RW " + rw));
        box.addView(createMetaText(model + " • v" + verName + " (Code " + verCode + ") • " + desa));
        box.addView(createMetaText("ID: " + devId + "\nAktivitas: " + formatTs(lastSeen)));

        StringBuilder statusLine = new StringBuilder();
        statusLine.append("Status: ").append(banned ? "DIBLOKIR" : "AKTIF");
        if (hasActiveSos) statusLine.append(" • SOS SEDANG AKTIF");
        if (banned && !banReason.isEmpty()) statusLine.append("\nAlasan Blokir: ").append(banReason);
        TextView tvStatus = createMetaText(statusLine.toString());
        tvStatus.setTypeface(null, Typeface.BOLD);
        if (banned || hasActiveSos) {
            tvStatus.setTextColor(MaterialColors.getColor(tvStatus, com.google.android.material.R.attr.colorPrimary));
        }
        box.addView(tvStatus);

        LinearLayout actions = createActionRow();
        if (hasActiveSos) {
            actions.addView(createActionButton("Hentikan SOS", true, v ->
                    showCooldownConfirmDialog(
                            "Hentikan SOS Pengguna?",
                            "Sinyal SOS aktif milik \"" + userName + "\" akan langsung dihentikan di server dan HP pengirim.",
                            () -> runAction(jsonObj("action", "stop_user_sos", "deviceId", devId), "Sinyal SOS berhasil dihentikan")
                    )));
        }
        if (banned) {
            actions.addView(createActionButton("Buka Blokir", false, v ->
                    showCooldownConfirmDialog(
                            "Buka Blokir Perangkat?",
                            "Perangkat milik \"" + userName + "\" akan diizinkan kembali mengirim SOS.",
                            () -> runAction(jsonObj("action", "unban_device", "deviceId", devId), "Blokir perangkat dibuka")
                    )));
        } else {
            actions.addView(createActionButton("Ban Device", true, v -> showBanDialog(devId, userName)));
        }
        actions.addView(createActionButton("Hapus", false, v ->
                showCooldownConfirmDialog(
                        "Hapus Catatan Perangkat?",
                        "Hapus perangkat \"" + userName + "\" dari daftar Firebase?",
                        () -> runAction(jsonObj("action", "delete_device", "deviceId", devId), "Catatan perangkat dihapus")
                )));

        box.addView(actions);
        card.addView(box);
        return card;
    }

    private void renderEmergenciesList() {
        containerAdminSos.removeAllViews();
        if (currentDashboardData == null) return;
        JSONArray list = currentDashboardData.optJSONArray("emergencies");
        if (list == null || list.length() == 0) {
            containerAdminSos.addView(createEmptyText("Belum ada laporan SOS di Firebase RTDB."));
            return;
        }
        for (int i = 0; i < list.length(); i++) {
            JSONObject e = list.optJSONObject(i);
            if (e != null) {
                containerAdminSos.addView(createEmergencyCard(e));
            }
        }
    }

    private View createEmergencyCard(JSONObject e) {
        MaterialCardView card = createBaseCard();
        LinearLayout box = createCardInnerLayout();

        String userName = e.optString("userName", "Warga");
        String rt = e.optString("rt", "01");
        String rw = e.optString("rw", "05");
        String category = e.optString("category", "Darurat Umum");
        long ts = e.optLong("timestamp", 0L);
        String status = e.optString("status", "aktif");
        boolean isAktif = "aktif".equalsIgnoreCase(status);
        String incKey = e.optString("incidentUid", e.optString("key", ""));
        String userId = e.optString("userId", "");
        double lat = e.optDouble("latitude", 0.0);
        double lon = e.optDouble("longitude", 0.0);
        float acc = (float) e.optDouble("accuracy", 0.0);

        box.addView(createTitleText(userName + " • RT " + rt + "/RW " + rw));
        box.addView(createMetaText(category + " • " + formatTs(ts)));

        TextView tvStatus = createMetaText("Status: " + (isAktif ? "SOS AKTIF" : "SELESAI"));
        tvStatus.setTypeface(null, Typeface.BOLD);
        if (isAktif) {
            tvStatus.setTextColor(MaterialColors.getColor(tvStatus, com.google.android.material.R.attr.colorPrimary));
        }
        box.addView(tvStatus);

        LinearLayout actions = createActionRow();
        if (isAktif && !incKey.isEmpty()) {
            actions.addView(createActionButton("Hentikan SOS", true, v ->
                    showCooldownConfirmDialog(
                            "Hentikan SOS & Selesaikan?",
                            "Hentikan sinyal SOS milik \"" + userName + "\" di server dan HP pengirim?",
                            () -> runAction(jsonObj("action", "resolve_sos", "incidentKey", incKey, "userId", userId), "Sinyal SOS dihentikan")
                    )));
        }
        if (!userId.isEmpty() && !"_diag_probe_".equals(userId)) {
            actions.addView(createActionButton("Ban Pengirim", false, v -> showBanDialog(userId, userName)));
        }
        if (lat != 0.0 || lon != 0.0) {
            actions.addView(createActionButton("Peta", false, v -> {
                Intent mapIntent = new Intent(AdminActivity.this, EmergencyMapActivity.class);
                mapIntent.putExtra(EmergencyMapActivity.EXTRA_LAT, lat);
                mapIntent.putExtra(EmergencyMapActivity.EXTRA_LON, lon);
                mapIntent.putExtra(EmergencyMapActivity.EXTRA_ACCURACY, acc);
                mapIntent.putExtra(EmergencyMapActivity.EXTRA_TITLE, "Lokasi SOS: " + userName);
                mapIntent.putExtra(EmergencyMapActivity.EXTRA_SUBTITLE, category + " • RT " + rt + "/RW " + rw);
                mapIntent.putExtra(EmergencyMapActivity.EXTRA_IS_SELF_PREVIEW, false);
                mapIntent.putExtra(EmergencyMapActivity.EXTRA_FIREBASE_KEY, incKey);
                startActivity(mapIntent);
            }));
        }

        box.addView(actions);
        card.addView(box);
        return card;
    }

    private void renderUpdateSection(JSONObject appUpdate, JSONObject github) {
        JSONArray releases = github != null ? github.optJSONArray("releases") : null;
        JSONObject rel = (releases != null && releases.length() > 0) ? releases.optJSONObject(0) : null;
        if (rel == null) {
            tvAdminGithubSummary.setText("Belum ada data rilis GitHub.");
        } else {
            String tag = rel.optString("tagName", "-");
            String name = rel.optString("name", tag);
            String apk = rel.optString("apkName", "-");
            int dl = rel.optInt("apkDownloadCount", 0);
            tvAdminGithubSummary.setText(name + "\nTag: " + tag + " • Asset: " + apk + " (" + dl + " unduhan)");
        }

        swAdminUpdateEnabled.setChecked(appUpdate.optBoolean("updateEnabled", false));
        swAdminForceUpdate.setChecked(appUpdate.optBoolean("forceUpdate", false));
        etAdminVerName.setText(appUpdate.optString("latestVersionName", "1.9.14"));
        etAdminVerCode.setText(String.valueOf(appUpdate.optInt("latestVersionCode", 55)));
        etAdminApkUrl.setText(appUpdate.optString("apkUrl", "https://siwarna-desa-sawarna.vercel.app/SIWARNA.apk"));
        etAdminReleaseUrl.setText(appUpdate.optString("releasePageUrl", "https://github.com/victus2442-create/siwarna-desa-sawarna/releases/latest"));
        etAdminReleaseNotes.setText(appUpdate.optString("releaseNotes", ""));
        refreshUpdateHint();
    }

    private void copyLatestGithubToUpdateForm() {
        JSONObject github = currentDashboardData != null ? currentDashboardData.optJSONObject("github") : null;
        JSONArray releases = github != null ? github.optJSONArray("releases") : null;
        JSONObject rel = (releases != null && releases.length() > 0) ? releases.optJSONObject(0) : null;
        if (rel == null) {
            Toast.makeText(this, "Info rilis GitHub belum tersedia.", Toast.LENGTH_SHORT).show();
            return;
        }
        String cleanVer = rel.optString("tagName", "").replaceFirst("^[vV]", "").trim();
        if (cleanVer.isEmpty()) cleanVer = "1.9.14";
        int currentCode = parseIntSafe(textOf(etAdminVerCode), 55);
        String[] parts = cleanVer.split("\\.");
        if (parts.length >= 3 && "1".equals(parts[0]) && "9".equals(parts[1])) {
            int mapped = 41 + parseIntSafe(parts[2], 0);
            if (mapped > currentCode) currentCode = mapped;
        }
        swAdminUpdateEnabled.setChecked(true);
        etAdminVerName.setText(cleanVer);
        etAdminVerCode.setText(String.valueOf(currentCode));
        String apkUrl = rel.optString("apkUrl", "");
        String htmlUrl = rel.optString("htmlUrl", "");
        String body = rel.optString("body", "");
        if (!apkUrl.isEmpty()) etAdminApkUrl.setText(apkUrl);
        if (!htmlUrl.isEmpty()) etAdminReleaseUrl.setText(htmlUrl);
        if (!body.isEmpty()) etAdminReleaseNotes.setText(body);
        refreshUpdateHint();
        Toast.makeText(this, "Rilis " + rel.optString("tagName", "") + " disalin ke form.", Toast.LENGTH_SHORT).show();
    }

    private void refreshUpdateHint() {
        int maxDevCode = 0;
        if (currentDashboardData != null) {
            JSONArray devs = currentDashboardData.optJSONArray("devices");
            if (devs != null) {
                for (int i = 0; i < devs.length(); i++) {
                    JSONObject d = devs.optJSONObject(i);
                    if (d != null) {
                        maxDevCode = Math.max(maxDevCode, d.optInt("appVersionCode", 0));
                    }
                }
            }
        }
        boolean enabled = swAdminUpdateEnabled.isChecked();
        int targetCode = parseIntSafe(textOf(etAdminVerCode), 0);
        btnAdminSaveUpdate.setText(enabled ? "Terbitkan Dialog Update Sekarang" : "Simpan Pengaturan (Dialog Nonaktif)");
        if (!enabled) {
            tvAdminUpdateHint.setText("Dialog update sedang NONAKTIF. Aktifkan saklar di atas sebelum menyimpan agar HP warga memunculkan dialog.");
        } else if (maxDevCode > 0 && targetCode <= maxDevCode) {
            tvAdminUpdateHint.setText("Perhatian: HP warga sudah di Code " + maxDevCode + ". Isi Version Code lebih tinggi (mis. " + (maxDevCode + 1) + ") agar dialog muncul di HP tersebut.");
        } else {
            tvAdminUpdateHint.setText("Siap terbit! Perangkat dengan Code di bawah " + targetCode + " akan memunculkan dialog update.");
        }
    }

    private void saveUpdateConfig() {
        String verName = textOf(etAdminVerName);
        int verCode = parseIntSafe(textOf(etAdminVerCode), -1);
        if (verName.isEmpty() || verCode < 1) {
            Toast.makeText(this, "Nama versi dan Version Code valid wajib diisi.", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            JSONObject payload = new JSONObject();
            payload.put("action", "save_update");
            payload.put("updateEnabled", swAdminUpdateEnabled.isChecked());
            payload.put("forceUpdate", swAdminForceUpdate.isChecked());
            payload.put("latestVersionCode", verCode);
            payload.put("latestVersionName", verName);
            payload.put("apkUrl", textOf(etAdminApkUrl));
            payload.put("releasePageUrl", textOf(etAdminReleaseUrl));
            payload.put("releaseNotes", textOf(etAdminReleaseNotes));
            payload.put("githubTag", "v" + verName);
            runAction(payload, "Pengaturan update aplikasi disimpan ke Firebase");
        } catch (Exception ignored) {}
    }

    private void renderAdminsList() {
        containerAdminAccounts.removeAllViews();
        if (currentDashboardData == null) return;
        JSONArray admins = currentDashboardData.optJSONArray("admins");
        if (admins == null || admins.length() == 0) {
            containerAdminAccounts.addView(createEmptyText("Belum ada akun admin tambahan di allowlist Firebase."));
            return;
        }
        String myEmail = currentDashboardData.optString("username", sessionManager.getAdminEmail()).toLowerCase(Locale.ROOT);
        for (int i = 0; i < admins.length(); i++) {
            JSONObject a = admins.optJSONObject(i);
            if (a != null) {
                containerAdminAccounts.addView(createAdminCard(a, myEmail));
            }
        }
    }

    private View createAdminCard(JSONObject a, String myEmail) {
        MaterialCardView card = createBaseCard();
        LinearLayout box = createCardInnerLayout();

        String email = a.optString("email", "-");
        String key = a.optString("key", email);
        String source = a.optString("source", "rtdb");
        boolean removable = a.optBoolean("removable", false) && !email.equalsIgnoreCase(myEmail);
        long addedAt = a.optLong("addedAt", 0L);

        box.addView(createTitleText(email));
        String srcLabel = "env".equals(source) ? "Vercel Env" : ("env+rtdb".equals(source) ? "Vercel + Firebase" : "Firebase RTDB");
        String meta = "Sumber: " + srcLabel + (addedAt > 0 ? (" • " + formatTs(addedAt)) : "");
        box.addView(createMetaText(meta));

        LinearLayout actions = createActionRow();
        actions.addView(createActionButton("Kirim Reset", false, v ->
                runAction(jsonObj("action", "send_admin_reset", "email", email), "Tautan reset kata sandi dikirim ke " + email)));
        if (removable) {
            actions.addView(createActionButton("Hapus", true, v ->
                    showCooldownConfirmDialog(
                            "Hapus Akses Admin?",
                            "Email \"" + email + "\" tidak akan bisa lagi masuk ke Panel Admin SIWARNA.",
                            () -> runAction(jsonObj("action", "remove_admin", "key", key, "email", email), "Akses admin dihapus")
                    )));
        }
        box.addView(actions);
        card.addView(box);
        return card;
    }

    private void addAdminAccount() {
        String email = textOf(etNewAdminEmail).toLowerCase(Locale.ROOT);
        String pw = etNewAdminPassword.getText() != null ? etNewAdminPassword.getText().toString() : "";
        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            Toast.makeText(this, "Masukkan email admin yang valid.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!pw.isEmpty() && pw.length() < 6) {
            Toast.makeText(this, "Kata sandi awal minimal 6 karakter.", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            JSONObject payload = new JSONObject();
            payload.put("action", "add_admin");
            payload.put("email", email);
            payload.put("initialPassword", pw);
            runAction(payload, "Akun admin " + email + " berhasil diotorisasi", () -> {
                etNewAdminEmail.setText("");
                etNewAdminPassword.setText("");
            });
        } catch (Exception ignored) {}
    }

    private void showBanDialog(String deviceId, String userName) {
        final EditText input = new EditText(this);
        input.setHint("Contoh: Uji coba SOS palsu berulang");
        input.setPadding(dp(18), dp(14), dp(18), dp(14));

        new MaterialAlertDialogBuilder(this)
                .setTitle("Blokir Perangkat Warga?")
                .setMessage("Perangkat milik \"" + userName + "\" (" + deviceId + ") tidak akan bisa mengirim SOS atau menyalakan alarm.")
                .setView(input)
                .setNegativeButton("Batal", null)
                .setPositiveButton("Blokir Perangkat", (dialog, which) -> {
                    String reason = input.getText() != null ? input.getText().toString().trim() : "";
                    runAction(jsonObj("action", "ban_device", "deviceId", deviceId, "banReason", reason), "Perangkat berhasil diblokir");
                })
                .show();
    }

    private void showCooldownConfirmDialog(String title, String message, Runnable onConfirmed) {
        stopActiveCooldownTask();
        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(title)
                .setMessage(message)
                .setNegativeButton("Batal", null)
                .setPositiveButton("Ya, Lanjutkan (5 dtk)", (d, which) -> onConfirmed.run())
                .create();

        dialog.setOnShowListener(d -> {
            Button posBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            if (posBtn == null) return;
            final int[] rem = new int[]{5};
            posBtn.setEnabled(false);
            posBtn.setText("Ya, Lanjutkan (" + rem[0] + " dtk)");

            activeCooldownTask = new Runnable() {
                @Override
                public void run() {
                    if (!dialog.isShowing() || isFinishing() || isDestroyed()) return;
                    rem[0]--;
                    if (rem[0] > 0) {
                        posBtn.setText("Ya, Lanjutkan (" + rem[0] + " dtk)");
                        mainHandler.postDelayed(this, 1000L);
                    } else {
                        posBtn.setEnabled(true);
                        posBtn.setText("Ya, Lanjutkan");
                        activeCooldownTask = null;
                    }
                }
            };
            mainHandler.postDelayed(activeCooldownTask, 1000L);
        });
        dialog.setOnDismissListener(d -> stopActiveCooldownTask());
        dialog.show();
    }

    private void stopActiveCooldownTask() {
        if (activeCooldownTask != null) {
            mainHandler.removeCallbacks(activeCooldownTask);
            activeCooldownTask = null;
        }
    }

    private void runAction(JSONObject payload, String successMsg) {
        runAction(payload, successMsg, null);
    }

    private void runAction(JSONObject payload, String successMsg, Runnable onSuccessAfter) {
        String token = sessionManager.getAdminBearerToken();
        if (token.isEmpty()) {
            showLoginView("Silakan masuk admin terlebih dahulu.");
            return;
        }
        AdminApiHelper.executeAction(token, payload, successMsg, new AdminApiHelper.ActionCallback() {
            @Override
            public void onSuccess(String message, JSONObject response) {
                Toast.makeText(AdminActivity.this, message, Toast.LENGTH_LONG).show();
                if (onSuccessAfter != null) onSuccessAfter.run();
                loadDashboardData(false);
            }

            @Override
            public void onError(String message, boolean unauthorized) {
                if (unauthorized) {
                    sessionManager.clearAdminSession();
                    currentDashboardData = null;
                    showLoginView(message);
                } else {
                    Toast.makeText(AdminActivity.this, message, Toast.LENGTH_LONG).show();
                }
            }
        });
    }

    private MaterialCardView createBaseCard() {
        MaterialCardView card = new MaterialCardView(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.bottomMargin = dp(10);
        card.setLayoutParams(lp);
        card.setRadius(dp(14));
        card.setCardElevation(0f);
        card.setStrokeWidth(dp(1));
        card.setStrokeColor(MaterialColors.getColor(card, com.google.android.material.R.attr.colorOutlineVariant));
        card.setCardBackgroundColor(MaterialColors.getColor(card, com.google.android.material.R.attr.colorSurfaceContainer));
        return card;
    }

    private LinearLayout createCardInnerLayout() {
        LinearLayout ll = new LinearLayout(this);
        ll.setOrientation(LinearLayout.VERTICAL);
        ll.setPadding(dp(14), dp(14), dp(14), dp(14));
        return ll;
    }

    private TextView createTitleText(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(14.5f);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setTextColor(MaterialColors.getColor(tv, com.google.android.material.R.attr.colorOnSurface));
        return tv;
    }

    private TextView createMetaText(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(12.5f);
        tv.setPadding(0, dp(3), 0, 0);
        tv.setTextColor(MaterialColors.getColor(tv, com.google.android.material.R.attr.colorOnSurfaceVariant));
        return tv;
    }

    private TextView createEmptyText(String text) {
        TextView tv = createMetaText(text);
        tv.setPadding(dp(6), dp(18), dp(6), dp(18));
        return tv;
    }

    private LinearLayout createActionRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.topMargin = dp(10);
        row.setLayoutParams(lp);
        return row;
    }

    private MaterialButton createActionButton(String label, boolean highlightPrimary, View.OnClickListener onClick) {
        MaterialButton btn = new MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(38)
        );
        lp.setMarginEnd(dp(8));
        btn.setLayoutParams(lp);
        btn.setText(label);
        btn.setAllCaps(false);
        btn.setTextSize(12f);
        btn.setCornerRadius(dp(10));
        btn.setMinimumWidth(0);
        btn.setMinWidth(0);
        btn.setPadding(dp(12), 0, dp(12), 0);
        if (highlightPrimary) {
            int primary = MaterialColors.getColor(btn, com.google.android.material.R.attr.colorPrimary);
            btn.setStrokeColor(ColorStateList.valueOf(primary));
            btn.setTextColor(primary);
        }
        btn.setOnClickListener(onClick);
        return btn;
    }

    private JSONObject jsonObj(String k1, String v1, String k2, String v2) {
        JSONObject obj = new JSONObject();
        try {
            obj.put(k1, v1);
            obj.put(k2, v2);
        } catch (Exception ignored) {}
        return obj;
    }

    private JSONObject jsonObj(String k1, String v1, String k2, String v2, String k3, String v3) {
        JSONObject obj = jsonObj(k1, v1, k2, v2);
        try {
            obj.put(k3, v3);
        } catch (Exception ignored) {}
        return obj;
    }

    private String formatTs(long ts) {
        if (ts <= 0L) return "-";
        try {
            return timeFmt.format(new Date(ts));
        } catch (Exception e) {
            return String.valueOf(ts);
        }
    }

    private String textOf(TextInputEditText et) {
        return (et != null && et.getText() != null) ? et.getText().toString().trim() : "";
    }

    private int parseIntSafe(String raw, int fallback) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
