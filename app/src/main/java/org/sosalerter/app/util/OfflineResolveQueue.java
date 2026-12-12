package org.sosalerter.app.util;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Iterator;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Antrean penyimpanan permanen (Offline-Safe Queue) untuk status "Saya Sudah Aman":
 * Saat sinyal internet di desa sedang lemah atau terputus ketika pengguna menekan "Saya Sudah Aman",
 * permintaan penyelesaian disimpan ke memori permanen perangkat dan dikirim ulang otomatis
 * begitu sinyal kembali terhubung, sehingga status di server maupun Linimasa warga selalu selesai tuntas.
 */
public final class OfflineResolveQueue {
    private static final String TAG = "OfflineResolveQueue";
    private static final String PREF_NAME = "SiwarnaOfflineResolveQueue";
    private static final String KEY_ITEMS_JSON = "pendingResolveMapJson";

    private static final Set<String> IN_FLIGHT_KEYS = ConcurrentHashMap.newKeySet();

    private OfflineResolveQueue() {}

    /**
     * Menyimpan perintah penyelesaian ke disk terlebih dahulu, lalu langsung mencoba mengirim ke Firebase.
     */
    public static void enqueueAndFlush(Context context,
                                       String firebaseKey,
                                       long durationSeconds,
                                       long resolvedAtMs) {
        if (context == null || firebaseKey == null || firebaseKey.trim().isEmpty()) return;
        final Context appCtx = context.getApplicationContext();
        final String cleanKey = firebaseKey.trim();
        final long safeResolvedAt = resolvedAtMs > 0 ? resolvedAtMs : System.currentTimeMillis();
        final long safeDuration = Math.max(1L, durationSeconds);

        saveToDisk(appCtx, cleanKey, safeDuration, safeResolvedAt);
        flushSingleKey(appCtx, cleanKey, safeDuration, safeResolvedAt);
    }

    /**
     * Mencoba mengirim ulang seluruh antrean "Saya Sudah Aman" yang tertunda akibat sinyal buruk.
     */
    public static void flushPendingQueue(Context context) {
        if (context == null) return;
        final Context appCtx = context.getApplicationContext();
        JSONObject mapObj = readDiskMap(appCtx);
        if (mapObj.length() == 0) return;

        JSONArray names = mapObj.names();
        if (names == null) return;
        for (int i = 0; i < names.length(); i++) {
            String key = names.optString(i, "");
            if (key.isEmpty()) continue;
            JSONObject entry = mapObj.optJSONObject(key);
            if (entry == null) continue;
            long dur = entry.optLong("duration", 1L);
            long resAt = entry.optLong("resolvedAt", System.currentTimeMillis());
            flushSingleKey(appCtx, key, dur, resAt);
        }
    }

    public static boolean isPendingResolve(Context context, String firebaseKey) {
        if (context == null || firebaseKey == null || firebaseKey.isEmpty()) return false;
        JSONObject mapObj = readDiskMap(context.getApplicationContext());
        if (mapObj.has(firebaseKey)) return true;
        String pushId = FirebaseHelper.extractPushId(firebaseKey);
        if (!pushId.isEmpty()) {
            Iterator<String> it = mapObj.keys();
            while (it.hasNext()) {
                String k = it.next();
                if (pushId.equals(FirebaseHelper.extractPushId(k))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void flushSingleKey(final Context appCtx,
                                       final String firebaseKey,
                                       final long durationSeconds,
                                       final long resolvedAtMs) {
        if (!IN_FLIGHT_KEYS.add(firebaseKey)) {
            return;
        }
        FirebaseHelper.resolveEmergencyWithTimestamp(
                firebaseKey,
                durationSeconds,
                resolvedAtMs,
                new FirebaseHelper.ResolveCallback() {
                    @Override
                    public void onSuccess() {
                        IN_FLIGHT_KEYS.remove(firebaseKey);
                        removeFromDisk(appCtx, firebaseKey);
                        Log.d(TAG, "Sinkronisasi 'Saya Sudah Aman' berhasil terkirim ke server: " + firebaseKey);
                    }

                    @Override
                    public void onError(Exception e) {
                        IN_FLIGHT_KEYS.remove(firebaseKey);
                        Log.w(TAG, "Sinyal lemah, 'Saya Sudah Aman' tetap disimpan di antrean ulang: " + firebaseKey);
                    }
                }
        );
    }

    private static synchronized void saveToDisk(Context appCtx, String key, long duration, long resolvedAt) {
        try {
            SharedPreferences prefs = appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
            JSONObject root = readDiskMap(appCtx);
            JSONObject item = new JSONObject();
            item.put("duration", duration);
            item.put("resolvedAt", resolvedAt);
            root.put(key, item);
            prefs.edit().putString(KEY_ITEMS_JSON, root.toString()).apply();
        } catch (Exception ignored) {}
    }

    private static synchronized void removeFromDisk(Context appCtx, String key) {
        try {
            SharedPreferences prefs = appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
            JSONObject root = readDiskMap(appCtx);
            if (root.has(key)) {
                root.remove(key);
                prefs.edit().putString(KEY_ITEMS_JSON, root.toString()).apply();
            }
        } catch (Exception ignored) {}
    }

    private static synchronized JSONObject readDiskMap(Context appCtx) {
        try {
            SharedPreferences prefs = appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
            String raw = prefs.getString(KEY_ITEMS_JSON, "{}");
            if (raw != null && !raw.trim().isEmpty()) {
                return new JSONObject(raw);
            }
        } catch (Exception ignored) {}
        return new JSONObject();
    }
}
