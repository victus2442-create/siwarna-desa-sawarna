package org.sosalerter.app.util;

import android.location.Location;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;

import org.json.JSONArray;
import org.json.JSONObject;
import org.osmdroid.util.GeoPoint;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Mesin penghitung jalur menuju titik perangkat SOS:
 * - Memvalidasi geometri jalan OSRM agar TIDAK pernah membentuk garis patah balik arah (V-hook)
 *   ketika kedua perangkat berada di dalam gang/pekarangan desa yang belum terpetakan di OSRM.
 * - Menghitung jarak tempuh nyata (bukan 0m / 1m palsu akibat snap titik yang sama).
 * - Menyediakan kurva jalur langsung yang rapi untuk jarak dekat (< 130m atau gang lokal)
 *   dan jalur jalan desa penuh untuk jarak menengah-jauh.
 */
public final class RoadRouteHelper {

    public static final int ROUTE_AT_SPOT = 0;
    public static final int ROUTE_NEARBY_DIRECT = 1;
    public static final int ROUTE_VILLAGE_ROAD = 2;

    public static final class RouteResult {
        public final List<GeoPoint> pathPoints;
        public final double distanceMeters;
        public final double durationSeconds;
        public final int routeType;

        public RouteResult(@NonNull List<GeoPoint> pathPoints,
                           double distanceMeters,
                           double durationSeconds,
                           int routeType) {
            this.pathPoints = pathPoints;
            this.distanceMeters = distanceMeters;
            this.durationSeconds = durationSeconds;
            this.routeType = routeType;
        }

        public String formatDistanceText() {
            if (distanceMeters >= 1000.0) {
                return String.format(Locale.forLanguageTag("id-ID"), "%.1f km", distanceMeters / 1000.0);
            }
            return Math.max(1L, Math.round(distanceMeters)) + " m";
        }

        public String formatEtaText() {
            int minutes = (int) Math.max(1L, Math.ceil(durationSeconds / 60.0));
            if (minutes >= 60) {
                int hours = minutes / 60;
                int remMin = minutes % 60;
                return remMin > 0 ? (hours + " jam " + remMin + " mnt") : (hours + " jam");
            }
            return minutes + " mnt";
        }

        public String formatHeaderSummary() {
            if (routeType == ROUTE_AT_SPOT) {
                return "Di Sekitar Lokasi SOS (±" + Math.max(1L, Math.round(distanceMeters)) + " m)";
            }
            if (routeType == ROUTE_NEARBY_DIRECT) {
                return "Jarak " + formatDistanceText() + " • Jalan kaki ±" + formatEtaText();
            }
            return "Jarak " + formatDistanceText() + " • Estimasi " + formatEtaText();
        }
    }

    public interface RouteCallback {
        void onRouteReady(@NonNull RouteResult result);
    }

    private static final ExecutorService ROUTE_EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    private RoadRouteHelper() {}

    public static void fetchRoute(final double startLat,
                                  final double startLon,
                                  final double destLat,
                                  final double destLon,
                                  @NonNull final RouteCallback callback) {
        ROUTE_EXECUTOR.execute(() -> {
            double directMeters = distanceMeters(startLat, startLon, destLat, destLon);
            GeoPoint startPt = new GeoPoint(startLat, startLon);
            GeoPoint destPt = new GeoPoint(destLat, destLon);

            // 1. Jika sudah tepat berada di titik SOS (<= 14 meter), tidak perlu garis yang membingungkan
            if (directMeters <= 14.0) {
                RouteResult atSpot = new RouteResult(
                        Collections.emptyList(),
                        directMeters,
                        0.0,
                        ROUTE_AT_SPOT
                );
                MAIN_HANDLER.post(() -> callback.onRouteReady(atSpot));
                return;
            }

            // 2. Jika jarak sangat dekat antar-rumah / satu gang (<= 90 meter), gunakan jalur langsung halus
            //    agar tidak ditarik memutar balik ke jalan raya oleh server rute.
            if (directMeters <= 90.0) {
                RouteResult nearby = new RouteResult(
                        buildSmoothDirectCurve(startPt, destPt),
                        directMeters,
                        directMeters / 1.35, // kecepatan jalan kaki cepat ~4.8 km/jam
                        ROUTE_NEARBY_DIRECT
                );
                MAIN_HANDLER.post(() -> callback.onRouteReady(nearby));
                return;
            }

            String coordPair = String.format(Locale.US, "%.6f,%.6f;%.6f,%.6f",
                    startLon, startLat, destLon, destLat);

            String[] endpoints = new String[]{
                    "https://router.project-osrm.org/route/v1/driving/" + coordPair + "?overview=full&geometries=geojson",
                    "https://routing.openstreetmap.de/routed-foot/route/v1/foot/" + coordPair + "?overview=full&geometries=geojson"
            };

            for (String urlStr : endpoints) {
                RawOsrmRoute raw = requestOsrmEndpoint(urlStr);
                if (raw != null && raw.points.size() >= 2) {
                    RouteResult validated = validateAndCleanRoadRoute(startPt, destPt, directMeters, raw);
                    if (validated != null) {
                        MAIN_HANDLER.post(() -> callback.onRouteReady(validated));
                        return;
                    }
                }
            }

            // 3. Fallback bila gang belum terpetakan atau internet terputus: jalur langsung bersih & akurat
            boolean walkingRange = directMeters <= 280.0;
            double estSec = walkingRange ? (directMeters / 1.35) : ((directMeters * 1.2) / 6.5);
            RouteResult directFallback = new RouteResult(
                    buildSmoothDirectCurve(startPt, destPt),
                    directMeters,
                    estSec,
                    ROUTE_NEARBY_DIRECT
            );
            MAIN_HANDLER.post(() -> callback.onRouteReady(directFallback));
        });
    }

    /**
     * Memeriksa apakah hasil snap jalan OSRM benar-benar masuk akal atau justru membuat garis patah V-hook
     * (seperti saat kedua titik berada di dalam gang yang sama-sama tertarik ke 1 titik jalan raya di belakang).
     */
    private static RouteResult validateAndCleanRoadRoute(GeoPoint startPt,
                                                         GeoPoint destPt,
                                                         double directMeters,
                                                         RawOsrmRoute raw) {
        List<GeoPoint> pts = new ArrayList<>(raw.points);
        GeoPoint firstSnap = pts.get(0);
        GeoPoint lastSnap = pts.get(pts.size() - 1);

        double snapStartDist = distanceMeters(startPt, firstSnap);
        double snapEndDist = distanceMeters(lastSnap, destPt);

        // Tolak jika OSRM mengembalikan segmen jalan semu (< 30m) atau snap ke titik yang sama
        if (raw.distanceMeters < 30.0 || distanceMeters(firstSnap, lastSnap) < 20.0) {
            return null;
        }

        // Tolak jika porsi off-road (jarak loncat ke jalan raya) hampir menyamai/melebihi jarak lurus sebenarnya
        if ((snapStartDist + snapEndDist) > directMeters * 0.72) {
            return null;
        }

        // Untuk jarak menengah (< 300m), tolak jika memutar lebih dari 2.3x jarak lurus
        double totalRealDist = snapStartDist + raw.distanceMeters + snapEndDist;
        if (directMeters < 300.0 && totalRealDist > directMeters * 2.3) {
            return null;
        }

        // Pangkas ekor awal/akhir jalan bila mengarah mundur agar transisi dari rumah ke jalan mulus tanpa sudut tajam
        while (pts.size() > 2) {
            GeoPoint p0 = pts.get(0);
            GeoPoint p1 = pts.get(1);
            if (isAcuteBacktrackHook(startPt, p0, p1)) {
                pts.remove(0);
            } else {
                break;
            }
        }
        while (pts.size() > 2) {
            int n = pts.size();
            GeoPoint pLast = pts.get(n - 1);
            GeoPoint pPrev = pts.get(n - 2);
            if (isAcuteBacktrackHook(destPt, pLast, pPrev)) {
                pts.remove(n - 1);
            } else {
                break;
            }
        }

        // Bangun satu rangkaian jalur utuh yang mulus dari posisi Anda hingga titik SOS
        List<GeoPoint> unified = new ArrayList<>(pts.size() + 2);
        if (distanceMeters(startPt, pts.get(0)) > 2.5) {
            unified.add(startPt);
        }
        unified.addAll(pts);
        if (distanceMeters(pts.get(pts.size() - 1), destPt) > 2.5) {
            unified.add(destPt);
        }

        double cleanLength = computePolylineLength(unified);
        // Estimasi waktu realistis kendaraan roda dua di jalan desa (~24 km/jam = 6.7 m/s)
        double realisticSeconds = Math.max(raw.durationSeconds * 0.85, cleanLength / 6.7);

        return new RouteResult(unified, cleanLength, realisticSeconds, ROUTE_VILLAGE_ROAD);
    }

    /**
     * Mendeteksi apakah segmen anchor -> snap -> next membentuk sudut lancip balik arah (< 75 derajat).
     */
    private static boolean isAcuteBacktrackHook(GeoPoint anchor, GeoPoint snap, GeoPoint next) {
        double v1x = anchor.getLongitude() - snap.getLongitude();
        double v1y = anchor.getLatitude() - snap.getLatitude();
        double v2x = next.getLongitude() - snap.getLongitude();
        double v2y = next.getLatitude() - snap.getLatitude();
        double norm1 = Math.hypot(v1x, v1y);
        double norm2 = Math.hypot(v2x, v2y);
        if (norm1 < 1e-7 || norm2 < 1e-7) return false;
        double cosTheta = (v1x * v2x + v1y * v2y) / (norm1 * norm2);
        // Jika cosTheta > 0.25 (sudut antara anchor-snap dan next-snap sempit, artinya harus jalan balik arah)
        return cosTheta > 0.25;
    }

    /**
     * Membuat kurva busur lembut (Quadratic Bezier ringan 6% kelengkungan) dari titik awal ke titik SOS
     * untuk jarak dekat/gang agar terlihat rapi, modern, dan jelas arahnya tanpa garis kaku atau patah.
     */
    private static List<GeoPoint> buildSmoothDirectCurve(GeoPoint start, GeoPoint end) {
        List<GeoPoint> curve = new ArrayList<>(17);
        double dLat = end.getLatitude() - start.getLatitude();
        double dLon = end.getLongitude() - start.getLongitude();
        // Offset tegak lurus sangat halus (6%) agar tidak bertabrakan lurus dengan teks peta
        double midLat = (start.getLatitude() + end.getLatitude()) * 0.5 + (-dLon * 0.06);
        double midLon = (start.getLongitude() + end.getLongitude()) * 0.5 + (dLat * 0.06);

        int steps = 16;
        for (int i = 0; i <= steps; i++) {
            double t = i / (double) steps;
            double oneMinusT = 1.0 - t;
            double lat = oneMinusT * oneMinusT * start.getLatitude()
                    + 2.0 * oneMinusT * t * midLat
                    + t * t * end.getLatitude();
            double lon = oneMinusT * oneMinusT * start.getLongitude()
                    + 2.0 * oneMinusT * t * midLon
                    + t * t * end.getLongitude();
            curve.add(new GeoPoint(lat, lon));
        }
        return curve;
    }

    private static double computePolylineLength(List<GeoPoint> pts) {
        double sum = 0.0;
        for (int i = 1; i < pts.size(); i++) {
            sum += distanceMeters(pts.get(i - 1), pts.get(i));
        }
        return sum;
    }

    private static double distanceMeters(GeoPoint a, GeoPoint b) {
        return distanceMeters(a.getLatitude(), a.getLongitude(), b.getLatitude(), b.getLongitude());
    }

    private static double distanceMeters(double lat1, double lon1, double lat2, double lon2) {
        float[] res = new float[1];
        Location.distanceBetween(lat1, lon1, lat2, lon2, res);
        return res[0];
    }

    private static final class RawOsrmRoute {
        final List<GeoPoint> points;
        final double distanceMeters;
        final double durationSeconds;

        RawOsrmRoute(List<GeoPoint> points, double distanceMeters, double durationSeconds) {
            this.points = points;
            this.distanceMeters = distanceMeters;
            this.durationSeconds = durationSeconds;
        }
    }

    private static RawOsrmRoute requestOsrmEndpoint(String urlStr) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(6000);
            conn.setRequestProperty("User-Agent", "org.sosalerter.app/SIWARNA-1.8.5");
            conn.setRequestProperty("Accept", "application/json");

            if (conn.getResponseCode() != HttpURLConnection.HTTP_OK) {
                return null;
            }

            StringBuilder sb = new StringBuilder();
            try (InputStream is = conn.getInputStream();
                 BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line);
                }
            }

            JSONObject root = new JSONObject(sb.toString());
            if (!"Ok".equalsIgnoreCase(root.optString("code"))) {
                return null;
            }
            JSONArray routes = root.optJSONArray("routes");
            if (routes == null || routes.length() == 0) {
                return null;
            }
            JSONObject bestRoute = routes.getJSONObject(0);
            double distanceMeters = bestRoute.optDouble("distance", 0.0);
            double durationSeconds = bestRoute.optDouble("duration", 0.0);

            JSONObject geometry = bestRoute.optJSONObject("geometry");
            if (geometry == null) return null;
            JSONArray coords = geometry.optJSONArray("coordinates");
            if (coords == null || coords.length() < 2) return null;

            List<GeoPoint> points = new ArrayList<>(coords.length());
            for (int i = 0; i < coords.length(); i++) {
                JSONArray pair = coords.getJSONArray(i);
                points.add(new GeoPoint(pair.getDouble(1), pair.getDouble(0)));
            }
            return new RawOsrmRoute(points, distanceMeters, durationSeconds);
        } catch (Exception ignored) {
            return null;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }
}
