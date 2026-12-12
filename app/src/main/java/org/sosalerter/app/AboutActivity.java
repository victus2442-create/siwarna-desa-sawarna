package org.sosalerter.app;

import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.animation.Animation;
import android.view.animation.AnimationUtils;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

public class AboutActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_about);

        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setDisplayShowHomeEnabled(true);
        }
        toolbar.setNavigationOnClickListener(v -> finish());

        setupAppInfo();
        setupClickListeners();
        runStaggeredEntranceAnimation();
    }

    private void setupAppInfo() {
        try {
            PackageInfo packageInfo = getPackageManager().getPackageInfo(getPackageName(), 0);
            String versionName = packageInfo.versionName;
            long versionCode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    ? packageInfo.getLongVersionCode()
                    : packageInfo.versionCode;

            TextView tvVersion = findViewById(R.id.tv_app_version);
            TextView tvBuild = findViewById(R.id.tv_app_build);

            if (tvVersion != null) {
                tvVersion.setText(versionName);
            }
            if (tvBuild != null) {
                tvBuild.setText(String.valueOf(versionCode));
            }
        } catch (PackageManager.NameNotFoundException ignored) {}
    }

    private void setupClickListeners() {
        View rowPrivacy = findViewById(R.id.row_legal_privacy);
        if (rowPrivacy != null) {
            rowPrivacy.setOnClickListener(v -> showPrivacyDialog());
        }

        View rowLicense = findViewById(R.id.row_legal_license);
        if (rowLicense != null) {
            rowLicense.setOnClickListener(v -> showLicenseDialog());
        }

        View rowThirdParty = findViewById(R.id.row_legal_third_party);
        if (rowThirdParty != null) {
            rowThirdParty.setOnClickListener(v -> showThirdPartyLicensesDialog());
        }
    }

    private void runStaggeredEntranceAnimation() {
        final View[] cards = new View[] {
                findViewById(R.id.card_about_app),
                findViewById(R.id.card_guide),
                findViewById(R.id.card_app_info),
                findViewById(R.id.card_legal)
        };

        Handler handler = new Handler(Looper.getMainLooper());
        for (int i = 0; i < cards.length; i++) {
            final View card = cards[i];
            if (card != null) {
                card.setVisibility(View.INVISIBLE);
                final int delay = i * 55;
                handler.postDelayed(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        card.setVisibility(View.VISIBLE);
                        Animation anim = AnimationUtils.loadAnimation(AboutActivity.this, R.anim.slide_up_fade);
                        card.startAnimation(anim);
                    }
                }, delay);
            }
        }
    }

    private void openUrl(String url) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, "Tidak dapat membuka tautan", Toast.LENGTH_SHORT).show();
        }
    }

    private void showPrivacyDialog() {
        if (isFinishing() || isDestroyed()) return;
        new MaterialAlertDialogBuilder(this)
                .setTitle("Kebijakan Privasi Warga")
                .setMessage("SIWARNA dirancang untuk membantu keselamatan warga Desa Sawarna dengan menjaga privasi penggunaan:\n\n" +
                        "1. Data Profil & Kontak: Nama, alamat, RT/RW, dan kontak keluarga disimpan di perangkat dan hanya dibagikan saat Anda mengirim sinyal darurat.\n\n" +
                        "2. Lokasi GPS: Koordinat lokasi hanya dikirim ketika mode darurat aktif agar tetangga dan keluarga dapat menemukan posisi Anda.\n\n" +
                        "3. Fokus Sinyal Ringan: Aplikasi tidak merekam suara maupun mengambil foto dari kamera Anda.\n\n" +
                        "4. Tanpa Iklan: Aplikasi tidak memuat iklan maupun pelacak komersial.")
                .setPositiveButton("Tutup", null)
                .show();
    }

    private void showLicenseDialog() {
        if (isFinishing() || isDestroyed()) return;
        new MaterialAlertDialogBuilder(this)
                .setTitle("Lisensi GPL-3.0")
                .setMessage("SIWARNA menggunakan basis perangkat lunak sumber terbuka berlisensi GNU General Public License v3.0.\n\n" +
                        "Aplikasi ini didistribusikan untuk membantu keselamatan masyarakat Desa Sawarna tanpa biaya langganan.")
                .setPositiveButton("Lihat Lisensi",
                        (dialog, which) -> openUrl("https://www.gnu.org/licenses/gpl-3.0.html"))
                .setNegativeButton("Tutup", null)
                .show();
    }

    private void showThirdPartyLicensesDialog() {
        if (isFinishing() || isDestroyed()) return;
        new MaterialAlertDialogBuilder(this)
                .setTitle("Pustaka Pihak Ketiga")
                .setMessage("Aplikasi ini memanfaatkan pustaka sumber terbuka berikut:\n\n" +
                        "1. AndroidX & Material Components (Apache License 2.0)\n" +
                        "2. Room Persistence Library (Apache License 2.0)\n" +
                        "3. osmdroid Map Engine (Apache License 2.0) — Citra Satelit Hybrid, Esri Imagery & OpenTopoMap")
                .setPositiveButton("Tutup", null)
                .show();
    }
}
