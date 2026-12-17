const FIREBASE_RTDB_URL = 'https://chatme-4fb9a-default-rtdb.asia-southeast1.firebasedatabase.app';

function sanitizeKey(raw) {
  return String(raw || '')
    .trim()
    .replace(/[.#$\[\]/\s]+/g, '_')
    .slice(0, 128);
}

function normalizePath(path) {
  const clean = String(path || '').replace(/^\/+/, '');
  return `${FIREBASE_RTDB_URL}/${clean}.json`;
}

async function rtdbRequest(path, method = 'GET', body = undefined, extraHeaders = {}) {
  const url = normalizePath(path);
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
  const clean = String(path || '').replace(/^\/+/, '');
  const url = `${FIREBASE_RTDB_URL}/${clean}.json${queryString ? `?${queryString}` : ''}`;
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
