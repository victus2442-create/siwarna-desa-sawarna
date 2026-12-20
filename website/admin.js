(function () {
  'use strict';

  var THEME_STORAGE_KEY = 'siwarna-portal-theme';
  var state = {
    authenticated: false,
    username: '',
    firebaseAuthEnabled: false,
    data: null,
    pendingBanDeviceId: '',
    pendingAction: null,
    confirmCooldownTimer: null,
    confirmCooldownRemaining: 0
  };

  function safeGetStoredScheme() {
    try {
      var val = window.localStorage.getItem(THEME_STORAGE_KEY);
      return (val === 'light' || val === 'dark' || val === 'light dark') ? val : 'light dark';
    } catch (_) {
      return 'light dark';
    }
  }

  function applyColorScheme(mode) {
    var root = document.documentElement;
    var labelEl = document.getElementById('tvThemeModeLabel');
    root.setAttribute('data-theme', mode);
    if (labelEl) {
      labelEl.textContent = mode === 'dark' ? 'Tema: Gelap' : mode === 'light' ? 'Tema: Terang' : 'Tema: Sistem';
    }
  }

  function initThemeSwitcher() {
    applyColorScheme(safeGetStoredScheme());
    var btn = document.getElementById('btnThemeMode');
    if (btn) {
      btn.addEventListener('click', function () {
        var cur = safeGetStoredScheme();
        var next = cur === 'light dark' ? 'dark' : cur === 'dark' ? 'light' : 'light dark';
        try { window.localStorage.setItem(THEME_STORAGE_KEY, next); } catch (_) {}
        applyColorScheme(next);
      });
    }
  }

  function formatDateTime(ts) {
    if (!ts || !Number.isFinite(Number(ts))) return '-';
    try {
      return new Intl.DateTimeFormat('id-ID', {
        dateStyle: 'medium',
        timeStyle: 'short'
      }).format(new Date(Number(ts)));
    } catch (_) {
      return String(ts);
    }
  }

  function showToast(msg, isError) {
    var toast = document.getElementById('adminActionToast');
    if (!toast) return;
    toast.textContent = msg;
    toast.setAttribute('data-error', isError ? 'true' : 'false');
    toast.hidden = false;
  }

  function setAuthScreen(isAuthenticated, username) {
    state.authenticated = isAuthenticated;
    state.username = username || '';
    document.getElementById('adminAuthChecking').hidden = true;
    document.getElementById('adminLoginSection').hidden = isAuthenticated;
    document.getElementById('adminDashboardSection').hidden = !isAuthenticated;
    document.getElementById('btnAdminLogout').hidden = !isAuthenticated;
    var idEl = document.getElementById('tvAdminIdentity');
    if (idEl && username) idEl.textContent = username;
  }

  function createEl(tag, className, text) {
    var el = document.createElement(tag);
    if (className) el.className = className;
    if (text !== undefined && text !== null) el.textContent = String(text);
    return el;
  }

  function createEmptyRow(colSpan, msg) {
    var tr = document.createElement('tr');
    var td = document.createElement('td');
    td.colSpan = colSpan;
    td.className = 'cell-secondary';
    td.textContent = msg;
    tr.appendChild(td);
    return tr;
  }

  function renderSummary(summary, appUpdate) {
    document.getElementById('kpiTotalVisits').textContent = String(summary.totalVisits || 0);
    document.getElementById('kpiUniqueVisitors').textContent = (summary.uniqueVisitors || 0) + ' pengunjung unik';
    document.getElementById('kpiTotalDownloads').textContent = String(summary.totalDownloads || 0);
    document.getElementById('kpiLastDownload').textContent = summary.lastDownloadAt
      ? ('Terakhir: ' + formatDateTime(summary.lastDownloadAt))
      : 'Belum ada klik unduhan';
    document.getElementById('kpiTotalDevices').textContent = String(summary.totalDevices || 0);
    document.getElementById('kpiBannedDevices').textContent = (summary.bannedDevices || 0) + ' perangkat diblokir';

    var verName = appUpdate && appUpdate.latestVersionName ? ('v' + appUpdate.latestVersionName) : 'v1.9.14';
    document.getElementById('kpiActiveUpdate').textContent = verName;
    document.getElementById('kpiUpdateState').textContent = appUpdate && appUpdate.updateEnabled
      ? (appUpdate.forceUpdate ? 'Wajib Update Aktif' : 'Dialog Update Aktif')
      : 'Dialog update nonaktif';

    var tabEmergBtn = document.getElementById('btnTabEmergencies');
    if (tabEmergBtn) {
      var activeCount = Number(summary.activeSosCount || 0);
      tabEmergBtn.textContent = activeCount > 0 ? ('Pantauan SOS (' + activeCount + ' Aktif)') : 'Pantauan SOS';
    }
  }

  function getActiveSosCountByDevice() {
    var map = Object.create(null);
    var emergencies = (state.data && state.data.emergencies) || [];
    emergencies.forEach(function (e) {
      if (e && e.userId && String(e.status || '').toLowerCase() === 'aktif') {
        map[e.userId] = (map[e.userId] || 0) + 1;
      }
    });
    return map;
  }

  function renderDevicesTable() {
    var tbody = document.getElementById('devicesTableBody');
    var q = (document.getElementById('deviceSearchInput').value || '').trim().toLowerCase();
    var devices = (state.data && state.data.devices) || [];
    var activeSosByDev = getActiveSosCountByDevice();
    var filtered = devices.filter(function (d) {
      if (!q) return true;
      var hay = [d.userName, d.rt, d.rw, d.desa, d.deviceModel, d.deviceId, d.key].join(' ').toLowerCase();
      return hay.indexOf(q) !== -1;
    });

    if (!filtered.length) {
      tbody.replaceChildren(createEmptyRow(7, 'Belum ada perangkat warga terdaftar atau cocok dengan pencarian.'));
      return;
    }

    var frag = document.createDocumentFragment();
    filtered.forEach(function (d) {
      var tr = document.createElement('tr');
      var devId = d.deviceId || d.key || '';

      var th = document.createElement('th');
      th.setAttribute('scope', 'row');
      th.appendChild(createEl('div', 'cell-primary', d.userName || 'Warga'));
      th.appendChild(createEl('div', 'cell-secondary', 'RT ' + (d.rt || '01') + ' / RW ' + (d.rw || '05') + ' • ' + (d.desa || 'Sawarna')));
      tr.appendChild(th);

      var tdModel = document.createElement('td');
      tdModel.appendChild(createEl('div', 'cell-primary', d.deviceModel || 'Perangkat Android'));
      tdModel.appendChild(createEl('div', 'cell-secondary', 'v' + (d.appVersionName || '-') + ' (Code ' + (d.appVersionCode || '-') + ')'));
      tr.appendChild(tdModel);

      var tdId = document.createElement('td');
      tdId.appendChild(createEl('span', 'cell-mono', devId));
      tr.appendChild(tdId);

      var tdSeen = document.createElement('td');
      tdSeen.textContent = formatDateTime(d.lastSeenAt);
      tr.appendChild(tdSeen);

      var tdStatus = document.createElement('td');
      var statusPills = createEl('div', 'row-status-pills');
      var badge = createEl('span', d.banned ? 'status-pill status-pill-ban' : 'status-pill status-pill-ok', d.banned ? 'DIBLOKIR' : 'AKTIF');
      statusPills.appendChild(badge);
      if (activeSosByDev[devId] > 0) {
        statusPills.appendChild(createEl('span', 'status-pill status-pill-ban', 'SOS AKTIF'));
      }
      tdStatus.appendChild(statusPills);
      tr.appendChild(tdStatus);

      var tdReason = document.createElement('td');
      if (d.banned) {
        if (d.banReason) {
          tdReason.appendChild(createEl('span', 'ban-reason-text', d.banReason));
        } else {
          tdReason.appendChild(createEl('span', 'cell-secondary', 'Tanpa alasan'));
        }
      } else {
        tdReason.appendChild(createEl('span', 'cell-secondary', '—'));
      }
      tr.appendChild(tdReason);

      var tdActions = document.createElement('td');
      var rowActions = createEl('div', 'row-actions');

      if (activeSosByDev[devId] > 0) {
        var btnStopSos = createEl('button', 'btn-table-action btn-table-stop-sos', 'Hentikan SOS');
        btnStopSos.type = 'button';
        btnStopSos.addEventListener('click', function () {
          openConfirmAction(
            'Hentikan SOS Pengguna?',
            'Sinyal SOS aktif milik "' + (d.userName || devId) + '" akan langsung dihentikan di server dan di HP pengirim.',
            function () {
              performAdminAction({ action: 'stop_user_sos', deviceId: devId }, 'Sinyal SOS pengguna berhasil dihentikan');
            }
          );
        });
        rowActions.appendChild(btnStopSos);
      }

      if (d.banned) {
        var btnUnban = createEl('button', 'btn-table-action btn-table-unban', 'Buka Blokir');
        btnUnban.type = 'button';
        btnUnban.addEventListener('click', function () {
          openConfirmAction('Buka Blokir Perangkat?', 'Perangkat milik "' + (d.userName || devId) + '" akan diizinkan kembali mengirim SOS.', function () {
            performAdminAction({ action: 'unban_device', deviceId: devId }, 'Blokir perangkat dibuka');
          });
        });
        rowActions.appendChild(btnUnban);
      } else {
        var btnBan = createEl('button', 'btn-table-action btn-table-ban', 'Ban Device');
        btnBan.type = 'button';
        btnBan.addEventListener('click', function () {
          openBanDialog(devId, d.userName || 'Warga');
        });
        rowActions.appendChild(btnBan);
      }

      var btnDel = createEl('button', 'btn-table-action', 'Hapus');
      btnDel.type = 'button';
      btnDel.addEventListener('click', function () {
        openConfirmAction('Hapus Catatan Perangkat?', 'Hapus perangkat "' + (d.userName || devId) + '" dari daftar Firebase?', function () {
          performAdminAction({ action: 'delete_device', deviceId: devId }, 'Catatan perangkat dihapus');
        });
      });
      rowActions.appendChild(btnDel);

      tdActions.appendChild(rowActions);
      tr.appendChild(tdActions);
      frag.appendChild(tr);
    });
    tbody.replaceChildren(frag);
  }

  function renderGithubAndUpdateForm(appUpdate, githubData) {
    var box = document.getElementById('githubReleaseSummary');
    var latestRel = githubData && githubData.releases && githubData.releases.length ? githubData.releases[0] : null;

    if (!latestRel) {
      box.replaceChildren(createEl('div', 'cell-secondary', 'Tidak dapat memuat rilis GitHub saat ini. Anda tetap bisa mengisi formulir update secara manual.'));
    } else {
      var frag = document.createDocumentFragment();
      frag.appendChild(createEl('div', 'cell-primary', latestRel.name || latestRel.tagName));
      frag.appendChild(createEl('div', 'cell-secondary', 'Tag: ' + latestRel.tagName + ' • Dipublikasikan: ' + formatDateTime(Date.parse(latestRel.publishedAt))));
      if (latestRel.apkName) {
        var mb = (Number(latestRel.apkSize || 0) / (1024 * 1024)).toFixed(2);
        frag.appendChild(createEl('div', '', 'Asset APK: ' + latestRel.apkName + ' (' + mb + ' MB • ' + (latestRel.apkDownloadCount || 0) + ' unduhan GitHub)'));
      }
      if (latestRel.body) {
        frag.appendChild(createEl('div', 'github-release-notes', latestRel.body));
      }
      box.replaceChildren(frag);
    }

    var cfg = appUpdate || {};
    document.getElementById('chkUpdateEnabled').checked = Boolean(cfg.updateEnabled);
    document.getElementById('chkForceUpdate').checked = Boolean(cfg.forceUpdate);
    document.getElementById('inpVersionName').value = cfg.latestVersionName || '1.9.14';
    document.getElementById('inpVersionCode').value = String(cfg.latestVersionCode || 55);
    document.getElementById('inpApkUrl').value = cfg.apkUrl || 'https://siwarna-desa-sawarna.vercel.app/SIWARNA.apk';
    document.getElementById('inpReleasePageUrl').value = cfg.releasePageUrl || 'https://github.com/victus2442-create/siwarna-desa-sawarna/releases/latest';
    document.getElementById('inpReleaseNotes').value = cfg.releaseNotes || '';
    refreshUpdateTargetHint();
  }

  function getMaxInstalledVersionCode() {
    var devices = (state.data && state.data.devices) || [];
    var maxCode = 0;
    devices.forEach(function (d) {
      var code = Number(d && d.appVersionCode);
      if (Number.isFinite(code) && code > maxCode) {
        maxCode = code;
      }
    });
    return maxCode;
  }

  function refreshUpdateTargetHint() {
    var hintEl = document.getElementById('tvUpdateTargetHint');
    var btnSave = document.getElementById('btnSaveUpdateConfig');
    var chkEnabled = document.getElementById('chkUpdateEnabled');
    var inpCode = document.getElementById('inpVersionCode');
    if (!hintEl || !chkEnabled || !inpCode) return;

    var maxDeviceCode = getMaxInstalledVersionCode();
    var targetCode = parseInt(inpCode.value, 10) || 0;
    var enabled = Boolean(chkEnabled.checked);

    if (btnSave) {
      btnSave.textContent = enabled
        ? 'Terbitkan Dialog Update Sekarang'
        : 'Simpan Pengaturan (Dialog Nonaktif)';
    }

    if (!enabled) {
      hintEl.setAttribute('data-tone', 'info');
      hintEl.textContent = 'Dialog update sedang NONAKTIF. Centang kotak di bawah sebelum menyimpan agar aplikasi HP menampilkan dialog pembaruan.';
    } else if (maxDeviceCode > 0 && targetCode <= maxDeviceCode) {
      hintEl.setAttribute('data-tone', 'warn');
      hintEl.textContent = 'Perhatian: Perangkat terdaftar sudah memakai Code ' + maxDeviceCode + '. Isi Version Code lebih tinggi (misal ' + (maxDeviceCode + 1) + ') agar HP tersebut memunculkan dialog update.';
    } else {
      hintEl.setAttribute('data-tone', 'ok');
      hintEl.textContent = maxDeviceCode > 0
        ? ('Siap terbit! Semua perangkat dengan Code di bawah ' + targetCode + ' (termasuk Code ' + maxDeviceCode + ') akan memunculkan dialog update.')
        : ('Siap terbit! Semua perangkat dengan Code di bawah ' + targetCode + ' akan memunculkan dialog update.');
    }
  }

  function renderVisitorsTable() {
    var tbody = document.getElementById('visitorsTableBody');
    var visitors = (state.data && state.data.visitors) || [];
    if (!visitors.length) {
      tbody.replaceChildren(createEmptyRow(6, 'Belum ada pengunjung website yang tercatat.'));
      return;
    }

    var frag = document.createDocumentFragment();
    visitors.forEach(function (v) {
      var tr = document.createElement('tr');
      var th = document.createElement('th');
      th.setAttribute('scope', 'row');
      th.className = 'cell-mono';
      th.textContent = v.visitorId || v.key || '-';
      tr.appendChild(th);

      var tdDev = document.createElement('td');
      tdDev.textContent = v.deviceSummary || '-';
      tr.appendChild(tdDev);

      var tdScreen = document.createElement('td');
      tdScreen.textContent = v.screen || '-';
      tr.appendChild(tdScreen);

      var tdCount = document.createElement('td');
      tdCount.textContent = (v.visitCount || 1) + 'x';
      tr.appendChild(tdCount);

      var tdDl = document.createElement('td');
      var dlBadge = createEl(
        'span',
        v.downloaded ? 'status-pill status-pill-ok' : 'status-pill status-pill-neutral',
        v.downloaded ? ('Unduh (' + (v.downloadCount || 1) + 'x)') : 'Hanya Lihat'
      );
      tdDl.appendChild(dlBadge);
      tr.appendChild(tdDl);

      var tdSeen = document.createElement('td');
      tdSeen.textContent = formatDateTime(v.lastSeenAt);
      tr.appendChild(tdSeen);

      frag.appendChild(tr);
    });
    tbody.replaceChildren(frag);
  }

  function renderEmergenciesTable() {
    var tbody = document.getElementById('emergenciesTableBody');
    var list = (state.data && state.data.emergencies) || [];
    if (!list.length) {
      tbody.replaceChildren(createEmptyRow(5, 'Belum ada laporan SOS di Firebase RTDB.'));
      return;
    }

    var frag = document.createDocumentFragment();
    list.forEach(function (e) {
      var tr = document.createElement('tr');
      var th = document.createElement('th');
      th.setAttribute('scope', 'row');
      th.appendChild(createEl('div', 'cell-primary', e.userName || 'Warga'));
      th.appendChild(createEl('div', 'cell-secondary', 'RT ' + (e.rt || '01') + '/RW ' + (e.rw || '05')));
      tr.appendChild(th);

      var tdCat = document.createElement('td');
      tdCat.textContent = e.category || 'Darurat Umum';
      tr.appendChild(tdCat);

      var tdTime = document.createElement('td');
      tdTime.textContent = formatDateTime(e.timestamp);
      tr.appendChild(tdTime);

      var isAktif = String(e.status || '').toLowerCase() === 'aktif';
      var tdStatus = document.createElement('td');
      tdStatus.appendChild(createEl('span', isAktif ? 'status-pill status-pill-ban' : 'status-pill status-pill-ok', isAktif ? 'AKTIF' : 'SELESAI'));
      tr.appendChild(tdStatus);

      var tdAct = document.createElement('td');
      var actions = createEl('div', 'row-actions');
      if (isAktif && (e.key || e.incidentUid)) {
        var incKey = e.incidentUid || e.key;
        var btnEnd = createEl('button', 'btn-table-action btn-table-stop-sos', 'Hentikan SOS');
        btnEnd.type = 'button';
        btnEnd.addEventListener('click', function () {
          openConfirmAction('Hentikan SOS & Selesaikan?', 'Hentikan sinyal SOS milik "' + (e.userName || 'Warga') + '" di server dan di HP pengirim?', function () {
            performAdminAction({ action: 'resolve_sos', incidentKey: incKey, userId: e.userId || '' }, 'Sinyal SOS dihentikan & ditandai selesai');
          });
        });
        actions.appendChild(btnEnd);
      }
      if (e.userId && e.userId !== '_diag_probe_') {
        var btnBanSender = createEl('button', 'btn-table-action btn-table-ban', 'Ban Pengirim');
        btnBanSender.type = 'button';
        btnBanSender.addEventListener('click', function () {
          openBanDialog(e.userId, e.userName || 'Warga');
        });
        actions.appendChild(btnBanSender);
      }
      tdAct.appendChild(actions);
      tr.appendChild(tdAct);
      frag.appendChild(tr);
    });
    tbody.replaceChildren(frag);
  }

  function renderAdminsTable() {
    var tbody = document.getElementById('adminsTableBody');
    if (!tbody) return;
    var list = (state.data && state.data.admins) || [];
    if (!list.length) {
      tbody.replaceChildren(createEmptyRow(4, 'Belum ada email admin tambahan di allowlist Firebase. Tambahkan akun di formulir samping atau via ADMIN_ALLOWED_EMAILS di Vercel.'));
      return;
    }

    var frag = document.createDocumentFragment();
    list.forEach(function (a) {
      var tr = document.createElement('tr');
      var th = document.createElement('th');
      th.setAttribute('scope', 'row');
      th.textContent = a.email || a.key || '-';
      tr.appendChild(th);

      var tdSrc = document.createElement('td');
      var srcLabel = a.source === 'env' ? 'Vercel Env' : a.source === 'env+rtdb' ? 'Vercel + Firebase' : 'Firebase RTDB';
      tdSrc.appendChild(createEl('span', a.source === 'env' ? 'status-pill status-pill-ok' : 'status-pill status-pill-neutral', srcLabel));
      tr.appendChild(tdSrc);

      var tdMeta = document.createElement('td');
      tdMeta.textContent = a.addedAt ? (a.addedBy + ' • ' + formatDateTime(a.addedAt)) : (a.addedBy || 'Vercel Env');
      tr.appendChild(tdMeta);

      var tdAct = document.createElement('td');
      var actions = createEl('div', 'row-actions');

      var btnReset = createEl('button', 'btn-table-action', 'Kirim Reset');
      btnReset.type = 'button';
      btnReset.addEventListener('click', function () {
        performAdminAction({ action: 'send_admin_reset', email: a.email }, 'Tautan reset kata sandi dikirim ke ' + a.email);
      });
      actions.appendChild(btnReset);

      if (a.removable && a.email !== state.username) {
        var btnRemove = createEl('button', 'btn-table-action btn-table-ban', 'Hapus');
        btnRemove.type = 'button';
        btnRemove.addEventListener('click', function () {
          openConfirmAction(
            'Hapus Akses Admin?',
            'Email "' + a.email + '" tidak akan bisa lagi masuk ke Panel Admin SIWARNA.',
            function () {
              performAdminAction({ action: 'remove_admin', key: a.key, email: a.email }, 'Akses admin untuk ' + a.email + ' dihapus');
            }
          );
        });
        actions.appendChild(btnRemove);
      }

      tdAct.appendChild(actions);
      tr.appendChild(tdAct);
      frag.appendChild(tr);
    });
    tbody.replaceChildren(frag);
  }

  function loadDashboardData(showFeedback) {
    return window.fetch('/api/admin-data', { cache: 'no-store' })
      .then(function (resp) {
        if (resp.status === 401) {
          setAuthScreen(false);
          throw new Error('UNAUTH');
        }
        return resp.json();
      })
      .then(function (json) {
        if (!json || !json.ok) {
          throw new Error((json && json.error) || 'Gagal memuat data admin.');
        }
        state.data = json;
        renderSummary(json.summary || {}, json.appUpdate || {});
        renderDevicesTable();
        renderGithubAndUpdateForm(json.appUpdate || {}, json.github || {});
        renderVisitorsTable();
        renderEmergenciesTable();
        renderAdminsTable();
        if (showFeedback) showToast('Data dashboard berhasil disegarkan.', false);
      })
      .catch(function (err) {
        if (err && err.message === 'UNAUTH') return;
        showToast((err && err.message) || 'Gagal memuat data Firebase.', true);
      });
  }

  function performAdminAction(payload, successMsg) {
    return window.fetch('/api/admin-actions', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload)
    })
      .then(function (resp) {
        if (resp.status === 401) {
          setAuthScreen(false);
          throw new Error('Sesi berakhir. Silakan login kembali.');
        }
        return resp.json();
      })
      .then(function (json) {
        if (!json || !json.ok) {
          throw new Error((json && json.error) || 'Gagal menjalankan aksi admin.');
        }
        showToast(json.note || successMsg || 'Berhasil disimpan.', false);
        return loadDashboardData(false).then(function () { return true; });
      })
      .catch(function (err) {
        showToast((err && err.message) || 'Gagal memproses permintaan.', true);
        return false;
      });
  }

  function openBanDialog(deviceId, userName) {
    var dialog = document.getElementById('banDeviceDialog');
    var desc = document.getElementById('banDialogDesc');
    var inp = document.getElementById('inpBanReason');
    state.pendingBanDeviceId = deviceId;
    desc.textContent = 'Perangkat milik "' + userName + '" (' + deviceId + ') tidak akan bisa mengirim SOS atau membunyikan alarm darurat.';
    inp.value = '';
    if (typeof dialog.showModal === 'function') {
      dialog.showModal();
    }
  }

  function clearConfirmCooldown() {
    if (state.confirmCooldownTimer) {
      window.clearInterval(state.confirmCooldownTimer);
      state.confirmCooldownTimer = null;
    }
    state.confirmCooldownRemaining = 0;
  }

  function renderConfirmCooldownButton(btn, seconds) {
    if (!btn) return;
    if (seconds > 0) {
      btn.setAttribute('aria-disabled', 'true');
      btn.textContent = 'Ya, Lanjutkan (' + seconds + ' dtk)';
    } else {
      btn.removeAttribute('aria-disabled');
      btn.textContent = 'Ya, Lanjutkan';
    }
  }

  function openConfirmAction(title, descText, onConfirm) {
    var dialog = document.getElementById('confirmActionDialog');
    var confirmBtn = document.getElementById('btnConfirmActionSubmit');
    document.getElementById('confirmDialogTitle').textContent = title;
    document.getElementById('confirmDialogDesc').textContent = descText;
    clearConfirmCooldown();
    state.pendingAction = onConfirm;
    state.confirmCooldownRemaining = 5;
    renderConfirmCooldownButton(confirmBtn, state.confirmCooldownRemaining);
    if (typeof dialog.showModal === 'function') {
      dialog.showModal();
    }
    state.confirmCooldownTimer = window.setInterval(function () {
      state.confirmCooldownRemaining = Math.max(0, state.confirmCooldownRemaining - 1);
      renderConfirmCooldownButton(confirmBtn, state.confirmCooldownRemaining);
      if (state.confirmCooldownRemaining <= 0) {
        clearConfirmCooldown();
      }
    }, 1000);
  }

  function initDialogs() {
    var banDialog = document.getElementById('banDeviceDialog');
    if (banDialog) {
      banDialog.addEventListener('close', function () {
        var result = banDialog.returnValue;
        banDialog.returnValue = '';
        if (result === 'confirm' && state.pendingBanDeviceId) {
          var reason = (document.getElementById('inpBanReason').value || '').trim();
          var targetId = state.pendingBanDeviceId;
          state.pendingBanDeviceId = '';
          performAdminAction({ action: 'ban_device', deviceId: targetId, banReason: reason }, 'Perangkat berhasil diblokir (Ban)');
        }
      });
    }

    var confirmDialog = document.getElementById('confirmActionDialog');
    var confirmForm = document.getElementById('confirmActionForm');
    var confirmBtn = document.getElementById('btnConfirmActionSubmit');
    if (confirmBtn) {
      confirmBtn.addEventListener('click', function (e) {
        if (state.confirmCooldownRemaining > 0) {
          e.preventDefault();
        }
      });
    }
    if (confirmForm) {
      confirmForm.addEventListener('submit', function (e) {
        if (state.confirmCooldownRemaining > 0 && e.submitter === confirmBtn) {
          e.preventDefault();
        }
      });
    }
    if (confirmDialog) {
      confirmDialog.addEventListener('close', function () {
        var blockedByCooldown = state.confirmCooldownRemaining > 0;
        clearConfirmCooldown();
        renderConfirmCooldownButton(confirmBtn, 0);
        var result = confirmDialog.returnValue;
        confirmDialog.returnValue = '';
        var cb = state.pendingAction;
        state.pendingAction = null;
        if (!blockedByCooldown && result === 'confirm' && typeof cb === 'function') {
          cb();
        }
      });
    }
  }

  function initTabs() {
    var tabs = Array.prototype.slice.call(document.querySelectorAll('[data-admin-tab]'));
    var panels = Array.prototype.slice.call(document.querySelectorAll('.admin-panel'));
    function activate(tabBtn) {
      var targetId = tabBtn.getAttribute('data-admin-tab');
      tabs.forEach(function (t) {
        var active = t === tabBtn;
        t.classList.toggle('admin-tab-active', active);
        t.setAttribute('aria-selected', active ? 'true' : 'false');
        t.setAttribute('tabindex', active ? '0' : '-1');
      });
      panels.forEach(function (p) {
        p.hidden = p.id !== targetId;
      });
    }
    tabs.forEach(function (btn, idx) {
      btn.addEventListener('click', function () { activate(btn); });
      btn.addEventListener('keydown', function (ev) {
        if (ev.key === 'ArrowRight') {
          ev.preventDefault();
          var next = tabs[(idx + 1) % tabs.length];
          activate(next);
          next.focus();
        } else if (ev.key === 'ArrowLeft') {
          ev.preventDefault();
          var prev = tabs[(idx - 1 + tabs.length) % tabs.length];
          activate(prev);
          prev.focus();
        }
      });
    });
  }

  function initFormsAndActions() {
    var loginForm = document.getElementById('adminLoginForm');
    var userInput = document.getElementById('adminUsername');
    var passInput = document.getElementById('adminPassword');
    var statusEl = document.getElementById('adminLoginStatus');
    var submitBtn = document.getElementById('btnLoginSubmit');
    var togglePwBtn = document.getElementById('btnTogglePassword');
    var forgotBtn = document.getElementById('btnForgotPassword');

    if (togglePwBtn && passInput) {
      togglePwBtn.addEventListener('click', function () {
        var isHidden = passInput.type === 'password';
        passInput.type = isHidden ? 'text' : 'password';
        togglePwBtn.setAttribute('aria-pressed', isHidden ? 'true' : 'false');
        togglePwBtn.textContent = isHidden ? 'Sembunyikan' : 'Tampilkan';
      });
    }

    function showLoginStatus(msg, isSuccess) {
      statusEl.textContent = msg;
      if (isSuccess) {
        statusEl.setAttribute('data-tone', 'ok');
      } else {
        statusEl.removeAttribute('data-tone');
      }
      statusEl.hidden = false;
    }

    function clearFieldError(inputEl) {
      inputEl.removeAttribute('aria-invalid');
      statusEl.hidden = true;
    }
    userInput.addEventListener('input', function () { clearFieldError(userInput); });
    passInput.addEventListener('input', function () { clearFieldError(passInput); });

    userInput.addEventListener('blur', function () {
      var val = userInput.value.trim();
      if (val && state.firebaseAuthEnabled && val.indexOf('@') === -1) {
        userInput.setAttribute('aria-invalid', 'true');
      }
    });

    if (forgotBtn) {
      forgotBtn.addEventListener('click', function () {
        var em = userInput.value.trim();
        if (!em || em.indexOf('@') === -1) {
          userInput.setAttribute('aria-invalid', 'true');
          showLoginStatus('Masukkan alamat email admin terlebih dahulu untuk mengirim tautan reset kata sandi.', false);
          userInput.focus();
          return;
        }
        forgotBtn.disabled = true;
        window.fetch('/api/admin-reset-password', {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ email: em })
        })
          .then(function (resp) { return resp.json(); })
          .then(function (json) {
            if (!json || !json.ok) {
              showLoginStatus((json && json.error) || 'Gagal mengirim tautan reset kata sandi.', false);
              return;
            }
            showLoginStatus(json.message || 'Tautan reset kata sandi telah dikirim ke email Anda.', true);
          })
          .catch(function () {
            showLoginStatus('Gagal menghubungi server reset kata sandi.', false);
          })
          .finally(function () {
            forgotBtn.disabled = false;
          });
      });
    }

    loginForm.addEventListener('submit', function (ev) {
      ev.preventDefault();
      var u = userInput.value.trim();
      var p = passInput.value;
      if (!u) {
        userInput.setAttribute('aria-invalid', 'true');
        showLoginStatus('Mohon isi email admin.', false);
        userInput.focus();
        return;
      }
      if (state.firebaseAuthEnabled && !/^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/.test(u)) {
        userInput.setAttribute('aria-invalid', 'true');
        showLoginStatus('Masukkan format email admin yang valid.', false);
        userInput.focus();
        return;
      }
      if (!p) {
        passInput.setAttribute('aria-invalid', 'true');
        showLoginStatus('Mohon isi kata sandi admin.', false);
        passInput.focus();
        return;
      }

      submitBtn.disabled = true;
      submitBtn.textContent = 'Memeriksa...';
      statusEl.hidden = true;

      window.fetch('/api/admin-login', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ email: u, username: u, password: p })
      })
        .then(function (resp) { return resp.json(); })
        .then(function (json) {
          if (!json || !json.ok) {
            showLoginStatus((json && json.error) || 'Login gagal.', false);
            passInput.focus();
            return;
          }
          passInput.value = '';
          setAuthScreen(true, json.username);
          loadDashboardData(false);
        })
        .catch(function () {
          showLoginStatus('Gagal terhubung ke server login.', false);
        })
        .finally(function () {
          submitBtn.disabled = false;
          submitBtn.textContent = 'Masuk ke Panel Admin';
        });
    });

    document.getElementById('btnAdminLogout').addEventListener('click', function () {
      window.fetch('/api/admin-logout', { method: 'POST' })
        .finally(function () {
          state.data = null;
          setAuthScreen(false, '');
        });
    });

    document.getElementById('btnRefreshDashboard').addEventListener('click', function () {
      loadDashboardData(true);
    });

    document.getElementById('deviceSearchInput').addEventListener('input', renderDevicesTable);

    document.getElementById('chkUpdateEnabled').addEventListener('change', refreshUpdateTargetHint);
    document.getElementById('inpVersionCode').addEventListener('input', refreshUpdateTargetHint);

    document.getElementById('btnApplyGithubRelease').addEventListener('click', function () {
      var rel = state.data && state.data.github && state.data.github.releases && state.data.github.releases[0];
      if (!rel) {
        showToast('Data rilis GitHub tidak tersedia.', true);
        return;
      }
      var cleanVer = String(rel.tagName || '').replace(/^v/i, '').trim() || '1.9.14';
      var currentCode = Number(document.getElementById('inpVersionCode').value || 55);
      var parsedNum = cleanVer.split('.').map(function (n) { return parseInt(n, 10) || 0; });
      if (parsedNum.length >= 3 && parsedNum[0] === 1 && parsedNum[1] === 9) {
        var mappedCode = 41 + parsedNum[2];
        if (mappedCode > currentCode) currentCode = mappedCode;
      }
      document.getElementById('chkUpdateEnabled').checked = true;
      document.getElementById('inpVersionName').value = cleanVer;
      document.getElementById('inpVersionCode').value = String(currentCode);
      if (rel.apkUrl) document.getElementById('inpApkUrl').value = rel.apkUrl;
      if (rel.htmlUrl) document.getElementById('inpReleasePageUrl').value = rel.htmlUrl;
      if (rel.body) document.getElementById('inpReleaseNotes').value = rel.body;
      refreshUpdateTargetHint();
      showToast('Info rilis GitHub (' + rel.tagName + ') disalin ke formulir. Klik "Terbitkan Dialog Update Sekarang" untuk mengaktifkan.', false);
    });

    document.getElementById('appUpdateForm').addEventListener('submit', function (ev) {
      ev.preventDefault();
      var versionCode = parseInt(document.getElementById('inpVersionCode').value, 10);
      var versionName = document.getElementById('inpVersionName').value.trim();
      if (!Number.isInteger(versionCode) || versionCode < 1) {
        showToast('Version Code harus berupa angka bulat.', true);
        document.getElementById('inpVersionCode').focus();
        return;
      }
      if (!versionName) {
        showToast('Nama versi wajib diisi.', true);
        document.getElementById('inpVersionName').focus();
        return;
      }
      performAdminAction({
        action: 'save_update',
        updateEnabled: document.getElementById('chkUpdateEnabled').checked,
        forceUpdate: document.getElementById('chkForceUpdate').checked,
        latestVersionCode: versionCode,
        latestVersionName: versionName,
        apkUrl: document.getElementById('inpApkUrl').value.trim(),
        releasePageUrl: document.getElementById('inpReleasePageUrl').value.trim(),
        releaseNotes: document.getElementById('inpReleaseNotes').value.trim(),
        githubTag: 'v' + versionName
      }, 'Konfigurasi pembaruan aplikasi berhasil diterbitkan ke Firebase');
    });

    var addAdminForm = document.getElementById('addAdminForm');
    if (addAdminForm) {
      addAdminForm.addEventListener('submit', function (ev) {
        ev.preventDefault();
        var emailEl = document.getElementById('inpNewAdminEmail');
        var pwEl = document.getElementById('inpNewAdminPassword');
        var email = (emailEl.value || '').trim().toLowerCase();
        var pw = pwEl.value || '';
        if (!/^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/.test(email)) {
          showToast('Masukkan email admin yang valid.', true);
          emailEl.focus();
          return;
        }
        if (pw && pw.length < 6) {
          showToast('Kata sandi awal minimal 6 karakter.', true);
          pwEl.focus();
          return;
        }
        performAdminAction({
          action: 'add_admin',
          email: email,
          initialPassword: pw
        }, 'Akun admin ' + email + ' berhasil diotorisasi').then(function (ok) {
          if (ok) {
            emailEl.value = '';
            pwEl.value = '';
          }
        });
      });
    }
  }

  document.addEventListener('DOMContentLoaded', function () {
    initThemeSwitcher();
    initDialogs();
    initTabs();
    initFormsAndActions();

    window.fetch('/api/admin-session', { cache: 'no-store' })
      .then(function (resp) { return resp.json(); })
      .then(function (json) {
        state.firebaseAuthEnabled = Boolean(json && json.firebaseAuthEnabled);
        var hintEl = document.getElementById('usernameHint');
        if (hintEl) {
          hintEl.textContent = state.firebaseAuthEnabled
            ? 'Masuk dengan akun email & kata sandi admin resmi Firebase Authentication.'
            : 'FIREBASE_WEB_API_KEY belum terpasang di Vercel — sementara masih bisa masuk memakai kredensial server.';
        }
        if (json && json.authenticated) {
          setAuthScreen(true, json.username);
          loadDashboardData(false);
        } else {
          setAuthScreen(false, '');
        }
      })
      .catch(function () {
        setAuthScreen(false, '');
      });
  });
})();
