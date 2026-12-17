'use strict';

/**
 * SIWARNA Official Web Portal Controller
 * - 100% bebas DOM XSS sink (tanpa innerHTML / outerHTML / eval), patuh penuh Trusted Types & CSP ketat.
 * - Simulasi 1:1 sesuai activity_main.xml, activity_about.xml, activity_emergency_map.xml, dan item_history.xml.
 * - Setiap elemen yang diklik warga di dalam HP langsung menampilkan penjelasan fungsinya pada panel Info Fitur.
 */
(function () {
  var THEME_STORAGE_KEY = 'color-scheme';
  var HOLD_DURATION_MS = 1200;
  var RING_CIRCUMFERENCE = 427;

  // Peta penjelasan resmi tiap fitur (muncul otomatis saat warga mengklik fitur di dalam HP)
  var FEATURE_GUIDES = {
    sosTab: {
      screen: 'Layar: SOS (Beranda)',
      title: 'Halaman Utama Tombol Darurat (SOS)',
      body: 'Halaman pertama yang muncul saat aplikasi dibuka. Warga memilih kategori kejadian di bagian atas, lalu menekan dan menahan tombol merah SOS untuk mengirim sinyal pertolongan.',
      tip: 'Di aplikasi asli, warga cukup menekan tombol merah 1,2 detik atau memakai Widget di layar depan HP.'
    },
    historyTab: {
      screen: 'Layar: Linimasa',
      title: 'Tab Linimasa Darurat Warga',
      body: 'Menampilkan daftar laporan darurat yang sedang aktif maupun yang sudah selesai di RW Anda serta laporan Kebakaran/Bencana se-Desa Sawarna.',
      tip: 'Ketuk salah satu kartu laporan untuk membuka rinciannya: Lihat Jalur di peta, Hubungi pelapor, atau Tandai Sudah Aman.'
    },
    settingsTab: {
      screen: 'Layar: Pengaturan',
      title: 'Menu Pengaturan Aplikasi',
      body: 'Mengatur jalur internet/SMS, catatan profil, pemicu tombol fisik (Power/Volume/Guncang), kunci layar opsional, nada dering sirine, panggilan otomatis, izin baterai 24 jam, dan pasang widget.',
      tip: 'Coba ubah sakelar atau tekan Dengar Contoh Sirine di kanan untuk mendengar pilihan suara darurat.'
    },
    aboutTab: {
      screen: 'Layar: Tentang Aplikasi',
      title: 'Halaman Tentang SIWARNA',
      body: 'Berisi ringkasan fungsi aplikasi SIWARNA, panduan 4 langkah singkat pemakaian darurat, serta informasi versi rilis dan program KKN Desa Sawarna.',
      tip: 'Dapat dibuka dari ikon Tentang di bilah bawah maupun dari menu 3 titik di pojok kanan atas.'
    },
    menu: {
      screen: 'Menu Pojok Kanan Atas',
      title: 'Menu Opsi Toolbar (⋮)',
      body: 'Berisi pintasan Segarkan Linimasa, Uji Koneksi Server Firebase untuk memastikan jaringan warga aktif, Ubah Profil & RT/RW, dan halaman Tentang Aplikasi.',
      tip: 'Gunakan Uji Koneksi Server bila Anda ingin memastikan HP terhubung baik dengan server siaga Desa Sawarna.'
    },
    status: {
      screen: 'Layar: SOS',
      title: 'Badge Status Siaga Aktif / Darurat Aktif',
      body: 'Menunjukkan bahwa aplikasi dalam kondisi siap menerima maupun mengirim peringatan darurat. Saat SOS menyala, warna lencana berubah menjadi merah.',
      tip: 'Jika status bertuliskan Siaga Aktif (hijau), HP Anda siap menerima alarm warga 1 RW kapan saja.'
    },
    profileBadge: {
      screen: 'Layar: SOS',
      title: 'Identitas Wilayah RT/RW Warga',
      body: 'Menampilkan peran serta nomor RT dan RW tempat Anda terdaftar. Sistem pemisahan wilayah memakai nomor RW ini agar laporan lokal hanya berbunyi di RW yang sama.',
      tip: 'Ketuk teks RT/RW ini di dalam aplikasi untuk membuka halaman ubah profil & wilayah.'
    },
    catGeneral: {
      screen: 'Kategori: Darurat Umum',
      title: 'Kategori 1: Darurat Umum',
      body: 'Dipakai untuk keadaan mendesak umum seperti kecelakaan di jalan, orang pingsan, atau kondisi butuh pertolongan cepat warga sekitar.',
      tip: 'Sinyal Darurat Umum dikirim khusus ke warga dalam 1 RW yang sama.'
    },
    catSecurity: {
      screen: 'Kategori: Keamanan',
      title: 'Kategori 2: Keamanan & Kriminal',
      body: 'Dipakai saat terjadi tindak pencurian, keributan, orang mencurigakan, atau gangguan keamanan di lingkungan.',
      tip: 'Membunyikan sirine di HP warga dalam 1 RW yang sama agar warga sekitar cepat merapat.'
    },
    catMedical: {
      screen: 'Kategori: Medis',
      title: 'Kategori 3: Darurat Medis / Sakit',
      body: 'Dipakai ketika ada anggota keluarga yang sakit mendadak, sesak napas, jatuh, atau membutuhkan kendaraan darurat ke fasilitas kesehatan.',
      tip: 'Peringatan dikirim ke warga dalam 1 RW yang sama beserta titik lokasi rumah untuk penjemputan cepat.'
    },
    catFire: {
      screen: 'Kategori: Kebakaran',
      title: 'Kategori 4: Kebakaran (Siaga Satu Desa)',
      body: 'Dipakai saat melihat kebakaran rumah, bangunan, atau lahan agar seluruh warga bisa membantu pemadaman dan evakuasi segera.',
      tip: 'Khusus Kebakaran disiarkan langsung ke seluruh RW se-Desa Sawarna, tidak hanya 1 RW.'
    },
    catDisaster: {
      screen: 'Kategori: Gempa & Tsunami',
      title: 'Kategori 5: Gempa Bumi & Tsunami (Satu Desa)',
      body: 'Disesuaikan dengan kondisi pesisir Desa Sawarna: dipakai saat terjadi gempa bumi besar, potensi gelombang tsunami, atau bencana alam mendesak agar warga segera evakuasi ke tempat aman.',
      tip: 'Seperti Kebakaran, kategori Gempa Bumi & Tsunami otomatis menyiarkan alarm ke seluruh warga se-Desa Sawarna.'
    },
    sosHoldStart: {
      screen: 'Layar: SOS',
      title: 'Tombol Utama SOS (Tahan 1,2 Detik)',
      body: 'Dirancang agar harus ditahan selama 1,2 detik sampai lingkaran merah penuh. Tujuannya supaya tombol tidak terkirim tanpa sengaja saat HP berada di saku atau tas.',
      tip: 'Begitu lingkaran penuh, peringatan langsung dikirim ke jaringan warga dan titik GPS Anda dikunci.'
    },
    sosActive: {
      screen: 'Layar: SOS (Aktif)',
      title: 'Peringatan Darurat Aktif & Tombol Saya Sudah Aman',
      body: 'Saat SOS aktif, HP tetangga satu RW berbunyi dan kartu merah Peringatan Darurat Aktif muncul di bawah tombol SOS beserta titik GPS rumah Anda.',
      tip: 'Setelah bantuan datang atau kondisi kembali aman, tekan tombol hijau Saya Sudah Aman untuk menghentikan sirine di semua HP.'
    },
    sosSafe: {
      screen: 'Layar: SOS (Selesai)',
      title: 'Mengakhiri Darurat (Saya Sudah Aman)',
      body: 'Tombol hijau ini langsung menghentikan sirine serta lampu senter dan mengirim status SELESAI ke seluruh warga. Jika sinyal putus, perintah aman disimpan dan dikirim otomatis begitu sinyal kembali.',
      tip: 'Laporan terbaru juga langsung tercatat di Linimasa dan baris Laporan Terakhir pada kartu Kesiapan Perangkat.'
    },
    gpsRow: {
      screen: 'Layar: SOS • Kesiapan Perangkat',
      title: 'Status Lokasi GPS Perangkat',
      body: 'Menampilkan tingkat ketelitian GPS HP Anda saat ini (misal: Presisi tinggi terkunci ±3 m) sehingga saat tombol SOS ditekan, warga tidak tersesat mencari lokasi rumah.',
      tip: 'Ketuk Cek Peta untuk mengecek titik lokasi Anda di peta.'
    },
    mapOpen: {
      screen: 'Layar: Lokasi Darurat SOS',
      title: 'Peta Lokasi Darurat & Panduan Jalur',
      body: 'Menampilkan posisi Anda (hijau) dan titik lokasi SOS (merah) lengkap dengan pilihan peta Peta Rute, Satelit Hybrid, dan Topografi Desa Sawarna.',
      tip: 'Gunakan tombol Share Lokasi SOS untuk membagikan tautan peta ke WhatsApp atau tekan Mulai Navigasi untuk dipandu arah jalan.'
    },
    mapLayers: {
      screen: 'Layar: Lokasi Darurat SOS',
      title: 'Pilihan 3 Lapisan Peta (Rute / Satelit / Topografi)',
      body: 'Warga bisa memilih Peta Rute untuk melihat jalan desa, Satelit Hybrid untuk melihat atap rumah dan pepohonan, atau Topografi untuk melihat kontur bukit dan pantai.',
      tip: 'Satelit Hybrid sangat membantu di wilayah gang atau kebun yang belum memiliki nama jalan.'
    },
    mapFocus: {
      screen: 'Layar: Lokasi Darurat SOS',
      title: 'Tombol Fokus Titik SOS',
      body: 'Mengembalikan kamera peta tepat ke titik koordinat darurat apabila peta sempat digeser jauh ke area lain.',
      tip: 'Praktis dipakai saat memperbesar tampilan rumah warga di mode Satelit Hybrid.'
    },
    mapShare: {
      screen: 'Layar: Lokasi Darurat SOS',
      title: 'Share Lokasi SOS & Koordinat',
      body: 'Menyalin atau membagikan titik koordinat persis rumah korban dalam bentuk tautan Google Maps yang bisa langsung dikirim ke grup WhatsApp RT atau perangkat desa.',
      tip: 'Koordinat yang dibagikan memakai ketelitian 7 angka desimal.'
    },
    mapNav: {
      screen: 'Layar: Lokasi Darurat SOS',
      title: 'Mulai Navigasi Menuju Lokasi',
      body: 'Membuka petunjuk arah belokan demi belokan menuju titik pelapor agar penolong lebih cepat tiba di lokasi.',
      tip: 'Cocok digunakan oleh petugas ronda, relawan desa, maupun warga dari RT tetangga.'
    },
    primaryContact: {
      screen: 'Layar: SOS • Kesiapan Perangkat',
      title: 'Kontak Darurat Keluarga',
      body: 'Nomor keluarga utama (orang tua, pasangan, atau anak) yang dapat diisi langsung dari beranda menggunakan tombol Ubah.',
      tip: 'Jika Anda mengaktifkan SMS Cadangan atau Panggilan Otomatis di Pengaturan, nomor inilah yang diprioritaskan.'
    },
    lastReport: {
      screen: 'Layar: SOS • Kesiapan Perangkat',
      title: 'Ringkasan Laporan Terakhir',
      body: 'Menampilkan status kejadian terakhir yang pernah Anda kirimkan sehingga Anda mudah memastikan apakah laporan sebelumnya sudah ditutup aman.',
      tip: 'Untuk melihat daftar laporan lengkap beserta rincian waktunya, buka tab Linimasa di bawah.'
    },
    syncTimeline: {
      screen: 'Layar: Linimasa',
      title: 'Tombol Segarkan Linimasa',
      body: 'Mengambil ulang data laporan darurat terbaru dari server wilayah Desa Sawarna agar status darurat tetap sinkron.',
      tip: 'Aplikasi juga memperbarui data otomatis di latar belakang setiap beberapa detik.'
    },
    historyItem: {
      screen: 'Layar: Linimasa',
      title: 'Kartu Rincian Laporan Darurat',
      body: 'Saat kartu laporan diketuk, tampil tombol Lihat Jalur (membuka peta ke titik kejadian), tombol Hubungi (menelepon pelapor), dan Tandai Sudah Aman jika laporan masih aktif.',
      tip: 'Tombol Tandai Sudah Aman di Linimasa berguna bila sinyal baru pulih dan Anda ingin menutup laporan yang tertunda.'
    },
    cloudSwitch: {
      screen: 'Layar: Pengaturan',
      title: 'Sakelar Jaringan Internet Warga',
      body: 'Jalur utama SIWARNA untuk mengirim alarm SOS ke seluruh warga 1 RW maupun Desa Sawarna secara instan lewat paket data atau Wi-Fi tanpa memotong pulsa SMS.',
      tip: 'Disarankan selalu dalam keadaan aktif.'
    },
    smsSwitch: {
      screen: 'Layar: Pengaturan',
      title: 'Sakelar SMS Cadangan ke Keluarga (Opsional)',
      body: 'Jika diaktifkan, saat SOS ditekan aplikasi juga menyiapkan pesan SMS berisi koordinat lokasi di aplikasi Pesan HP untuk dikirim ke kontak keluarga (memakai pulsa SIM jika Anda kirim).',
      tip: 'Secara bawaan nonaktif agar warga tidak terpotong pulsa saat menggunakan SIWARNA.'
    },
    profileSettings: {
      screen: 'Layar: Pengaturan',
      title: 'Profil Warga & Catatan Darurat Tambahan',
      body: 'Catatan tambahan ini ikut terkirim saat Anda menekan SOS, misalnya patokan warna rumah, kondisi riwayat penyakit keluarga, atau nama gang.',
      tip: 'Tulis singkat saja seperti: "Rumah cat hijau dekat mushola" agar penolong langsung mengenali.'
    },
    editFullProfile: {
      screen: 'Layar: Pengaturan',
      title: 'Ubah Alamat, No. HP & RT/RW',
      body: 'Membuka formulir profil lengkap untuk memperbarui nomor HP Anda, nomor RT, dan nomor RW jika pindah alamat atau ganti kartu.',
      tip: 'Pastikan nomor RT/RW diisi benar supaya peringatan terhubung ke lingkungan Anda sendiri.'
    },
    triggerHold: {
      screen: 'Layar: Pengaturan',
      title: 'Pemicu Tahan Tombol SOS 1,2 Detik',
      body: 'Mengharuskan tombol merah ditahan 1,2 detik agar tidak terpencet tidak sengaja. Jika dimatikan, ketukan 1x pada tombol SOS langsung mengirim peringatan.',
      tip: 'Coba matikan sakelar ini lalu kembali ke tab SOS untuk merasakan perbedaannya saat mengetuk tombol merah.'
    },
    triggerPower: {
      screen: 'Layar: Pengaturan',
      title: 'Pemicu Tombol Power 3x & Tombol Volume & Guncang Ponsel',
      body: 'Opsi pemicu darurat cepat tanpa perlu melihat layar: menekan tombol Power 3 kali beruntun, menekan tombol Volume beruntun, atau mengguncang ponsel kuat 4 kali.',
      tip: 'Berguna di malam hari atau saat Anda tidak sempat membuka layar dan mencari ikon aplikasi.'
    },
    triggerVolume: {
      screen: 'Layar: Pengaturan',
      title: 'Pemicu Tombol Volume Beruntun',
      body: 'Memungkinkan warga memicu peringatan darurat dengan menekan tombol volume secara cepat saat layar menyala.',
      tip: 'Aktifkan hanya pemicu fisik yang terasa nyaman agar tidak terpicu saat mengatur suara HP.'
    },
    triggerShake: {
      screen: 'Layar: Pengaturan',
      title: 'Pemicu Guncang Ponsel 4x',
      body: 'Mengirim SOS saat ponsel diguncang kuat bolak-balik sebanyak 4 kali secara berturut-turut.',
      tip: 'Jika Anda sering berolahraga atau naik motor di jalan bergelombang, sebaiknya biarkan opsi ini nonaktif.'
    },
    deviceLock: {
      screen: 'Layar: Pengaturan',
      title: 'Verifikasi Kunci Layar HP (Opsional)',
      body: 'Bila diaktifkan, setelah tombol SOS ditahan aplikasi akan meminta Sidik Jari, Pola, atau PIN HP sebelum SOS dikirim. Cocok jika HP sering dimainkan anak kecil.',
      tip: 'Untuk lansia atau situasi panik cepat, fitur ini lebih baik dibiarkan nonaktif.'
    },
    sirenMode: {
      screen: 'Layar: Pengaturan',
      title: 'Mode Bersuara vs Mode Senyap',
      body: 'Mode Bersuara membunyikan sirine keras di HP pengirim maupun penerima; Mode Senyap menjaga HP Anda diam saat mengirim sinyal diam-diam sementara warga lain tetap menerima alarm.',
      tip: 'Gunakan Mode Senyap hanya pada kondisi bahaya yang mengharuskan Anda tidak bersuara.'
    },
    sirenSwitch: {
      screen: 'Layar: Pengaturan',
      title: 'Sakelar Bunyikan Sirine Darurat',
      body: 'Mengatur apakah alarm suara darurat dibunyikan saat ada peringatan SOS.',
      tip: 'Walaupun Anda menerima telepon masuk, sirine otomatis meredam agar suara panggilan tetap terdengar jelas.'
    },
    sirenType: {
      screen: 'Layar: Pengaturan',
      title: '5 Pilihan Karakter Dering Sirine',
      body: 'Warga dapat memilih suara yang paling mudah dikenali telinga: Sirine SOS Klasik, Sirine Cepat, Kode Morse SOS (... --- ...), Ambulans Hi-Lo, atau Nada Alarm Bawaan HP.',
      tip: 'Pilih salah satu di daftar lalu ketuk Dengar Contoh Sirine untuk mendengarkan bunyinya.'
    },
    sirenPreview: {
      screen: 'Layar: Pengaturan',
      title: 'Dengar Contoh Sirine',
      body: 'Memutar pratinjau suara sirine yang dipilih langsung di website ini agar Anda tahu seperti apa bunyinya nanti di aplikasi.',
      tip: 'Tekan sekali lagi untuk menghentikan contoh suara.'
    },
    flashlight: {
      screen: 'Layar: Pengaturan',
      title: 'Lampu Senter Berkedip',
      body: 'Menyalakan kilatan lampu kamera (LED Flash) berpola SOS saat peringatan aktif, sangat membantu penolong mencari posisi Anda di tempat gelap atau mati listrik.',
      tip: 'Cocok diaktifkan di kawasan pesisir dan perbukitan yang minim penerangan jalan.'
    },
    autoCall: {
      screen: 'Layar: Pengaturan',
      title: 'Panggilan Darurat Otomatis',
      body: 'Menghubungi nomor kontak keluarga pilihan secara otomatis setelah jeda beberapa detik sinyal SOS aktif.',
      tip: 'Pastikan Anda sudah mengisi Kontak Darurat Keluarga agar fitur ini memiliki nomor tujuan.'
    },
    battery: {
      screen: 'Layar: Pengaturan',
      title: 'Siaga Latar Belakang 24 Jam',
      body: 'Membuka pengaturan Android agar sistem penghemat baterai HP tidak mematikan layanan penerima peringatan SIWARNA saat layar HP mati di malam hari.',
      tip: 'Sangat disarankan memilih Tidak Dibatasi / Izinkan setelah aplikasi diinstal.'
    },
    widgetPanel: {
      screen: 'Layar: Pengaturan',
      title: 'Widget Layar Utama: Panel Kategori (4x2)',
      body: 'Menambahkan widget SIWARNA dengan 5 tombol kategori langsung di halaman depan (Home Screen) HP Android Anda tanpa perlu membuka aplikasi.',
      tip: 'Di layar depan HP, cukup Klik 1x kategori lalu Klik 1x tombol SOS (jangan tahan, karena tahan di Home Screen berfungsi memindahkan posisi widget).'
    },
    widgetCompact: {
      screen: 'Layar: Pengaturan',
      title: 'Widget Layar Utama: Tombol Bulat (2x2)',
      body: 'Widget ringkas berbentuk tombol bulat 1-klik yang hemat ruang di layar beranda HP dan otomatis mengikuti warna tema wallpaper Android Anda.',
      tip: 'Saat darurat aktif, tombol widget berubah menjadi SAYA SUDAH AMAN untuk berhenti dalam 1 ketukan.'
    },
    about: {
      screen: 'Layar: Pengaturan',
      title: 'Menu Tentang SIWARNA',
      body: 'Membuka halaman informasi aplikasi, panduan singkat penggunaan, nomor versi rilis, serta keterangan program KKN Desa Sawarna.',
      tip: 'Juga dapat dibuka langsung lewat tab Tentang di bar navigasi bawah.'
    }
  };

  // =========================================================================
  // Synthesizer Audio Ringan (Web Audio API) untuk Pratinjau Nada Sirine
  // =========================================================================
  var sirenPlayer = (function () {
    var ctx = null;
    var stepTimer = 0;
    var activeOsc = null;
    var activeGain = null;
    var playing = false;
    var onStateChange = null;

    function notify() {
      if (typeof onStateChange === 'function') {
        onStateChange(playing);
      }
    }

    function stop() {
      if (stepTimer) {
        window.clearInterval(stepTimer);
        stepTimer = 0;
      }
      if (activeOsc) {
        try {
          activeOsc.stop();
          activeOsc.disconnect();
        } catch (_err) {}
        activeOsc = null;
      }
      if (activeGain) {
        try {
          activeGain.disconnect();
        } catch (_err) {}
        activeGain = null;
      }
      if (playing) {
        playing = false;
        notify();
      }
    }

    function ensureContext() {
      var AudioCtor = window.AudioContext || window.webkitAudioContext;
      if (!AudioCtor) return null;
      if (!ctx) ctx = new AudioCtor();
      if (ctx.state === 'suspended') ctx.resume();
      return ctx;
    }

    function playPattern(styleKey, stateCb) {
      if (playing) {
        stop();
        return false;
      }
      onStateChange = stateCb || null;
      var audioCtx = ensureContext();
      if (!audioCtx) return false;

      playing = true;
      notify();

      var osc = audioCtx.createOscillator();
      var gain = audioCtx.createGain();
      osc.type = 'sine';
      gain.gain.setValueAtTime(0.06, audioCtx.currentTime);
      osc.connect(gain);
      gain.connect(audioCtx.destination);
      osc.start();
      activeOsc = osc;
      activeGain = gain;

      var tick = 0;
      var intervalMs = styleKey === 'fast' ? 170 : styleKey === 'morse' ? 140 : styleKey === 'system' ? 280 : 420;
      stepTimer = window.setInterval(function () {
        if (!playing || !activeOsc || !activeGain || !ctx) return;
        var now = ctx.currentTime;
        tick += 1;
        if (styleKey === 'classic') {
          activeOsc.frequency.setValueAtTime(tick % 2 === 0 ? 740 : 560, now);
        } else if (styleKey === 'fast') {
          activeOsc.frequency.setValueAtTime(tick % 2 === 0 ? 880 : 620, now);
        } else if (styleKey === 'hilo') {
          activeOsc.frequency.setValueAtTime(tick % 2 === 0 ? 784 : 523, now);
        } else if (styleKey === 'system') {
          activeOsc.frequency.setValueAtTime(660, now);
          activeGain.gain.setValueAtTime(tick % 2 === 0 ? 0.065 : 0.0001, now);
        } else if (styleKey === 'morse') {
          var morseSeq = [1, 0, 1, 0, 1, 0, 0, 1, 1, 0, 1, 1, 0, 1, 1, 0, 0, 1, 0, 1, 0, 1, 0, 0, 0];
          var isOn = morseSeq[tick % morseSeq.length] === 1;
          activeOsc.frequency.setValueAtTime(840, now);
          activeGain.gain.setValueAtTime(isOn ? 0.065 : 0.0001, now);
        }
        if (tick > 22) stop();
      }, intervalMs);

      return true;
    }

    return {
      play: playPattern,
      stop: stop,
      isPlaying: function () { return playing; }
    };
  })();

  // =========================================================================
  // Tema Sistem / Terang / Gelap + Salin SHA-256
  // =========================================================================
  function safeGetStoredScheme() {
    try {
      var val = window.localStorage.getItem(THEME_STORAGE_KEY);
      if (val === 'light' || val === 'dark') return val;
    } catch (_err) {}
    return 'light dark';
  }

  function safePersistScheme(scheme) {
    try {
      if (scheme === 'light' || scheme === 'dark') {
        window.localStorage.setItem(THEME_STORAGE_KEY, scheme);
      } else {
        window.localStorage.removeItem(THEME_STORAGE_KEY);
      }
    } catch (_err) {}
  }

  function applyColorScheme(scheme) {
    var meta = document.querySelector('meta[name="color-scheme"]');
    if (meta) meta.setAttribute('content', scheme);
    var label = document.getElementById('tvThemeModeLabel');
    if (label) {
      label.textContent = scheme === 'light' ? 'Tema: Terang' : scheme === 'dark' ? 'Tema: Gelap' : 'Tema: Sistem';
    }
  }

  function initThemeSwitcher() {
    applyColorScheme(safeGetStoredScheme());
    var btn = document.getElementById('btnThemeMode');
    if (btn) {
      btn.addEventListener('click', function () {
        var active = safeGetStoredScheme();
        var next = active === 'light dark' ? 'dark' : active === 'dark' ? 'light' : 'light dark';
        safePersistScheme(next);
        applyColorScheme(next);
      });
    }
    window.addEventListener('storage', function (ev) {
      if (ev.key === THEME_STORAGE_KEY) applyColorScheme(safeGetStoredScheme());
    });
  }

  // =========================================================================
  // Simulasi 1:1 Aplikasi SIWARNA + Panel Info Fitur Kontekstual
  // =========================================================================
  function initInteractivePhoneDemo() {
    var simDesktopHome = document.getElementById('simDesktopHome');
    var phoneStage = document.getElementById('simulasi-hp');
    var mobileSimDialog = document.getElementById('mobileSimDialog');
    var mobileSimMount = document.getElementById('mobileSimMount');
    var btnOpenMobileSim = document.getElementById('btnOpenMobileSim');
    var btnToggleMobileInfo = document.getElementById('btnToggleMobileInfo');
    var navSimLink = document.querySelector('.nav-links a[href="#simulasi-hp"]');
    var phoneWithCallout = document.getElementById('phoneWithCallout');
    var phoneFrameBox = document.getElementById('phoneFrameBox');
    var phoneViewport = document.querySelector('.phone-viewport');
    var calloutSvg = document.getElementById('calloutPointerSvg');
    var calloutLine = document.getElementById('calloutSvgLine');
    var calloutHalo = document.getElementById('calloutSvgHalo');
    var calloutDot = document.getElementById('calloutSvgDot');
    var guideSlot = document.querySelector('.phone-callout-slot');
    var guideCard = document.getElementById('featureGuideCard');
    var btnCloseGuide = document.getElementById('btnCloseGuidePopup');
    var guideScreenTag = document.getElementById('tvGuideScreenTag');
    var guideTitle = document.getElementById('tvGuideTitle');
    var guideBody = document.getElementById('tvGuideBody');
    var guideTip = document.getElementById('tvGuideTip');
    var activeTargetEl = document.getElementById('demoSosBtn');
    var activeGuideKey = 'sosTab';

    var ANCHOR_BY_GUIDE = {
      menu: 'toolbar',
      status: 'status',
      profileBadge: 'status',
      catGeneral: 'categories',
      catSecurity: 'categories',
      catMedical: 'categories',
      catFire: 'categories',
      catDisaster: 'categories',
      sosHoldStart: 'sos',
      sosActive: 'active',
      sosSafe: 'active',
      gpsRow: 'readiness',
      primaryContact: 'readiness',
      lastReport: 'readiness',
      sosTab: 'bottomnav',
      historyTab: 'bottomnav',
      settingsTab: 'bottomnav',
      aboutTab: 'bottomnav'
    };

    function drawCalloutLine() {
      if ((mobileSimDialog && mobileSimDialog.open) || !calloutSvg || !calloutLine || !calloutHalo || !calloutDot || !phoneWithCallout || !phoneFrameBox || !guideCard || guideCard.hidden || !activeTargetEl) {
        if (calloutSvg) calloutSvg.hidden = true;
        return;
      }
      var boxRect = phoneWithCallout.getBoundingClientRect();
      var cardRect = guideCard.getBoundingClientRect();
      var phoneRect = phoneFrameBox.getBoundingClientRect();
      var targetRect = activeTargetEl.getBoundingClientRect();
      if (boxRect.width <= 0 || targetRect.width <= 0 || targetRect.height <= 0) {
        calloutSvg.hidden = true;
        return;
      }

      var rawCenterY = targetRect.top + targetRect.height / 2;
      if (phoneViewport && phoneViewport.contains(activeTargetEl)) {
        var vpRect = phoneViewport.getBoundingClientRect();
        rawCenterY = Math.max(vpRect.top + 8, Math.min(vpRect.bottom - 8, rawCenterY));
      }

      var svgW = Math.round(boxRect.width);
      var svgH = Math.round(boxRect.height);
      calloutSvg.setAttribute('width', String(svgW));
      calloutSvg.setAttribute('height', String(svgH));
      calloutSvg.setAttribute('viewBox', '0 0 ' + svgW + ' ' + svgH);

      var points = '';
      var endX = 0;
      var endY = Math.round(rawCenterY - boxRect.top);

      if (cardRect.right < phoneRect.left) {
        // Desktop: garis keluar dari sisi kanan popup langsung ke elemen HP yang diklik
        var startX = Math.round(cardRect.right - boxRect.left);
        var startY = Math.round(cardRect.top - boxRect.top + 28);
        var midX = Math.round(phoneRect.left - boxRect.left - 10);

        if (activeTargetEl.classList.contains('app-nav-item')) {
          endX = Math.round(targetRect.left + targetRect.width / 2 - boxRect.left);
          endY = Math.round(targetRect.bottom - boxRect.top - 5);
          var navCorridorY = Math.round(targetRect.bottom - boxRect.top + 4);
          points = startX + ',' + startY + ' ' + midX + ',' + startY + ' ' + midX + ',' + navCorridorY + ' ' + endX + ',' + navCorridorY + ' ' + endX + ',' + endY;
        } else if (
          activeTargetEl.classList.contains('demo-cat-btn') ||
          activeTargetEl.classList.contains('phone-map-layer') ||
          activeTargetEl.classList.contains('phone-inline-radio')
        ) {
          endX = Math.round(targetRect.left + targetRect.width / 2 - boxRect.left);
          endY = Math.round(targetRect.top - boxRect.top + 5);
          var topCorridorY = Math.round(targetRect.top - boxRect.top - 5);
          points = startX + ',' + startY + ' ' + midX + ',' + startY + ' ' + midX + ',' + topCorridorY + ' ' + endX + ',' + topCorridorY + ' ' + endX + ',' + endY;
        } else {
          endX = Math.round(targetRect.left - boxRect.left + Math.min(14, targetRect.width * 0.28));
          points = startX + ',' + startY + ' ' + midX + ',' + startY + ' ' + midX + ',' + endY + ' ' + endX + ',' + endY;
        }
      } else if (cardRect.bottom <= phoneRect.top + 4) {
        // Mobile / Tablet: popup di atas HP — rute garis selalu melewati tepi luar kiri/kanan bezel agar tidak memotong header HP
        var topGapY = Math.round((cardRect.bottom + phoneRect.top) / 2 - boxRect.top);
        var targetCenterX = targetRect.left + targetRect.width / 2;
        var phoneCenterX = phoneRect.left + phoneRect.width / 2;
        var useRightGutter = targetCenterX > (phoneCenterX + 18);

        if (useRightGutter) {
          var rStartX = Math.round(cardRect.right - boxRect.left - 22);
          var rStartY = Math.round(cardRect.bottom - boxRect.top);
          var rightGutterX = Math.min(svgW - 4, Math.round(phoneRect.right - boxRect.left + 6));
          endX = Math.round(targetRect.right - boxRect.left - Math.min(12, targetRect.width * 0.25));
          points = rStartX + ',' + rStartY + ' ' + rStartX + ',' + topGapY + ' ' + rightGutterX + ',' + topGapY + ' ' + rightGutterX + ',' + endY + ' ' + endX + ',' + endY;
        } else {
          var sideStartX = Math.round(cardRect.left - boxRect.left + 22);
          var sideStartY = Math.round(cardRect.bottom - boxRect.top);
          var leftGutterX = Math.max(4, Math.round(phoneRect.left - boxRect.left - 6));
          endX = Math.round(targetRect.left - boxRect.left + Math.min(12, targetRect.width * 0.25));
          points = sideStartX + ',' + sideStartY + ' ' + sideStartX + ',' + topGapY + ' ' + leftGutterX + ',' + topGapY + ' ' + leftGutterX + ',' + endY + ' ' + endX + ',' + endY;
        }
      } else {
        // Fallback: popup di bawah HP
        var mStartX = Math.round(cardRect.left + cardRect.width / 2 - boxRect.left);
        var mStartY = Math.round(cardRect.top - boxRect.top);
        var mMidY = Math.round(phoneRect.bottom - boxRect.top + 10);
        endX = Math.round(targetRect.left + targetRect.width / 2 - boxRect.left);
        points = mStartX + ',' + mStartY + ' ' + mStartX + ',' + mMidY + ' ' + endX + ',' + mMidY + ' ' + endX + ',' + endY;
      }

      calloutLine.setAttribute('points', points);
      calloutHalo.setAttribute('cx', String(endX));
      calloutHalo.setAttribute('cy', String(endY));
      calloutDot.setAttribute('cx', String(endX));
      calloutDot.setAttribute('cy', String(endY));
      calloutSvg.hidden = false;
    }

    function scheduleDrawLine() {
      window.requestAnimationFrame(drawCalloutLine);
    }

    function syncMobileInfoBtn() {
      if (!btnToggleMobileInfo || !guideCard) return;
      btnToggleMobileInfo.setAttribute('aria-pressed', guideCard.hidden ? 'false' : 'true');
    }

    function showFeatureGuide(key, targetEl) {
      var info = FEATURE_GUIDES[key];
      if (!info) return;
      activeGuideKey = key;
      if (targetEl && targetEl.nodeType === 1) {
        activeTargetEl = targetEl;
      }
      if (guideCard) {
        guideCard.hidden = false;
        guideCard.setAttribute('data-anchor', ANCHOR_BY_GUIDE[key] || 'viewport');
      }
      if (guideScreenTag) guideScreenTag.textContent = info.screen;
      if (guideTitle) guideTitle.textContent = info.title;
      if (guideBody) guideBody.textContent = info.body;
      if (guideTip) guideTip.textContent = info.tip;
      syncMobileInfoBtn();
      scheduleDrawLine();
    }

    if (btnCloseGuide && guideCard) {
      btnCloseGuide.addEventListener('click', function () {
        guideCard.hidden = true;
        if (calloutSvg) calloutSvg.hidden = true;
        syncMobileInfoBtn();
      });
    }
    if (guideSlot && guideCard) {
      guideSlot.addEventListener('click', function (ev) {
        if (ev.target === guideSlot && mobileSimDialog && mobileSimDialog.open) {
          guideCard.hidden = true;
          if (calloutSvg) calloutSvg.hidden = true;
          syncMobileInfoBtn();
        }
      });
    }
    if (btnToggleMobileInfo && guideCard) {
      btnToggleMobileInfo.addEventListener('click', function () {
        if (guideCard.hidden) {
          showFeatureGuide(activeGuideKey || 'sosTab', activeTargetEl);
        } else {
          guideCard.hidden = true;
          if (calloutSvg) calloutSvg.hidden = true;
          syncMobileInfoBtn();
        }
      });
    }
    if (phoneViewport) {
      phoneViewport.addEventListener('scroll', scheduleDrawLine, { passive: true });
    }
    if (mobileSimMount) {
      mobileSimMount.addEventListener('scroll', scheduleDrawLine, { passive: true });
    }

    function openMobileSimulator() {
      if (!mobileSimDialog || !mobileSimMount || !phoneStage) return;
      document.documentElement.scrollLeft = 0;
      document.body.scrollLeft = 0;
      document.documentElement.classList.add('sim-modal-open');
      if (phoneStage.parentNode !== mobileSimMount) {
        mobileSimMount.appendChild(phoneStage);
      }
      if (guideCard) guideCard.hidden = true;
      if (calloutSvg) calloutSvg.hidden = true;
      syncMobileInfoBtn();
      if (!mobileSimDialog.open && typeof mobileSimDialog.showModal === 'function') {
        mobileSimDialog.showModal();
      }
      mobileSimMount.scrollTop = 0;
      if (phoneViewport) phoneViewport.scrollTop = 0;
      scheduleDrawLine();
    }

    function restoreSimulatorToHome() {
      sirenPlayer.stop();
      document.documentElement.classList.remove('sim-modal-open');
      if (simDesktopHome && phoneStage && phoneStage.parentNode !== simDesktopHome) {
        simDesktopHome.appendChild(phoneStage);
      }
      if (guideCard) guideCard.hidden = false;
      syncMobileInfoBtn();
      scheduleDrawLine();
    }

    if (btnOpenMobileSim) {
      btnOpenMobileSim.addEventListener('click', openMobileSimulator);
    }
    if (navSimLink) {
      navSimLink.addEventListener('click', function (ev) {
        if (window.matchMedia('(max-width: 1024px)').matches && mobileSimDialog && typeof mobileSimDialog.showModal === 'function') {
          ev.preventDefault();
          openMobileSimulator();
        }
      });
    }
    if (mobileSimDialog) {
      mobileSimDialog.addEventListener('close', restoreSimulatorToHome);
    }

    window.addEventListener('resize', function () {
      if (mobileSimDialog && mobileSimDialog.open && !window.matchMedia('(max-width: 1024px)').matches) {
        mobileSimDialog.close();
      } else {
        scheduleDrawLine();
      }
    }, { passive: true });

    var navTabs = Array.prototype.slice.call(document.querySelectorAll('.app-nav-item'));
    var panels = {
      sos: document.getElementById('phonePanelSos'),
      history: document.getElementById('phonePanelHistory'),
      settings: document.getElementById('phonePanelSettings'),
      about: document.getElementById('phonePanelAbout'),
      map: document.getElementById('phonePanelMap')
    };

    var btnMenu = document.getElementById('btnPhoneMenu');
    var overflowMenu = document.getElementById('phoneOverflowMenu');
    var overflowItems = Array.prototype.slice.call(document.querySelectorAll('.app-overflow-item'));
    var toastEl = document.getElementById('phoneToast');

    var catButtons = Array.prototype.slice.call(document.querySelectorAll('.demo-cat-btn'));
    var catText = document.getElementById('demoSelectedCatText');
    var sosBtn = document.getElementById('demoSosBtn');
    var sosSubtitle = document.getElementById('demoSosSubtitle');
    var ringProgress = document.getElementById('demoRingProgress');
    var statusBadge = document.getElementById('demoStatusBadge');
    var statusBadgeLabel = document.getElementById('demoStatusBadgeLabel');
    var userBadgeBtn = document.getElementById('btnPhoneUserBadge');
    var activeBanner = document.getElementById('demoActiveBanner');
    var activeText = document.getElementById('demoActiveText');
    var btnSafe = document.getElementById('demoBtnSafe');
    var lastReportEl = document.getElementById('tvPhoneLastReport');
    var btnOpenMap = document.getElementById('btnPhoneOpenMap');

    // Primary Contact Quick Edit (activity_main.xml)
    var primaryContactEl = document.getElementById('tvPhonePrimaryContact');
    var btnEditPrimary = document.getElementById('btnPhoneEditPrimary');
    var layoutPrimaryEdit = document.getElementById('layoutPhonePrimaryEdit');
    var etPrimaryName = document.getElementById('etPhonePrimaryName');
    var etPrimaryPhone = document.getElementById('etPhonePrimaryPhone');
    var btnSavePrimary = document.getElementById('btnPhoneSavePrimary');

    // History elements (item_history.xml)
    var timelineList = document.getElementById('phoneTimelineList');
    var btnSyncTimeline = document.getElementById('btnPhoneSyncTimeline');

    // Settings elements
    var swCloud = document.getElementById('swPhoneCloud');
    var tvCloudSub = document.getElementById('tvPhoneCloudSub');
    var swSms = document.getElementById('swPhoneSms');
    var tvSmsSub = document.getElementById('tvPhoneSmsSub');
    var swHold = document.getElementById('swPhoneHold');
    var swPower = document.getElementById('swPhonePower');
    var swVolume = document.getElementById('swPhoneVolume');
    var swShake = document.getElementById('swPhoneShake');
    var swLock = document.getElementById('swPhoneLock');
    var btnTestLock = document.getElementById('btnPhoneTestLock');
    var volRadios = Array.prototype.slice.call(document.querySelectorAll('.phone-inline-radio'));
    var swSiren = document.getElementById('swPhoneSiren');
    var sirenOpts = Array.prototype.slice.call(document.querySelectorAll('.phone-siren-opt'));
    var btnPreviewSiren = document.getElementById('btnPhonePreviewSiren');
    var swFlash = document.getElementById('swPhoneFlash');
    var swAutoCall = document.getElementById('swPhoneAutoCall');
    var btnBatteryCard = document.getElementById('btnPhoneBatteryCard');
    var btnPinPanel = document.getElementById('btnPhonePinPanel');
    var btnPinCompact = document.getElementById('btnPhonePinCompact');
    var btnSettingsAbout = document.getElementById('btnPhoneSettingsAbout');
    var btnEditFullProfile = document.getElementById('btnPhoneEditFullProfile');

    // About & Map elements
    var btnAboutBack = document.getElementById('btnPhoneAboutBack');
    var btnMapBack = document.getElementById('btnPhoneMapBack');
    var mapTargetEl = document.getElementById('tvPhoneMapTarget');
    var mapEtaEl = document.getElementById('tvPhoneMapEta');
    var phoneMapSvg = document.getElementById('phoneMapSvg');
    var phoneMapLayers = Array.prototype.slice.call(document.querySelectorAll('.phone-map-layer'));
    var btnFocusMap = document.getElementById('btnPhoneFocusMap');
    var btnShareLoc = document.getElementById('btnPhoneShareLoc');
    var btnStartNav = document.getElementById('btnPhoneStartNav');

    if (!sosBtn || !sosSubtitle || !ringProgress || !statusBadge || !activeBanner || !activeText || !btnSafe) {
      return;
    }

    var activeMainTab = 'sos';
    var previousTabBeforeSubpage = 'sos';
    var selectedCategory = 'Darurat Umum';
    var requireHold = true;
    var selectedSiren = 'classic';
    var isEmergencyActive = false;
    var isHolding = false;
    var holdStartMs = 0;
    var rafId = 0;
    var toastTimer = 0;

    var timelineItems = [
      {
        id: 'seed-1',
        name: 'Pak Budi Santoso',
        category: 'Darurat Medis / Sakit',
        area: 'RT 01/RW 05 • Desa Sawarna',
        time: 'Hari ini 08:15 • GPS ±3 m',
        active: false,
        expanded: false
      },
      {
        id: 'seed-2',
        name: 'Ibu Siti Aminah',
        category: 'Kebakaran',
        area: 'RT 03/RW 02 • Desa Sawarna',
        time: 'Kemarin 19:42 • GPS ±4 m',
        active: false,
        expanded: false
      },
      {
        id: 'seed-3',
        name: 'Pos Kamling Sawarna',
        category: 'Keamanan & Kriminal',
        area: 'RT 02/RW 05 • Desa Sawarna',
        time: '2 hari lalu • GPS ±3 m',
        active: false,
        expanded: false
      }
    ];

    function showToast(msg) {
      if (!toastEl) return;
      toastEl.textContent = msg;
      toastEl.hidden = false;
      if (toastTimer) window.clearTimeout(toastTimer);
      toastTimer = window.setTimeout(function () {
        toastEl.hidden = true;
      }, 2600);
    }

    function closeOverflowMenu() {
      if (overflowMenu) overflowMenu.hidden = true;
      if (btnMenu) btnMenu.setAttribute('aria-expanded', 'false');
    }

    function switchPhonePanel(targetKey, guideKey, targetEl) {
      closeOverflowMenu();
      Object.keys(panels).forEach(function (key) {
        if (panels[key]) panels[key].hidden = key !== targetKey;
      });
      if (targetKey !== 'map') {
        activeMainTab = targetKey;
        navTabs.forEach(function (tab) {
          var tabKey = tab.getAttribute('data-phone-tab');
          var isSelected = tabKey === targetKey;
          tab.classList.toggle('app-nav-item-active', isSelected);
          tab.setAttribute('aria-selected', isSelected ? 'true' : 'false');
          tab.setAttribute('tabindex', isSelected ? '0' : '-1');
        });
      }
      var viewport = document.querySelector('.phone-viewport');
      if (viewport) viewport.scrollTop = 0;
      if (guideKey) showFeatureGuide(guideKey, targetEl);
    }

    function openPhoneMap(targetLabel, etaText, triggerEl) {
      previousTabBeforeSubpage = activeMainTab === 'map' ? 'sos' : activeMainTab;
      if (mapTargetEl) mapTargetEl.textContent = targetLabel || 'Titik Perangkat SOS';
      if (mapEtaEl) mapEtaEl.textContent = etaText || 'Jarak 240 m • Sekitar 3 mnt jalan kaki';
      switchPhonePanel('map', 'mapOpen', triggerEl || btnMapBack);
    }

    function resolveItem(itemId) {
      for (var i = 0; i < timelineItems.length; i++) {
        if (timelineItems[i].id === itemId) {
          timelineItems[i].active = false;
          timelineItems[i].time = 'Baru saja • Ditutup Aman (±3 m)';
        }
      }
      if (isEmergencyActive) {
        resetSimulatedSos(true);
      } else {
        renderTimeline();
        showToast('Laporan ditandai sudah aman');
      }
    }

    function renderTimeline() {
      if (!timelineList) return;
      var frag = document.createDocumentFragment();
      timelineItems.forEach(function (item) {
        var card = document.createElement('div');
        card.className = 'phone-history-item';
        card.setAttribute('data-active', item.active ? 'true' : 'false');

        var headerBtn = document.createElement('button');
        headerBtn.type = 'button';
        headerBtn.className = 'phone-history-card-btn';
        headerBtn.setAttribute('aria-expanded', item.expanded ? 'true' : 'false');

        var top = document.createElement('div');
        top.className = 'phone-history-top';

        var cat = document.createElement('span');
        cat.className = 'phone-history-cat';
        cat.textContent = item.category;

        var badge = document.createElement('span');
        badge.className = 'phone-history-status';
        badge.setAttribute('data-active', item.active ? 'true' : 'false');
        badge.textContent = item.active ? 'AKTIF' : 'SELESAI';

        top.appendChild(cat);
        top.appendChild(badge);

        var name = document.createElement('div');
        name.className = 'phone-history-name';
        name.textContent = item.name;

        var meta = document.createElement('div');
        meta.className = 'phone-history-meta';
        meta.textContent = item.time + ' • ' + item.area;

        headerBtn.appendChild(top);
        headerBtn.appendChild(name);
        headerBtn.appendChild(meta);

        headerBtn.addEventListener('click', function () {
          item.expanded = !item.expanded;
          renderTimeline();
          var refreshedCards = timelineList.querySelectorAll('.phone-history-item');
          var idx = timelineItems.indexOf(item);
          showFeatureGuide('historyItem', refreshedCards[idx] || timelineList);
        });

        card.appendChild(headerBtn);

        // Rincian Kartu (layoutDetails — muncul saat diketuk, persis item_history.xml)
        var details = document.createElement('div');
        details.className = 'phone-history-details';
        details.hidden = !item.expanded;

        var info = document.createElement('div');
        info.className = 'phone-history-details-meta';
        info.textContent = 'Wilayah: ' + item.area + ' • Kategori: ' + item.category;
        details.appendChild(info);

        if (item.active) {
          var markSafeBtn = document.createElement('button');
          markSafeBtn.type = 'button';
          markSafeBtn.className = 'phone-btn-go';
          markSafeBtn.textContent = 'Tandai Sudah Aman';
          markSafeBtn.addEventListener('click', function () {
            resolveItem(item.id);
            showFeatureGuide('sosSafe', timelineList);
          });
          details.appendChild(markSafeBtn);
        }

        var rowActions = document.createElement('div');
        rowActions.className = 'phone-history-actions-grid';

        var mapBtn = document.createElement('button');
        mapBtn.type = 'button';
        mapBtn.className = 'phone-outline-btn';
        mapBtn.textContent = 'Lihat Jalur';
        mapBtn.addEventListener('click', function () {
          openPhoneMap(item.name + ' (' + item.area + ')', 'Jarak 240 m • Sekitar 3 mnt jalan kaki', phoneMapSvg);
        });

        var callBtn = document.createElement('button');
        callBtn.type = 'button';
        callBtn.className = 'phone-outline-btn';
        callBtn.textContent = 'Hubungi';
        callBtn.addEventListener('click', function () {
          showToast('Membuka aplikasi Telepon ke ' + item.name);
          showFeatureGuide('historyItem', callBtn);
        });

        rowActions.appendChild(mapBtn);
        rowActions.appendChild(callBtn);
        details.appendChild(rowActions);

        card.appendChild(details);
        frag.appendChild(card);
      });

      timelineList.replaceChildren(frag);
    }

    // Hubungkan elemen ber-atribut data-guide agar selalu memperbarui Info Fitur & garis penunjuk ke elemen yang diklik
    document.querySelectorAll('[data-guide]').forEach(function (el) {
      el.addEventListener('click', function () {
        var key = el.getAttribute('data-guide');
        if (key) showFeatureGuide(key, el);
      });
    });

    // Tab Navigasi Kapsul Bawah
    var tabGuideKeys = {
      sos: 'sosTab',
      history: 'historyTab',
      settings: 'settingsTab',
      about: 'aboutTab'
    };

    navTabs.forEach(function (tab, index) {
      tab.addEventListener('click', function () {
        var key = tab.getAttribute('data-phone-tab') || 'sos';
        if (key === 'about') previousTabBeforeSubpage = activeMainTab;
        switchPhonePanel(key, tabGuideKeys[key], tab);
      });
      tab.addEventListener('keydown', function (ev) {
        var nextIdx = -1;
        if (ev.key === 'ArrowRight') nextIdx = (index + 1) % navTabs.length;
        else if (ev.key === 'ArrowLeft') nextIdx = (index - 1 + navTabs.length) % navTabs.length;
        if (nextIdx >= 0) {
          ev.preventDefault();
          var targetTab = navTabs[nextIdx];
          var key = targetTab.getAttribute('data-phone-tab') || 'sos';
          switchPhonePanel(key, tabGuideKeys[key], targetTab);
          targetTab.focus();
        }
      });
    });

    // Menu 3 Titik (main_top_menu.xml)
    if (btnMenu && overflowMenu) {
      btnMenu.addEventListener('click', function (ev) {
        ev.stopPropagation();
        var isHidden = overflowMenu.hidden;
        overflowMenu.hidden = !isHidden;
        btnMenu.setAttribute('aria-expanded', isHidden ? 'true' : 'false');
        showFeatureGuide('menu', btnMenu);
      });

      document.addEventListener('click', function (ev) {
        if (!overflowMenu.hidden && !overflowMenu.contains(ev.target) && ev.target !== btnMenu) {
          closeOverflowMenu();
        }
      });
    }

    overflowItems.forEach(function (itemBtn) {
      itemBtn.addEventListener('click', function () {
        var action = itemBtn.getAttribute('data-menu-action');
        closeOverflowMenu();
        if (action === 'sync') {
          switchPhonePanel('history', 'syncTimeline', btnSyncTimeline);
          showToast('Linimasa RT/RW disegarkan');
        } else if (action === 'server') {
          showFeatureGuide('menu', btnMenu);
          showToast('Koneksi Firebase RTDB OK (HTTP 200)');
        } else if (action === 'profile') {
          switchPhonePanel('settings', 'editFullProfile', btnEditFullProfile);
          showToast('Gulir ke Profil Warga & Catatan');
        } else if (action === 'about') {
          previousTabBeforeSubpage = activeMainTab;
          switchPhonePanel('about', 'aboutTab', document.getElementById('phoneNavAbout'));
        }
      });
    });

    // Pemilih 5 Kategori Kejadian
    catButtons.forEach(function (btn) {
      btn.addEventListener('click', function () {
        var chosen = btn.getAttribute('data-cat') || 'Darurat Umum';
        selectedCategory = chosen;
        catButtons.forEach(function (b) {
          b.setAttribute('aria-pressed', b === btn ? 'true' : 'false');
        });
        if (catText) {
          catText.textContent = chosen;
          catText.setAttribute('data-cat', chosen);
        }
        if (isEmergencyActive) {
          sosSubtitle.textContent = selectedCategory;
          updateActiveDeliveryMessage();
        }
      });
    });

    function setRingFraction(fraction) {
      var clamped = Math.max(0, Math.min(1, fraction));
      var offset = RING_CIRCUMFERENCE * (1 - clamped);
      ringProgress.setAttribute('stroke-dashoffset', String(Math.round(offset)));
    }

    function updateActiveDeliveryMessage() {
      var isVillageWide = selectedCategory === 'Kebakaran' || selectedCategory.indexOf('Gempa') !== -1 || selectedCategory.indexOf('Tsunami') !== -1 || selectedCategory.indexOf('Bencana') !== -1;
      activeText.textContent = isVillageWide
        ? 'Siaga Desa Sawarna: lokasi GPS Anda dibagikan ke seluruh RW.'
        : 'Siaga RW 05: lokasi GPS Anda dibagikan ke warga RW 05.';
    }

    function getIdleSosSubtitle() {
      return requireHold ? 'Tahan untuk bantuan' : 'Ketuk untuk bantuan';
    }

    function activateSimulatedSos() {
      isEmergencyActive = true;
      isHolding = false;
      sosBtn.setAttribute('data-holding', 'false');
      setRingFraction(1);
      if (statusBadgeLabel) statusBadgeLabel.textContent = 'Darurat Aktif';
      statusBadge.setAttribute('data-alert', 'true');
      sosSubtitle.textContent = selectedCategory;
      updateActiveDeliveryMessage();
      btnSafe.hidden = false;
      activeBanner.hidden = false;
      showFeatureGuide('sosActive', btnSafe);

      timelineItems.unshift({
        id: 'sim-' + Date.now(),
        name: 'Anda (Simulasi)',
        category: selectedCategory,
        area: 'RT 01/RW 05 • Desa Sawarna',
        time: 'Baru saja • GPS ±3 m',
        active: true,
        expanded: false
      });
      renderTimeline();
      if (lastReportEl) lastReportEl.textContent = selectedCategory + ' • Aktif sekarang';
    }

    function resetSimulatedSos(skipGuide) {
      isEmergencyActive = false;
      isHolding = false;
      if (rafId) {
        window.cancelAnimationFrame(rafId);
        rafId = 0;
      }
      sosBtn.setAttribute('data-holding', 'false');
      setRingFraction(0);
      if (statusBadgeLabel) statusBadgeLabel.textContent = 'Siaga Aktif';
      statusBadge.setAttribute('data-alert', 'false');
      sosSubtitle.textContent = getIdleSosSubtitle();
      btnSafe.hidden = true;
      activeBanner.hidden = true;

      for (var i = 0; i < timelineItems.length; i++) {
        if (timelineItems[i].active) {
          timelineItems[i].active = false;
          timelineItems[i].time = 'Baru saja • Ditutup Aman (±3 m)';
        }
      }
      renderTimeline();
      if (lastReportEl) lastReportEl.textContent = selectedCategory + ' • Sudah Aman';
      if (!skipGuide) showFeatureGuide('sosSafe', sosBtn);
      showToast('Status aman dikirim • Sirine dihentikan');
    }

    function stepHoldAnimation(now) {
      if (!isHolding || isEmergencyActive) return;
      var elapsed = now - holdStartMs;
      var fraction = elapsed / HOLD_DURATION_MS;
      setRingFraction(fraction);
      if (fraction >= 1) {
        activateSimulatedSos();
        return;
      }
      rafId = window.requestAnimationFrame(stepHoldAnimation);
    }

    function startHold(ev) {
      if (isEmergencyActive) return;
      if (ev.type === 'mousedown' && ev.button !== 0) return;
      if (!mobileSimDialog || !mobileSimDialog.open) {
        showFeatureGuide('sosHoldStart', sosBtn);
      }
      if (!requireHold) {
        activateSimulatedSos();
        return;
      }
      isHolding = true;
      holdStartMs = window.performance.now();
      sosBtn.setAttribute('data-holding', 'true');
      sosSubtitle.textContent = 'Tahan terus...';
      if (rafId) window.cancelAnimationFrame(rafId);
      rafId = window.requestAnimationFrame(stepHoldAnimation);
    }

    function cancelHoldIfIncomplete() {
      if (!isHolding) return;
      isHolding = false;
      sosBtn.setAttribute('data-holding', 'false');
      if (rafId) {
        window.cancelAnimationFrame(rafId);
        rafId = 0;
      }
      if (!isEmergencyActive) {
        setRingFraction(0);
        sosSubtitle.textContent = 'Tahan 1,2 detik...';
        window.setTimeout(function () {
          if (!isEmergencyActive && !isHolding) {
            sosSubtitle.textContent = getIdleSosSubtitle();
          }
        }, 1100);
      }
    }

    sosBtn.addEventListener('pointerdown', startHold);
    window.addEventListener('pointerup', cancelHoldIfIncomplete);
    window.addEventListener('pointercancel', cancelHoldIfIncomplete);
    sosBtn.addEventListener('keydown', function (ev) {
      if ((ev.key === 'Enter' || ev.key === ' ') && !isEmergencyActive && !isHolding) {
        ev.preventDefault();
        activateSimulatedSos();
      }
    });
    btnSafe.addEventListener('click', function () {
      resetSimulatedSos(false);
    });

    // Kesiapan Perangkat Actions
    if (statusBadge) {
      statusBadge.addEventListener('click', function () {
        showToast(isEmergencyActive ? 'Peringatan darurat sedang aktif' : 'Siaga aktif • Siap terima & kirim SOS');
      });
    }
    if (userBadgeBtn) {
      userBadgeBtn.addEventListener('click', function () {
        switchPhonePanel('settings', 'profileBadge', document.getElementById('phoneNavSettings'));
      });
    }
    if (btnOpenMap) {
      btnOpenMap.addEventListener('click', function () {
        openPhoneMap('Titik Lokasi Saya Saat Ini', 'GPS Terkunci (±3 m)', phoneMapSvg);
      });
    }
    var btnGpsRow = document.getElementById('btnPhoneGpsRow');
    if (btnGpsRow) {
      btnGpsRow.addEventListener('click', function () {
        showToast('Akurasi GPS Google aktif (±3 m)');
      });
    }
    var btnLastReportRow = document.getElementById('btnPhoneLastReportRow');
    if (btnLastReportRow) {
      btnLastReportRow.addEventListener('click', function () {
        switchPhonePanel('history', 'lastReport', document.getElementById('phoneNavHistory'));
      });
    }

    // Kontak Darurat Keluarga Inline Form
    if (btnEditPrimary && layoutPrimaryEdit) {
      btnEditPrimary.addEventListener('click', function () {
        layoutPrimaryEdit.hidden = !layoutPrimaryEdit.hidden;
        btnEditPrimary.textContent = layoutPrimaryEdit.hidden ? 'Ubah' : 'Tutup';
        scheduleDrawLine();
      });
    }
    if (btnSavePrimary && primaryContactEl && layoutPrimaryEdit) {
      btnSavePrimary.addEventListener('click', function () {
        var nameVal = etPrimaryName ? (etPrimaryName.value || '').trim() : 'Keluarga';
        var phoneVal = etPrimaryPhone ? (etPrimaryPhone.value || '').trim() : '081234567890';
        primaryContactEl.textContent = nameVal + ' (' + phoneVal + ')';
        layoutPrimaryEdit.hidden = true;
        if (btnEditPrimary) btnEditPrimary.textContent = 'Ubah';
        showToast('Kontak keluarga disimpan');
        showFeatureGuide('primaryContact', btnEditPrimary);
      });
    }

    // Linimasa Segarkan
    if (btnSyncTimeline) {
      btnSyncTimeline.addEventListener('click', function () {
        renderTimeline();
        showToast('Linimasa Desa Sawarna disegarkan');
      });
    }

    // Sakelar & Radio Pengaturan
    function wireSwitch(btnEl, onToggle) {
      if (!btnEl) return;
      btnEl.addEventListener('click', function () {
        var next = btnEl.getAttribute('aria-checked') !== 'true';
        btnEl.setAttribute('aria-checked', next ? 'true' : 'false');
        if (typeof onToggle === 'function') onToggle(next);
      });
    }

    wireSwitch(swCloud, function (isOn) {
      if (tvCloudSub) {
        tvCloudSub.textContent = isOn
          ? 'Aktif. Peringatan langsung dikirim ke warga melalui koneksi internet.'
          : 'Nonaktif. Hanya menyimpan riwayat lokal di HP.';
      }
    });
    wireSwitch(swSms, function (isOn) {
      if (tvSmsSub) {
        tvSmsSub.textContent = isOn
          ? 'Aktif. Membuka pintasan SMS ke kontak keluarga saat darurat.'
          : 'Nonaktif. Tidak menggunakan pulsa SMS.';
      }
    });
    wireSwitch(swHold, function (isOn) {
      requireHold = isOn;
      if (!isEmergencyActive) sosSubtitle.textContent = getIdleSosSubtitle();
    });
    wireSwitch(swPower);
    wireSwitch(swVolume);
    wireSwitch(swShake);
    wireSwitch(swLock);
    wireSwitch(swSiren);
    wireSwitch(swFlash);
    wireSwitch(swAutoCall);

    if (btnTestLock) {
      btnTestLock.addEventListener('click', function () {
        showToast('Simulasi Kunci Layar HP: Sidik Jari / PIN terverifikasi');
      });
    }
    if (btnEditFullProfile) {
      btnEditFullProfile.addEventListener('click', function () {
        showToast('Di aplikasi asli: membuka halaman ubah Profil & RT/RW');
      });
    }
    if (btnBatteryCard) {
      btnBatteryCard.addEventListener('click', function () {
        showToast('Izin Baterai Tanpa Pembatasan: Siaga 24 Jam Aktif');
      });
    }
    if (btnPinPanel) {
      btnPinPanel.addEventListener('click', function () {
        showToast('Widget Panel Kategori 4x2 siap dipasang di Layar Utama');
      });
    }
    if (btnPinCompact) {
      btnPinCompact.addEventListener('click', function () {
        showToast('Widget Tombol Bulat 2x2 siap dipasang di Layar Utama');
      });
    }
    if (btnSettingsAbout) {
      btnSettingsAbout.addEventListener('click', function () {
        previousTabBeforeSubpage = 'settings';
        switchPhonePanel('about', 'aboutTab', document.getElementById('phoneNavAbout'));
      });
    }

    volRadios.forEach(function (radio) {
      radio.addEventListener('click', function () {
        volRadios.forEach(function (r) {
          r.setAttribute('aria-checked', r === radio ? 'true' : 'false');
        });
      });
    });

    sirenOpts.forEach(function (opt) {
      opt.addEventListener('click', function () {
        selectedSiren = opt.getAttribute('data-siren') || 'classic';
        sirenOpts.forEach(function (o) {
          o.setAttribute('aria-checked', o === opt ? 'true' : 'false');
        });
        if (sirenPlayer.isPlaying()) sirenPlayer.stop();
      });
    });

    if (btnPreviewSiren) {
      btnPreviewSiren.addEventListener('click', function () {
        sirenPlayer.play(selectedSiren, function (isNowPlaying) {
          btnPreviewSiren.setAttribute('data-playing', isNowPlaying ? 'true' : 'false');
          btnPreviewSiren.textContent = isNowPlaying ? 'Hentikan Contoh Sirine' : 'Dengar Contoh Sirine';
        });
      });
    }

    // Tentang & Peta Sub-halaman
    if (btnAboutBack) {
      btnAboutBack.addEventListener('click', function () {
        var backTab = previousTabBeforeSubpage === 'about' ? 'sos' : previousTabBeforeSubpage;
        switchPhonePanel(backTab, backTab === 'settings' ? 'settingsTab' : 'sosTab', document.getElementById(backTab === 'settings' ? 'phoneNavSettings' : 'phoneNavSos'));
      });
    }
    if (btnMapBack) {
      btnMapBack.addEventListener('click', function () {
        var backTab = previousTabBeforeSubpage || 'sos';
        switchPhonePanel(backTab, backTab === 'history' ? 'historyTab' : 'sosTab', document.getElementById(backTab === 'history' ? 'phoneNavHistory' : 'phoneNavSos'));
      });
    }
    phoneMapLayers.forEach(function (layerBtn) {
      layerBtn.addEventListener('click', function () {
        var chosenLayer = layerBtn.getAttribute('data-phone-layer') || 'road';
        phoneMapLayers.forEach(function (b) {
          b.setAttribute('aria-pressed', b === layerBtn ? 'true' : 'false');
        });
        if (phoneMapSvg) phoneMapSvg.setAttribute('data-layer', chosenLayer);
      });
    });
    if (btnFocusMap) {
      btnFocusMap.addEventListener('click', function () {
        showToast('Kamera peta dipusatkan ke Titik SOS');
      });
    }
    if (btnShareLoc) {
      btnShareLoc.addEventListener('click', function () {
        var shareText = 'https://maps.google.com/?q=-6.9833142,106.3115084';
        if (navigator.clipboard && typeof navigator.clipboard.writeText === 'function') {
          navigator.clipboard.writeText(shareText).catch(function () {});
        }
        showToast('Tautan Share Lokasi SOS tersalin');
      });
    }
    if (btnStartNav) {
      btnStartNav.addEventListener('click', function () {
        showToast('Di HP asli: membuka navigasi arah ke lokasi SOS');
      });
    }

    renderTimeline();
    activeTargetEl = sosBtn;
    scheduleDrawLine();
  }

  function initVisitorAndDownloadTracking() {
    var VISITOR_KEY = 'siwarna_visitor_id_v1';
    var SESSION_VISIT_KEY = 'siwarna_visit_logged_v1';

    function getVisitorId() {
      try {
        var existing = window.localStorage.getItem(VISITOR_KEY);
        if (existing && /^[a-zA-Z0-9_-]{8,48}$/.test(existing)) return existing;
        var rand = 'v_' + Date.now().toString(36) + '_' + Math.random().toString(36).slice(2, 10);
        window.localStorage.setItem(VISITOR_KEY, rand);
        return rand;
      } catch (_) {
        return 'v_' + Date.now().toString(36) + '_anon';
      }
    }

    function sendTrack(payload) {
      var json = JSON.stringify(payload);
      try {
        if (navigator.sendBeacon) {
          var blob = new Blob([json], { type: 'application/json' });
          if (navigator.sendBeacon('/api/track', blob)) return;
        }
      } catch (_) {}
      if (typeof window.fetch === 'function') {
        window.fetch('/api/track', {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: json,
          keepalive: true
        }).catch(function () {});
      }
    }

    var visitorId = getVisitorId();
    var screenSize = (window.screen && window.screen.width && window.screen.height)
      ? (window.screen.width + 'x' + window.screen.height)
      : '';

    var alreadySent = false;
    try {
      alreadySent = window.sessionStorage.getItem(SESSION_VISIT_KEY) === '1';
    } catch (_) {}

    if (!alreadySent) {
      try {
        window.sessionStorage.setItem(SESSION_VISIT_KEY, '1');
      } catch (_) {}
      sendTrack({
        type: 'visit',
        visitorId: visitorId,
        screen: screenSize,
        path: window.location.pathname || '/'
      });
    }

    document.querySelectorAll('a[href="/SIWARNA.apk"]').forEach(function (linkEl) {
      linkEl.addEventListener('click', function () {
        sendTrack({
          type: 'download',
          visitorId: visitorId,
          screen: screenSize,
          version: '1.9.8'
        });
      });
    });
  }

  document.addEventListener('DOMContentLoaded', function () {
    initThemeSwitcher();
    initInteractivePhoneDemo();
    initVisitorAndDownloadTracking();
  });
})();
