const crypto = require('crypto');

const FIREBASE_RTDB_URL = 'https://chatme-4fb9a-default-rtdb.asia-southeast1.firebasedatabase.app';

let cachedAccessToken = null;
let cachedAccessTokenExpiryMs = 0;

function base64UrlEncode(input) {
  return Buffer.from(input)
    .toString('base64')
    .replace(/=/g, '')
    .replace(/\+/g, '-')
    .replace(/\//g, '_');
}

function parseServiceAccountFromEnv() {
  const raw = String(process.env.FIREBASE_SERVICE_ACCOUNT_JSON || '').trim();
  if (!raw) return null;
  try {
    const jsonText = raw.startsWith('{') ? raw : Buffer.from(raw, 'base64').toString('utf8');
    const parsed = JSON.parse(jsonText);
    if (parsed && parsed.client_email && parsed.private_key) {
      return parsed;
    }
  } catch (_) {
    return null;
  }
  return null;
}

async function getFirebaseAuthQuerySuffix() {
  const serviceAccount = parseServiceAccountFromEnv();
  if (serviceAccount) {
    const nowMs = Date.now();
    if (cachedAccessToken && nowMs < cachedAccessTokenExpiryMs - 60000) {
      return `access_token=${encodeURIComponent(cachedAccessToken)}`;
    }
    const iat = Math.floor(nowMs / 1000);
    const exp = iat + 3600;
    const header = base64UrlEncode(JSON.stringify({ alg: 'RS256', typ: 'JWT' }));
    const claims = base64UrlEncode(JSON.stringify({
      iss: serviceAccount.client_email,
      scope: 'https://www.googleapis.com/auth/firebase.database https://www.googleapis.com/auth/userinfo.email',
      aud: serviceAccount.token_uri || 'https://oauth2.googleapis.com/token',
      exp,
      iat
    }));
    const unsignedJwt = `${header}.${claims}`;
    const signer = crypto.createSign('RSA-SHA256');
    signer.update(unsignedJwt);
    const signature = base64UrlEncode(signer.sign(serviceAccount.private_key));
    const assertion = `${unsignedJwt}.${signature}`;

    const tokenResp = await fetch(serviceAccount.token_uri || 'https://oauth2.googleapis.com/token', {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: `grant_type=urn%3Aietf%3Aparams%3Aoauth%3Agrant-type%3Ajwt-bearer&assertion=${encodeURIComponent(assertion)}`
    });
    if (!tokenResp.ok) {
      throw new Error(`Firebase OAuth2 token exchange failed (${tokenResp.status})`);
    }
    const tokenJson = await tokenResp.json();
    cachedAccessToken = tokenJson.access_token;
    cachedAccessTokenExpiryMs = nowMs + (Number(tokenJson.expires_in || 3600) * 1000);
    return `access_token=${encodeURIComponent(cachedAccessToken)}`;
  }

  const dbSecret = String(process.env.FIREBASE_DATABASE_SECRET || '').trim();
  if (dbSecret) {
    return `auth=${encodeURIComponent(dbSecret)}`;
  }
  return '';
}

function sanitizeKey(raw) {
  return String(raw || '')
    .trim()
    .replace(/[.#$\[\]/\s]+/g, '_')
    .slice(0, 128);
}

async function buildAuthorizedUrl(path, queryString = '') {
  const clean = String(path || '').replace(/^\/+/, '');
  const authQuery = await getFirebaseAuthQuerySuffix();
  const parts = [];
  if (queryString) parts.push(queryString);
  if (authQuery) parts.push(authQuery);
  return `${FIREBASE_RTDB_URL}/${clean}.json${parts.length ? `?${parts.join('&')}` : ''}`;
}

async function rtdbRequest(path, method = 'GET', body = undefined, extraHeaders = {}) {
  const url = await buildAuthorizedUrl(path);
  const headers = { ...extraHeaders };
  const init = { method, headers };
  if (body !== undefined) {
    headers['Content-Type'] = 'application/json; charset=UTF-8';
    init.body = JSON.stringify(body);
  }
  const resp = await fetch(url, init);
  const etag = resp.headers.get('etag');
  const text = await resp.text();
  let data = null;
  if (text && text !== 'null') {
    try {
      data = JSON.parse(text);
    } catch (_) {
      data = text;
    }
  }
  if (!resp.ok) {
    const err = new Error(`Firebase RTDB ${method} ${path} failed (${resp.status})`);
    err.status = resp.status;
    err.data = data;
    throw err;
  }
  return { data, etag };
}

async function rtdbQuery(path, queryString) {
  const url = await buildAuthorizedUrl(path, queryString);
  const resp = await fetch(url, { method: 'GET' });
  const text = await resp.text();
  if (!resp.ok) {
    const err = new Error(`Firebase RTDB query ${path} failed (${resp.status})`);
    err.status = resp.status;
    throw err;
  }
  if (!text || text === 'null') return null;
  return JSON.parse(text);
}

async function rtdbGet(path) {
  const res = await rtdbRequest(path, 'GET');
  return res.data;
}

async function rtdbPut(path, body) {
  const res = await rtdbRequest(path, 'PUT', body);
  return res.data;
}

async function rtdbPatch(path, body) {
  const res = await rtdbRequest(path, 'PATCH', body);
  return res.data;
}

async function rtdbDelete(path) {
  const res = await rtdbRequest(path, 'DELETE');
  return res.data;
}

async function rtdbIncrementCounter(path, delta = 1) {
  for (let attempt = 0; attempt < 4; attempt++) {
    const { data, etag } = await rtdbRequest(path, 'GET', undefined, { 'X-Firebase-ETag': 'true' });
    const current = typeof data === 'number' && Number.isFinite(data) ? data : 0;
    const nextVal = current + delta;
    try {
      const headers = etag ? { 'if-match': etag } : {};
      await rtdbRequest(path, 'PUT', nextVal, headers);
      return nextVal;
    } catch (err) {
      if (err && err.status === 412 && attempt < 3) {
        continue;
      }
      throw err;
    }
  }
  return 0;
}

module.exports = {
  FIREBASE_RTDB_URL,
  sanitizeKey,
  rtdbQuery,
  rtdbGet,
  rtdbPut,
  rtdbPatch,
  rtdbDelete,
  rtdbIncrementCounter
};
