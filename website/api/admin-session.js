const { readAuthenticatedAdmin, setNoStoreJsonHeaders } = require('./_lib/auth');
const { hasFirebaseAuthConfigured } = require('./_lib/firebase-auth');

module.exports = async function handler(req, res) {
  setNoStoreJsonHeaders(res);
  if (req.method !== 'GET') {
    res.status(405).json({ ok: false, error: 'Method not allowed' });
    return;
  }
  const firebaseAuthEnabled = hasFirebaseAuthConfigured();
  const session = readAuthenticatedAdmin(req);
  if (!session) {
    res.status(200).json({ authenticated: false, firebaseAuthEnabled });
    return;
  }
  res.status(200).json({
    authenticated: true,
    username: session.sub || 'admin',
    firebaseAuthEnabled
  });
};
