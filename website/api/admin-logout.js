const { clearSessionCookie, verifySameOriginPost, setNoStoreJsonHeaders } = require('./_lib/auth');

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
  clearSessionCookie(req, res);
  res.setHeader('Clear-Site-Data', '"cookies", "storage", "cache"');
  res.status(200).json({ ok: true });
};
