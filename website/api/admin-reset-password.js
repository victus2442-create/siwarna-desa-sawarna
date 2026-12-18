const {
  verifySameOriginPost,
  isRateLimited,
  recordFailedLogin,
  readJsonBody,
  setNoStoreJsonHeaders
} = require('./_lib/auth');
const {
  hasFirebaseAuthConfigured,
  normalizeEmail,
  isValidEmailFormat,
  isAuthorizedAdminAccount,
  sendAdminPasswordReset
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
    res.status(429).json({ ok: false, error: 'Terlalu banyak permintaan. Coba lagi dalam 5 menit.' });
    return;
  }

  try {
    if (!hasFirebaseAuthConfigured()) {
      res.status(503).json({
        ok: false,
        error: 'Reset kata sandi memerlukan FIREBASE_WEB_API_KEY di Vercel Environment Variables.'
      });
      return;
    }

    const body = await readJsonBody(req);
    const email = normalizeEmail(body.email || body.username || '');
    if (!isValidEmailFormat(email)) {
      res.status(400).json({ ok: false, error: 'Masukkan alamat email admin yang valid.' });
      return;
    }

    recordFailedLogin(req);
    const allowed = await isAuthorizedAdminAccount({ email }).catch(() => false);
    if (allowed) {
      try {
        await sendAdminPasswordReset(email);
      } catch (err) {
        if (!err || !String(err.firebaseCode || '').includes('EMAIL_NOT_FOUND')) {
          throw err;
        }
      }
    }

    res.status(200).json({
      ok: true,
      message: 'Jika email tersebut terdaftar sebagai Admin resmi SIWARNA, tautan atur ulang kata sandi telah dikirim oleh Firebase ke email Anda.'
    });
  } catch (err) {
    res.status(err && err.status ? err.status : 500).json({
      ok: false,
      error: (err && err.message) || 'Gagal memproses permintaan reset kata sandi.'
    });
  }
};
