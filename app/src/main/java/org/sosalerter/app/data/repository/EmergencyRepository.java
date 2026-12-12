package org.sosalerter.app.data.repository;

import android.content.Context;
import android.util.Base64;

import androidx.lifecycle.LiveData;

import org.json.JSONArray;
import org.json.JSONObject;
import org.sosalerter.app.SessionManager;
import org.sosalerter.app.data.db.AppDatabase;
import org.sosalerter.app.data.db.dao.ContactDao;
import org.sosalerter.app.data.db.dao.EmergencySessionDao;
import org.sosalerter.app.data.db.dao.LocationLogDao;
import org.sosalerter.app.data.db.dao.SmsLogDao;
import org.sosalerter.app.data.db.entity.Contact;
import org.sosalerter.app.data.db.entity.EmergencySession;
import org.sosalerter.app.data.db.entity.LocationLog;
import org.sosalerter.app.data.db.entity.SmsLog;
import org.sosalerter.app.util.FirebaseHelper;
import org.sosalerter.app.util.OfflineResolveQueue;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class EmergencyRepository {
    private static final ExecutorService SHARED_EXECUTOR = Executors.newFixedThreadPool(4);

    private final Context appContext;
    private ContactDao contactDao;
    private EmergencySessionDao emergencySessionDao;
    private LocationLogDao locationLogDao;
    private SmsLogDao smsLogDao;

    private LiveData<List<Contact>> allContacts;
    private LiveData<List<EmergencySession>> allSessions;

    public final ExecutorService executor = SHARED_EXECUTOR;

    public EmergencyRepository(Context context) {
        this.appContext = context.getApplicationContext();
        AppDatabase db = AppDatabase.getDatabase(this.appContext);
        contactDao = db.contactDao();
        emergencySessionDao = db.emergencySessionDao();
        locationLogDao = db.locationLogDao();
        smsLogDao = db.smsLogDao();

        allContacts = contactDao.getAllContacts();
        allSessions = emergencySessionDao.getAllSessions();

        // Pastikan nomor darurat tidak valid (mis. '112' bawaan lama) dibersihkan dari database
        executor.execute(contactDao::cleanInvalidContacts);
    }

    public LiveData<List<Contact>> getAllContacts() {
        return allContacts;
    }

    public List<Contact> getAllContactsSync() {
        return contactDao.getAllContactsSync();
    }

    public void insertContact(Contact contact) {
        executor.execute(() -> contactDao.insert(contact));
    }

    public void updateContact(Contact contact) {
        executor.execute(() -> contactDao.update(contact));
    }

    public void deleteContact(Contact contact) {
        executor.execute(() -> contactDao.delete(contact));
    }

    public void deleteContactByPhone(String phone) {
        executor.execute(() -> {
            contactDao.deleteByPhoneNumber(phone);
            contactDao.cleanInvalidContacts();
        });
    }

    public LiveData<List<EmergencySession>> getAllSessions() {
        return allSessions;
    }

    public LiveData<EmergencySession> getLatestSession() {
        return emergencySessionDao.getLatestSession();
    }

    public void insertSession(EmergencySession session, OnSessionInsertedListener listener) {
        executor.execute(() -> {
            long id = emergencySessionDao.insert(session);
            if (listener != null) {
                listener.onInserted((int) id);
            }
        });
    }

    public void updateSession(EmergencySession session) {
        executor.execute(() -> emergencySessionDao.update(session));
    }

    public LiveData<List<LocationLog>> getLogsForSession(int sessionId) {
        return locationLogDao.getLogsForSession(sessionId);
    }

    public EmergencySession getSessionByFirebaseKeySync(String key) {
        return emergencySessionDao.getSessionByFirebaseKeySync(key);
    }

    public void syncFirebaseEmergencyItem(JSONObject item, String myUserId, String myRt, String myRole) {
        executor.execute(() -> {
            try {
                String key = item.optString("_id", "");
                if (key.isEmpty()) return;

                String incRt = FirebaseHelper.normalizeTwoDigitCode(item.optString("rt", "01"));
                String incRw = FirebaseHelper.normalizeTwoDigitCode(item.optString("rw", "01"));
                String rtRwBadge = incRt + "/RW " + incRw;
                String incUserId = item.optString("userId", "");
                boolean isIncoming = !incUserId.equals(myUserId);
                String userName = item.optString("userName", "Warga RT " + rtRwBadge);
                String userPhone = item.optString("userPhone", "");
                String userAddress = item.optString("userAddress", "");
                String category = item.optString("category", "Darurat Warga");
                boolean isVillageDisaster = FirebaseHelper.isVillageWideCategory(category);
                String status = item.optString("status", "selesai");
                boolean isResolved = "selesai".equalsIgnoreCase(status)
                        || OfflineResolveQueue.isPendingResolve(appContext, key);
                long timestamp = item.optLong("timestamp", System.currentTimeMillis());
                long resolvedAt = item.optLong("resolvedAt", 0);
                long remoteDuration = item.optLong("duration", 0);
                if (remoteDuration <= 0 && isResolved && resolvedAt > timestamp) {
                    remoteDuration = (resolvedAt - timestamp) / 1000;
                }

                // Self-healing: jika laporan milik perangkat sendiri masih tertulis 'aktif' di server
                // padahal perangkat saat ini sudah TIDAK dalam mode darurat (umur > 15 detik), pulihkan otomatis!
                if (!isIncoming && !isResolved) {
                    SessionManager sm = new SessionManager(appContext);
                    boolean deviceCurrentlyInEmergency = sm.isWidgetEmergencyActive();
                    if (!deviceCurrentlyInEmergency && (System.currentTimeMillis() - timestamp) > 15_000L) {
                        isResolved = true;
                        long healEnd = System.currentTimeMillis();
                        long healDur = Math.max(1L, (healEnd - timestamp) / 1000L);
                        resolvedAt = healEnd;
                        remoteDuration = healDur;
                        OfflineResolveQueue.enqueueAndFlush(appContext, key, healDur, healEnd);
                    }
                }
                double lat = item.optDouble("latitude", 0.0);
                double lon = item.optDouble("longitude", 0.0);
                float acc = (float) item.optDouble("accuracy", 10.0);
                String trigger = item.optString("triggerType", "Tombol SOS");

                EmergencySession existing = emergencySessionDao.getSessionByFirebaseKeySync(key);
                if (existing == null && !isIncoming) {
                    // Cegah duplikasi sesi milik sendiri bila sinkronisasi berjalan sebelum firebaseKey selesai disimpan
                    EmergencySession latest = emergencySessionDao.getLatestSessionSync();
                    if (latest != null && !latest.isIncoming() &&
                            (latest.getFirebaseKey() == null || latest.getFirebaseKey().isEmpty()) &&
                            Math.abs(latest.getStartTime() - timestamp) < 25000) {
                        latest.setFirebaseKey(key);
                        existing = latest;
                    }
                }

                int targetSessionId;
                if (existing == null) {
                    EmergencySession session = new EmergencySession();
                    session.setFirebaseKey(key);
                    session.setSenderName(userName);
                    session.setSenderPhone(userPhone);
                    session.setSenderRt(rtRwBadge);
                    session.setSenderAddress(userAddress);
                    session.setCategory(category);
                    session.setStartTime(timestamp);
                    session.setEndTime(resolvedAt > 0 ? resolvedAt : (isResolved ? timestamp + 60000 : 0));
                    session.setDuration(remoteDuration);
                    String incomingTitle = (isVillageDisaster ? "Siaga Desa: " : "Darurat: ")
                            + userName + " (RT " + rtRwBadge + ")";
                    session.setTriggerType(isIncoming ? incomingTitle : ("SOS via " + trigger));
                    session.setResolved(isResolved);
                    session.setLatitude(lat);
                    session.setLongitude(lon);
                    session.setIncoming(isIncoming);
                    targetSessionId = (int) emergencySessionDao.insert(session);
                } else {
                    targetSessionId = existing.getId();
                    boolean changed = false;
                    if (!userName.isEmpty() && !userName.equals(existing.getSenderName())) {
                        existing.setSenderName(userName);
                        changed = true;
                    }
                    if (!userPhone.isEmpty() && !userPhone.equals(existing.getSenderPhone())) {
                        existing.setSenderPhone(userPhone);
                        changed = true;
                    }
                    if (!rtRwBadge.equals(existing.getSenderRt())) {
                        existing.setSenderRt(rtRwBadge);
                        changed = true;
                    }
                    if (!userAddress.isEmpty() && !userAddress.equals(existing.getSenderAddress())) {
                        existing.setSenderAddress(userAddress);
                        changed = true;
                    }
                    if (!category.isEmpty() && !category.equals(existing.getCategory())) {
                        existing.setCategory(category);
                        changed = true;
                    }
                    // Aturan satu arah (Monotonic): JANGAN PERNAH mengubah sesi yang sudah SELESAI kembali ke AKTIF!
                    if (isResolved && !existing.isResolved()) {
                        existing.setResolved(true);
                        changed = true;
                    } else if (existing.isResolved() && !isResolved && !isIncoming) {
                        // Data lokal sudah 'Saya Sudah Aman', tapi server belum terbarui karena sinyal buruk -> kirim ulang!
                        long healEnd = existing.getEndTime() > 0 ? existing.getEndTime() : System.currentTimeMillis();
                        long healDur = existing.getDuration() > 0 ? existing.getDuration()
                                : Math.max(1L, (healEnd - existing.getStartTime()) / 1000L);
                        OfflineResolveQueue.enqueueAndFlush(appContext, key, healDur, healEnd);
                    }
                    if (resolvedAt > 0 && existing.getEndTime() != resolvedAt) {
                        existing.setEndTime(resolvedAt);
                        changed = true;
                    }
                    if (remoteDuration > 0 && existing.getDuration() != remoteDuration) {
                        existing.setDuration(remoteDuration);
                        changed = true;
                    }
                    if (lat != 0.0 && lon != 0.0 && (Math.abs(existing.getLatitude() - lat) > 0.000001 || Math.abs(existing.getLongitude() - lon) > 0.000001)) {
                        existing.setLatitude(lat);
                        existing.setLongitude(lon);
                        changed = true;
                    }
                    if (changed) {
                        emergencySessionDao.update(existing);
                    }
                }

                syncRemoteLocationPoints(targetSessionId, item, lat, lon, acc, userAddress, timestamp);
            } catch (Exception e) {
                android.util.Log.e("EmergencyRepo", "Error syncing firebase emergency item: " + e.getMessage());
            }
        });
    }

    private void syncRemoteLocationPoints(int sessionId, JSONObject item, double fallbackLat, double fallbackLon, float fallbackAcc, String address, long fallbackTs) {
        if (sessionId <= 0) return;
        List<LocationLog> existingLogs = locationLogDao.getLogsForSessionSync(sessionId);
        List<LocationLog> toInsert = new ArrayList<>();

        Object rawPoints = item.opt("locationPoints");
        if (rawPoints instanceof JSONObject) {
            JSONObject obj = (JSONObject) rawPoints;
            Iterator<String> keys = obj.keys();
            while (keys.hasNext()) {
                JSONObject pt = obj.optJSONObject(keys.next());
                collectRemotePoint(sessionId, pt, address, existingLogs, toInsert);
            }
        } else if (rawPoints instanceof JSONArray) {
            JSONArray arr = (JSONArray) rawPoints;
            for (int i = 0; i < arr.length(); i++) {
                collectRemotePoint(sessionId, arr.optJSONObject(i), address, existingLogs, toInsert);
            }
        }

        // Pastikan titik lokasi terkini tetap ada jika locationPoints kosong/belum lengkap
        if (fallbackLat != 0.0 && fallbackLon != 0.0) {
            boolean alreadyLogged = false;
            for (LocationLog log : existingLogs) {
                if (Math.abs(log.getLatitude() - fallbackLat) < 0.000005 && Math.abs(log.getLongitude() - fallbackLon) < 0.000005) {
                    alreadyLogged = true;
                    break;
                }
            }
            if (!alreadyLogged) {
                for (LocationLog log : toInsert) {
                    if (Math.abs(log.getLatitude() - fallbackLat) < 0.000005 && Math.abs(log.getLongitude() - fallbackLon) < 0.000005) {
                        alreadyLogged = true;
                        break;
                    }
                }
            }
            if (!alreadyLogged) {
                toInsert.add(new LocationLog(sessionId, fallbackLat, fallbackLon, fallbackAcc, address, 100, fallbackTs));
            }
        }

        for (LocationLog log : toInsert) {
            locationLogDao.insert(log);
        }
    }

    private void collectRemotePoint(int sessionId, JSONObject pt, String address, List<LocationLog> existingLogs, List<LocationLog> toInsert) {
        if (pt == null) return;
        double lat = pt.optDouble("lat", 0.0);
        double lon = pt.optDouble("lng", 0.0);
        if (lat == 0.0 && lon == 0.0) return;
        float acc = (float) pt.optDouble("acc", 10.0);
        long ts = pt.optLong("ts", System.currentTimeMillis());

        for (LocationLog existing : existingLogs) {
            if (Math.abs(existing.getTimestamp() - ts) < 1000 &&
                    Math.abs(existing.getLatitude() - lat) < 0.000001 &&
                    Math.abs(existing.getLongitude() - lon) < 0.000001) {
                return;
            }
        }
        toInsert.add(new LocationLog(sessionId, lat, lon, acc, address, 100, ts));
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

    public void updateSessionFirebaseKey(int sessionId, String firebaseKey) {
        executor.execute(() -> {
            EmergencySession s = emergencySessionDao.getSessionByIdSync(sessionId);
            if (s != null) {
                s.setFirebaseKey(firebaseKey);
                emergencySessionDao.update(s);
            }
        });
    }

    public void updateSessionLocation(int sessionId, double lat, double lng) {
        if (lat == 0.0 && lng == 0.0) return;
        executor.execute(() -> {
            EmergencySession s = emergencySessionDao.getSessionByIdSync(sessionId);
            if (s != null) {
                if (Math.abs(s.getLatitude() - lat) > 0.000001 || Math.abs(s.getLongitude() - lng) > 0.000001) {
                    s.setLatitude(lat);
                    s.setLongitude(lng);
                    emergencySessionDao.update(s);
                }
            }
        });
    }

    public void insertLocationLog(LocationLog log) {
        executor.execute(() -> locationLogDao.insert(log));
    }

    public LiveData<List<SmsLog>> getSmsLogsForSession(int sessionId) {
        return smsLogDao.getLogsForSession(sessionId);
    }

    public void insertSmsLog(SmsLog log) {
        executor.execute(() -> smsLogDao.insert(log));
    }

    public void getSessionDetails(int sessionId, OnSessionDetailsLoadedListener listener) {
        executor.execute(() -> {
            EmergencySession session = emergencySessionDao.getSessionByIdSync(sessionId);
            List<LocationLog> locations = locationLogDao.getLogsForSessionSync(sessionId);
            List<SmsLog> smsLogs = smsLogDao.getLogsForSessionSync(sessionId);
            if (listener != null) {
                listener.onDetailsLoaded(session, locations, smsLogs);
            }
        });
    }

    public interface OnSessionInsertedListener {
        void onInserted(int sessionId);
    }

    public interface OnSessionDetailsLoadedListener {
        void onDetailsLoaded(EmergencySession session, List<LocationLog> locations, List<SmsLog> smsLogs);
    }
}
