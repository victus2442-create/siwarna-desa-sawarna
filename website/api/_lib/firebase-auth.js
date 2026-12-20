const crypto = require('crypto');
const { sanitizeKey, rtdbGet, rtdbPatch, rtdbDelete } = require('./firebase');

const IDENTITY_TOOLKIT_BASE = 'https://identitytoolkit.googleapis.com/v1';

function getFirebaseWebApiKey() {
  return String(process.env.FIREBASE_WEB_API_KEY || '').trim();
}

function hasFirebaseAuthConfigured() {
  return Boolean(getFirebaseWebApiKey());
}

function normalizeEmail(raw) {
  return String(raw || '').trim().toLowerCase();
}

function isValidEmailFormat(raw) {
  return /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/.test(normalizeEmail(raw));
}

function getEnvAllowedEmails() {
  const raw = String(process.env.ADMIN_ALLOWED_EMAILS || '');
  const set = new Set();
  for (const part of raw.split(/[,;\n\r]+/)) {
    const clean = normalizeEmail(part);
    if (clean && isValidEmailFormat(clean)) {
      set.add(clean);
    }
  }
  return set;
}

function mapFirebaseAuthError(codeRaw) {
  const code = String(codeRaw || '').toUpperCase();
  if (code.includes('INVALID_LOGIN_CREDENTIALS') || code.includes('INVALID_PASSWORD') || code.includes('EMAIL_NOT_FOUND')) {
    return 'Email atau kata sandi Firebase Auth tidak valid.';
  }
  if (code.includes('USER_DISABLED')) {
    return 'Akun admin ini dinonaktifkan di Firebase Authentication.';
  }
  if (code.includes('TOO_MANY_ATTEMPTS_TRY_LATER') || code.includes('RESET_PASSWORD_EXCEED_LIMIT')) {
    return 'Terlalu banyak percobaan di Firebase. Tunggu beberapa saat lalu coba lagi.';
  }
  if (code.includes('EMAIL_EXISTS')) {
    return 'Email tersebut sudah terdaftar di Firebase Authentication.';
  }
  if (code.includes('WEAK_PASSWORD')) {
    return 'Kata sandi minimal harus 6 karakter.';
  }
  if (code.includes('OPERATION_NOT_ALLOWED')) {
    return 'Metode login Email/Password belum diaktifkan di Firebase Console.';
  }
  return 'Autentikasi Firebase gagal (' + (code || 'UNKNOWN') + ').';
}

async function callIdentityToolkit(endpoint, payload) {
  const apiKey = getFirebaseWebApiKey();
  if (!apiKey) {
    const err = new Error('FIREBASE_WEB_API_KEY belum dikonfigurasi di server Vercel.');
    err.status = 503;
    throw err;
  }
  const url = `${IDENTITY_TOOLKIT_BASE}/${endpoint}?key=${encodeURIComponent(apiKey)}`;
  const resp = await fetch(url, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json; charset=UTF-8' },
    body: JSON.stringify(payload || {})
  });
  const data = await resp.json().catch(() => ({}));
  if (!resp.ok) {
    const rawCode = data && data.error && data.error.message ? data.error.message : `HTTP_${resp.status}`;
    const err = new Error(mapFirebaseAuthError(rawCode));
    err.firebaseCode = rawCode;
    err.status = resp.status >= 400 && resp.status < 500 ? 401 : 502;
    throw err;
  }
  return data;
}

async function readRtdbAdminAllowlist() {
  const raw = await rtdbGet('users/admin_allowlist').catch(() => null);
  return raw && typeof raw === 'object' ? raw : {};
}

function isEntryActiveForUser(allowlist, uid, email) {
  const normEmail = normalizeEmail(email);
  const emailKey = sanitizeKey(normEmail);

  if (uid && Object.prototype.hasOwnProperty.call(allowlist, uid)) {
    const v = allowlist[uid];
    if (v === true || (v && typeof v === 'object' && v.active !== false)) return true;
  }
  if (emailKey && Object.prototype.hasOwnProperty.call(allowlist, emailKey)) {
    const v = allowlist[emailKey];
    if (v === true || (v && typeof v === 'object' && v.active !== false)) return true;
  }
  for (const key of Object.keys(allowlist)) {
    const v = allowlist[key];
    if (!v || typeof v !== 'object') continue;
    if (v.active !== false && normalizeEmail(v.email) === normEmail) {
      return true;
    }
  }
  return false;
}

async function isAuthorizedAdminAccount({ uid = '', email = '', customClaims = null } = {}) {
  if (customClaims && (customClaims.admin === true || customClaims.role === 'admin')) {
    return true;
  }
  const normEmail = normalizeEmail(email);
  if (normEmail && getEnvAllowedEmails().has(normEmail)) {
    return true;
  }
  const allowlist = await readRtdbAdminAllowlist();
  return isEntryActiveForUser(allowlist, uid, normEmail);
}

async function verifyFirebaseAdminSignIn(email, password) {
  const normEmail = normalizeEmail(email);
  const signInData = await callIdentityToolkit('accounts:signInWithPassword', {
    email: normEmail,
    password: String(password || ''),
    returnSecureToken: true
  });

  const uid = String(signInData.localId || '');
  const resolvedEmail = normalizeEmail(signInData.email || normEmail);
  let customClaims = {};

  if (signInData.idToken) {
    const lookup = await callIdentityToolkit('accounts:lookup', { idToken: signInData.idToken });
    const userObj = lookup && Array.isArray(lookup.users) ? lookup.users[0] : null;
    if (!userObj || userObj.disabled) {
      const err = new Error('Akun admin ini dinonaktifkan di Firebase Authentication.');
      err.status = 403;
      throw err;
    }
    if (userObj.customAttributes) {
      try {
        customClaims = JSON.parse(userObj.customAttributes) || {};
      } catch (_) {
        customClaims = {};
      }
    }
  }

  const authorized = await isAuthorizedAdminAccount({
    uid,
    email: resolvedEmail,
    customClaims
  });
  if (!authorized) {
    const err = new Error('Email ini terautentikasi di Firebase, tetapi belum terdaftar sebagai Admin SIWARNA resmi.');
    err.status = 403;
    throw err;
  }

  return { uid, email: resolvedEmail };
}

async function sendAdminPasswordReset(email) {
  const normEmail = normalizeEmail(email);
  await callIdentityToolkit('accounts:sendOobCode', {
    requestType: 'PASSWORD_RESET',
    email: normEmail
  });
}

async function listAuthorizedAdmins() {
  const envEmails = getEnvAllowedEmails();
  const allowlist = await readRtdbAdminAllowlist();
  const byEmail = new Map();

  for (const email of envEmails) {
    byEmail.set(email, {
      key: sanitizeKey(email),
      email,
      source: 'env',
      addedBy: 'Vercel Env',
      addedAt: 0,
      removable: false
    });
  }

  for (const key of Object.keys(allowlist)) {
    const item = allowlist[key];
    if (!item || typeof item !== 'object' || item.active === false) continue;
    const email = normalizeEmail(item.email || key);
    if (!email || !isValidEmailFormat(email)) continue;
    const existing = byEmail.get(email);
    byEmail.set(email, {
      key,
      email,
      source: existing ? 'env+rtdb' : 'rtdb',
      addedBy: item.addedBy || 'admin',
      addedAt: Number(item.addedAt || 0),
      removable: !envEmails.has(email)
    });
  }

  return Array.from(byEmail.values()).sort((a, b) => a.email.localeCompare(b.email));
}

async function ensureFirebaseAuthAccountExists(email) {
  const normEmail = normalizeEmail(email);
  const tempPassword = crypto.randomBytes(18).toString('base64url') + 'A1!';
  try {
    await callIdentityToolkit('accounts:signUp', {
      email: normEmail,
      password: tempPassword,
      returnSecureToken: false
    });
    return { created: true };
  } catch (err) {
    if (err && String(err.firebaseCode || '').includes('EMAIL_EXISTS')) {
      return { created: false };
    }
    throw err;
  }
}

async function authorizeOrCreateAdminUser({ email, initialPassword, addedBy }) {
  const normEmail = normalizeEmail(email);
  if (!isValidEmailFormat(normEmail)) {
    const err = new Error('Format email admin tidak valid.');
    err.status = 400;
    throw err;
  }

  const key = sanitizeKey(normEmail);
  const now = Date.now();
  let authActionNote = 'Email ditambahkan ke daftar Admin resmi.';

  if (hasFirebaseAuthConfigured()) {
    const cleanPass = String(initialPassword || '');
    if (cleanPass) {
      if (cleanPass.length < 6) {
        const err = new Error('Kata sandi awal minimal 6 karakter.');
        err.status = 400;
        throw err;
      }
      try {
        await callIdentityToolkit('accounts:signUp', {
          email: normEmail,
          password: cleanPass,
          returnSecureToken: false
        });
        authActionNote = 'Akun Firebase Auth baru dibuat & diizinkan sebagai Admin.';
      } catch (err) {
        if (err && String(err.firebaseCode || '').includes('EMAIL_EXISTS')) {
          authActionNote = 'Akun Firebase yang sudah ada diizinkan masuk sebagai Admin.';
        } else {
          throw err;
        }
      }
    } else {
      const { created } = await ensureFirebaseAuthAccountExists(normEmail);
      await sendAdminPasswordReset(normEmail);
      authActionNote = created
        ? 'Akun Firebase dibuat & tautan atur kata sandi dikirim ke email (cek Inbox/Spam).'
        : 'Admin diizinkan & tautan reset kata sandi dikirim ke email (cek Inbox/Spam).';
    }
  }

  await rtdbPatch(`users/admin_allowlist/${encodeURIComponent(key)}`, {
    email: normEmail,
    active: true,
    addedBy: String(addedBy || 'admin'),
    addedAt: now
  });

  return { key, email: normEmail, note: authActionNote };
}

async function removeAuthorizedAdmin(rawKeyOrEmail) {
  const key = sanitizeKey(normalizeEmail(rawKeyOrEmail));
  if (!key) {
    const err = new Error('Kunci admin tidak valid.');
    err.status = 400;
    throw err;
  }
  await rtdbDelete(`users/admin_allowlist/${encodeURIComponent(key)}`);
  return key;
}

module.exports = {
  hasFirebaseAuthConfigured,
  normalizeEmail,
  isValidEmailFormat,
  isAuthorizedAdminAccount,
  verifyFirebaseAdminSignIn,
  ensureFirebaseAuthAccountExists,
  sendAdminPasswordReset,
  listAuthorizedAdmins,
  authorizeOrCreateAdminUser,
  removeAuthorizedAdmin
};
