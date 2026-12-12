package org.sosalerter.app;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.location.Location;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;

import org.osmdroid.config.Configuration;
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase;
import org.osmdroid.tileprovider.tilesource.XYTileSource;
import org.osmdroid.util.BoundingBox;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.util.MapTileIndex;
import org.osmdroid.views.CustomZoomButtonsController;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.Marker;
import org.osmdroid.views.overlay.Polyline;
import org.osmdroid.views.overlay.ScaleBarOverlay;
import org.sosalerter.app.util.FirebaseHelper;
import org.sosalerter.app.util.HighPrecisionLocationHelper;
import org.sosalerter.app.util.RoadRouteHelper;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Peta Lokasi Darurat & Share-Lokasi Presisi Tinggi setara Share-Lokasi WhatsApp (±3–5 meter):
 * - Pin berlabel tegas langsung di atas peta ("POSISI ANDA" & "LOKASI SOS").
 * - Mempertajam titik satelit secara progresif (konvergensi multi-sampel GNSS <= 4.5 m) lalu mengunci statis
 *   agar akurasi tepat di atas atap rumah tanpa loncat-loncat terus-menerus.
 * - Menyinkronkan pembaruan presisi perangkat pengirim SOS dari server secara otomatis hingga terkunci tajam.
 */
public class EmergencyMapActivity extends AppCompatActivity {

    public static final String EXTRA_LAT = "EXTRA_LAT";
    public static final String EXTRA_LON = "EXTRA_LON";
    public static final String EXTRA_ACCURACY = "EXTRA_ACCURACY";
    public static final String EXTRA_TITLE = "EXTRA_TITLE";
    public static final String EXTRA_SUBTITLE = "EXTRA_SUBTITLE";
    public static final String EXTRA_IS_SELF_PREVIEW = "EXTRA_IS_SELF_PREVIEW";
    public static final String EXTRA_FIREBASE_KEY = "EXTRA_FIREBASE_KEY";

    private static final int REQ_GOOGLE_HIGH_ACCURACY = 108;

    public static final int LAYER_ROAD_ROUTE = 0;
    public static final int LAYER_HYBRID_SATELLITE = 1;
    public static final int LAYER_TOPO_CONTOUR = 2;

    // 1. Peta Rute Bersih Bergaya Ojek Online
    private static final OnlineTileSourceBase ROAD_ROUTE_SOURCE = new XYTileSource(
            "SiwarnaOjekRoad",
            0, 21, 256, ".png",
            new String[]{
                    "https://mt0.google.com/vt/lyrs=m&hl=id",
                    "https://mt1.google.com/vt/lyrs=m&hl=id",
                    "https://mt2.google.com/vt/lyrs=m&hl=id",
                    "https://mt3.google.com/vt/lyrs=m&hl=id"
            }
    ) {
        @Override
        public String getTileURLString(long pMapTileIndex) {
            return getBaseUrl()
                    + "&x=" + MapTileIndex.getX(pMapTileIndex)
                    + "&y=" + MapTileIndex.getY(pMapTileIndex)
                    + "&z=" + MapTileIndex.getZoom(pMapTileIndex);
        }
    };

    // 2. Satelit Hybrid (Atap rumah resolusi tinggi hingga Zoom 20 + label jalan lokal)
    private static final OnlineTileSourceBase HYBRID_SATELLITE_SOURCE = new XYTileSource(
            "SiwarnaHybridSat",
            0, 20, 256, ".jpg",
            new String[]{
                    "https://mt0.google.com/vt/lyrs=y&hl=id",
                    "https://mt1.google.com/vt/lyrs=y&hl=id",
                    "https://mt2.google.com/vt/lyrs=y&hl=id",
                    "https://mt3.google.com/vt/lyrs=y&hl=id"
            }
    ) {
        @Override
        public String getTileURLString(long pMapTileIndex) {
            return getBaseUrl()
                    + "&x=" + MapTileIndex.getX(pMapTileIndex)
                    + "&y=" + MapTileIndex.getY(pMapTileIndex)
                    + "&z=" + MapTileIndex.getZoom(pMapTileIndex);
        }
    };

    // 3. Peta Topografi Kontur (garis elevasi mdpl, bukit, lembah & sungai Desa Sawarna)
    private static final OnlineTileSourceBase TOPO_CONTOUR_SOURCE = new XYTileSource(
            "SiwarnaTopoContour",
            0, 17, 256, ".png",
            new String[]{
                    "https://a.tile.opentopomap.org/",
                    "https://b.tile.opentopomap.org/",
                    "https://c.tile.opentopomap.org/"
            }
    ) {
        @Override
        public String getTileURLString(long pMapTileIndex) {
            return getBaseUrl()
                    + MapTileIndex.getZoom(pMapTileIndex) + "/"
                    + MapTileIndex.getX(pMapTileIndex) + "/"
                    + MapTileIndex.getY(pMapTileIndex) + ".png";
        }
    };

    private static final class LabeledPinAsset {
        final Drawable drawable;
        final float anchorV;

        LabeledPinAsset(Drawable drawable, float anchorV) {
            this.drawable = drawable;
            this.anchorV = anchorV;
        }
    }

    private MapView mapView;
    private ScaleBarOverlay scaleBarOverlay;
    private MaterialButton btnLayerRoad, btnLayerHybrid, btnLayerTopo, btnRecenterMap;
    private View layoutOriginSection;
    private TextView tvRouteEtaSummary, tvOriginLabel, tvMapTargetTitle, tvMapTargetSubtitle, tvMapCoordsInfo;
    private SessionManager sessionManager;

    private LabeledPinAsset sosPinAsset;
    private LabeledPinAsset startPinAsset;
    private LabeledPinAsset selfPinAsset;

    private double targetLat;
    private double targetLon;
    private float targetAccuracy;
    private String targetTitle;
    private String targetSubtitle;
    private String targetFirebaseKey;
    private boolean isSelfPreview;
    private int activeLayerMode = LAYER_ROAD_ROUTE;

    private Location staticMyStartLocation;
    private RoadRouteHelper.RouteResult currentRouteResult;
    private boolean showingFullRouteOverview = true;
    private boolean initialSnapshotCaptured = false;
    private Runnable cancelPendingSnapshotTask;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private Runnable firebaseTargetSyncRunnable;
    private int firebaseTargetSyncAttempts = 0;
    private boolean targetFirebaseLocked = false;
    private int routeCalcGeneration = 0;

    public static void start(Context context, double lat, double lon, float accuracyMeters,
                             String title, String subtitle, boolean isSelfPreview) {
        start(context, lat, lon, accuracyMeters, title, subtitle, isSelfPreview, "");
    }

    public static void start(Context context, double lat, double lon, float accuracyMeters,
                             String title, String subtitle, boolean isSelfPreview, String firebaseKey) {
        Intent intent = new Intent(context, EmergencyMapActivity.class);
        intent.putExtra(EXTRA_LAT, lat);
        intent.putExtra(EXTRA_LON, lon);
        intent.putExtra(EXTRA_ACCURACY, accuracyMeters);
        intent.putExtra(EXTRA_TITLE, title);
        intent.putExtra(EXTRA_SUBTITLE, subtitle);
        intent.putExtra(EXTRA_IS_SELF_PREVIEW, isSelfPreview);
        intent.putExtra(EXTRA_FIREBASE_KEY, firebaseKey != null ? firebaseKey : "");
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
    }

    private boolean hasValidTargetCoordinate() {
        return !Double.isNaN(targetLat) && !Double.isNaN(targetLon)
                && (Math.abs(targetLat) > 0.0001 || Math.abs(targetLon) > 0.0001);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        File osmBase = new File(getCacheDir(), "osmdroid");
        File osmTiles = new File(osmBase, "tiles");
        //noinspection ResultOfMethodCallIgnored
        osmTiles.mkdirs();
        Configuration.getInstance().setOsmdroidBasePath(osmBase);
        Configuration.getInstance().setOsmdroidTileCache(osmTiles);
        Configuration.getInstance().setUserAgentValue(getPackageName() + "/SIWARNA-1.9.6");

        setContentView(R.layout.activity_emergency_map);
        sessionManager = new SessionManager(this);
        activeLayerMode = sessionManager.getPreferredMapLayer();

        Intent intent = getIntent();
        targetLat = intent.getDoubleExtra(EXTRA_LAT, 0.0);
        targetLon = intent.getDoubleExtra(EXTRA_LON, 0.0);
        targetAccuracy = intent.getFloatExtra(EXTRA_ACCURACY, 0f);
        targetTitle = intent.getStringExtra(EXTRA_TITLE);
        targetSubtitle = intent.getStringExtra(EXTRA_SUBTITLE);
        targetFirebaseKey = intent.getStringExtra(EXTRA_FIREBASE_KEY);
        isSelfPreview = intent.getBooleanExtra(EXTRA_IS_SELF_PREVIEW, false);

        if (targetTitle == null || targetTitle.trim().isEmpty()) {
            targetTitle = isSelfPreview ? "Lokasi Saya Saat Ini" : "Titik Perangkat SOS";
        }
        if (targetSubtitle == null || targetSubtitle.trim().isEmpty()) {
            targetSubtitle = "Desa Sawarna";
        }
        if (targetFirebaseKey == null) {
            targetFirebaseKey = "";
        }

        sosPinAsset = createLabeledMapPin("LOKASI SOS", 0xFFDC2626);
        startPinAsset = createLabeledMapPin("POSISI ANDA", 0xFF059669);
        selfPinAsset = createLabeledMapPin("LOKASI SAYA", 0xFFDC2626);

        MaterialToolbar toolbar = findViewById(R.id.toolbarMap);
        if (toolbar != null) {
            toolbar.setTitle(isSelfPreview ? "Share Lokasi Saya" : "Jalur ke Lokasi SOS");
            toolbar.setSubtitle(isSelfPreview
                    ? "Titik Lokasi Presisi Tinggi"
                    : "Panduan Menuju Perangkat SOS");
            toolbar.setNavigationOnClickListener(v -> finish());
        }

        mapView = findViewById(R.id.osmMapView);
        btnLayerRoad = findViewById(R.id.btnLayerRoad);
        btnLayerHybrid = findViewById(R.id.btnLayerHybrid);
        btnLayerTopo = findViewById(R.id.btnLayerTopo);
        btnRecenterMap = findViewById(R.id.btnRecenterMap);
        layoutOriginSection = findViewById(R.id.layoutOriginSection);
        tvRouteEtaSummary = findViewById(R.id.tvRouteEtaSummary);
        tvOriginLabel = findViewById(R.id.tvOriginLabel);
        tvMapTargetTitle = findViewById(R.id.tvMapTargetTitle);
        tvMapTargetSubtitle = findViewById(R.id.tvMapTargetSubtitle);
        tvMapCoordsInfo = findViewById(R.id.tvMapCoordsInfo);
        MaterialButton btnShareLocation = findViewById(R.id.btnShareLocation);
        MaterialButton btnGoogleRoute = findViewById(R.id.btnGoogleMapsRoute);

        tvMapTargetTitle.setText(targetTitle);
        tvMapTargetSubtitle.setText(targetSubtitle);

        if (layoutOriginSection != null) {
            layoutOriginSection.setVisibility(isSelfPreview ? View.GONE : View.VISIBLE);
        }

        setupMap();

        if (btnLayerRoad != null) {
            btnLayerRoad.setOnClickListener(v -> applyMapLayer(LAYER_ROAD_ROUTE, true));
        }
        if (btnLayerHybrid != null) {
            btnLayerHybrid.setOnClickListener(v -> applyMapLayer(LAYER_HYBRID_SATELLITE, true));
        }
        if (btnLayerTopo != null) {
            btnLayerTopo.setOnClickListener(v -> applyMapLayer(LAYER_TOPO_CONTOUR, true));
        }

        if (tvMapCoordsInfo != null) {
            tvMapCoordsInfo.setOnClickListener(v -> copyCoordinatesToClipboard());
        }

        if (btnRecenterMap != null) {
            if (isSelfPreview) {
                btnRecenterMap.setText("Perbarui Titik");
                btnRecenterMap.setOnClickListener(v -> requestManualResnapshotSelf());
            } else {
                btnRecenterMap.setText("Fokus Titik SOS");
                btnRecenterMap.setOnClickListener(v -> toggleSosFocusOrFullRoute());
            }
        }

        if (btnShareLocation != null) {
            btnShareLocation.setText(isSelfPreview ? "Share Lokasi Saya" : "Share Lokasi SOS");
            btnShareLocation.setOnClickListener(v -> {
                if (!hasValidTargetCoordinate()) {
                    Toast.makeText(this, "Sedang mengunci titik satelit GPS presisi, mohon tunggu sebentar...", Toast.LENGTH_SHORT).show();
                    return;
                }
                HighPrecisionLocationHelper.shareStaticLocationLink(
                        this, targetLat, targetLon, targetAccuracy, targetTitle, targetSubtitle);
            });
        }

        if (btnGoogleRoute != null) {
            if (isSelfPreview) {
                btnGoogleRoute.setText("Buka Navigasi");
            } else {
                btnGoogleRoute.setText("Mulai Navigasi");
                btnGoogleRoute.setBackgroundTintList(ColorStateList.valueOf(0xFF059669));
            }
            btnGoogleRoute.setOnClickListener(v -> {
                if (!hasValidTargetCoordinate()) {
                    Toast.makeText(this, "Sedang mengunci titik satelit GPS presisi, mohon tunggu sebentar...", Toast.LENGTH_SHORT).show();
                    return;
                }
                HighPrecisionLocationHelper.openGoogleMapsDirections(
                        this, targetLat, targetLon, targetTitle);
            });
        }

        // Pastikan Akurasi Lokasi Google (GNSS + Wi-Fi Scanning) menyala penuh seperti WhatsApp
        if (HighPrecisionLocationHelper.hasLocationPermission(this)) {
            HighPrecisionLocationHelper.promptHighAccuracyLocationSettings(this, REQ_GOOGLE_HIGH_ACCURACY);
        }

        captureInitialStaticLocationOnce();
    }

    private LabeledPinAsset createLabeledMapPin(String label, int mainColor) {
        float d = getResources().getDisplayMetrics().density;

        Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        textPaint.setColor(0xFFFFFFFF);
        textPaint.setTextSize(11.5f * d);
        textPaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));

        float textWidth = textPaint.measureText(label);
        float padH = 11f * d;
        float pillW = textWidth + padH * 2f;
        float pillH = 24f * d;
        float pointerH = 6.5f * d;
        float gapToDot = 2f * d;
        float dotOuterR = 7.5f * d;
        float shadowMargin = 4f * d;

        int bmpW = Math.max(1, (int) Math.ceil(pillW + shadowMargin * 2f));
        float dotCenterY = shadowMargin + pillH + pointerH + gapToDot + dotOuterR;
        int bmpH = Math.max(1, (int) Math.ceil(dotCenterY + dotOuterR + shadowMargin));

        Bitmap bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        float cx = bmpW * 0.5f;

        RectF pillRect = new RectF(
                cx - pillW * 0.5f,
                shadowMargin,
                cx + pillW * 0.5f,
                shadowMargin + pillH
        );

        Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        shadowPaint.setColor(0x38000000);
        RectF shadowRect = new RectF(pillRect);
        shadowRect.offset(0f, 2f * d);
        canvas.drawRoundRect(shadowRect, pillH * 0.5f, pillH * 0.5f, shadowPaint);

        Paint whitePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        whitePaint.setColor(0xFFFFFFFF);
        Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        fillPaint.setColor(mainColor);

        RectF borderRect = new RectF(pillRect);
        borderRect.inset(-1.8f * d, -1.8f * d);
        canvas.drawRoundRect(borderRect, borderRect.height() * 0.5f, borderRect.height() * 0.5f, whitePaint);

        Path outerTri = new Path();
        outerTri.moveTo(cx - 6.5f * d, pillRect.bottom - 1f * d);
        outerTri.lineTo(cx + 6.5f * d, pillRect.bottom - 1f * d);
        outerTri.lineTo(cx, pillRect.bottom + pointerH + 1.5f * d);
        outerTri.close();
        canvas.drawPath(outerTri, whitePaint);

        canvas.drawRoundRect(pillRect, pillH * 0.5f, pillH * 0.5f, fillPaint);

        Path innerTri = new Path();
        innerTri.moveTo(cx - 4.8f * d, pillRect.bottom - 1.5f * d);
        innerTri.lineTo(cx + 4.8f * d, pillRect.bottom - 1.5f * d);
        innerTri.lineTo(cx, pillRect.bottom + pointerH - 0.5f * d);
        innerTri.close();
        canvas.drawPath(innerTri, fillPaint);

        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float textY = pillRect.centerY() - (fm.ascent + fm.descent) * 0.5f;
        canvas.drawText(label, cx - textWidth * 0.5f, textY, textPaint);

        canvas.drawCircle(cx, dotCenterY + 1.2f * d, dotOuterR, shadowPaint);
        canvas.drawCircle(cx, dotCenterY, dotOuterR, whitePaint);
        canvas.drawCircle(cx, dotCenterY, dotOuterR - 2.4f * d, fillPaint);
        canvas.drawCircle(cx, dotCenterY, 2.2f * d, whitePaint);

        float anchorV = dotCenterY / (float) bmpH;
        return new LabeledPinAsset(new BitmapDrawable(getResources(), bmp), anchorV);
    }

    private void captureInitialStaticLocationOnce() {
        if (initialSnapshotCaptured) return;
        initialSnapshotCaptured = true;

        if (isSelfPreview) {
            startSelfProgressiveConvergence(false);
            return;
        }

        // Mode menuju lokasi SOS warga:
        // 1. Jika target SOS masih dalam proses konvergensi GPS di HP pengirim, pantau pembaruan presisinya dari Firebase!
        if (!targetFirebaseKey.isEmpty() && (!hasValidTargetCoordinate() || targetAccuracy == 0f || targetAccuracy > 6.0f)) {
            startTargetFirebaseConvergenceWatcher();
        }

        // 2. Kunci posisi awal penolong dengan konvergensi multi-satelit (<= 4.5 m) lalu hitung jalur jalan
        if (tvRouteEtaSummary != null) {
            tvRouteEtaSummary.setText(hasValidTargetCoordinate()
                    ? "Menentukan rute presisi ke titik SOS..."
                    : "Mengunci titik satelit perangkat SOS...");
        }
        if (tvOriginLabel != null) {
            tvOriginLabel.setText("Mempertajam posisi GPS Anda...");
        }

        if (!HighPrecisionLocationHelper.hasLocationPermission(this)) {
            if (tvRouteEtaSummary != null) {
                tvRouteEtaSummary.setText(hasValidTargetCoordinate() ? "Titik Lokasi SOS Warga" : "Menunggu koordinat SOS...");
            }
            if (tvOriginLabel != null) {
                tvOriginLabel.setText("Izin lokasi belum aktif");
            }
            redrawOverlays();
            if (hasValidTargetCoordinate()) {
                centerOnSingleTargetWithCardOffset(false);
            }
            return;
        }

        cancelPendingSnapshotTask = HighPrecisionLocationHelper.requestConvergedStaticLocation(
                this,
                11_500L,
                (loc, isFinalLocked, sats) -> {
                    if (isFinishing() || isDestroyed()) return;
                    boolean firstFix = (staticMyStartLocation == null);
                    staticMyStartLocation = loc;
                    int accM = loc.hasAccuracy() ? Math.max(2, Math.round(loc.getAccuracy())) : 10;
                    if (tvOriginLabel != null) {
                        tvOriginLabel.setText(isFinalLocked
                                ? ("Posisi Anda Terkunci (±" + accM + " m)")
                                : ("Mempertajam posisi Anda (±" + accM + " m)..."));
                    }
                    redrawOverlays();
                    if (firstFix || isFinalLocked) {
                        recalculateRoadRouteIfReady();
                    }
                }
        );
    }

    private void startSelfProgressiveConvergence(boolean isManualRefresh) {
        if (!HighPrecisionLocationHelper.hasLocationPermission(this)) {
            Toast.makeText(this, "Aktifkan izin lokasi tepat terlebih dahulu.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (cancelPendingSnapshotTask != null) {
            cancelPendingSnapshotTask.run();
            cancelPendingSnapshotTask = null;
        }

        // Bila sudah sangat tajam (<= 4.5m) dan bukan klik "Perbarui Titik" manual, langsung tampilkan
        if (!isManualRefresh && hasValidTargetCoordinate() && targetAccuracy > 0f && targetAccuracy <= 4.5f) {
            if (tvRouteEtaSummary != null) {
                tvRouteEtaSummary.setText("Lokasi Presisi Terkunci (±" + Math.max(2, Math.round(targetAccuracy)) + " m)");
            }
            redrawOverlays();
            centerOnSingleTargetWithCardOffset(false);
            return;
        }

        if (tvRouteEtaSummary != null) {
            tvRouteEtaSummary.setText("Mengunci satelit presisi tinggi...");
        }

        final boolean[] centeredAtLeastOnce = new boolean[]{hasValidTargetCoordinate()};
        if (centeredAtLeastOnce[0]) {
            redrawOverlays();
            centerOnSingleTargetWithCardOffset(false);
        }

        cancelPendingSnapshotTask = HighPrecisionLocationHelper.requestConvergedStaticLocation(
                this,
                12_500L,
                (loc, isFinalLocked, sats) -> {
                    if (isFinishing() || isDestroyed()) return;
                    targetLat = loc.getLatitude();
                    targetLon = loc.getLongitude();
                    targetAccuracy = loc.hasAccuracy() ? loc.getAccuracy() : 0f;
                    int accM = targetAccuracy > 0f ? Math.max(2, Math.round(targetAccuracy)) : 8;
                    if (tvRouteEtaSummary != null) {
                        if (isFinalLocked) {
                            tvRouteEtaSummary.setText("Lokasi Presisi Terkunci (±" + accM + " m)");
                        } else {
                            String satPart = sats > 0 ? (" • " + sats + " satelit") : "";
                            tvRouteEtaSummary.setText("Mempertajam titik... (±" + accM + " m" + satPart + ")");
                        }
                    }
                    redrawOverlays();
                    centerOnSingleTargetWithCardOffset(centeredAtLeastOnce[0]);
                    centeredAtLeastOnce[0] = true;
                }
        );
    }

    private void startTargetFirebaseConvergenceWatcher() {
        stopTargetFirebaseConvergenceWatcher();
        firebaseTargetSyncAttempts = 0;
        firebaseTargetSyncRunnable = new Runnable() {
            @Override
            public void run() {
                if (isFinishing() || isDestroyed() || targetFirebaseLocked || targetFirebaseKey.isEmpty()) {
                    return;
                }
                if (firebaseTargetSyncAttempts >= 18) {
                    return;
                }
                firebaseTargetSyncAttempts++;

                FirebaseHelper.fetchEmergencyByKey(targetFirebaseKey, item -> {
                    if (isFinishing() || isDestroyed() || item == null) return;
                    double remoteLat = item.optDouble("latitude", 0.0);
                    double remoteLon = item.optDouble("longitude", 0.0);
                    float remoteAcc = (float) item.optDouble("accuracy", 0.0);
                    boolean remoteLocked = item.optBoolean("gpsLocked", false)
                            || (remoteAcc > 0f && remoteAcc <= 5.2f)
                            || "selesai".equalsIgnoreCase(item.optString("status", ""));

                    if (Math.abs(remoteLat) > 0.0001 || Math.abs(remoteLon) > 0.0001) {
                        boolean wasEmpty = !hasValidTargetCoordinate();
                        boolean moved = wasEmpty
                                || Math.abs(remoteLat - targetLat) > 0.000008
                                || Math.abs(remoteLon - targetLon) > 0.000008;
                        boolean accImproved = remoteAcc > 0f && (targetAccuracy <= 0f || remoteAcc + 0.5f < targetAccuracy);

                        if (moved || accImproved) {
                            targetLat = remoteLat;
                            targetLon = remoteLon;
                            if (remoteAcc > 0f && remoteAcc < 900f) {
                                targetAccuracy = remoteAcc;
                            }
                            redrawOverlays();
                            if (staticMyStartLocation != null) {
                                recalculateRoadRouteIfReady();
                            } else if (wasEmpty) {
                                centerOnSingleTargetWithCardOffset(true);
                            }
                        }

                        if (remoteLocked) {
                            targetFirebaseLocked = true;
                            return;
                        }
                    }

                    if (!targetFirebaseLocked && firebaseTargetSyncRunnable != null && firebaseTargetSyncAttempts < 18) {
                        mainHandler.postDelayed(firebaseTargetSyncRunnable, 1800L);
                    }
                });
            }
        };
        mainHandler.postDelayed(firebaseTargetSyncRunnable, 900L);
    }

    private void stopTargetFirebaseConvergenceWatcher() {
        if (firebaseTargetSyncRunnable != null) {
            mainHandler.removeCallbacks(firebaseTargetSyncRunnable);
            firebaseTargetSyncRunnable = null;
        }
    }

    private void recalculateRoadRouteIfReady() {
        if (isSelfPreview || staticMyStartLocation == null || !hasValidTargetCoordinate()) {
            return;
        }
        final int myGen = ++routeCalcGeneration;
        RoadRouteHelper.fetchRoute(
                staticMyStartLocation.getLatitude(),
                staticMyStartLocation.getLongitude(),
                targetLat,
                targetLon,
                route -> {
                    if (isFinishing() || isDestroyed() || myGen != routeCalcGeneration) return;
                    currentRouteResult = route;
                    if (tvRouteEtaSummary != null) {
                        String baseSummary = route.formatHeaderSummary();
                        if (targetAccuracy > 0f && targetAccuracy < 200f) {
                            baseSummary += " • GPS SOS ±" + Math.max(2, Math.round(targetAccuracy)) + " m";
                        }
                        tvRouteEtaSummary.setText(baseSummary);
                    }
                    redrawOverlays();
                    showingFullRouteOverview = true;
                    updateFocusToggleButtonText();
                    fitCameraToFullRoute(true);
                }
        );
    }

    private void centerOnSingleTargetWithCardOffset(boolean animate) {
        if (mapView == null || !hasValidTargetCoordinate()) return;
        double idealZoom = (activeLayerMode == LAYER_TOPO_CONTOUR) ? 17.5 : 19.0;
        GeoPoint visualCenter = new GeoPoint(targetLat - 0.00018, targetLon);
        if (animate) {
            mapView.getController().animateTo(visualCenter, idealZoom, 380L);
        } else {
            mapView.getController().setZoom(idealZoom);
            mapView.getController().setCenter(visualCenter);
        }
    }

    private void requestManualResnapshotSelf() {
        HighPrecisionLocationHelper.promptHighAccuracyLocationSettings(this, REQ_GOOGLE_HIGH_ACCURACY);
        Toast.makeText(this, "Mempertajam titik satelit GPS...", Toast.LENGTH_SHORT).show();
        startSelfProgressiveConvergence(true);
    }

    private void toggleSosFocusOrFullRoute() {
        if (mapView == null || !hasValidTargetCoordinate()) return;
        if (showingFullRouteOverview || staticMyStartLocation == null) {
            showingFullRouteOverview = false;
            centerOnSingleTargetWithCardOffset(true);
        } else {
            showingFullRouteOverview = true;
            fitCameraToFullRoute(true);
        }
        updateFocusToggleButtonText();
    }

    private void updateFocusToggleButtonText() {
        if (btnRecenterMap == null || isSelfPreview) return;
        if (staticMyStartLocation == null) {
            btnRecenterMap.setText("Pusatkan Titik SOS");
        } else {
            btnRecenterMap.setText(showingFullRouteOverview ? "Fokus Titik SOS" : "Lihat Seluruh Rute");
        }
    }

    private void fitCameraToFullRoute(boolean animate) {
        if (mapView == null || staticMyStartLocation == null || !hasValidTargetCoordinate()) return;
        final List<GeoPoint> allPts = new ArrayList<>();
        allPts.add(new GeoPoint(staticMyStartLocation.getLatitude(), staticMyStartLocation.getLongitude()));
        allPts.add(new GeoPoint(targetLat, targetLon));
        if (currentRouteResult != null && currentRouteResult.pathPoints != null) {
            allPts.addAll(currentRouteResult.pathPoints);
        }

        mapView.post(() -> {
            if (isFinishing() || isDestroyed() || mapView == null) return;
            try {
                BoundingBox rawBox = BoundingBox.fromGeoPoints(allPts);
                double latSpan = Math.max(0.00050, rawBox.getLatitudeSpan());
                double lonSpan = Math.max(0.00050, rawBox.getLongitudeSpan());

                BoundingBox paddedBox = new BoundingBox(
                        rawBox.getLatNorth() + latSpan * 0.24,
                        rawBox.getLonEast() + lonSpan * 0.22,
                        rawBox.getLatSouth() - latSpan * 0.52,
                        rawBox.getLonWest() - lonSpan * 0.22
                );
                int padPx = (int) (44f * getResources().getDisplayMetrics().density);
                mapView.zoomToBoundingBox(paddedBox, animate, padPx);
            } catch (Exception ignored) {
                centerOnSingleTargetWithCardOffset(animate);
            }
        });
    }

    private void copyCoordinatesToClipboard() {
        if (!hasValidTargetCoordinate()) {
            Toast.makeText(this, "Menunggu kunci koordinat satelit...", Toast.LENGTH_SHORT).show();
            return;
        }
        String rawCoords = String.format(Locale.US, "%.7f, %.7f", targetLat, targetLon);
        ClipboardManager cb = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cb != null) {
            cb.setPrimaryClip(ClipData.newPlainText("Koordinat SIWARNA", rawCoords));
            Toast.makeText(this, "Koordinat presisi disalin: " + rawCoords, Toast.LENGTH_SHORT).show();
        }
    }

    private void setupMap() {
        if (mapView == null) return;
        mapView.getZoomController().setVisibility(CustomZoomButtonsController.Visibility.NEVER);
        mapView.setMultiTouchControls(true);
        mapView.setTilesScaledToDpi(true);
        mapView.setMaxZoomLevel(21.0);
        mapView.setMinZoomLevel(4.0);

        float density = getResources().getDisplayMetrics().density;
        scaleBarOverlay = new ScaleBarOverlay(mapView);
        scaleBarOverlay.setCentred(false);
        scaleBarOverlay.setUnitsOfMeasure(ScaleBarOverlay.UnitsOfMeasure.metric);
        scaleBarOverlay.setScaleBarOffset((int) (16 * density), (int) (64 * density));

        applyMapLayer(activeLayerMode, false);
        if (hasValidTargetCoordinate()) {
            centerOnSingleTargetWithCardOffset(false);
        } else {
            // Default tampilan awal peta Indonesia/Jawa Barat sambil menunggu satelit mengunci < 1 detik
            mapView.getController().setZoom(15.5);
            mapView.getController().setCenter(new GeoPoint(-6.9785, 106.3085));
        }
        redrawOverlays();
    }

    private void applyMapLayer(int layerMode, boolean persistChoice) {
        activeLayerMode = Math.max(0, Math.min(2, layerMode));
        if (persistChoice && sessionManager != null) {
            sessionManager.setPreferredMapLayer(activeLayerMode);
        }
        if (mapView != null) {
            OnlineTileSourceBase chosen;
            if (activeLayerMode == LAYER_HYBRID_SATELLITE) {
                chosen = HYBRID_SATELLITE_SOURCE;
            } else if (activeLayerMode == LAYER_TOPO_CONTOUR) {
                chosen = TOPO_CONTOUR_SOURCE;
                if (mapView.getZoomLevelDouble() > 18.5) {
                    mapView.getController().setZoom(17.5);
                }
            } else {
                chosen = ROAD_ROUTE_SOURCE;
            }
            mapView.setTileSource(chosen);
            mapView.invalidate();
        }
        updateLayerToggleButtonsUi();
    }

    private void updateLayerToggleButtonsUi() {
        if (btnLayerRoad == null || btnLayerHybrid == null || btnLayerTopo == null) return;
        int primaryContainer = MaterialColors.getColor(
                btnLayerRoad, com.google.android.material.R.attr.colorPrimaryContainer,
                ContextCompat.getColor(this, R.color.m3_primary_container));
        int onPrimaryContainer = MaterialColors.getColor(
                btnLayerRoad, com.google.android.material.R.attr.colorOnPrimaryContainer,
                ContextCompat.getColor(this, R.color.m3_on_primary_container));
        int onSurfaceVariant = MaterialColors.getColor(
                btnLayerRoad, com.google.android.material.R.attr.colorOnSurfaceVariant,
                ContextCompat.getColor(this, R.color.m3_on_surface_variant));

        styleLayerButton(btnLayerRoad, activeLayerMode == LAYER_ROAD_ROUTE,
                primaryContainer, onPrimaryContainer, onSurfaceVariant);
        styleLayerButton(btnLayerHybrid, activeLayerMode == LAYER_HYBRID_SATELLITE,
                primaryContainer, onPrimaryContainer, onSurfaceVariant);
        styleLayerButton(btnLayerTopo, activeLayerMode == LAYER_TOPO_CONTOUR,
                primaryContainer, onPrimaryContainer, onSurfaceVariant);
    }

    private void styleLayerButton(MaterialButton btn, boolean selected,
                                  int activeBg, int activeFg, int idleFg) {
        if (btn == null) return;
        if (selected) {
            btn.setBackgroundTintList(ColorStateList.valueOf(activeBg));
            btn.setTextColor(activeFg);
        } else {
            btn.setBackgroundTintList(ColorStateList.valueOf(0x00000000));
            btn.setTextColor(idleFg);
        }
    }

    private void redrawOverlays() {
        if (mapView == null) return;
        mapView.getOverlays().clear();

        boolean hasTarget = hasValidTargetCoordinate();

        // 1. Garis Rute Bersih dari POSISI ANDA ke LOKASI SOS
        if (!isSelfPreview && staticMyStartLocation != null) {
            GeoPoint myStartPoint = new GeoPoint(
                    staticMyStartLocation.getLatitude(),
                    staticMyStartLocation.getLongitude());

            if (hasTarget && currentRouteResult != null
                    && currentRouteResult.routeType != RoadRouteHelper.ROUTE_AT_SPOT
                    && currentRouteResult.pathPoints != null
                    && currentRouteResult.pathPoints.size() >= 2) {

                List<GeoPoint> pts = currentRouteResult.pathPoints;
                boolean isNearbyWalk = (currentRouteResult.routeType == RoadRouteHelper.ROUTE_NEARBY_DIRECT);

                Polyline routeBorder = new Polyline(mapView);
                routeBorder.setPoints(pts);
                Paint borderPaint = routeBorder.getOutlinePaint();
                borderPaint.setColor(0xFF064E3B);
                borderPaint.setStrokeWidth(isNearbyWalk ? 12.5f : 14.5f);
                borderPaint.setStrokeCap(Paint.Cap.ROUND);
                borderPaint.setStrokeJoin(Paint.Join.ROUND);
                borderPaint.setAntiAlias(true);
                if (isNearbyWalk) {
                    borderPaint.setPathEffect(new DashPathEffect(new float[]{22f, 14f}, 0f));
                }
                mapView.getOverlays().add(routeBorder);

                Polyline routeInner = new Polyline(mapView);
                routeInner.setPoints(pts);
                Paint innerPaint = routeInner.getOutlinePaint();
                innerPaint.setColor(0xFF10B981);
                innerPaint.setStrokeWidth(isNearbyWalk ? 7.5f : 9f);
                innerPaint.setStrokeCap(Paint.Cap.ROUND);
                innerPaint.setStrokeJoin(Paint.Join.ROUND);
                innerPaint.setAntiAlias(true);
                if (isNearbyWalk) {
                    innerPaint.setPathEffect(new DashPathEffect(new float[]{22f, 14f}, 0f));
                }
                mapView.getOverlays().add(routeInner);
            }

            Marker startMarker = new Marker(mapView);
            startMarker.setPosition(myStartPoint);
            if (startPinAsset != null) {
                startMarker.setIcon(startPinAsset.drawable);
                startMarker.setAnchor(Marker.ANCHOR_CENTER, startPinAsset.anchorV);
            } else {
                startMarker.setIcon(ContextCompat.getDrawable(this, R.drawable.ic_map_pin_start));
                startMarker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER);
            }
            startMarker.setTitle("Posisi Anda Saat Ini");
            mapView.getOverlays().add(startMarker);
        }

        // 2. Penanda LOKASI SOS / LOKASI SAYA dengan kapsul label tegas
        if (hasTarget) {
            GeoPoint targetPoint = new GeoPoint(targetLat, targetLon);
            Marker targetMarker = new Marker(mapView);
            targetMarker.setPosition(targetPoint);
            LabeledPinAsset activeTargetPin = isSelfPreview ? selfPinAsset : sosPinAsset;
            if (activeTargetPin != null) {
                targetMarker.setIcon(activeTargetPin.drawable);
                targetMarker.setAnchor(Marker.ANCHOR_CENTER, activeTargetPin.anchorV);
            } else {
                targetMarker.setIcon(ContextCompat.getDrawable(this, R.drawable.ic_map_pin_sos));
                targetMarker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM);
            }
            targetMarker.setTitle(targetTitle);
            targetMarker.setSubDescription(targetSubtitle);
            mapView.getOverlays().add(targetMarker);
        }

        if (scaleBarOverlay != null) {
            mapView.getOverlays().add(scaleBarOverlay);
        }

        updateCoordinateInfoText();
        mapView.invalidate();
    }

    private void updateCoordinateInfoText() {
        if (tvMapCoordsInfo == null) return;
        if (!hasValidTargetCoordinate()) {
            tvMapCoordsInfo.setText("Mengunci sinyal satelit GPS presisi...");
            return;
        }
        String accBadge = (targetAccuracy > 0f && targetAccuracy < 500f)
                ? (" (±" + Math.max(2, Math.round(targetAccuracy)) + " m)")
                : "";
        tvMapCoordsInfo.setText(String.format(Locale.US, "%.7f, %.7f%s • Salin", targetLat, targetLon, accBadge));
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_GOOGLE_HIGH_ACCURACY && resultCode == RESULT_OK) {
            initialSnapshotCaptured = false;
            captureInitialStaticLocationOnce();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (mapView != null) {
            mapView.onResume();
        }
    }

    @Override
    protected void onPause() {
        if (mapView != null) {
            mapView.onPause();
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        stopTargetFirebaseConvergenceWatcher();
        if (cancelPendingSnapshotTask != null) {
            cancelPendingSnapshotTask.run();
            cancelPendingSnapshotTask = null;
        }
        super.onDestroy();
    }
}
