package org.sosalerter.app.util;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Helper sinkronisasi darurat Firebase Realtime Database dengan pemisahan wilayah RW/RT terindeks:
 * - Setiap laporan disimpan langsung pada /emergencies/rw_XX_rt_YY_{ts}_{rand} agar 100% lolos aturan
 *   validasi keamanan server ($emergency_id/.validate) sekaligus tetap terkelompok rapi per RW & RT.
 * - Kejadian Kebakaran & Bencana disalin juga ke /emergencies/desa_rw_XX_rt_YY_{ts}_{rand} agar
 *   peringatan lintas-RW satu Desa Sawarna dapat dipantau tanpa mencampur riwayat lokal antar-RW.
 * - Pemantauan darurat aktif menggunakan indeks server (?orderBy="status"&equalTo="aktif") sehingga
 *   sangat ringan (hanya 2 byte saat aman) dan instan diterima warga satu RW/RT.
 */
public class FirebaseHelper {
    private static final String TAG = "FirebaseHelper";
    public static final String FIREBASE_BASE_URL = "https://chatme-4fb9a-default-rtdb.asia-southeast1.firebasedatabase.app";
    public static final String EMERGENCIES_URL = FIREBASE_BASE_URL + "/emergencies.json";

    private static final ExecutorService executor = Executors.newCachedThreadPool();
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    public interface SendCallback {
        void onSuccess(String firebaseKey);
        void onError(Exception e);
    }

    public interface ResolveCallback {
        void onSuccess();
        void onError(Exception e);
    }

    public interface FetchCallback {
        void onData(List<JSONObject> activeList);
        void onError(Exception e);
    }

    public interface FetchAllCallback {
        void onData(List<JSONObject> allList);
        default void onError(Exception e) {}
    }

    public interface FetchSingleCallback {
        void onData(JSONObject item);
        default void onError(Exception e) {}
    }

    public interface ConnectionCallback {
        void onResult(boolean isConnected, long responseTimeMs, String message);
    }

    public interface DevicePolicyCallback {
        void onPolicyChecked(boolean isBanned, String banReason);
        default void onSosForceStopped(long sosStoppedAt, String stoppedByAdmin) {}
        default void onError(Exception e) {}
    }

    public interface AppUpdateCallback {
        void onUpdateConfigLoaded(boolean updateEnabled,
                                  boolean forceUpdate,
                                  int latestVersionCode,
                                  String latestVersionName,
                                  String apkUrl,
                                  String releasePageUrl,
                                  String releaseNotes);
        default void onError(Exception e) {}
    }

    public static String sanitizeFirebaseKey(String rawKey) {
        if (rawKey == null) return "";
        return rawKey.trim().replaceAll("[.#$\\[\\]/\\s]+", "_");
    }

    public static int getAppVersionCode(android.content.Context context) {
        try {
            android.content.pm.PackageInfo pInfo = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0);
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                return (int) pInfo.getLongVersionCode();
            }
            @SuppressWarnings("deprecation")
            int legacyCode = pInfo.versionCode;
            return legacyCode;
        } catch (Exception e) {
            return 49;
        }
    }

    public static String getAppVersionName(android.content.Context context) {
        try {
            android.content.pm.PackageInfo pInfo = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0);
            return pInfo.versionName != null ? pInfo.versionName : "1.9.8";
        } catch (Exception e) {
            return "1.9.8";
        }
    }

    public static JSONObject buildDeviceHeartbeatPayload(android.content.Context context,
                                                         org.sosalerter.app.SessionManager session) {
        JSONObject obj = new JSONObject();
        try {
            String manufacturer = android.os.Build.MANUFACTURER != null ? android.os.Build.MANUFACTURER.trim() : "";
            String model = android.os.Build.MODEL != null ? android.os.Build.MODEL.trim() : "";
            String deviceModel = model.toLowerCase(Locale.ROOT).startsWith(manufacturer.toLowerCase(Locale.ROOT))
                    ? model
                    : (manufacturer + " " + model).trim();

            obj.put("deviceId", sanitizeFirebaseKey(session.getOrCreateDeviceId(context)));
            obj.put("userName", session.getUserName());
            obj.put("userPhone", session.getUserPhone());
            obj.put("rt", normalizeTwoDigitCode(session.getUserRt()));
            obj.put("rw", normalizeTwoDigitCode(session.getUserRw()));
            obj.put("desa", session.getUserDesa());
            obj.put("role", session.getUserRole());
            obj.put("appVersionCode", getAppVersionCode(context));
            obj.put("appVersionName", getAppVersionName(context));
            obj.put("deviceModel", deviceModel);
            obj.put("androidSdk", android.os.Build.VERSION.SDK_INT);
        } catch (Exception ignored) {}
        return obj;
    }

    /**
     * Menstandarkan penulisan angka RT/RW menjadi 2 digit ("1" -> "01", "RT 02" -> "02")
     * agar penulisan berbeda dari warga tetap cocok persis di wilayah RT/RW yang sama.
     */
    public static String normalizeTwoDigitCode(String raw) {
        if (raw == null) return "01";
        String digits = raw.replaceAll("[^0-9]", "").trim();
        if (digits.isEmpty()) return "01";
        try {
            int val = Integer.parseInt(digits);
            if (val <= 0) return "01";
            return String.format(Locale.US, "%02d", val);
        } catch (Exception e) {
            return "01";
        }
    }

    public static String toRwNode(String rawRw) {
        return "rw_" + normalizeTwoDigitCode(rawRw);
    }

    public static String toRtNode(String rawRt) {
        return "rt_" + normalizeTwoDigitCode(rawRt);
    }

    /**
     * Menentukan apakah suatu kategori darurat bersifat lintas-RW satu desa penuh
     * (Kebakaran & Gempa Bumi / Tsunami).
     */
    public static boolean isVillageWideCategory(String category) {
        if (category == null) return false;
        String lower = category.toLowerCase(Locale.ROOT);
        return lower.contains("kebakaran")
                || lower.contains("gempa")
                || lower.contains("tsunami")
                || lower.contains("bencana")
                || lower.contains("banjir")
                || lower.contains("longsor");
    }

    public static boolean isOfficialVillageRole(String role) {
        if (role == null) return false;
        String r = role.trim().toLowerCase(Locale.ROOT);
        return "desa".equals(r) || "admin".equals(r) || "perangkat".equals(r) || "satpam".equals(r) || "linmas".equals(r);
    }

    public static boolean isSameRw(String rwA, String rwB) {
        return normalizeTwoDigitCode(rwA).equals(normalizeTwoDigitCode(rwB));
    }

    /**
     * Menguji koneksi baca & tulis nyata (termasuk validasi rules) ke /emergencies Firebase RTDB.
     */
    public static void testCloudConnection(ConnectionCallback callback) {
        executor.execute(() -> {
            long start = System.currentTimeMillis();
            String diagKey = "diag_" + start + "_" + UUID.randomUUID().toString().substring(0, 4);
            try {
                JSONObject probe = new JSONObject();
                probe.put("userId", "_diag_probe_");
                probe.put("userName", "Tes Koneksi");
                probe.put("category", "Diagnostik");
                probe.put("status", "selesai");
                probe.put("rw", "00");
                probe.put("rt", "00");
                probe.put("latitude", -6.9833);
                probe.put("longitude", 106.3115);
                probe.put("timestamp", start);

                int putCode = putJsonWithCode(FIREBASE_BASE_URL + "/emergencies/" + diagKey + ".json", probe, 5500);
                deleteNodeQuietly(FIREBASE_BASE_URL + "/emergencies/" + diagKey + ".json", 4000);

                long duration = System.currentTimeMillis() - start;
                boolean ok = (putCode >= 200 && putCode < 300);
                if (callback != null) {
                    MAIN_HANDLER.post(() ->
                            callback.onResult(ok, duration, ok
                                    ? "Server Siaga Warga Terhubung & Siap Kirim"
                                    : "Server menolak tulis (HTTP " + putCode + ")")
                    );
                }
            } catch (Exception e) {
                deleteNodeQuietly(FIREBASE_BASE_URL + "/emergencies/" + diagKey + ".json", 3000);
                long duration = System.currentTimeMillis() - start;
                if (callback != null) {
                    MAIN_HANDLER.post(() ->
                            callback.onResult(false, duration, "Koneksi Gagal: " + e.getMessage())
                    );
                }
            }
        });
    }

    /**
     * Mengirim sinyal darurat dengan kunci berstruktur wilayah (/emergencies/rw_XX_rt_YY_{ts}_{rand})
     * yang 100% memenuhi aturan .validate server sekaligus memisahkan data tiap RW dan RT.
     */
    public static void broadcastEmergency(JSONObject payload, SendCallback callback) {
        executor.execute(() -> {
            try {
                String normRw = normalizeTwoDigitCode(payload.optString("rw", "05"));
                String normRt = normalizeTwoDigitCode(payload.optString("rt", "01"));
                String userId = payload.optString("userId", "").trim();
                if (userId.isEmpty()) {
                    userId = "warga_" + UUID.randomUUID().toString().substring(0, 8);
                }
                String userName = payload.optString("userName", "").trim();
                if (userName.isEmpty()) {
                    userName = "Warga";
                }
                String category = payload.optString("category", "").trim();
                if (category.isEmpty()) {
                    category = "Darurat Umum";
                }
                double lat = payload.optDouble("latitude", 0.0);
                double lng = payload.optDouble("longitude", 0.0);
                if (Double.isNaN(lat) || Double.isInfinite(lat)) lat = 0.0;
                if (Double.isNaN(lng) || Double.isInfinite(lng)) lng = 0.0;

                long nowMs = payload.optLong("timestamp", System.currentTimeMillis());
                if (nowMs <= 0L) nowMs = System.currentTimeMillis();

                boolean villageWide = isVillageWideCategory(category);
                String shortRand = UUID.randomUUID().toString().replace("-", "").substring(0, 6);
                String primaryKey = "rw_" + normRw + "_rt_" + normRt + "_" + nowMs + "_" + shortRand;

                // Wajib memenuhi .validate: ['userId', 'userName', 'category', 'status', 'latitude', 'longitude']
                payload.put("incidentUid", primaryKey);
                payload.put("userId", userId);
                payload.put("userName", userName);
                payload.put("category", category);
                payload.put("status", "aktif");
                payload.put("latitude", lat);
                payload.put("longitude", lng);
                payload.put("rt", normRt);
                payload.put("rw", normRw);
                payload.put("areaCode", "RW_" + normRw + "_RT_" + normRt);
                payload.put("scope", villageWide ? "desa" : "rw");
                payload.put("timestamp", nowMs);

                int code = putJsonWithCode(
                        FIREBASE_BASE_URL + "/emergencies/" + primaryKey + ".json",
                        payload,
                        6000
                );

                if (code >= 200 && code < 300) {
                    if (villageWide) {
                        putJsonWithCode(
                                FIREBASE_BASE_URL + "/emergencies/desa_" + primaryKey + ".json",
                                payload,
                                5500
                        );
                    }
                    final String compositeKey = (villageWide ? "desa:" : "") + primaryKey;
                    Log.d(TAG, "Berhasil kirim SOS ke Firebase: " + compositeKey);
                    if (callback != null) {
                        MAIN_HANDLER.post(() -> callback.onSuccess(compositeKey));
                    }
                } else {
                    throw new Exception("HTTP response: " + code);
                }
            } catch (Exception e) {
                Log.e(TAG, "Gagal kirim SOS ke Firebase: " + e.getMessage());
                if (callback != null) {
                    MAIN_HANDLER.post(() -> callback.onError(e));
                }
            }
        });
    }

    private static int putJsonWithCode(String fullUrl, JSONObject body, int timeoutMs) throws Exception {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(fullUrl).openConnection();
            conn.setRequestMethod("PUT");
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.setDoOutput(true);
            byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(bytes);
                os.flush();
            }
            return conn.getResponseCode();
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static void deleteNodeQuietly(String fullUrl, int timeoutMs) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(fullUrl).openConnection();
            conn.setRequestMethod("DELETE");
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.getResponseCode();
        } catch (Exception ignored) {
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /**
     * Mengekstrak nama node utama langsung di bawah /emergencies/{primaryKey}.
     */
    public static String extractPushId(String compositeOrKey) {
        if (compositeOrKey == null || compositeOrKey.isEmpty()) return "";
        String clean = compositeOrKey.trim();
        if (clean.startsWith("desa:")) {
            clean = clean.substring(5);
        }
        if (clean.startsWith("desa_")) {
            clean = clean.substring(5);
        }
        int slashIdx = clean.lastIndexOf('/');
        if (slashIdx >= 0) {
            clean = clean.substring(slashIdx + 1);
        }
        return clean;
    }

    private static void patchEmergencyFields(String compositeKey, JSONObject patchData, int timeoutMs, ResolveCallback callback) {
        if (compositeKey == null || compositeKey.isEmpty() || patchData == null || patchData.length() == 0) return;
        executor.execute(() -> {
            String trimmed = compositeKey.trim();
            // Bersihkan item antrean format lama (wilayah/...) yang dulu gagal ditulis ke server
            if (trimmed.contains("wilayah/")) {
                if (callback != null) {
                    MAIN_HANDLER.post(callback::onSuccess);
                }
                return;
            }

            boolean isVillageWide = trimmed.startsWith("desa:") || trimmed.startsWith("desa_");
            String primaryKey = extractPushId(trimmed);
            if (primaryKey.isEmpty()) {
                if (callback != null) {
                    MAIN_HANDLER.post(callback::onSuccess);
                }
                return;
            }

            boolean okPrimary = executePatchHttp(
                    FIREBASE_BASE_URL + "/emergencies/" + primaryKey + ".json",
                    patchData,
                    timeoutMs
            );

            if (isVillageWide) {
                executePatchHttp(
                        FIREBASE_BASE_URL + "/emergencies/desa_" + primaryKey + ".json",
                        patchData,
                        timeoutMs
                );
            }

            if (callback != null) {
                if (okPrimary) {
                    MAIN_HANDLER.post(callback::onSuccess);
                } else {
                    MAIN_HANDLER.post(() -> callback.onError(new Exception("Gagal memperbarui data di server")));
                }
            }
        });
    }

    private static boolean executePatchHttp(String fullUrl, JSONObject patchData, int timeoutMs) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(fullUrl).openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("X-HTTP-Method-Override", "PATCH");
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.setDoOutput(true);

            try (OutputStream os = conn.getOutputStream()) {
                os.write(patchData.toString().getBytes(StandardCharsets.UTF_8));
                os.flush();
            }
            int code = conn.getResponseCode();
            return code >= 200 && code < 300;
        } catch (Exception e) {
            Log.w(TAG, "Gagal PATCH " + fullUrl + ": " + e.getMessage());
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    public static void updateEmergencyLocation(String firebaseKey, double lat, double lng) {
        updateEmergencyLocation(firebaseKey, lat, lng, 0f);
    }

    public static void updateEmergencyLocation(String firebaseKey, double lat, double lng, float accuracy) {
        updateEmergencyLocation(firebaseKey, lat, lng, accuracy, accuracy > 0f && accuracy <= 6.5f);
    }

    public static void updateEmergencyLocation(String firebaseKey, double lat, double lng, float accuracy, boolean gpsLocked) {
        if (firebaseKey == null || firebaseKey.isEmpty() || (lat == 0.0 && lng == 0.0)) return;
        try {
            JSONObject patchData = new JSONObject();
            patchData.put("latitude", lat);
            patchData.put("longitude", lng);
            if (accuracy > 0f) {
                patchData.put("accuracy", accuracy);
            }
            patchData.put("gpsLocked", gpsLocked);
            patchEmergencyFields(firebaseKey, patchData, 5000, null);
        } catch (Exception e) {
            Log.w(TAG, "Gagal menyiapkan PATCH lokasi: " + e.getMessage());
        }
    }

    public static void appendLocationPoint(String firebaseKey, double lat, double lng, float accuracy, long ts) {
        if (firebaseKey == null || firebaseKey.isEmpty() || (lat == 0.0 && lng == 0.0)) return;
        executor.execute(() -> {
            if (firebaseKey.contains("wilayah/")) return;
            String primaryKey = extractPushId(firebaseKey);
            if (primaryKey.isEmpty()) return;

            HttpURLConnection conn = null;
            try {
                URL url = new URL(FIREBASE_BASE_URL + "/emergencies/" + primaryKey + "/locationPoints.json");
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(5000);
                conn.setDoOutput(true);

                JSONObject pt = new JSONObject();
                pt.put("lat", lat);
                pt.put("lng", lng);
                if (accuracy > 0f) pt.put("acc", accuracy);
                pt.put("ts", ts);

                try (OutputStream os = conn.getOutputStream()) {
                    os.write(pt.toString().getBytes(StandardCharsets.UTF_8));
                    os.flush();
                }
                conn.getResponseCode();
            } catch (Exception e) {
                Log.w(TAG, "Gagal menambahkan titik lokasi Firebase: " + e.getMessage());
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    public static void resolveEmergency(String firebaseKey, ResolveCallback callback) {
        resolveEmergency(firebaseKey, -1L, callback);
    }

    public static void resolveEmergency(String firebaseKey, long durationSeconds, ResolveCallback callback) {
        resolveEmergencyWithTimestamp(firebaseKey, durationSeconds, System.currentTimeMillis(), callback);
    }

    public static void resolveEmergencyWithTimestamp(String firebaseKey,
                                                     long durationSeconds,
                                                     long resolvedAtMs,
                                                     ResolveCallback callback) {
        if (firebaseKey == null || firebaseKey.isEmpty()) return;
        try {
            JSONObject patchData = new JSONObject();
            patchData.put("status", "selesai");
            patchData.put("resolvedAt", resolvedAtMs > 0 ? resolvedAtMs : System.currentTimeMillis());
            if (durationSeconds >= 0) {
                patchData.put("duration", durationSeconds);
            }
            patchEmergencyFields(firebaseKey, patchData, 6000, callback);
        } catch (Exception e) {
            Log.e(TAG, "Gagal menyiapkan resolve emergency: " + e.getMessage());
            if (callback != null) {
                MAIN_HANDLER.post(() -> callback.onError(e));
            }
        }
    }

    /**
     * Mengambil daftar insiden AKTIF menggunakan indeks server (?orderBy="status"&equalTo="aktif").
     * Sangat ringan (hanya 2 byte "{}" saat tidak ada SOS) dan langsung menyaring untuk RW pengguna
     * atau peringatan Kebakaran/Bencana tingkat Desa.
     */
    public static void fetchScopedActiveEmergencies(String myRw, String myRole, FetchCallback callback) {
        executor.execute(() -> {
            try {
                String activeUrl = FIREBASE_BASE_URL + "/emergencies.json?orderBy="
                        + URLEncoder.encode("\"status\"", "UTF-8")
                        + "&equalTo="
                        + URLEncoder.encode("\"aktif\"", "UTF-8");

                String rawJson = getJsonString(activeUrl, 5500);
                Map<String, JSONObject> dedupActive = new LinkedHashMap<>();
                collectFilteredEmergencies(rawJson, myRw, myRole, true, dedupActive);

                List<JSONObject> activeList = new ArrayList<>(dedupActive.values());
                if (callback != null) {
                    callback.onData(activeList);
                }
            } catch (Exception e) {
                if (callback != null) {
                    callback.onError(e);
                }
            }
        });
    }

    /**
     * Mengambil riwayat insiden (aktif & selesai) khusus wilayah RW pengguna + Bencana/Kebakaran Desa
     * menggunakan indeks server (?orderBy="rw"&equalTo="XX") agar data antar-RW tidak tercampur.
     */
    public static void fetchScopedAllEmergencies(String myRw, String myRole, FetchAllCallback callback) {
        executor.execute(() -> {
            try {
                Map<String, JSONObject> dedupAll = new LinkedHashMap<>();

                if (isOfficialVillageRole(myRole)) {
                    String allUrl = FIREBASE_BASE_URL + "/emergencies.json?orderBy="
                            + URLEncoder.encode("\"$key\"", "UTF-8")
                            + "&limitToLast=80";
                    String rawAll = getJsonString(allUrl, 8500);
                    collectFilteredEmergencies(rawAll, myRw, myRole, false, dedupAll);
                } else {
                    String normRw = normalizeTwoDigitCode(myRw);

                    // 1. Ambil seluruh riwayat milik RW pengguna (terindeks server via .indexOn: ["rw"])
                    String rwUrl = FIREBASE_BASE_URL + "/emergencies.json?orderBy="
                            + URLEncoder.encode("\"rw\"", "UTF-8")
                            + "&equalTo="
                            + URLEncoder.encode("\"" + normRw + "\"", "UTF-8");
                    String rwJson = getJsonString(rwUrl, 7500);
                    collectFilteredEmergencies(rwJson, normRw, myRole, false, dedupAll);

                    // 2. Ambil riwayat Kebakaran & Bencana tingkat Desa (via rentang $key desa_...)
                    String desaUrl = FIREBASE_BASE_URL + "/emergencies.json?orderBy="
                            + URLEncoder.encode("\"$key\"", "UTF-8")
                            + "&startAt=" + URLEncoder.encode("\"desa_\"", "UTF-8")
                            + "&endAt=" + URLEncoder.encode("\"desa_\uf8ff\"", "UTF-8");
                    String desaJson = getJsonString(desaUrl, 7500);
                    collectFilteredEmergencies(desaJson, normRw, myRole, false, dedupAll);
                }

                List<JSONObject> allList = new ArrayList<>(dedupAll.values());
                allList.sort((a, b) -> Long.compare(b.optLong("timestamp", 0), a.optLong("timestamp", 0)));
                if (allList.size() > 50) {
                    allList = new ArrayList<>(allList.subList(0, 50));
                }

                final List<JSONObject> finalList = allList;
                if (callback != null) {
                    MAIN_HANDLER.post(() -> callback.onData(finalList));
                }
            } catch (Exception e) {
                if (callback != null) {
                    MAIN_HANDLER.post(() -> callback.onError(e));
                }
            }
        });
    }

    private static void collectFilteredEmergencies(String rawJson,
                                                   String myRw,
                                                   String myRole,
                                                   boolean onlyActive,
                                                   Map<String, JSONObject> outMap) {
        if (rawJson == null || rawJson.isEmpty() || "null".equals(rawJson) || !rawJson.startsWith("{")) return;
        try {
            JSONObject rootObj = new JSONObject(rawJson);
            Iterator<String> keys = rootObj.keys();
            while (keys.hasNext()) {
                String nodeKey = keys.next();
                if (nodeKey == null || nodeKey.startsWith("diag_")) continue;

                JSONObject item = rootObj.optJSONObject(nodeKey);
                if (item == null) continue;

                String userId = item.optString("userId", "");
                if ("_diag_probe_".equals(userId)) continue;

                String status = item.optString("status", "");
                if (onlyActive && !"aktif".equalsIgnoreCase(status)) {
                    continue;
                }

                String incRw = normalizeTwoDigitCode(item.optString("rw", "05"));
                String incRt = normalizeTwoDigitCode(item.optString("rt", "01"));
                String category = item.optString("category", "Darurat Umum");
                String scope = item.optString("scope", "");
                boolean villageWide = nodeKey.startsWith("desa_")
                        || "desa".equalsIgnoreCase(scope)
                        || isVillageWideCategory(category);

                boolean allowed = isOfficialVillageRole(myRole)
                        || villageWide
                        || isSameRw(incRw, myRw);
                if (!allowed) continue;

                String canonicalPrimary = item.optString("incidentUid", "").trim();
                if (canonicalPrimary.isEmpty()) {
                    canonicalPrimary = extractPushId(nodeKey);
                }
                if (canonicalPrimary.isEmpty()) continue;

                String compositeId = (villageWide ? "desa:" : "") + canonicalPrimary;
                item.put("rw", incRw);
                item.put("rt", incRt);
                item.put("_id", compositeId);
                item.put("_pushId", canonicalPrimary);

                // Utamakan objek node utama (yang juga menyimpan sub-node locationPoints) bila ada duplikat mirror desa_
                JSONObject existing = outMap.get(canonicalPrimary);
                if (existing == null || !nodeKey.startsWith("desa_")) {
                    outMap.put(canonicalPrimary, item);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Gagal memproses respons JSON darurat: " + e.getMessage());
        }
    }

    private static String getJsonString(String urlStr, int timeoutMs) throws Exception {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setRequestMethod("GET");
            conn.setUseCaches(false);
            conn.setRequestProperty("Cache-Control", "no-cache, no-store, must-revalidate");
            conn.setRequestProperty("Pragma", "no-cache");
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            int code = conn.getResponseCode();
            if (code == 200) {
                return readStreamText(conn.getInputStream()).trim();
            }
            throw new Exception("HTTP " + code);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String readStreamText(InputStream is) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line);
            }
        }
        return sb.toString();
    }

    public static void fetchEmergencyByKey(String firebaseKey, FetchSingleCallback callback) {
        if (firebaseKey == null || firebaseKey.isEmpty()) return;
        executor.execute(() -> {
            String primaryKey = extractPushId(firebaseKey);
            try {
                String rawJson = getJsonString(FIREBASE_BASE_URL + "/emergencies/" + primaryKey + ".json", 8000);
                JSONObject item = null;
                if (!rawJson.isEmpty() && !"null".equals(rawJson) && rawJson.startsWith("{")) {
                    item = new JSONObject(rawJson);
                    item.put("_id", firebaseKey);
                }
                final JSONObject finalItem = item;
                if (callback != null) {
                    MAIN_HANDLER.post(() -> callback.onData(finalItem));
                }
            } catch (Exception e) {
                if (callback != null) {
                    MAIN_HANDLER.post(() -> callback.onError(e));
                }
            }
        });
    }

    /**
     * Mendaftarkan/memperbarui status perangkat ke /users/devices/{deviceId} menggunakan PATCH
     * agar tidak menimpa status ban yang ditetapkan admin, lalu membaca status ban terbaru.
     */
    public static void syncDeviceHeartbeat(String rawDeviceId, JSONObject devicePatch, DevicePolicyCallback callback) {
        String safeKey = sanitizeFirebaseKey(rawDeviceId);
        if (safeKey.isEmpty() || devicePatch == null) return;
        executor.execute(() -> {
            try {
                devicePatch.put("deviceId", safeKey);
                devicePatch.put("lastSeenAt", System.currentTimeMillis());
                String nodeUrl = FIREBASE_BASE_URL + "/users/devices/" + URLEncoder.encode(safeKey, "UTF-8") + ".json";
                executePatchHttp(nodeUrl, devicePatch, 5500);
                readDeviceBanNode(safeKey, callback);
            } catch (Exception e) {
                if (callback != null) {
                    MAIN_HANDLER.post(() -> callback.onError(e));
                }
            }
        });
    }

    /**
     * Memeriksa status pemblokiran perangkat oleh admin pada node /users/devices/{deviceId}.
     */
    public static void fetchDeviceBanStatus(String rawDeviceId, DevicePolicyCallback callback) {
        String safeKey = sanitizeFirebaseKey(rawDeviceId);
        if (safeKey.isEmpty()) return;
        executor.execute(() -> {
            try {
                readDeviceBanNode(safeKey, callback);
            } catch (Exception e) {
                if (callback != null) {
                    MAIN_HANDLER.post(() -> callback.onError(e));
                }
            }
        });
    }

    private static void readDeviceBanNode(String safeKey, DevicePolicyCallback callback) throws Exception {
        String encodedKey = URLEncoder.encode(safeKey, "UTF-8");
        String rawNode = getJsonString(FIREBASE_BASE_URL + "/users/devices/" + encodedKey + ".json", 4500);
        boolean isBanned = false;
        String reason = "";
        long sosStoppedAt = 0L;
        String sosStoppedBy = "";
        if (!rawNode.isEmpty() && rawNode.startsWith("{")) {
            JSONObject obj = new JSONObject(rawNode);
            isBanned = obj.optBoolean("banned", false);
            reason = obj.optString("banReason", "").trim();
            sosStoppedAt = obj.optLong("sosStoppedAt", 0L);
            sosStoppedBy = obj.optString("sosStoppedByAdmin", "").trim();
        }
        final boolean finalBanned = isBanned;
        final String finalReason = reason;
        final long finalSosStoppedAt = sosStoppedAt;
        final String finalSosStoppedBy = sosStoppedBy;
        if (callback != null) {
            MAIN_HANDLER.post(() -> {
                callback.onPolicyChecked(finalBanned, finalReason);
                if (finalSosStoppedAt > 0L) {
                    callback.onSosForceStopped(finalSosStoppedAt, finalSosStoppedBy);
                }
            });
        }
    }

    /**
     * Mengambil konfigurasi pembaruan aplikasi yang diterbitkan Admin dari /users/app_update.json.
     */
    public static void fetchAppUpdateConfig(AppUpdateCallback callback) {
        executor.execute(() -> {
            try {
                String raw = getJsonString(FIREBASE_BASE_URL + "/users/app_update.json", 5500);
                if (raw.isEmpty() || "null".equals(raw) || !raw.startsWith("{")) {
                    return;
                }
                JSONObject obj = new JSONObject(raw);
                boolean updateEnabled = obj.optBoolean("updateEnabled", false);
                boolean forceUpdate = obj.optBoolean("forceUpdate", false);
                int latestVersionCode = obj.optInt("latestVersionCode", 0);
                String latestVersionName = obj.optString("latestVersionName", "").trim();
                String apkUrl = obj.optString("apkUrl", "").trim();
                String releasePageUrl = obj.optString("releasePageUrl", "").trim();
                String releaseNotes = obj.optString("releaseNotes", "").trim();
                if (callback != null) {
                    MAIN_HANDLER.post(() -> callback.onUpdateConfigLoaded(
                            updateEnabled,
                            forceUpdate,
                            latestVersionCode,
                            latestVersionName,
                            apkUrl,
                            releasePageUrl,
                            releaseNotes
                    ));
                }
            } catch (Exception e) {
                if (callback != null) {
                    MAIN_HANDLER.post(() -> callback.onError(e));
                }
            }
        });
    }
}
