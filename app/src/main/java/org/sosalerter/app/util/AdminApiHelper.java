package org.sosalerter.app.util;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Helper API Admin SIWARNA untuk mengelola dashboard, perangkat, SOS aktif,
 * pembaruan APK, dan daftar Admin langsung dari aplikasi Android.
 */
public final class AdminApiHelper {

    public static final String BASE_URL = "https://siwarna-desa-sawarna.vercel.app";

    private static final ExecutorService EXECUTOR = Executors.newCachedThreadPool();
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    private AdminApiHelper() {}

    public interface LoginCallback {
        void onSuccess(String email, String token);
        void onError(String message);
    }

    public interface DashboardCallback {
        void onSuccess(JSONObject data);
        void onError(String message, boolean unauthorized);
    }

    public interface ActionCallback {
        void onSuccess(String message, JSONObject response);
        void onError(String message, boolean unauthorized);
    }

    public static void login(String email, String password, LoginCallback callback) {
        EXECUTOR.execute(() -> {
            try {
                JSONObject reqBody = new JSONObject();
                reqBody.put("email", email);
                reqBody.put("username", email);
                reqBody.put("password", password);
                reqBody.put("includeToken", true);

                HttpResult res = executeJsonRequest("POST", BASE_URL + "/api/admin-login", null, reqBody, 12000);
                JSONObject json = parseJsonObject(res.body);
                if (res.code >= 200 && res.code < 300 && json != null && json.optBoolean("ok", false)) {
                    String token = json.optString("token", "").trim();
                    String resolvedUser = json.optString("username", email).trim();
                    if (token.isEmpty()) {
                        MAIN_HANDLER.post(() -> callback.onError("Server tidak mengembalikan token sesi mobile."));
                        return;
                    }
                    MAIN_HANDLER.post(() -> callback.onSuccess(resolvedUser, token));
                } else {
                    String msg = extractErrorMessage(json, res.code, "Email atau kata sandi admin salah.");
                    MAIN_HANDLER.post(() -> callback.onError(msg));
                }
            } catch (Exception e) {
                MAIN_HANDLER.post(() -> callback.onError("Gagal terhubung ke server admin: " + e.getMessage()));
            }
        });
    }

    public static void sendResetPassword(String email, ActionCallback callback) {
        EXECUTOR.execute(() -> {
            try {
                JSONObject reqBody = new JSONObject();
                reqBody.put("email", email);
                HttpResult res = executeJsonRequest("POST", BASE_URL + "/api/admin-reset-password", null, reqBody, 12000);
                JSONObject json = parseJsonObject(res.body);
                if (res.code >= 200 && res.code < 300 && json != null && json.optBoolean("ok", false)) {
                    String msg = json.optString("message", "Tautan reset kata sandi telah dikirim ke email Anda.");
                    MAIN_HANDLER.post(() -> callback.onSuccess(msg, json));
                } else {
                    String msg = extractErrorMessage(json, res.code, "Gagal mengirim tautan reset kata sandi.");
                    MAIN_HANDLER.post(() -> callback.onError(msg, res.code == 401));
                }
            } catch (Exception e) {
                MAIN_HANDLER.post(() -> callback.onError("Gagal menghubungi server: " + e.getMessage(), false));
            }
        });
    }

    public static void fetchDashboard(String bearerToken, DashboardCallback callback) {
        EXECUTOR.execute(() -> {
            try {
                HttpResult res = executeJsonRequest("GET", BASE_URL + "/api/admin-data", bearerToken, null, 15000);
                JSONObject json = parseJsonObject(res.body);
                if (res.code == 401) {
                    MAIN_HANDLER.post(() -> callback.onError("Sesi admin berakhir. Silakan login kembali.", true));
                    return;
                }
                if (res.code >= 200 && res.code < 300 && json != null && json.optBoolean("ok", false)) {
                    MAIN_HANDLER.post(() -> callback.onSuccess(json));
                } else {
                    String msg = extractErrorMessage(json, res.code, "Gagal memuat data dasbor admin.");
                    MAIN_HANDLER.post(() -> callback.onError(msg, false));
                }
            } catch (Exception e) {
                MAIN_HANDLER.post(() -> callback.onError("Koneksi server gagal: " + e.getMessage(), false));
            }
        });
    }

    public static void executeAction(String bearerToken, JSONObject payload, String fallbackSuccessMsg, ActionCallback callback) {
        EXECUTOR.execute(() -> {
            try {
                HttpResult res = executeJsonRequest("POST", BASE_URL + "/api/admin-actions", bearerToken, payload, 15000);
                JSONObject json = parseJsonObject(res.body);
                if (res.code == 401) {
                    MAIN_HANDLER.post(() -> callback.onError("Sesi admin berakhir. Silakan login kembali.", true));
                    return;
                }
                if (res.code >= 200 && res.code < 300 && json != null && json.optBoolean("ok", false)) {
                    String msg = json.optString("note", "").trim();
                    if (msg.isEmpty()) msg = fallbackSuccessMsg;
                    final String finalMsg = msg;
                    MAIN_HANDLER.post(() -> callback.onSuccess(finalMsg, json));
                } else {
                    String msg = extractErrorMessage(json, res.code, "Gagal menjalankan aksi admin.");
                    MAIN_HANDLER.post(() -> callback.onError(msg, false));
                }
            } catch (Exception e) {
                MAIN_HANDLER.post(() -> callback.onError("Koneksi server gagal: " + e.getMessage(), false));
            }
        });
    }

    private static HttpResult executeJsonRequest(String method,
                                                 String urlStr,
                                                 String bearerToken,
                                                 JSONObject bodyObj,
                                                 int timeoutMs) throws Exception {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setRequestMethod(method);
            conn.setUseCaches(false);
            conn.setRequestProperty("Cache-Control", "no-cache");
            conn.setRequestProperty("Accept", "application/json");
            if (bearerToken != null && !bearerToken.isEmpty()) {
                conn.setRequestProperty("Authorization", "Bearer " + bearerToken);
            }
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);

            if (bodyObj != null) {
                conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                conn.setDoOutput(true);
                byte[] bytes = bodyObj.toString().getBytes(StandardCharsets.UTF_8);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(bytes);
                    os.flush();
                }
            }

            int code = conn.getResponseCode();
            InputStream stream = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
            String body = readStream(stream);
            return new HttpResult(code, body);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String readStream(InputStream stream) {
        if (stream == null) return "";
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
            return sb.toString().trim();
        } catch (Exception e) {
            return "";
        }
    }

    private static JSONObject parseJsonObject(String raw) {
        if (raw == null || raw.isEmpty() || !raw.startsWith("{")) return null;
        try {
            return new JSONObject(raw);
        } catch (Exception e) {
            return null;
        }
    }

    private static String extractErrorMessage(JSONObject json, int code, String fallback) {
        if (json != null) {
            String err = json.optString("error", "").trim();
            if (!err.isEmpty()) return err;
        }
        return fallback + " (HTTP " + code + ")";
    }

    private static final class HttpResult {
        final int code;
        final String body;

        HttpResult(int code, String body) {
            this.code = code;
            this.body = body;
        }
    }
}
