const crypto = require('crypto');

const SESSION_TTL_SECONDS = 8 * 60 * 60; // 8 jam
const LOGIN_WINDOW_MS = 5 * 60 * 1000;
const MAX_FAILED_LOGINS = 8;
const failedAttemptsByIp = new Map();

function getSessionSecret() {
  const envSecret = process.env.ADMIN_SESSION_SECRET || '';
  if (envSecret.length >= 16) return envSecret;
  if (process.env.ADMIN_PASSWORD_HASH) {
    return crypto.createHash('sha256').update(`siwarna-session:${process.env.ADMIN_PASSWORD_HASH}`).digest('hex');
  }
  return '';
}

function getCookieName(req) {
  const host = String(req.headers['x-forwarded-host'] || req.headers.host || '').toLowerCase();
  const isLocal = host.startsWith('localhost') || host.startsWith('127.0.0.1');
  return isLocal ? 'siwarna_admin' : '__Host-siwarna_admin';
}

function isSecureContext(req) {
  const proto = String(req.headers['x-forwarded-proto'] || '').toLowerCase();
  const host = String(req.headers['x-forwarded-host'] || req.headers.host || '').toLowerCase();
  const isLocal = host.startsWith('localhost') || host.startsWith('127.0.0.1');
  return proto === 'https' || !isLocal;
}

function parseCookies(req) {
  const raw = String(req.headers.cookie || '');
  const out = {};
  if (!raw) return out;
  for (const part of raw.split(';')) {
    const idx = part.indexOf('=');
    if (idx <= 0) continue;
    const key = part.slice(0, idx).trim();
    const val = part.slice(idx + 1).trim();
    try {
      out[key] = decodeURIComponent(val);
    } catch (_) {
      out[key] = val;
    }
  }
  return out;
}

function timingSafeStringEqual(a, b) {
  const bufA = Buffer.from(String(a || ''), 'utf8');
  const bufB = Buffer.from(String(b || ''), 'utf8');
  if (bufA.length !== bufB.length) return false;
  return crypto.timingSafeEqual(bufA, bufB);
}

function verifyPasswordHash(plainPassword, storedHash) {
  const parts = String(storedHash || '').split('$');
  if (parts.length !== 3 || parts[0] !== 'scrypt') return false;
  const [, saltHex, hashHex] = parts;
  if (!saltHex || !hashHex) return false;
  const expected = Buffer.from(hashHex, 'hex');
  const derived = crypto.scryptSync(String(plainPassword || ''), saltHex, expected.length);
  if (derived.length !== expected.length) return false;
  return crypto.timingSafeEqual(derived, expected);
}

function verifyAdminCredentials(username, password) {
  const expectedUser = (process.env.ADMIN_USERNAME || 'admin').trim();
  const userMatches = timingSafeStringEqual(String(username || '').trim().toLowerCase(), expectedUser.toLowerCase());

  const hashEnv = process.env.ADMIN_PASSWORD_HASH || '';
  const plainEnv = process.env.ADMIN_PASSWORD || '';
  let passMatches = false;
  if (hashEnv) {
    passMatches = verifyPasswordHash(password, hashEnv);
  } else if (plainEnv) {
    passMatches = timingSafeStringEqual(password, plainEnv);
  }
  return userMatches && passMatches;
}

function signSessionToken(username, ttlSeconds = SESSION_TTL_SECONDS) {
  const secret = getSessionSecret();
  if (!secret) throw new Error('Server session secret belum dikonfigurasi.');
  const nowSec = Math.floor(Date.now() / 1000);
  const safeTtl = Math.max(300, Math.min(Number(ttlSeconds) || SESSION_TTL_SECONDS, 30 * 24 * 60 * 60));
  const payload = {
    sub: String(username || 'admin'),
    iat: nowSec,
    exp: nowSec + safeTtl
  };
  const encodedPayload = Buffer.from(JSON.stringify(payload), 'utf8').toString('base64url');
  const sig = crypto.createHmac('sha256', secret).update(encodedPayload).digest('base64url');
  return `${encodedPayload}.${sig}`;
}

function verifySessionToken(token) {
  const secret = getSessionSecret();
  if (!secret || !token || typeof token !== 'string') return null;
  const dotIdx = token.indexOf('.');
  if (dotIdx <= 0) return null;
  const encodedPayload = token.slice(0, dotIdx);
  const providedSig = token.slice(dotIdx + 1);
  const expectedSig = crypto.createHmac('sha256', secret).update(encodedPayload).digest('base64url');
  if (!timingSafeStringEqual(providedSig, expectedSig)) return null;
  try {
    const payload = JSON.parse(Buffer.from(encodedPayload, 'base64url').toString('utf8'));
    if (!payload || !payload.exp || Math.floor(Date.now() / 1000) >= Number(payload.exp)) {
      return null;
    }
    return payload;
  } catch (_) {
    return null;
  }
}

function readAuthenticatedAdmin(req) {
  const authHeader = String(req.headers.authorization || '').trim();
  if (authHeader.toLowerCase().startsWith('bearer ')) {
    const bearerToken = authHeader.slice(7).trim();
    const verifiedBearer = verifySessionToken(bearerToken);
    if (verifiedBearer) return verifiedBearer;
  }
  const cookies = parseCookies(req);
  const token = cookies[getCookieName(req)];
  return verifySessionToken(token);
}

function setSessionCookie(req, res, token) {
  const name = getCookieName(req);
  const flags = [
    `${name}=${encodeURIComponent(token)}`,
    'Path=/',
    'HttpOnly',
    'SameSite=Lax',
    `Max-Age=${SESSION_TTL_SECONDS}`
  ];
  if (isSecureContext(req)) flags.push('Secure');
  res.setHeader('Set-Cookie', flags.join('; '));
}

function clearSessionCookie(req, res) {
  const name = getCookieName(req);
  const flags = [
    `${name}=`,
    'Path=/',
    'HttpOnly',
    'SameSite=Lax',
    'Max-Age=0'
  ];
  if (isSecureContext(req)) flags.push('Secure');
  res.setHeader('Set-Cookie', flags.join('; '));
}

function verifySameOriginPost(req) {
  const fetchSite = String(req.headers['sec-fetch-site'] || '').toLowerCase();
  if (fetchSite && fetchSite !== 'same-origin' && fetchSite !== 'none') {
    return false;
  }
  const origin = req.headers.origin;
  const host = String(req.headers['x-forwarded-host'] || req.headers.host || '').toLowerCase();
  if (origin && host) {
    try {
      const originHost = new URL(origin).host.toLowerCase();
      if (originHost !== host) return false;
    } catch (_) {
      return false;
    }
  }
  return true;
}

function getClientKey(req) {
  const xff = String(req.headers['x-forwarded-for'] || '').split(',')[0].trim();
  return xff || 'unknown';
}

function isRateLimited(req) {
  const key = getClientKey(req);
  const now = Date.now();
  const list = (failedAttemptsByIp.get(key) || []).filter((ts) => now - ts < LOGIN_WINDOW_MS);
  failedAttemptsByIp.set(key, list);
  return list.length >= MAX_FAILED_LOGINS;
}

function recordFailedLogin(req) {
  const key = getClientKey(req);
  const now = Date.now();
  const list = (failedAttemptsByIp.get(key) || []).filter((ts) => now - ts < LOGIN_WINDOW_MS);
  list.push(now);
  failedAttemptsByIp.set(key, list);
}

function clearFailedLogins(req) {
  failedAttemptsByIp.delete(getClientKey(req));
}

function readJsonBody(req) {
  if (req.body && typeof req.body === 'object') return Promise.resolve(req.body);
  return new Promise((resolve, reject) => {
    let raw = '';
    req.on('data', (chunk) => {
      raw += chunk;
      if (raw.length > 65536) {
        reject(new Error('Payload terlalu besar'));
      }
    });
    req.on('end', () => {
      if (!raw) return resolve({});
      try {
        resolve(JSON.parse(raw));
      } catch (e) {
        reject(new Error('JSON tidak valid'));
      }
    });
    req.on('error', reject);
  });
}

function setNoStoreJsonHeaders(res) {
  res.setHeader('Content-Type', 'application/json; charset=UTF-8');
  res.setHeader('Cache-Control', 'no-store');
  res.setHeader('Vary', 'Sec-Fetch-Dest, Sec-Fetch-Mode, Sec-Fetch-Site, Cookie');
}

module.exports = {
  verifyAdminCredentials,
  signSessionToken,
  readAuthenticatedAdmin,
  setSessionCookie,
  clearSessionCookie,
  verifySameOriginPost,
  isRateLimited,
  recordFailedLogin,
  clearFailedLogins,
  readJsonBody,
  setNoStoreJsonHeaders
};
