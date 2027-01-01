import { inspectRpkFile } from './rpk-inspector.js';

const SVG_NS = 'http://www.w3.org/2000/svg';
const THEME_STORAGE_KEY = 'band9-theme';
const LANG_STORAGE_KEY = 'band9-lang';
const CHECKLIST_STORAGE_KEY = 'band9-setup-checklist';

const I18N = {
  en: {
    skipToCatalog: 'Skip to catalog',
    navCatalog: 'Catalog',
    navSetup: 'Setup Guide',
    navSubmit: 'Submit .rpk',
    heroTitle: 'Verified QuickApps for Band 9. Installed fully offline.',
    heroLead:
      'Browse open-source .rpk releases with real SHA-256 checksums, download directly from GitHub, and flash over local Bluetooth using the zero-Internet Android installer.',
    downloadApk: 'Download Band9 Manager APK',
    exploreCatalog: 'Explore Catalog',
    proofTitle: 'Zero-Internet Proof',
    noInternetBadge: 'NO INTERNET',
    apkShaLabel: 'APK SHA-256',
    apkShaPending: 'Pending release build sync',
    copy: 'Copy',
    copied: 'Copied',
    copySha: 'Copy SHA-256',
    copyShareLink: 'Copy Share Link',
    copyJson: 'Copy JSON',
    catalogHeading: 'QuickApp Catalog',
    bandbbsTitle: 'BandBBS Fallback',
    bandbbsNote: 'CN community archive — verify Global firmware compatibility',
    searchPlaceholder: 'Search apps, authors, or packages…',
    catAll: 'All',
    catUtilities: 'Utilities',
    catFitness: 'Fitness',
    catLifestyle: 'Lifestyle',
    catDeveloper: 'Developer',
    catComingSoon: 'Coming Soon',
    preview: 'Preview',
    downloadRpk: 'Download .rpk',
    comingSoon: 'Coming Soon',
    viewSource: 'GitHub Source',
    versionLabel: 'Version',
    sizeLabel: 'Size',
    licenseLabel: 'License',
    manifestLabel: 'Manifest',
    packageLabel: 'Package ID',
    authorLabel: 'Author',
    offlineLabel: 'Mode',
    offlineYes: 'Offline-Only',
    offlineNo: 'Companion Link',
    globalLabel: 'Firmware',
    globalYes: 'Global Ready',
    errorTitle: 'Unable to load catalog.json',
    retry: 'Retry',
    emptyTitle: 'No matching QuickApps',
    emptyDesc: 'Adjust your search terms or switch back to all categories.',
    clearFilters: 'Clear Filters',
    setupHeading: 'HyperOS & Mi Fitness Setup',
    setupLead:
      'Four steps to install verified .rpk packages alongside the official Google Play Store Mi Fitness app — without modded APKs or cloud relays.',
    progressLabel: 'Checklist Progress',
    channelNote:
      'Band9 Manager automatically releases Bluetooth RFCOMM Channel 5 when you leave the app so Mi Fitness notifications and health sync resume uninterrupted.',
    handoffTitle: '3-Step Offline Handoff',
    handoff1: 'Download the .rpk from the official GitHub release above and copy its SHA-256.',
    handoff2: 'Open the downloaded file with Band9 Manager (or use Share → Band9 Manager).',
    handoff3: 'Tap Verify Clipboard inside the staging card, confirm the emerald match, and install.',
    footerNote:
      'Direct links to official open-source GitHub releases. Third-party .rpk binaries are never re-hosted without author permission.',
    footerRepo: 'GitHub Repository',
    footerBandbbs: 'BandBBS (CN)',
    submitTitle: 'Submit Your .rpk',
    submitLead:
      'Inspect any .rpk locally in your browser to extract manifest metadata and compute its exact SHA-256 hash — zero files are ever uploaded.',
    dropTitle: 'Drop .rpk file here or click to browse',
    dropHint: 'Max 16 MB · Reads root manifest.json + Web Crypto SHA-256 locally',
    fAppName: 'Display Name',
    fPackage: 'Package Name',
    fVersion: 'Release Version',
    fAuthor: 'Author',
    fCategory: 'Category',
    fLicense: 'License',
    fRepoUrl: 'GitHub Repository URL (https://)',
    fDownloadUrl: 'Direct Release .rpk URL (https://)',
    fSummaryEn: 'Summary (English)',
    fSummaryId: 'Summary (Bahasa Indonesia)',
    fOfflineOnly: 'Runs fully offline (no companion phone app required)',
    openPr: 'Open GitHub PR',
    countFormat: (shown, total) => `${shown} of ${total} apps`,
    inspectOk: (meta) =>
      `Verified locally: ${meta.appName} (${meta.packageName}) · v${meta.versionName || '0'} (code ${meta.versionCode}) · ${formatBytes(meta.sizeBytes)}`,
    warnMissingFile: 'Drop a local .rpk file to auto-fill exact sizeBytes, versionCode, and SHA-256.',
    warnInvalidUrls: 'External repository and download URLs must start with https://',
    themeToDark: 'Switch to dark theme',
    themeToLight: 'Switch to light theme',
    steps: [
      {
        title: 'Keep Play Store Mi Fitness paired normally',
        desc: 'Do not uninstall or replace Mi Fitness with a modded APK. Pair your Band 9 once inside the official app so your device remains linked.',
      },
      {
        title: 'Export the Mi Fitness log once to load your AuthKey',
        desc: 'In Mi Fitness, export diagnostic logs, then import the .zip inside Band9 Manager. It parses your BLE/SPP AuthKey and historical battery points completely offline.',
      },
      {
        title: 'Download a verified .rpk and copy its SHA-256',
        desc: 'Pick an app from this catalog, download the official GitHub release in your browser, and tap Copy SHA-256 before switching back.',
      },
      {
        title: 'Open or Share the .rpk into Band9 Manager',
        desc: 'Choose Open with Band9 Manager (or Share → Band9 Manager). Tap Verify Clipboard on the staging card to confirm an emerald match, then install over Bluetooth.',
      },
    ],
  },
  id: {
    skipToCatalog: 'Langsung ke katalog',
    navCatalog: 'Katalog',
    navSetup: 'Panduan Setup',
    navSubmit: 'Kirim .rpk',
    heroTitle: 'QuickApp Terverifikasi untuk Band 9. Pasang Sepenuhnya Offline.',
    heroLead:
      'Jelajahi rilis .rpk open-source lengkap dengan checksum SHA-256 asli, unduh langsung dari GitHub, dan pasang lewat Bluetooth menggunakan installer Android tanpa izin Internet.',
    downloadApk: 'Unduh APK Band9 Manager',
    exploreCatalog: 'Lihat Katalog',
    proofTitle: 'Bukti Tanpa Internet',
    noInternetBadge: 'NO INTERNET',
    apkShaLabel: 'SHA-256 APK',
    apkShaPending: 'Menunggu sinkronisasi rilis',
    copy: 'Salin',
    copied: 'Tersalin',
    copySha: 'Salin SHA-256',
    copyShareLink: 'Salin Tautan',
    copyJson: 'Salin JSON',
    catalogHeading: 'Katalog QuickApp',
    bandbbsTitle: 'Cadangan BandBBS',
    bandbbsNote: 'Arsip komunitas CN — pastikan kompatibel dengan firmware Global',
    searchPlaceholder: 'Cari aplikasi, pembuat, atau nama paket…',
    catAll: 'Semua',
    catUtilities: 'Utilitas',
    catFitness: 'Kebugaran',
    catLifestyle: 'Gaya Hidup',
    catDeveloper: 'Developer',
    catComingSoon: 'Segera Hadir',
    preview: 'Pratinjau',
    downloadRpk: 'Unduh .rpk',
    comingSoon: 'Segera Hadir',
    viewSource: 'Sumber GitHub',
    versionLabel: 'Versi',
    sizeLabel: 'Ukuran',
    licenseLabel: 'Lisensi',
    manifestLabel: 'Manifest',
    packageLabel: 'Nama Paket',
    authorLabel: 'Pembuat',
    offlineLabel: 'Mode',
    offlineYes: 'Offline Penuh',
    offlineNo: 'Butuh Pendamping',
    globalLabel: 'Firmware',
    globalYes: 'Global Siap',
    errorTitle: 'Gagal memuat catalog.json',
    retry: 'Coba Lagi',
    emptyTitle: 'Tidak ada QuickApp yang cocok',
    emptyDesc: 'Ubah kata kunci pencarian atau kembali ke semua kategori.',
    clearFilters: 'Reset Filter',
    setupHeading: 'Setup HyperOS & Mi Fitness',
    setupLead:
      'Empat langkah memasang paket .rpk terverifikasi berdampingan dengan Mi Fitness resmi Play Store — tanpa APK modifikasi atau relay cloud.',
    progressLabel: 'Progres Checklist',
    channelNote:
      'Band9 Manager otomatis melepas Bluetooth RFCOMM Channel 5 saat Anda keluar dari aplikasi agar notifikasi dan sinkronisasi Mi Fitness tetap berjalan lancar.',
    handoffTitle: '3 Langkah Handoff Offline',
    handoff1: 'Unduh file .rpk dari rilis resmi GitHub di atas lalu salin hash SHA-256.',
    handoff2: 'Buka file yang diunduh dengan Band9 Manager (atau pilih Bagikan → Band9 Manager).',
    handoff3: 'Ketuk Verify Clipboard di kartu staging, pastikan cocok (hijau), lalu pasang.',
    footerNote:
      'Tautan langsung ke rilis open-source resmi di GitHub. Binary .rpk pihak ketiga tidak pernah di-host ulang tanpa izin pembuatnya.',
    footerRepo: 'Repositori GitHub',
    footerBandbbs: 'BandBBS (CN)',
    submitTitle: 'Kirim .rpk Anda',
    submitLead:
      'Periksa file .rpk secara lokal di browser untuk membaca metadata manifest dan menghitung hash SHA-256 akurat — tidak ada file yang diunggah.',
    dropTitle: 'Tarik file .rpk ke sini atau klik untuk memilih',
    dropHint: 'Maks 16 MB · Membaca manifest.json + Web Crypto SHA-256 lokal',
    fAppName: 'Nama Tampilan',
    fPackage: 'Nama Paket',
    fVersion: 'Versi Rilis',
    fAuthor: 'Pembuat',
    fCategory: 'Kategori',
    fLicense: 'Lisensi',
    fRepoUrl: 'URL Repositori GitHub (https://)',
    fDownloadUrl: 'URL Unduhan .rpk Resmi (https://)',
    fSummaryEn: 'Ringkasan (English)',
    fSummaryId: 'Ringkasan (Bahasa Indonesia)',
    fOfflineOnly: 'Berjalan offline penuh (tanpa aplikasi pendamping di ponsel)',
    openPr: 'Buka PR GitHub',
    countFormat: (shown, total) => `${shown} dari ${total} aplikasi`,
    inspectOk: (meta) =>
      `Terverifikasi lokal: ${meta.appName} (${meta.packageName}) · v${meta.versionName || '0'} (code ${meta.versionCode}) · ${formatBytes(meta.sizeBytes)}`,
    warnMissingFile: 'Masukkan file .rpk lokal agar sizeBytes, versionCode, dan SHA-256 terisi otomatis.',
    warnInvalidUrls: 'URL repositori dan unduhan harus diawali https://',
    themeToDark: 'Ganti ke tema gelap',
    themeToLight: 'Ganti ke tema terang',
    steps: [
      {
        title: 'Biarkan Mi Fitness Play Store tetap terpasang',
        desc: 'Jangan ganti Mi Fitness dengan APK modifikasi. Pasangkan Band 9 sekali di aplikasi resmi agar koneksi perangkat tetap aman.',
      },
      {
        title: 'Ekspor log Mi Fitness sekali untuk memuat AuthKey',
        desc: 'Di Mi Fitness, ekspor log diagnostik lalu impor file .zip ke Band9 Manager. AuthKey dan riwayat baterai dibaca sepenuhnya secara offline.',
      },
      {
        title: 'Unduh .rpk terverifikasi dan salin SHA-256',
        desc: 'Pilih aplikasi dari katalog ini, unduh dari rilis resmi GitHub di browser, lalu ketuk Salin SHA-256 sebelum berpindah aplikasi.',
      },
      {
        title: 'Buka atau Bagikan .rpk ke Band9 Manager',
        desc: 'Pilih Buka dengan Band9 Manager (atau Bagikan → Band9 Manager). Ketuk Verify Clipboard untuk memastikan kecocokan hijau, lalu pasang via Bluetooth.',
      },
    ],
  },
};

const state = {
  lang: readStorage(LANG_STORAGE_KEY) === 'id' ? 'id' : 'en',
  theme: document.documentElement.dataset.theme === 'dark' ? 'dark' : 'light',
  filter: 'all',
  query: '',
  catalog: null,
  selectedAppId: null,
  activeDetailApp: null,
  checklist: readChecklist(),
  inspectedRpk: null,
  activeScreenAnim: null,
};

const dom = {};

function readStorage(key) {
  try {
    return localStorage.getItem(key);
  } catch {
    return null;
  }
}

function writeStorage(key, value) {
  try {
    localStorage.setItem(key, value);
  } catch {
    // Ignore storage quota/privacy mode failures.
  }
}

function readChecklist() {
  try {
    const raw = JSON.parse(readStorage(CHECKLIST_STORAGE_KEY) || '[]');
    return Array.isArray(raw) ? raw.slice(0, 4).map(Boolean) : [false, false, false, false];
  } catch {
    return [false, false, false, false];
  }
}

function safeHttpsUrl(url) {
  if (typeof url !== 'string' || !/^https:\/\//i.test(url.trim())) return null;
  try {
    const parsed = new URL(url.trim());
    return parsed.protocol === 'https:' ? parsed.href : null;
  } catch {
    return null;
  }
}

function isHexSha256(value) {
  return typeof value === 'string' && /^[0-9a-f]{64}$/i.test(value.trim());
}

function formatBytes(bytes) {
  if (typeof bytes !== 'number' || !Number.isFinite(bytes) || bytes < 0) return '—';
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(bytes >= 100 * 1024 ? 0 : 1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
}

function localizedText(value) {
  if (!value) return '';
  if (typeof value === 'string') return value;
  return value[state.lang] || value.en || value.id || '';
}

function t(key) {
  return I18N[state.lang][key];
}

function el(tag, attrs = null, ...children) {
  const node = document.createElement(tag);
  if (attrs) {
    for (const [key, val] of Object.entries(attrs)) {
      if (val === undefined || val === null || val === false) continue;
      if (key === 'className') {
        node.className = val;
      } else if (key === 'textContent') {
        node.textContent = String(val);
      } else if (key === 'dataset') {
        Object.assign(node.dataset, val);
      } else if (key.startsWith('on') && typeof val === 'function') {
        node.addEventListener(key.slice(2).toLowerCase(), val);
      } else if (val === true) {
        node.setAttribute(key, '');
      } else {
        node.setAttribute(key, String(val));
      }
    }
  }
  for (const child of children) {
    if (child === null || child === undefined || child === false) continue;
    node.appendChild(typeof child === 'string' ? document.createTextNode(child) : child);
  }
  return node;
}

function svgEl(tag, attrs = null, ...children) {
  const node = document.createElementNS(SVG_NS, tag);
  if (attrs) {
    for (const [key, val] of Object.entries(attrs)) {
      if (val === undefined || val === null || val === false) continue;
      node.setAttribute(key, String(val));
    }
  }
  for (const child of children) {
    if (!child) continue;
    node.appendChild(typeof child === 'string' ? document.createTextNode(child) : child);
  }
  return node;
}

function clearNode(node) {
  while (node.firstChild) {
    node.removeChild(node.firstChild);
  }
}

function makeMiniIcon(kind) {
  const colorMap = {
    klikband: '#22D3EE',
    'band-remote': '#FB923C',
    'miband-devbox': '#34D399',
    bandauth: '#22D3EE',
    wristpass: '#F1F5F9',
    bandlift: '#FB923C',
  };
  const stroke = colorMap[kind] || '#22D3EE';
  const base = { width: 20, height: 20, viewBox: '0 0 24 24', fill: 'none', stroke, 'stroke-width': 1.85, 'stroke-linecap': 'round', 'stroke-linejoin': 'round', 'aria-hidden': 'true' };

  switch (kind) {
    case 'klikband':
      return svgEl('svg', base, svgEl('circle', { cx: 12, cy: 12, r: 8 }), svgEl('path', { d: 'M12 8.5v7M8.5 12h7' }));
    case 'band-remote':
      return svgEl('svg', base, svgEl('circle', { cx: 12, cy: 12, r: 8 }), svgEl('polygon', { points: '10,8.5 16,12 10,15.5', fill: stroke, stroke: 'none' }));
    case 'miband-devbox':
      return svgEl('svg', base, svgEl('path', { d: 'M8 9l-4 3 4 3M16 9l4 3-4 3M13.5 7l-3 10' }));
    case 'bandauth':
      return svgEl('svg', base, svgEl('rect', { x: 5, y: 11, width: 14, height: 9, rx: 2 }), svgEl('path', { d: 'M8 11V8a4 4 0 0 1 8 0v3' }));
    case 'wristpass':
      return svgEl('svg', base, svgEl('rect', { x: 4, y: 4, width: 6, height: 6 }), svgEl('rect', { x: 14, y: 4, width: 6, height: 6 }), svgEl('rect', { x: 4, y: 14, width: 6, height: 6 }), svgEl('path', { d: 'M14 14h6v6M14 18h2' }));
    case 'bandlift':
      return svgEl('svg', base, svgEl('path', { d: 'M4 12h16M7 7v10M17 7v10M4 9.5v5M20 9.5v5' }));
    default:
      return svgEl('svg', base, svgEl('rect', { x: 6, y: 3, width: 12, height: 18, rx: 5 }));
  }
}

/**
 * Renders bespoke Band 9 192x490 AMOLED UI artwork declaratively via SVG DOM.
 */
function renderBandPreview(svgRoot, app, animate = false) {
  if (!svgRoot || !app) return;
  const p = app.preview || {};
  const accent = typeof p.themeColor === 'string' && /^#[0-9a-f]{3,8}$/i.test(p.themeColor) ? p.themeColor : '#22D3EE';
  const kind = p.kind || app.id || 'default';
  const timeText = typeof p.statusTime === 'string' ? p.statusTime : '09:41';
  const titleText = typeof p.title === 'string' ? p.title : app.name;
  const metricText = typeof p.metric === 'string' ? p.metric : (app.version || '1.0');
  const metricLabel = typeof p.metricLabel === 'string' ? p.metricLabel : 'READY';
  const rows = Array.isArray(p.rows) ? p.rows.slice(0, 2) : [];
  const ctaText = typeof p.cta === 'string' ? p.cta : 'OPEN';

  const mono = 'ui-monospace, SFMono-Regular, Menlo, Consolas, monospace';
  const sans = 'system-ui, -apple-system, Segoe UI, sans-serif';

  clearNode(svgRoot);

  // True black OLED background
  svgRoot.appendChild(svgEl('rect', { x: 0, y: 0, width: 192, height: 490, fill: '#000000' }));

  // Subtle top radial tint using app accent
  const defs = svgEl('defs', null,
    svgEl('radialGradient', { id: `oledGlow-${svgRoot.id}`, cx: '50%', cy: '18%', r: '58%' },
      svgEl('stop', { offset: '0%', 'stop-color': accent, 'stop-opacity': '0.18' }),
      svgEl('stop', { offset: '100%', 'stop-color': accent, 'stop-opacity': '0' })
    )
  );
  svgRoot.appendChild(defs);
  svgRoot.appendChild(svgEl('rect', { x: 0, y: 0, width: 192, height: 260, fill: `url(#oledGlow-${svgRoot.id})` }));

  const stageGroup = svgEl('g');

  // Status bar
  stageGroup.appendChild(svgEl('text', {
    x: 96, y: 38, 'text-anchor': 'middle', fill: '#E2E8F0',
    'font-family': mono, 'font-size': 15, 'font-weight': 700, 'letter-spacing': '0.04em',
  }, timeText));

  // Small battery capsule indicator
  stageGroup.appendChild(svgEl('rect', { x: 80, y: 47, width: 28, height: 7, rx: 3.5, fill: '#1E293B' }));
  stageGroup.appendChild(svgEl('rect', { x: 80, y: 47, width: 22, height: 7, rx: 3.5, fill: '#34D399' }));

  // App header title
  stageGroup.appendChild(svgEl('text', {
    x: 96, y: 92, 'text-anchor': 'middle', fill: accent,
    'font-family': sans, 'font-size': 17, 'font-weight': 800, 'letter-spacing': '0.02em',
  }, titleText));

  // App-specific visual centerpiece (y: 112..300)
  if (kind === 'klikband') {
    stageGroup.appendChild(svgEl('circle', { cx: 96, cy: 198, r: 66, fill: '#08131A', stroke: '#1E293B', 'stroke-width': 6 }));
    stageGroup.appendChild(svgEl('circle', {
      cx: 96, cy: 198, r: 66, fill: 'none', stroke: accent, 'stroke-width': 6,
      'stroke-dasharray': '380 420', 'stroke-linecap': 'round', transform: 'rotate(-90 96 198)',
    }));
    stageGroup.appendChild(svgEl('text', {
      x: 96, y: 202, 'text-anchor': 'middle', fill: '#F8FAFC',
      'font-family': mono, 'font-size': 30, 'font-weight': 800,
    }, metricText));
    stageGroup.appendChild(svgEl('text', {
      x: 96, y: 224, 'text-anchor': 'middle', fill: '#94A3B8',
      'font-family': mono, 'font-size': 10, 'letter-spacing': '0.14em',
    }, metricLabel));
  } else if (kind === 'band-remote') {
    stageGroup.appendChild(svgEl('circle', { cx: 96, cy: 194, r: 60, fill: '#12151C', stroke: '#283040', 'stroke-width': 2 }));
    stageGroup.appendChild(svgEl('circle', { cx: 96, cy: 194, r: 30, fill: accent }));
    stageGroup.appendChild(svgEl('polygon', { points: '90,181 110,194 90,207', fill: '#070A0F' }));
    // Directional indicators
    stageGroup.appendChild(svgEl('path', { d: 'M96 146l-7 8h14z', fill: '#94A3B8' }));
    stageGroup.appendChild(svgEl('path', { d: 'M96 242l-7-8h14z', fill: '#94A3B8' }));
    stageGroup.appendChild(svgEl('path', { d: 'M48 194l8-7v14z', fill: '#94A3B8' }));
    stageGroup.appendChild(svgEl('path', { d: 'M144 194l-8-7v14z', fill: '#94A3B8' }));
    stageGroup.appendChild(svgEl('text', {
      x: 96, y: 278, 'text-anchor': 'middle', fill: '#CBD5E1',
      'font-family': mono, 'font-size': 11, 'font-weight': 700, 'letter-spacing': '0.12em',
    }, `${metricLabel} · ${metricText}`));
  } else if (kind === 'miband-devbox') {
    stageGroup.appendChild(svgEl('rect', { x: 20, y: 118, width: 152, height: 146, rx: 16, fill: '#091118', stroke: '#1F303B', 'stroke-width': 1.5 }));
    const lines = [
      { t: '$ sys.viewport', c: accent },
      { t: `> ${metricText} px`, c: '#F8FAFC' },
      { t: '$ vela.runtime', c: accent },
      { t: '> ok · 60 fps', c: '#34D399' },
      { t: '$ mem.free', c: accent },
      { t: '> 1.48 MB', c: '#E2E8F0' },
    ];
    lines.forEach((line, i) => {
      stageGroup.appendChild(svgEl('text', {
        x: 32, y: 148 + i * 20, fill: line.c,
        'font-family': mono, 'font-size': 11.5, 'font-weight': i % 2 === 1 ? 700 : 500,
      }, line.t));
    });
  } else if (kind === 'bandauth') {
    stageGroup.appendChild(svgEl('rect', { x: 18, y: 132, width: 156, height: 118, rx: 20, fill: '#0B121B', stroke: '#1F2937', 'stroke-width': 1.5 }));
    stageGroup.appendChild(svgEl('text', {
      x: 96, y: 160, 'text-anchor': 'middle', fill: '#94A3B8',
      'font-family': mono, 'font-size': 10, 'letter-spacing': '0.12em',
    }, metricLabel));
    stageGroup.appendChild(svgEl('text', {
      x: 96, y: 202, 'text-anchor': 'middle', fill: '#F8FAFC',
      'font-family': mono, 'font-size': 30, 'font-weight': 800, 'letter-spacing': '0.06em',
    }, metricText));
    stageGroup.appendChild(svgEl('rect', { x: 34, y: 222, width: 124, height: 6, rx: 3, fill: '#1E293B' }));
    stageGroup.appendChild(svgEl('rect', { x: 34, y: 222, width: 76, height: 6, rx: 3, fill: accent }));
  } else if (kind === 'wristpass') {
    // High-contrast crisp white QR card simulating 100% OLED brightness
    stageGroup.appendChild(svgEl('rect', { x: 28, y: 118, width: 136, height: 136, rx: 14, fill: '#FFFFFF' }));
    const qrStartX = 42;
    const qrStartY = 132;
    const cell = 9;
    const matrix = [
      '111110101111',
      '100010011001',
      '101010101011',
      '100010110001',
      '111110101111',
      '000000110010',
      '101101001011',
      '010010110100',
      '111110101010',
      '100010010111',
      '101010101100',
      '111110110011',
    ];
    matrix.forEach((rowStr, r) => {
      for (let c = 0; c < rowStr.length; c += 1) {
        if (rowStr[c] === '1') {
          stageGroup.appendChild(svgEl('rect', {
            x: qrStartX + c * cell,
            y: qrStartY + r * cell,
            width: cell - 0.3,
            height: cell - 0.3,
            fill: '#070A0F',
          }));
        }
      }
    });
    stageGroup.appendChild(svgEl('text', {
      x: 96, y: 278, 'text-anchor': 'middle', fill: '#CBD5E1',
      'font-family': mono, 'font-size': 10.5, 'letter-spacing': '0.1em',
    }, metricLabel));
  } else if (kind === 'bandlift') {
    stageGroup.appendChild(svgEl('text', {
      x: 96, y: 138, 'text-anchor': 'middle', fill: '#94A3B8',
      'font-family': mono, 'font-size': 10.5, 'letter-spacing': '0.12em',
    }, metricLabel));
    stageGroup.appendChild(svgEl('text', {
      x: 96, y: 188, 'text-anchor': 'middle', fill: '#F8FAFC',
      'font-family': mono, 'font-size': 36, 'font-weight': 800,
    }, metricText));
    // Set completion segments
    for (let i = 0; i < 4; i += 1) {
      stageGroup.appendChild(svgEl('rect', {
        x: 32 + i * 33, y: 212, width: 27, height: 10, rx: 3,
        fill: i < 3 ? accent : '#1E293B',
      }));
    }
    stageGroup.appendChild(svgEl('text', {
      x: 96, y: 254, 'text-anchor': 'middle', fill: '#34D399',
      'font-family': mono, 'font-size': 16, 'font-weight': 700,
    }, 'REST 01:15'));
  } else {
    stageGroup.appendChild(svgEl('rect', { x: 26, y: 134, width: 140, height: 112, rx: 22, fill: '#0C121B', stroke: accent, 'stroke-width': 2 }));
    stageGroup.appendChild(svgEl('text', {
      x: 96, y: 196, 'text-anchor': 'middle', fill: '#F8FAFC',
      'font-family': mono, 'font-size': 26, 'font-weight': 800,
    }, metricText));
    stageGroup.appendChild(svgEl('text', {
      x: 96, y: 224, 'text-anchor': 'middle', fill: '#94A3B8',
      'font-family': mono, 'font-size': 10, 'letter-spacing': '0.14em',
    }, metricLabel));
  }

  // Telemetry / Metadata rows
  rows.forEach((row, idx) => {
    const ry = 300 + idx * 44;
    stageGroup.appendChild(svgEl('rect', { x: 18, y: ry, width: 156, height: 34, rx: 10, fill: '#0E141E' }));
    stageGroup.appendChild(svgEl('text', {
      x: 30, y: ry + 21, fill: '#8B97A8',
      'font-family': mono, 'font-size': 10, 'letter-spacing': '0.06em',
    }, String(row.label || '')));
    stageGroup.appendChild(svgEl('text', {
      x: 162, y: ry + 21, 'text-anchor': 'end', fill: '#F1F5F9',
      'font-family': mono, 'font-size': 11, 'font-weight': 700,
    }, String(row.value || '')));
  });

  // Pill CTA button
  stageGroup.appendChild(svgEl('rect', { x: 24, y: 404, width: 144, height: 42, rx: 21, fill: accent }));
  stageGroup.appendChild(svgEl('text', {
    x: 96, y: 430, 'text-anchor': 'middle', fill: '#05080D',
    'font-family': sans, 'font-size': 13, 'font-weight': 800, 'letter-spacing': '0.06em',
  }, ctaText));

  // Bottom home gesture bar
  stageGroup.appendChild(svgEl('rect', { x: 70, y: 468, width: 52, height: 4, rx: 2, fill: '#334155' }));

  svgRoot.appendChild(stageGroup);

  if (animate && typeof stageGroup.animate === 'function' && !prefersReducedMotion()) {
    if (svgRoot === dom.heroBandSvg && state.activeScreenAnim) {
      state.activeScreenAnim.cancel();
    }
    const anim = stageGroup.animate(
      [
        { opacity: 0.25, transform: 'scale(0.96)' },
        { opacity: 1, transform: 'scale(1)' },
      ],
      { duration: 180, easing: 'cubic-bezier(0.34, 1.4, 0.64, 1)' }
    );
    stageGroup.style.transformOrigin = '96px 245px';
    if (svgRoot === dom.heroBandSvg) {
      state.activeScreenAnim = anim;
    }
  }
}

function prefersReducedMotion() {
  return window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches;
}

async function copyText(text) {
  if (!text) return false;
  if (navigator.clipboard && typeof navigator.clipboard.writeText === 'function') {
    try {
      await navigator.clipboard.writeText(text);
      return true;
    } catch {
      // Fall through to execCommand fallback.
    }
  }
  const area = document.createElement('textarea');
  area.value = text;
  area.setAttribute('readonly', '');
  area.style.position = 'fixed';
  area.style.opacity = '0';
  document.body.appendChild(area);
  area.select();
  let ok = false;
  try {
    ok = document.execCommand('copy');
  } catch {
    ok = false;
  }
  document.body.removeChild(area);
  return ok;
}

function flashCopyFeedback(button, originalLabel) {
  const labelNode = button.querySelector('span') || button;
  button.classList.add('is-copied');
  labelNode.textContent = t('copied');
  clearTimeout(button._copyTimer);
  button._copyTimer = setTimeout(() => {
    button.classList.remove('is-copied');
    labelNode.textContent = originalLabel;
  }, 1500);
}

/* Native <dialog> open/close with Modern Web Guidance exit fallback */
async function closeDialogAnimated(dialog) {
  if (!dialog || !dialog.open || dialog.dataset.closing === 'true') return;
  if (prefersReducedMotion()) {
    dialog.close();
    return;
  }
  dialog.dataset.closing = 'true';
  const anims = typeof dialog.getAnimations === 'function' ? dialog.getAnimations() : [];
  const finishPromise = Promise.allSettled(anims.map((a) => a.finished));
  const timeoutPromise = new Promise((resolve) => setTimeout(resolve, 260));
  await Promise.race([finishPromise, timeoutPromise]);
  delete dialog.dataset.closing;
  if (dialog.open) {
    dialog.close();
  }
}

function setupDialogBehavior(dialog, onClosed) {
  if (!dialog) return;

  dialog.addEventListener('cancel', (e) => {
    e.preventDefault();
    closeDialogAnimated(dialog);
  });

  dialog.addEventListener('click', (e) => {
    if (e.target !== dialog) return;
    if (e.clientX === 0 && e.clientY === 0) return;
    const rect = dialog.getBoundingClientRect();
    const inside =
      e.clientX >= rect.left &&
      e.clientX <= rect.right &&
      e.clientY >= rect.top &&
      e.clientY <= rect.bottom;
    if (!inside) {
      closeDialogAnimated(dialog);
    }
  });

  dialog.addEventListener('close', () => {
    delete dialog.dataset.closing;
    if (typeof onClosed === 'function') {
      onClosed();
    }
  });
}

function applyTheme(nextTheme) {
  const theme = nextTheme === 'dark' ? 'dark' : 'light';
  state.theme = theme;
  document.documentElement.dataset.theme = theme;
  document.documentElement.style.colorScheme = theme;
  const meta = document.getElementById('meta-theme-color');
  if (meta) {
    meta.setAttribute('content', theme === 'dark' ? '#0A0E14' : '#F5F3EE');
  }
  writeStorage(THEME_STORAGE_KEY, theme);
  updateThemeButtonAria();
}

function updateThemeButtonAria() {
  const label = state.theme === 'dark' ? t('themeToLight') : t('themeToDark');
  dom.themeToggle.setAttribute('aria-label', label);
  dom.themeToggle.setAttribute('title', label);
}

function applyLanguage(nextLang) {
  state.lang = nextLang === 'id' ? 'id' : 'en';
  document.documentElement.lang = state.lang;
  writeStorage(LANG_STORAGE_KEY, state.lang);

  document.querySelectorAll('.lang-btn').forEach((btn) => {
    const active = btn.dataset.lang === state.lang;
    btn.classList.toggle('is-active', active);
    btn.setAttribute('aria-pressed', String(active));
  });

  document.querySelectorAll('[data-i18n]').forEach((node) => {
    const key = node.dataset.i18n;
    const val = I18N[state.lang][key];
    if (typeof val === 'string') {
      node.textContent = val;
    }
  });

  dom.searchInput.setAttribute('placeholder', t('searchPlaceholder'));
  updateThemeButtonAria();
  renderApkProof();
  renderChecklist();

  if (state.catalog) {
    renderHeroSwitcher();
    renderCatalog();
    if (state.activeDetailApp && dom.detailDialog.open) {
      populateDetailDialog(state.activeDetailApp);
    }
  }
  updateSubmitSnippet();

  requestAnimationFrame(() => updateFilterPill());
}

function updateFilterPill() {
  const activeTab = dom.filterWrap.querySelector(`.filter-tab[data-filter="${state.filter}"]`);
  if (!activeTab || !dom.filterPill) return;
  const left = activeTab.offsetLeft;
  const width = activeTab.offsetWidth;
  dom.filterPill.style.width = `${width}px`;
  dom.filterPill.style.transform = `translateX(${left}px)`;
}

function renderApkProof() {
  const apk = state.catalog && state.catalog.apk;
  if (!apk) return;

  const updated = typeof apk.updatedAt === 'string' ? apk.updatedAt.slice(0, 10) : '';
  dom.apkVersionMeta.textContent = `v${apk.version} · API ${apk.minSdk}–${apk.targetSdk}`;
  dom.apkSizeMeta.textContent = formatBytes(apk.sizeBytes);
  dom.apkDateMeta.textContent = updated || '—';

  if (typeof apk.downloadPath === 'string' && /^[a-zA-Z0-9._/-]+\.apk$/.test(apk.downloadPath) && !apk.downloadPath.includes('..') && !apk.downloadPath.startsWith('/')) {
    dom.apkDownloadBtn.setAttribute('href', apk.downloadPath);
  }

  clearNode(dom.apkPermissionsList);
  const perms = Array.isArray(apk.permissions) ? apk.permissions : [];
  perms.forEach((perm) => {
    dom.apkPermissionsList.appendChild(el('span', { className: 'perm-tag', textContent: String(perm) }));
  });

  if (isHexSha256(apk.sha256)) {
    const hash = apk.sha256.toLowerCase();
    dom.apkShaValue.textContent = hash;
    dom.apkShaValue.title = hash;
    dom.copyApkShaBtn.hidden = false;
  } else {
    dom.apkShaValue.textContent = t('apkShaPending');
    dom.apkShaValue.removeAttribute('title');
    dom.copyApkShaBtn.hidden = true;
  }
}

function selectHeroApp(app, animate = true) {
  if (!app) return;
  state.selectedAppId = app.id;
  dom.heroPreviewName.textContent = app.name;
  dom.heroPreviewCaption.textContent = localizedText(app.summary);
  renderBandPreview(dom.heroBandSvg, app, animate);

  dom.heroSwitcher.querySelectorAll('.stage-chip').forEach((chip) => {
    const active = chip.dataset.appId === app.id;
    chip.classList.toggle('is-active', active);
    chip.setAttribute('aria-pressed', String(active));
  });

  dom.catalogGrid.querySelectorAll('.app-card').forEach((card) => {
    card.classList.toggle('is-selected', card.dataset.appId === app.id);
  });
}

function renderHeroSwitcher() {
  clearNode(dom.heroSwitcher);
  const apps = (state.catalog && state.catalog.apps) || [];
  apps.forEach((app) => {
    const active = app.id === state.selectedAppId;
    const chip = el('button', {
      type: 'button',
      className: `stage-chip${active ? ' is-active' : ''}`,
      dataset: { appId: app.id },
      'aria-pressed': String(active),
      onClick: () => selectHeroApp(app, true),
    }, app.name);
    dom.heroSwitcher.appendChild(chip);
  });
}

function getFilteredApps() {
  const apps = (state.catalog && state.catalog.apps) || [];
  const q = state.query.trim().toLowerCase();
  return apps.filter((app) => {
    if (state.filter === 'coming_soon') {
      if (app.status !== 'coming_soon') return false;
    } else if (state.filter !== 'all') {
      if (app.category !== state.filter) return false;
    }

    if (!q) return true;
    const haystack = [
      app.name,
      app.manifestName,
      app.packageName,
      app.author,
      app.category,
      app.license,
      localizedText(app.summary),
      localizedText(app.description),
    ]
      .filter(Boolean)
      .join(' ')
      .toLowerCase();
    return haystack.includes(q);
  });
}

function badgeClassFor(label) {
  const lower = String(label).toLowerCase();
  if (lower.includes('offline')) return 'badge badge-emerald';
  if (lower.includes('coming')) return 'badge badge-orange';
  if (lower.includes('open') || lower.includes('dev')) return 'badge badge-cyan';
  return 'badge';
}

function buildAppCard(app) {
  const isSoon = app.status === 'coming_soon';
  const dlUrl = !isSoon ? safeHttpsUrl(app.downloadUrl) : null;

  const badges = (Array.isArray(app.badges) ? app.badges : []).map((label) =>
    el('span', { className: badgeClassFor(label), textContent: label })
  );

  const specs = [
    el('div', { className: 'spec-cell' },
      el('span', { className: 'spec-label', textContent: t('versionLabel') }),
      el('span', { className: 'spec-value', textContent: isSoon || !app.version ? 'TBD' : `v${app.version}` })
    ),
    el('div', { className: 'spec-cell' },
      el('span', { className: 'spec-label', textContent: t('sizeLabel') }),
      el('span', { className: 'spec-value', textContent: isSoon ? '—' : formatBytes(app.sizeBytes) })
    ),
    el('div', { className: 'spec-cell' },
      el('span', { className: 'spec-label', textContent: t('licenseLabel') }),
      el('span', { className: 'spec-value', textContent: app.license || '—' })
    ),
  ];

  const actionEl = dlUrl
    ? el('a', {
        className: 'btn btn-primary',
        href: dlUrl,
        target: '_blank',
        rel: 'noopener noreferrer',
      }, t('downloadRpk'))
    : el('span', {
        className: 'btn btn-disabled',
        'aria-disabled': 'true',
      }, t('comingSoon'));

  const card = el('article', {
    className: `app-card${isSoon ? ' is-coming-soon' : ''}${state.selectedAppId === app.id ? ' is-selected' : ''}`,
    dataset: { appId: app.id },
  },
    el('div', { className: 'card-inner' },
      el('div', { className: 'card-top' },
        el('div', { className: 'card-title-block' },
          el('h3', { className: 'card-title', textContent: app.name }),
          el('p', { className: 'card-author', textContent: `${app.author} · ${app.category}` })
        ),
        el('div', { className: 'card-swatch' }, makeMiniIcon(app.preview?.kind || app.id))
      ),
      el('p', { className: 'card-summary', textContent: localizedText(app.summary) }),
      el('div', { className: 'badge-row' }, ...badges),
      el('div', { className: 'card-specs' }, ...specs)
    ),
    el('div', { className: 'card-footer' },
      el('button', {
        type: 'button',
        className: 'btn btn-secondary',
        onClick: () => openDetailDialog(app),
      }, t('preview')),
      actionEl
    )
  );

  card.addEventListener('pointerenter', (e) => {
    if (e.pointerType === 'mouse' && state.selectedAppId !== app.id) {
      selectHeroApp(app, true);
    }
  });

  return card;
}

function renderCatalogSkeleton() {
  clearNode(dom.catalogGrid);
  for (let i = 0; i < 6; i += 1) {
    dom.catalogGrid.appendChild(
      el('div', { className: 'skeleton-card', 'aria-hidden': 'true' },
        el('div', { className: 'skel-line skel-title' }),
        el('div', { className: 'skel-line skel-wide' }),
        el('div', { className: 'skel-line skel-mid' })
      )
    );
  }
}

function renderCatalog() {
  if (!state.catalog) return;
  const total = state.catalog.apps.length;
  const filtered = getFilteredApps();

  dom.catalogCount.textContent = I18N[state.lang].countFormat(filtered.length, total);
  clearNode(dom.catalogGrid);
  dom.catalogError.hidden = true;

  if (filtered.length === 0) {
    dom.catalogEmpty.hidden = false;
    return;
  }

  dom.catalogEmpty.hidden = true;
  const frag = document.createDocumentFragment();
  filtered.forEach((app) => frag.appendChild(buildAppCard(app)));
  dom.catalogGrid.appendChild(frag);
}

function populateDetailDialog(app) {
  const isSoon = app.status === 'coming_soon';
  const dlUrl = !isSoon ? safeHttpsUrl(app.downloadUrl) : null;
  const repoUrl = safeHttpsUrl(app.repoUrl);

  dom.detailCategory.textContent = app.category.toUpperCase();
  dom.detailPackage.textContent = app.packageName;
  dom.detailTitle.textContent = app.name;
  dom.detailDescription.textContent = localizedText(app.description);

  const noteText = localizedText(app.notes);
  dom.detailNotes.textContent = noteText;
  dom.detailNotes.hidden = !noteText;

  clearNode(dom.detailBadges);
  (Array.isArray(app.badges) ? app.badges : []).forEach((label) => {
    dom.detailBadges.appendChild(el('span', { className: badgeClassFor(label), textContent: label }));
  });

  const manifestSummary =
    !isSoon && app.manifestName
      ? `${app.manifestName} · v${app.manifestVersion || app.version || '—'}`
      : '—';

  const ledgerEntries = [
    [t('authorLabel'), app.author || '—'],
    [t('licenseLabel'), app.license || '—'],
    [t('versionLabel'), isSoon || !app.version ? 'TBD' : `v${app.version} (${app.versionCode ?? '—'})`],
    [t('sizeLabel'), isSoon ? '—' : formatBytes(app.sizeBytes)],
    [t('manifestLabel'), manifestSummary],
    [t('offlineLabel'), app.offlineOnly ? t('offlineYes') : t('offlineNo')],
  ];

  clearNode(dom.detailLedger);
  ledgerEntries.forEach(([k, v]) => {
    dom.detailLedger.appendChild(
      el('div', { className: 'ledger-item' },
        el('dt', { textContent: k }),
        el('dd', { textContent: v })
      )
    );
  });

  if (!isSoon && isHexSha256(app.sha256)) {
    dom.detailHashBox.hidden = false;
    dom.detailShaValue.textContent = app.sha256.toLowerCase();
  } else {
    dom.detailHashBox.hidden = true;
    dom.detailShaValue.textContent = '';
  }

  if (dlUrl) {
    dom.detailDownloadBtn.hidden = false;
    dom.detailDownloadBtn.setAttribute('href', dlUrl);
    dom.detailSoonPill.hidden = true;
    dom.detailHandoff.hidden = false;
  } else {
    dom.detailDownloadBtn.hidden = true;
    dom.detailDownloadBtn.removeAttribute('href');
    dom.detailSoonPill.hidden = false;
    dom.detailHandoff.hidden = true;
  }

  if (repoUrl) {
    dom.detailRepoBtn.hidden = false;
    dom.detailRepoBtn.setAttribute('href', repoUrl);
  } else {
    dom.detailRepoBtn.hidden = true;
    dom.detailRepoBtn.removeAttribute('href');
  }

  renderBandPreview(dom.detailBandSvg, app, true);
}

function openDetailDialog(app, syncUrl = true) {
  state.activeDetailApp = app;
  selectHeroApp(app, true);
  populateDetailDialog(app);

  if (syncUrl && window.history && typeof window.history.replaceState === 'function') {
    window.history.replaceState(null, '', `?app=${encodeURIComponent(app.id)}`);
  }

  if (!dom.detailDialog.open) {
    dom.detailDialog.showModal();
  }
}

function openSubmitDialog() {
  updateSubmitSnippet();
  if (!dom.submitDialog.open) {
    dom.submitDialog.showModal();
  }
}

function renderChecklist() {
  clearNode(dom.setupChecklist);
  const steps = I18N[state.lang].steps;
  steps.forEach((step, idx) => {
    const done = Boolean(state.checklist[idx]);
    const input = el('input', {
      type: 'checkbox',
      className: 'check-input',
      checked: done,
      onChange: (e) => {
        state.checklist[idx] = e.target.checked;
        writeStorage(CHECKLIST_STORAGE_KEY, JSON.stringify(state.checklist));
        li.classList.toggle('is-done', e.target.checked);
        updateChecklistProgress();
      },
    });
    const li = el('li', { className: `check-step${done ? ' is-done' : ''}` },
      el('label', { className: 'check-label' },
        input,
        el('div', { className: 'check-content' },
          el('span', { className: 'check-title', textContent: step.title }),
          el('span', { className: 'check-desc', textContent: step.desc })
        )
      )
    );
    dom.setupChecklist.appendChild(li);
  });
  updateChecklistProgress();
}

function updateChecklistProgress() {
  const doneCount = state.checklist.filter(Boolean).length;
  dom.setupProgressText.textContent = `${doneCount} / 4`;
  dom.setupProgressBar.setAttribute('aria-valuenow', String(doneCount));
  dom.setupProgressFill.style.transform = `scaleX(${doneCount / 4})`;
}

async function handleRpkFile(file) {
  if (!file) return;
  dom.inspectStatus.hidden = false;
  dom.inspectStatus.className = 'inspect-status';
  dom.inspectStatus.textContent = `Inspecting ${file.name}…`;

  try {
    const meta = await inspectRpkFile(file);
    state.inspectedRpk = meta;
    dom.inspectStatus.className = 'inspect-status is-ok';
    dom.inspectStatus.textContent = I18N[state.lang].inspectOk(meta);

    if (!dom.fName.value.trim()) dom.fName.value = meta.appName;
    dom.fPackage.value = meta.packageName;
    if (meta.versionName) dom.fVersion.value = meta.versionName;
    updateSubmitSnippet();
  } catch (err) {
    state.inspectedRpk = null;
    dom.inspectStatus.className = 'inspect-status is-error';
    dom.inspectStatus.textContent = err && err.message ? err.message : 'Failed to inspect .rpk archive.';
    updateSubmitSnippet();
  }
}

function buildPrEntryObject() {
  const rawName = dom.fName.value.trim() || state.inspectedRpk?.appName || 'My QuickApp';
  const rawPkg = dom.fPackage.value.trim() || state.inspectedRpk?.packageName || 'com.example.quickapp';
  const rawVersion = dom.fVersion.value.trim() || state.inspectedRpk?.versionName || '1.0.0';
  const rawAuthor = dom.fAuthor.value.trim() || 'your-handle';
  const category = dom.fCategory.value || 'utilities';
  const license = dom.fLicense.value.trim() || 'MIT';
  const repoUrl = safeHttpsUrl(dom.fRepo.value);
  const downloadUrl = safeHttpsUrl(dom.fDownload.value);
  const summaryEn = dom.fSummaryEn.value.trim() || 'Short summary of your QuickApp.';
  const summaryId = dom.fSummaryId.value.trim() || summaryEn;
  const offlineOnly = Boolean(dom.fOffline.checked);
  const slug = rawName.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '') || 'quickapp';

  const badges = ['Open Source'];
  if (offlineOnly) badges.push('Offline-Only');
  badges.push('Global');

  return {
    entry: {
      id: slug,
      packageName: rawPkg,
      name: rawName,
      manifestName: state.inspectedRpk?.appName || rawName,
      author: rawAuthor,
      category,
      status: 'available',
      version: rawVersion,
      manifestVersion: state.inspectedRpk?.versionName || rawVersion,
      versionCode: state.inspectedRpk?.versionCode ?? 1,
      sizeBytes: state.inspectedRpk?.sizeBytes ?? null,
      sha256: state.inspectedRpk?.sha256 ?? null,
      license,
      offlineOnly,
      globalCompatible: true,
      badges,
      repoUrl: repoUrl || 'https://github.com/OWNER/REPO',
      downloadUrl: downloadUrl || 'https://github.com/OWNER/REPO/releases/download/v1.0.0/APP.rpk',
      summary: { en: summaryEn, id: summaryId },
      description: { en: summaryEn, id: summaryId },
      notes: { en: '', id: '' },
      preview: {
        kind: slug,
        themeColor: '#22D3EE',
        statusTime: '09:41',
        title: rawName,
        metric: rawVersion,
        metricLabel: 'RELEASE',
        rows: [
          { label: 'MODE', value: offlineOnly ? 'OFFLINE' : 'LINKED' },
          { label: 'LICENSE', value: license.toUpperCase().slice(0, 10) },
        ],
        cta: 'OPEN',
      },
    },
    hasValidUrls: Boolean(repoUrl && downloadUrl),
  };
}

function updateSubmitSnippet() {
  if (!dom.jsonOutput) return;
  const { entry, hasValidUrls } = buildPrEntryObject();
  dom.jsonOutput.textContent = JSON.stringify(entry, null, 2);

  const warnings = [];
  if (!state.inspectedRpk) warnings.push(t('warnMissingFile'));
  if ((dom.fRepo.value.trim() || dom.fDownload.value.trim()) && !hasValidUrls) {
    warnings.push(t('warnInvalidUrls'));
  }

  if (warnings.length > 0) {
    dom.snippetWarn.hidden = false;
    dom.snippetWarn.textContent = warnings.join(' ');
  } else {
    dom.snippetWarn.hidden = true;
    dom.snippetWarn.textContent = '';
  }
}

async function loadCatalog() {
  dom.catalogError.hidden = true;
  dom.catalogEmpty.hidden = true;
  renderCatalogSkeleton();

  try {
    const res = await fetch('data/catalog.json', { cache: 'no-store' });
    if (!res.ok) {
      throw new Error(`HTTP ${res.status} while fetching data/catalog.json`);
    }
    const data = await res.json();
    if (!data || !Array.isArray(data.apps)) {
      throw new Error('Invalid catalog.json schema: missing apps array.');
    }
    state.catalog = data;

    renderApkProof();
    renderHeroSwitcher();

    const params = new URLSearchParams(window.location.search);
    const deepAppId = params.get('app');
    const matchedDeepApp = deepAppId ? data.apps.find((a) => a.id === deepAppId) : null;
    const initialApp = matchedDeepApp || data.apps[0];

    if (initialApp) {
      selectHeroApp(initialApp, false);
    }

    renderCatalog();
    requestAnimationFrame(() => updateFilterPill());

    if (matchedDeepApp) {
      openDetailDialog(matchedDeepApp, false);
    }
  } catch (err) {
    clearNode(dom.catalogGrid);
    dom.catalogCount.textContent = '';
    dom.catalogError.hidden = false;
    dom.catalogErrorMsg.textContent = err && err.message ? err.message : 'Network or JSON parsing failure.';
  }
}

function cacheDom() {
  dom.themeToggle = document.getElementById('theme-toggle');
  dom.apkDownloadBtn = document.getElementById('apk-download-btn');
  dom.apkVersionMeta = document.getElementById('apk-version-meta');
  dom.apkSizeMeta = document.getElementById('apk-size-meta');
  dom.apkDateMeta = document.getElementById('apk-date-meta');
  dom.apkPermissionsList = document.getElementById('apk-permissions-list');
  dom.apkShaValue = document.getElementById('apk-sha-value');
  dom.copyApkShaBtn = document.getElementById('copy-apk-sha-btn');

  dom.heroPreviewName = document.getElementById('hero-preview-name');
  dom.heroBandSvg = document.getElementById('hero-band-svg');
  dom.heroSwitcher = document.getElementById('hero-app-switcher');
  dom.heroPreviewCaption = document.getElementById('hero-preview-caption');

  dom.catalogCount = document.getElementById('catalog-count');
  dom.catalogGrid = document.getElementById('catalog-grid');
  dom.catalogError = document.getElementById('catalog-error');
  dom.catalogErrorMsg = document.getElementById('catalog-error-msg');
  dom.catalogRetryBtn = document.getElementById('catalog-retry-btn');
  dom.catalogEmpty = document.getElementById('catalog-empty');
  dom.clearFiltersBtn = document.getElementById('clear-filters-btn');
  dom.searchInput = document.getElementById('catalog-search');
  dom.searchClearBtn = document.getElementById('search-clear-btn');
  dom.filterWrap = document.querySelector('.filter-tabs-wrap');
  dom.filterPill = document.getElementById('filter-pill-bg');

  dom.setupChecklist = document.getElementById('setup-checklist');
  dom.setupProgressText = document.getElementById('setup-progress-text');
  dom.setupProgressBar = document.getElementById('setup-progress-bar');
  dom.setupProgressFill = document.getElementById('setup-progress-fill');

  dom.detailDialog = document.getElementById('app-detail-dialog');
  dom.detailCategory = document.getElementById('detail-category');
  dom.detailPackage = document.getElementById('detail-package');
  dom.detailBandSvg = document.getElementById('detail-band-svg');
  dom.detailTitle = document.getElementById('detail-title');
  dom.detailBadges = document.getElementById('detail-badges');
  dom.detailDescription = document.getElementById('detail-description');
  dom.detailNotes = document.getElementById('detail-notes');
  dom.detailLedger = document.getElementById('detail-ledger');
  dom.detailHashBox = document.getElementById('detail-hash-box');
  dom.detailShaValue = document.getElementById('detail-sha-value');
  dom.detailCopyShaBtn = document.getElementById('detail-copy-sha-btn');
  dom.detailDownloadBtn = document.getElementById('detail-download-btn');
  dom.detailSoonPill = document.getElementById('detail-soon-pill');
  dom.detailRepoBtn = document.getElementById('detail-repo-btn');
  dom.detailShareBtn = document.getElementById('detail-share-btn');
  dom.detailHandoff = document.getElementById('detail-handoff');

  dom.submitDialog = document.getElementById('submit-dialog');
  dom.openSubmitBtn = document.getElementById('open-submit-btn');
  dom.footerSubmitBtn = document.getElementById('footer-submit-btn');
  dom.rpkDropzone = document.getElementById('rpk-dropzone');
  dom.rpkFileInput = document.getElementById('rpk-file-input');
  dom.inspectStatus = document.getElementById('inspect-status');
  dom.submitForm = document.getElementById('submit-form');
  dom.fName = document.getElementById('f-name');
  dom.fPackage = document.getElementById('f-package');
  dom.fVersion = document.getElementById('f-version');
  dom.fAuthor = document.getElementById('f-author');
  dom.fCategory = document.getElementById('f-category');
  dom.fLicense = document.getElementById('f-license');
  dom.fRepo = document.getElementById('f-repo');
  dom.fDownload = document.getElementById('f-download');
  dom.fSummaryEn = document.getElementById('f-summary-en');
  dom.fSummaryId = document.getElementById('f-summary-id');
  dom.fOffline = document.getElementById('f-offline');
  dom.snippetWarn = document.getElementById('snippet-warn');
  dom.jsonOutput = document.getElementById('json-output');
  dom.copyJsonBtn = document.getElementById('copy-json-btn');
}

function bindEvents() {
  dom.themeToggle.addEventListener('click', () => {
    applyTheme(state.theme === 'dark' ? 'light' : 'dark');
  });

  document.querySelectorAll('.lang-btn').forEach((btn) => {
    btn.addEventListener('click', () => applyLanguage(btn.dataset.lang));
  });

  dom.copyApkShaBtn.addEventListener('click', async () => {
    const hash = state.catalog?.apk?.sha256;
    if (isHexSha256(hash) && await copyText(hash.toLowerCase())) {
      flashCopyFeedback(dom.copyApkShaBtn, t('copy'));
    }
  });

  dom.searchInput.addEventListener('input', () => {
    state.query = dom.searchInput.value;
    dom.searchClearBtn.hidden = !state.query;
    renderCatalog();
  });

  dom.searchClearBtn.addEventListener('click', () => {
    state.query = '';
    dom.searchInput.value = '';
    dom.searchClearBtn.hidden = true;
    dom.searchInput.focus();
    renderCatalog();
  });

  dom.clearFiltersBtn.addEventListener('click', () => {
    state.query = '';
    state.filter = 'all';
    dom.searchInput.value = '';
    dom.searchClearBtn.hidden = true;
    dom.filterWrap.querySelectorAll('.filter-tab').forEach((tab) => {
      const active = tab.dataset.filter === 'all';
      tab.classList.toggle('is-active', active);
      tab.setAttribute('aria-selected', String(active));
    });
    updateFilterPill();
    renderCatalog();
  });

  dom.filterWrap.querySelectorAll('.filter-tab').forEach((tab) => {
    tab.addEventListener('click', () => {
      state.filter = tab.dataset.filter;
      dom.filterWrap.querySelectorAll('.filter-tab').forEach((other) => {
        const active = other === tab;
        other.classList.toggle('is-active', active);
        other.setAttribute('aria-selected', String(active));
      });
      updateFilterPill();
      renderCatalog();
    });
  });

  dom.catalogRetryBtn.addEventListener('click', loadCatalog);

  document.querySelectorAll('[data-close-dialog]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const target = document.getElementById(btn.dataset.closeDialog);
      if (target) closeDialogAnimated(target);
    });
  });

  setupDialogBehavior(dom.detailDialog, () => {
    state.activeDetailApp = null;
    if (window.location.search.includes('app=') && window.history && typeof window.history.replaceState === 'function') {
      window.history.replaceState(null, '', window.location.pathname);
    }
  });

  setupDialogBehavior(dom.submitDialog);

  dom.detailCopyShaBtn.addEventListener('click', async () => {
    const hash = state.activeDetailApp?.sha256;
    if (isHexSha256(hash) && await copyText(hash.toLowerCase())) {
      flashCopyFeedback(dom.detailCopyShaBtn, t('copySha'));
    }
  });

  dom.detailShareBtn.addEventListener('click', async () => {
    if (!state.activeDetailApp) return;
    const shareUrl = `${window.location.origin}${window.location.pathname}?app=${encodeURIComponent(state.activeDetailApp.id)}`;
    if (await copyText(shareUrl)) {
      flashCopyFeedback(dom.detailShareBtn, t('copyShareLink'));
    }
  });

  dom.openSubmitBtn.addEventListener('click', openSubmitDialog);
  dom.footerSubmitBtn.addEventListener('click', openSubmitDialog);

  dom.rpkDropzone.addEventListener('click', () => dom.rpkFileInput.click());
  dom.rpkDropzone.addEventListener('keydown', (e) => {
    if (e.key === 'Enter' || e.key === ' ') {
      e.preventDefault();
      dom.rpkFileInput.click();
    }
  });

  dom.rpkFileInput.addEventListener('change', () => {
    const file = dom.rpkFileInput.files && dom.rpkFileInput.files[0];
    if (file) handleRpkFile(file);
    dom.rpkFileInput.value = '';
  });

  ['dragenter', 'dragover'].forEach((evt) => {
    dom.rpkDropzone.addEventListener(evt, (e) => {
      e.preventDefault();
      dom.rpkDropzone.classList.add('is-dragover');
    });
  });

  ['dragleave', 'drop'].forEach((evt) => {
    dom.rpkDropzone.addEventListener(evt, (e) => {
      e.preventDefault();
      dom.rpkDropzone.classList.remove('is-dragover');
    });
  });

  dom.rpkDropzone.addEventListener('drop', (e) => {
    const file = e.dataTransfer && e.dataTransfer.files && e.dataTransfer.files[0];
    if (file) handleRpkFile(file);
  });

  dom.submitForm.addEventListener('input', updateSubmitSnippet);
  dom.submitForm.addEventListener('change', updateSubmitSnippet);

  dom.copyJsonBtn.addEventListener('click', async () => {
    if (await copyText(dom.jsonOutput.textContent)) {
      flashCopyFeedback(dom.copyJsonBtn, t('copyJson'));
    }
  });

  window.addEventListener('resize', () => updateFilterPill(), { passive: true });
}

function init() {
  cacheDom();
  bindEvents();
  applyLanguage(state.lang);
  loadCatalog();
}

init();
