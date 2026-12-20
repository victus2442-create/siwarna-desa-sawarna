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
    const identifier = String(body.email || body.username || '').trim();
    const password = String(body.password || '');

    if (!identifier || !password) {
      res.status(400).json({ ok: false, error: 'Email admin dan kata sandi wajib diisi.' });
      return;
    }

    const firebaseReady = hasFirebaseAuthConfigured();
    const legacyConfigured = Boolean(process.env.ADMIN_PASSWORD_HASH || process.env.ADMIN_PASSWORD);
    const legacyDisabled = String(process.env.DISABLE_LEGACY_ADMIN_LOGIN || '').toLowerCase() === 'true';
    const looksLikeEmail = identifier.includes('@');

    const includeToken = Boolean(body.includeToken);
    const sessionTtl = includeToken ? (7 * 24 * 60 * 60) : undefined;

    if (firebaseReady && (looksLikeEmail || legacyDisabled || !legacyConfigured)) {
      if (!isValidEmailFormat(identifier)) {
        res.status(400).json({ ok: false, error: 'Masukkan alamat email admin yang valid.' });
        return;
      }
      try {
        const fbAdmin = await verifyFirebaseAdminSignIn(identifier, password);
        clearFailedLogins(req);
        const token = signSessionToken(fbAdmin.email, sessionTtl);
        setSessionCookie(req, res, token);
        const payload = { ok: true, username: fbAdmin.email, authMode: 'firebase' };
        if (includeToken) payload.token = token;
        res.status(200).json(payload);
        return;
      } catch (err) {
        recordFailedLogin(req);
        res.status(err && err.status ? err.status : 401).json({
          ok: false,
          error: (err && err.message) || 'Email atau kata sandi admin salah.'
        });
        return;
      }
    }

    if (looksLikeEmail && !firebaseReady) {
      res.status(503).json({
        ok: false,
        error: 'Login email Firebase belum aktif karena FIREBASE_WEB_API_KEY belum ditambahkan di Vercel Environment Variables.'
      });
      return;
    }

    if (!legacyConfigured || legacyDisabled) {
      res.status(503).json({ ok: false, error: 'Konfigurasi login admin di server belum diatur.' });
      return;
    }

    if (!verifyAdminCredentials(identifier, password)) {
      recordFailedLogin(req);
      res.status(401).json({ ok: false, error: 'Username/email atau kata sandi admin salah.' });
      return;
    }

    clearFailedLogins(req);
    const canonicalUser = (process.env.ADMIN_USERNAME || identifier).trim();
    const token = signSessionToken(canonicalUser, sessionTtl);
    setSessionCookie(req, res, token);
    const payload = { ok: true, username: canonicalUser, authMode: 'legacy' };
    if (includeToken) payload.token = token;
    res.status(200).json(payload);
  } catch (err) {
    res.status(500).json({ ok: false, error: 'Terjadi kesalahan saat proses masuk.' });
  }
};
