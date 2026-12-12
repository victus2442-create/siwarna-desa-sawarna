package org.sosalerter.app;

import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import org.sosalerter.app.data.db.entity.Contact;
import org.sosalerter.app.data.repository.EmergencyRepository;
import org.sosalerter.app.service.EmergencyService;
import org.sosalerter.app.util.FirebaseHelper;
import org.sosalerter.app.widget.SiwarnaWidgetUpdater;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;

public class SetupActivity extends AppCompatActivity {

    private TextInputEditText etUserName, etUserPhone, etRt, etRw, etDesa, etAddress, etEmergencyContactPhone;
    private MaterialButton btnCompleteSetup;
    private SessionManager sessionManager;
    private EmergencyRepository repository;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_setup);

        sessionManager = new SessionManager(this);
        repository = new EmergencyRepository(this);

        // Bersihkan kontak '112' lama jika ada
        repository.deleteContactByPhone("112");

        // Bind views
        etUserName = findViewById(R.id.etUserName);
        etUserPhone = findViewById(R.id.etUserPhone);
        etRt = findViewById(R.id.etRt);
        etRw = findViewById(R.id.etRw);
        etDesa = findViewById(R.id.etDesa);
        etAddress = findViewById(R.id.etAddress);
        etEmergencyContactPhone = findViewById(R.id.etEmergencyContactPhone);
        btnCompleteSetup = findViewById(R.id.btnCompleteSetup);

        // Pre-fill existing data if any
        if (sessionManager.isSetupCompleted()) {
            etUserName.setText(sessionManager.getUserName());
            etUserPhone.setText(sessionManager.getUserPhone());
            etRt.setText(sessionManager.getUserRt());
            etRw.setText(sessionManager.getUserRw());
            etDesa.setText(sessionManager.getUserDesa());
            etAddress.setText(sessionManager.getUserAddress());
        }

        btnCompleteSetup.setOnClickListener(v -> completeSetup());
    }

    private void completeSetup() {
        String userName = etUserName.getText() != null ? etUserName.getText().toString().trim() : "";
        String userPhone = etUserPhone.getText() != null ? etUserPhone.getText().toString().trim() : "";
        String rt = FirebaseHelper.normalizeTwoDigitCode(etRt.getText() != null ? etRt.getText().toString().trim() : "01");
        String rw = FirebaseHelper.normalizeTwoDigitCode(etRw.getText() != null ? etRw.getText().toString().trim() : "05");
        String desa = etDesa.getText() != null ? etDesa.getText().toString().trim() : "";
        if (desa.isEmpty()) desa = "Sawarna";
        String address = etAddress.getText() != null ? etAddress.getText().toString().trim() : "";
        String emergencyPhone = etEmergencyContactPhone != null && etEmergencyContactPhone.getText() != null ? 
                etEmergencyContactPhone.getText().toString().trim() : "";

        if (userName.isEmpty()) {
            Toast.makeText(this, "Mohon masukkan nama lengkap Anda", Toast.LENGTH_SHORT).show();
            return;
        }
        if (address.isEmpty()) {
            Toast.makeText(this, "Mohon masukkan alamat rumah lengkap Anda", Toast.LENGTH_SHORT).show();
            return;
        }

        // Simpan data profil warga ke SessionManager
        sessionManager.saveUserName(userName);
        sessionManager.saveUserPhone(userPhone);
        sessionManager.saveUserRt(rt);
        sessionManager.saveUserRw(rw);
        sessionManager.saveUserDesa(desa);
        sessionManager.saveUserAddress(address);
        
        // Mode bawaan awal: Server Global aktif (Bebas Pulsa), SMS darurat bisa diaktifkan bebas di Pengaturan
        boolean wasAlreadyCompleted = sessionManager.isSetupCompleted();
        sessionManager.setFirebaseDataEnabled(true);
        if (!wasAlreadyCompleted) {
            sessionManager.setSmsBackupEnabled(false);
        }
        sessionManager.setSetupCompleted(true);
        sessionManager.setLoggedIn(true);

        // Jika warga mengisi nomor darurat keluarga/RT yang valid, simpan ke database
        if (!emergencyPhone.isEmpty() && !emergencyPhone.contains("112") && emergencyPhone.length() >= 5) {
            repository.insertContact(new Contact("Kontak Darurat Keluarga", emergencyPhone, 1));
        }

        SiwarnaWidgetUpdater.updateAllWidgets(this);
        try {
            Intent refreshIntent = new Intent(this, EmergencyService.class);
            refreshIntent.setAction("ACTION_REFRESH_MONITOR");
            ContextCompat.startForegroundService(this, refreshIntent);
        } catch (Exception e) {
            try {
                Intent refreshIntent = new Intent(this, EmergencyService.class);
                refreshIntent.setAction("ACTION_REFRESH_MONITOR");
                startService(refreshIntent);
            } catch (Exception ignored) {}
        }

        Toast.makeText(this, "Profil warga berhasil disimpan (RT " + rt + "/RW " + rw + ").", Toast.LENGTH_SHORT).show();

        if (!wasAlreadyCompleted) {
            // Setup awal selesai: buka MainActivity dan bersihkan riwayat onboarding
            Intent intent = new Intent(SetupActivity.this, MainActivity.class);
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(intent);
        }
        finish();
    }
}
