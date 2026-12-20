const { sanitizeKey, rtdbGet, rtdbQuery, rtdbPatch, rtdbDelete } = require('./_lib/firebase');
const { readAuthenticatedAdmin, verifySameOriginPost, readJsonBody, setNoStoreJsonHeaders } = require('./_lib/auth');
const {
  hasFirebaseAuthConfigured,
  normalizeEmail,
  isValidEmailFormat,
  isAuthorizedAdminAccount,
  ensureFirebaseAuthAccountExists,
  authorizeOrCreateAdminUser,
  removeAuthorizedAdmin,
  sendAdminPasswordReset
} = require('./_lib/firebase-auth');

function isAllowedSafeUrl(urlStr) {
  if (!urlStr) return true;
  if (urlStr.startsWith('/')) return true;
  return /^https:\/\/[a-z0-9.-]+/i.test(urlStr);
}

async function resolveEmergencyRecordIfExists(nodeKey, patch) {
  if (!nodeKey) return false;
  const existing = await rtdbGet(`emergencies/${encodeURIComponent(nodeKey)}`).catch(() => null);
  if (!existing || typeof existing !== 'object') return false;
  await rtdbPatch(`emergencies/${encodeURIComponent(nodeKey)}`, patch);
  return existing;
}

async function stopActiveEmergenciesForUser(safeUserId, patch) {
  if (!safeUserId) return 0;
  const query = `orderBy=${encodeURIComponent('"userId"')}&equalTo=${encodeURIComponent('"' + safeUserId + '"')}`;
  const rawMatches = await rtdbQuery('emergencies', query).catch(() => null);
  if (!rawMatches || typeof rawMatches !== 'object') return 0;

  let stoppedCount = 0;
  const tasks = [];
  for (const key of Object.keys(rawMatches)) {
    const item = rawMatches[key];
    if (!item || typeof item !== 'object') continue;
    if (String(item.status || '').toLowerCase() === 'aktif') {
      stoppedCount += 1;
      tasks.push(rtdbPatch(`emergencies/${encodeURIComponent(key)}`, patch).catch(() => null));
    }
  }
  await Promise.all(tasks);
  return stoppedCount;
}

module.exports = async function handler(req, res) {
  setNoStoreJsonHeaders(res);
  if (req.method !== 'POST') {
    res.status(405).json({ ok: false, error: 'Method not allowed' });
    return;
  }
  if (!verifySameOriginPost(req)) {
    res.status(403).json({ ok: false, error: 'Forbidden' });
    return;
  }

  const session = readAuthenticatedAdmin(req);
  if (!session) {
    res.status(401).json({ ok: false, error: 'Sesi admin berakhir. Silakan login ulang.' });
    return;
  }

  try {
    const body = await readJsonBody(req);
    const action = String(body.action || '');
    const adminName = String(session.sub || 'admin');
    const now = Date.now();

    if (action === 'ban_device' || action === 'unban_device') {
      const safeId = sanitizeKey(body.deviceId);
      if (!safeId) {
        res.status(400).json({ ok: false, error: 'ID perangkat wajib diisi.' });
        return;
      }
      const isBan = action === 'ban_device';
      const patch = isBan
        ? {
            deviceId: safeId,
            banned: true,
            banReason: String(body.banReason || 'Pelanggaran penggunaan darurat warga.').trim().slice(0, 220),
            bannedAt: now,
            bannedBy: adminName
          }
        : {
            deviceId: safeId,
            banned: false,
            banReason: '',
            unbannedAt: now,
            unbannedBy: adminName
          };
      await rtdbPatch(`users/devices/${encodeURIComponent(safeId)}`, patch);
      res.status(200).json({ ok: true, action, deviceId: safeId, banned: isBan });
      return;
    }

    if (action === 'delete_device') {
      const safeId = sanitizeKey(body.deviceId);
      if (!safeId) {
        res.status(400).json({ ok: false, error: 'ID perangkat tidak valid.' });
        return;
      }
      await rtdbDelete(`users/devices/${encodeURIComponent(safeId)}`);
      res.status(200).json({ ok: true, action, deviceId: safeId });
      return;
    }

    if (action === 'resolve_sos') {
      const pushId = sanitizeKey(body.incidentKey);
      if (!pushId) {
        res.status(400).json({ ok: false, error: 'Key laporan tidak valid.' });
        return;
      }
      const cleanId = pushId.replace(/^desa_/, '');
      const patch = {
        status: 'selesai',
        resolvedAt: now,
        resolvedByAdmin: adminName,
        stoppedByAdmin: true
      };
      const [primaryNode, desaNode] = await Promise.all([
        resolveEmergencyRecordIfExists(cleanId, patch),
        resolveEmergencyRecordIfExists('desa_' + cleanId, patch)
      ]);
      const targetUserId = sanitizeKey(
        body.userId || (primaryNode && primaryNode.userId) || (desaNode && desaNode.userId) || ''
      );
      if (targetUserId && targetUserId !== '_diag_probe_') {
        await Promise.all([
          stopActiveEmergenciesForUser(targetUserId, patch),
          rtdbPatch(`users/devices/${encodeURIComponent(targetUserId)}`, {
            sosStoppedAt: now,
            sosStoppedByAdmin: adminName
          }).catch(() => null)
        ]);
      }
      res.status(200).json({ ok: true, action, incidentKey: cleanId, userId: targetUserId });
      return;
    }

    if (action === 'stop_user_sos') {
      const safeId = sanitizeKey(body.deviceId);
      if (!safeId) {
        res.status(400).json({ ok: false, error: 'ID perangkat tidak valid.' });
        return;
      }
      const patch = {
        status: 'selesai',
        resolvedAt: now,
        resolvedByAdmin: adminName,
        stoppedByAdmin: true
      };
      const stoppedCount = await stopActiveEmergenciesForUser(safeId, patch);
      await rtdbPatch(`users/devices/${encodeURIComponent(safeId)}`, {
        deviceId: safeId,
        sosStoppedAt: now,
        sosStoppedByAdmin: adminName
      });
      res.status(200).json({ ok: true, action, deviceId: safeId, stoppedCount });
      return;
    }

    if (action === 'save_update') {
      const versionCode = Number(body.latestVersionCode);
      const versionName = String(body.latestVersionName || '').trim().slice(0, 40);
      const apkUrl = String(body.apkUrl || '').trim().slice(0, 300);
      const releasePageUrl = String(body.releasePageUrl || '').trim().slice(0, 300);
      const releaseNotes = String(body.releaseNotes || '').trim().slice(0, 1500);
      const githubTag = String(body.githubTag || '').trim().slice(0, 40);

      if (!Number.isInteger(versionCode) || versionCode < 1 || versionCode > 99999) {
        res.status(400).json({ ok: false, error: 'Version Code harus berupa bilangan bulat valid (1–99999).' });
        return;
      }
      if (!versionName) {
        res.status(400).json({ ok: false, error: 'Nama versi wajib diisi.' });
        return;
      }
      if (!isAllowedSafeUrl(apkUrl) || !isAllowedSafeUrl(releasePageUrl)) {
        res.status(400).json({ ok: false, error: 'URL APK / Release harus diawali https:// atau /.' });
        return;
      }

      const payload = {
        updateEnabled: Boolean(body.updateEnabled),
        forceUpdate: Boolean(body.forceUpdate),
        latestVersionCode: versionCode,
        latestVersionName: versionName,
        apkUrl: apkUrl || 'https://siwarna-desa-sawarna.vercel.app/SIWARNA.apk',
        releasePageUrl: releasePageUrl || 'https://github.com/victus2442-create/siwarna-desa-sawarna/releases/latest',
        releaseNotes,
        githubTag: githubTag || `v${versionName}`,
        updatedAt: now,
        updatedBy: adminName
      };
      await rtdbPatch('users/app_update', payload);
      res.status(200).json({ ok: true, action, appUpdate: payload });
      return;
    }

    if (action === 'add_admin') {
      try {
        const created = await authorizeOrCreateAdminUser({
          email: body.email,
          initialPassword: body.initialPassword || '',
          addedBy: adminName
        });
        res.status(200).json({ ok: true, action, ...created });
      } catch (err) {
        res.status(err && err.status ? err.status : 400).json({
          ok: false,
          error: (err && err.message) || 'Gagal menambahkan akun admin.'
        });
      }
      return;
    }

    if (action === 'remove_admin') {
      const targetEmail = normalizeEmail(body.email || '');
      if (targetEmail && targetEmail === normalizeEmail(adminName)) {
        res.status(400).json({ ok: false, error: 'Tidak dapat menghapus akun admin yang sedang Anda gunakan.' });
        return;
      }
      try {
        const key = await removeAuthorizedAdmin(body.key || targetEmail);
        res.status(200).json({ ok: true, action, key });
      } catch (err) {
        res.status(err && err.status ? err.status : 400).json({
          ok: false,
          error: (err && err.message) || 'Gagal menghapus admin.'
        });
      }
      return;
    }

    if (action === 'send_admin_reset') {
      if (!hasFirebaseAuthConfigured()) {
        res.status(503).json({ ok: false, error: 'FIREBASE_WEB_API_KEY belum dikonfigurasi di Vercel.' });
        return;
      }
      const targetEmail = normalizeEmail(body.email || '');
      if (!isValidEmailFormat(targetEmail)) {
        res.status(400).json({ ok: false, error: 'Email admin tidak valid.' });
        return;
      }
      try {
        const authorized = await isAuthorizedAdminAccount({ email: targetEmail });
        if (!authorized) {
          res.status(404).json({ ok: false, error: 'Email tersebut tidak ada di daftar Admin resmi.' });
          return;
        }
        await ensureFirebaseAuthAccountExists(targetEmail);
        await sendAdminPasswordReset(targetEmail);
        res.status(200).json({
          ok: true,
          action,
          email: targetEmail,
          note: 'Tautan reset kata sandi dikirim oleh Firebase ke ' + targetEmail + ' (cek Inbox maupun folder Spam).'
        });
      } catch (err) {
        res.status(err && err.status ? err.status : 400).json({
          ok: false,
          error: (err && err.message) || 'Gagal mengirim tautan reset kata sandi.'
        });
      }
      return;
    }

    res.status(400).json({ ok: false, error: 'Aksi tidak dikenal.' });
  } catch (err) {
    res.status(500).json({ ok: false, error: 'Gagal menyimpan aksi ke Firebase' });
  }
};
