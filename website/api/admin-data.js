const { rtdbGet, rtdbQuery } = require('./_lib/firebase');
const { readAuthenticatedAdmin, setNoStoreJsonHeaders } = require('./_lib/auth');
const { hasFirebaseAuthConfigured, listAuthorizedAdmins } = require('./_lib/firebase-auth');

const GITHUB_RELEASES_API = 'https://api.github.com/repos/victus2442-create/siwarna-desa-sawarna/releases?per_page=5';

function mapObjectEntries(obj) {
  if (!obj || typeof obj !== 'object') return [];
  return Object.keys(obj)
    .map((key) => {
      const val = obj[key];
      if (!val || typeof val !== 'object') return null;
      return { key, ...val };
    })
    .filter(Boolean);
}

async function fetchGithubReleasesSafe() {
  try {
    const resp = await fetch(GITHUB_RELEASES_API, {
      headers: {
        'User-Agent': 'siwarna-admin-portal',
        Accept: 'application/vnd.github+json'
      }
    });
    if (!resp.ok) return { ok: false, releases: [] };
    const list = await resp.json();
    if (!Array.isArray(list)) return { ok: false, releases: [] };
    const releases = list.map((rel) => {
      const assets = Array.isArray(rel.assets) ? rel.assets : [];
      const apkAsset = assets.find((a) => String(a.name || '').toLowerCase().endsWith('.apk')) || null;
      return {
        tagName: rel.tag_name || '',
        name: rel.name || rel.tag_name || '',
        body: rel.body || '',
        publishedAt: rel.published_at || '',
        htmlUrl: rel.html_url || '',
        apkName: apkAsset ? apkAsset.name : '',
        apkSize: apkAsset ? apkAsset.size : 0,
        apkDownloadCount: apkAsset ? apkAsset.download_count : 0,
        apkUrl: apkAsset ? apkAsset.browser_download_url : ''
      };
    });
    return { ok: true, releases };
  } catch (_) {
    return { ok: false, releases: [] };
  }
}

module.exports = async function handler(req, res) {
  setNoStoreJsonHeaders(res);
  if (req.method !== 'GET') {
    res.status(405).json({ ok: false, error: 'Method not allowed' });
    return;
  }

  const session = readAuthenticatedAdmin(req);
  if (!session) {
    res.status(401).json({ ok: false, error: 'Sesi admin berakhir. Silakan login ulang.' });
    return;
  }

  try {
    const [siteStats, visitorsRaw, devicesRaw, appUpdateRaw, emergenciesRaw, githubData, adminsList] = await Promise.all([
      rtdbGet('users/site_stats').catch(() => null),
      rtdbQuery('users/visitor_logs', 'orderBy="lastSeenAt"&limitToLast=80').catch(() => null),
      rtdbGet('users/devices').catch(() => null),
      rtdbGet('users/app_update').catch(() => null),
      rtdbQuery('emergencies', 'orderBy="$key"&limitToLast=50').catch(() => null),
      fetchGithubReleasesSafe(),
      listAuthorizedAdmins().catch(() => [])
    ]);

    const devices = mapObjectEntries(devicesRaw).sort((a, b) => Number(b.lastSeenAt || 0) - Number(a.lastSeenAt || 0));
    const visitors = mapObjectEntries(visitorsRaw).sort((a, b) => Number(b.lastSeenAt || 0) - Number(a.lastSeenAt || 0));

    const emergenciesMap = new Map();
    for (const item of mapObjectEntries(emergenciesRaw)) {
      if (item.userId === '_diag_probe_' || String(item.key || '').startsWith('diag_')) continue;
      const canonical = item.incidentUid || String(item.key || '').replace(/^desa_/, '');
      if (!emergenciesMap.has(canonical) || !String(item.key).startsWith('desa_')) {
        emergenciesMap.set(canonical, item);
      }
    }
    const emergencies = Array.from(emergenciesMap.values()).sort((a, b) => Number(b.timestamp || 0) - Number(a.timestamp || 0));

    const bannedDevicesCount = devices.filter((d) => Boolean(d.banned)).length;
    const activeSosCount = emergencies.filter((e) => String(e.status || '').toLowerCase() === 'aktif').length;
    const stats = siteStats && typeof siteStats === 'object' ? siteStats : {};

    res.status(200).json({
      ok: true,
      username: session.sub || 'admin',
      summary: {
        totalVisits: Number(stats.totalVisits || 0),
        uniqueVisitors: Number(stats.uniqueVisitors || visitors.length || 0),
        totalDownloads: Number(stats.totalDownloads || 0),
        lastVisitAt: Number(stats.lastVisitAt || 0),
        lastDownloadAt: Number(stats.lastDownloadAt || 0),
        totalDevices: devices.length,
        bannedDevices: bannedDevicesCount,
        activeSosCount
      },
      devices,
      visitors,
      emergencies: emergencies.slice(0, 30),
      admins: adminsList,
      firebaseAuthEnabled: hasFirebaseAuthConfigured(),
      appUpdate: appUpdateRaw || {
        updateEnabled: false,
        forceUpdate: false,
        latestVersionCode: 54,
        latestVersionName: '1.9.13',
        apkUrl: 'https://siwarna-desa-sawarna.vercel.app/SIWARNA.apk',
        releasePageUrl: 'https://github.com/victus2442-create/siwarna-desa-sawarna/releases/latest',
        releaseNotes: ''
      },
      github: githubData
    });
  } catch (err) {
    res.status(500).json({ ok: false, error: 'Gagal memuat data dashboard Firebase' });
  }
};
