const {
  signSessionToken,
  setSessionCookie,
  verifySameOriginPost,
  isRateLimited,
  recordFailedLogin,
  clearFailedLogins,
  readJsonBody,
  setNoStoreJsonHeaders
} = require('./_lib/auth');
const {
  hasFirebaseAuthConfigured,
  isValidEmailFormat,
  verifyFirebaseAdminSignIn
} = require('./_lib/firebase-auth');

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
    const email = String(body.email || body.username || '').trim();
    const password = String(body.password || '');

    if (!email || !password) {
      res.status(400).json({ ok: false, error: 'Email admin dan kata sandi wajib diisi.' });
      return;
    }

    if (!hasFirebaseAuthConfigured()) {
      res.status(503).json({
        ok: false,
        error: 'Autentikasi Firebase Admin belum dikonfigurasi di server.'
      });
      return;
    }

    if (!isValidEmailFormat(email)) {
      res.status(400).json({ ok: false, error: 'Masukkan alamat email admin yang valid.' });
      return;
    }

    const includeToken = Boolean(body.includeToken);
    const sessionTtl = includeToken ? (7 * 24 * 60 * 60) : undefined;

    try {
      const fbAdmin = await verifyFirebaseAdminSignIn(email, password);
      clearFailedLogins(req);
      const token = signSessionToken(fbAdmin.email, sessionTtl);
      setSessionCookie(req, res, token);
      const payload = { ok: true, username: fbAdmin.email, authMode: 'firebase' };
      if (includeToken) payload.token = token;
      res.status(200).json(payload);
    } catch (err) {
      recordFailedLogin(req);
      res.status(err && err.status ? err.status : 401).json({
        ok: false,
        error: (err && err.message) || 'Email atau kata sandi admin salah.'
      });
    }
  } catch (err) {
    res.status(500).json({ ok: false, error: 'Terjadi kesalahan saat proses masuk.' });
  }
};
