const {
  verifyAdminCredentials,
  signSessionToken,
  setSessionCookie,
  verifySameOriginPost,
  isRateLimited,
  recordFailedLogin,
  clearFailedLogins,
  readJsonBody,
  setNoStoreJsonHeaders
} = require('./_lib/auth');

module.exports = async function handler(req, res) {
  setNoStoreJsonHeaders(res);
  if (req.method !== 'POST') {
    res.status(405).json({ ok: false, error: 'Method not allowed' });
    return;
  }
  if (!verifySameOriginPost(req)) {
    res.status(403).json({ ok: false, error: 'Permintaan lintas origin ditolak.' });
    return;
  }
  if (isRateLimited(req)) {
    res.status(429).json({ ok: false, error: 'Terlalu banyak percobaan gagal. Coba lagi dalam 5 menit.' });
    return;
  }

  try {
    const body = await readJsonBody(req);
    const username = String(body.username || '').trim();
    const password = String(body.password || '');

    if (!username || !password) {
      res.status(400).json({ ok: false, error: 'Username dan kata sandi wajib diisi.' });
      return;
    }

    if (!process.env.ADMIN_PASSWORD_HASH && !process.env.ADMIN_PASSWORD) {
      res.status(503).json({ ok: false, error: 'Konfigurasi login admin di server belum diatur.' });
      return;
    }

    if (!verifyAdminCredentials(username, password)) {
      recordFailedLogin(req);
      res.status(401).json({ ok: false, error: 'Username atau kata sandi admin salah.' });
      return;
    }

    clearFailedLogins(req);
    const canonicalUser = (process.env.ADMIN_USERNAME || username).trim();
    const token = signSessionToken(canonicalUser);
    setSessionCookie(req, res, token);
    res.status(200).json({ ok: true, username: canonicalUser });
  } catch (err) {
    res.status(500).json({ ok: false, error: 'Terjadi kesalahan saat proses masuk.' });
  }
};
