const { sanitizeKey, rtdbPatch, rtdbDelete } = require('./_lib/firebase');
const { readAuthenticatedAdmin, verifySameOriginPost, readJsonBody, setNoStoreJsonHeaders } = require('./_lib/auth');

function isAllowedSafeUrl(urlStr) {
  if (!urlStr) return true;
  if (urlStr.startsWith('/')) return true;
  return /^https:\/\/[a-z0-9.-]+/i.test(urlStr);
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
      const patch = { status: 'selesai', resolvedAt: now, resolvedByAdmin: adminName };
      await rtdbPatch(`emergencies/${encodeURIComponent(cleanId)}`, patch);
      await rtdbPatch(`emergencies/${encodeURIComponent('desa_' + cleanId)}`, patch).catch(() => null);
      res.status(200).json({ ok: true, action, incidentKey: cleanId });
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

    res.status(400).json({ ok: false, error: 'Aksi tidak dikenal.' });
  } catch (err) {
    res.status(500).json({ ok: false, error: 'Gagal menyimpan aksi ke Firebase' });
  }
};
