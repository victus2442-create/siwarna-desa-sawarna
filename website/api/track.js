const { sanitizeKey, rtdbGet, rtdbPatch, rtdbIncrementCounter } = require('./_lib/firebase');
const { verifySameOriginPost, readJsonBody, setNoStoreJsonHeaders } = require('./_lib/auth');

function summarizeUserAgent(uaRaw) {
  const ua = String(uaRaw || '');
  let os = 'Perangkat Lain';
  if (/Android/i.test(ua)) os = 'Android';
  else if (/iPhone|iPad|iOS/i.test(ua)) os = 'iOS';
  else if (/Windows/i.test(ua)) os = 'Windows';
  else if (/Mac OS/i.test(ua)) os = 'macOS';
  else if (/Linux/i.test(ua)) os = 'Linux';

  let browser = 'Browser';
  if (/Edg\//i.test(ua)) browser = 'Edge';
  else if (/Chrome\//i.test(ua) && !/Chromium/i.test(ua)) browser = 'Chrome';
  else if (/Firefox\//i.test(ua)) browser = 'Firefox';
  else if (/Safari\//i.test(ua) && !/Chrome\//i.test(ua)) browser = 'Safari';

  return `${os} • ${browser}`;
}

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

  try {
    const body = await readJsonBody(req);
    const type = body.type === 'download' ? 'download' : 'visit';
    const rawVisitorId = String(body.visitorId || '').trim();
    const visitorId = sanitizeKey(rawVisitorId);
    if (!visitorId || visitorId.length < 8) {
      res.status(400).json({ ok: false, error: 'visitorId tidak valid' });
      return;
    }

    const now = Date.now();
    const uaSummary = summarizeUserAgent(req.headers['user-agent']);
    const screenInfo = String(body.screen || '').replace(/[^0-9x]/gi, '').slice(0, 20);
    const pagePath = String(body.path || '/').slice(0, 64);

    const existingVisitor = await rtdbGet(`users/visitor_logs/${encodeURIComponent(visitorId)}`);
    const isNewUnique = !existingVisitor;

    if (type === 'visit') {
      const totalVisits = await rtdbIncrementCounter('users/site_stats/totalVisits', 1);
      if (isNewUnique) {
        await rtdbIncrementCounter('users/site_stats/uniqueVisitors', 1);
      }
      await rtdbPatch('users/site_stats', { lastVisitAt: now });
      await rtdbPatch(`users/visitor_logs/${encodeURIComponent(visitorId)}`, {
        visitorId,
        firstSeenAt: existingVisitor && existingVisitor.firstSeenAt ? existingVisitor.firstSeenAt : now,
        lastSeenAt: now,
        visitCount: (existingVisitor && typeof existingVisitor.visitCount === 'number' ? existingVisitor.visitCount : 0) + 1,
        deviceSummary: uaSummary,
        screen: screenInfo,
        lastPage: pagePath
      });
      res.status(200).json({ ok: true, type: 'visit', totalVisits });
      return;
    }

    const totalDownloads = await rtdbIncrementCounter('users/site_stats/totalDownloads', 1);
    if (isNewUnique) {
      await rtdbIncrementCounter('users/site_stats/uniqueVisitors', 1);
    }
    await rtdbPatch('users/site_stats', { lastDownloadAt: now });
    await rtdbPatch(`users/visitor_logs/${encodeURIComponent(visitorId)}`, {
      visitorId,
      firstSeenAt: existingVisitor && existingVisitor.firstSeenAt ? existingVisitor.firstSeenAt : now,
      lastSeenAt: now,
      downloaded: true,
      downloadCount: (existingVisitor && typeof existingVisitor.downloadCount === 'number' ? existingVisitor.downloadCount : 0) + 1,
      lastDownloadAt: now,
      downloadedVersion: String(body.version || '1.9.8').slice(0, 32),
      deviceSummary: uaSummary,
      screen: screenInfo
    });
    res.status(200).json({ ok: true, type: 'download', totalDownloads });
  } catch (err) {
    res.status(500).json({ ok: false, error: 'Gagal mencatat statistik' });
  }
};
