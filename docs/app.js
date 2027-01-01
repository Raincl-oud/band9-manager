import { inspectRpkFile } from './rpk-inspector.js';

const SVG_NS = 'http://www.w3.org/2000/svg';
const THEME_STORAGE_KEY = 'band9-theme';
const LANG_STORAGE_KEY = 'band9-lang';
const VALID_TABS = new Set(['install', 'catalog', 'docs']);
const VALID_CATEGORIES = new Set(['utilities', 'fitness', 'lifestyle', 'developer']);
const TRUSTED_REPO_HOSTS = new Set(['github.com', 'gitlab.com', 'codeberg.org']);
const TRUSTED_DOWNLOAD_HOSTS = new Set(['github.com', 'gitlab.com', 'codeberg.org', 'objects.githubusercontent.com']);

// Blocks ASCII control chars, HTML angle brackets, script/data URIs, inline handlers, and Unicode BiDi/zero-width spoof chars.
const UNSAFE_TEXT_RE = /[\u0000-\u001F\u007F\u200B-\u200F\u202A-\u202E\u2066-\u2069<>]|(?:javascript|vbscript|data|file)\s*:|on[a-z]+\s*=/i;
const URL_IN_TEXT_RE = /\bhttps?:\/\/|\bwww\./i;
const PACKAGE_RE = /^[a-z][a-z0-9_]*(\.[a-z0-9_]+){1,6}$/i;
const VERSION_RE = /^v?\d+(\.\d+){0,3}(-[a-z0-9._-]+)?$/i;
const AUTHOR_RE = /^[a-zA-Z0-9][a-zA-Z0-9 ._-]{1,38}$/;
const LICENSE_RE = /^[a-zA-Z0-9.+-]{2,24}$/;

const I18N = {
  en: {
    skipToMain: 'Skip to content',
    tabInstall: 'Install',
    tabCatalog: 'Catalog',
    tabDocs: 'Docs',
    navSubmit: 'Submit .rpk',
    submitCta: 'Submit Your .rpk',
    submitJoinCta: 'Submit .rpk to Catalog',
    heroTitle: 'Verified QuickApps for Band 9. Installed fully offline.',
    heroLead:
      'Install the zero-Internet Android companion app, browse open-source .rpk releases with real SHA-256 checksums, and flash directly over Bluetooth alongside official Play Store Mi Fitness.',
    downloadApk: 'Download Band9 Manager APK',
    exploreCatalog: 'Open QuickApp Catalog',
    proofTitle: 'Zero-Internet Proof',
    noInternetBadge: 'NO INTERNET',
    apkShaLabel: 'APK SHA-256',
    apkShaPending: 'Pending release build sync',
    copy: 'Copy',
    copied: 'Copied',
    copySha: 'Copy SHA-256',
    copyShareLink: 'Copy Share Link',
    copyJson: 'Copy JSON',
    installFlowHeading: 'From APK to Wrist in 3 Steps',
    installFlowLead: 'No modded Mi Fitness, no root, and no cloud account required.',
    readFullDocs: 'Read Full Documentation',
    contributeTitle: 'Built a QuickApp for Band 9?',
    contributeDesc:
      'Share your open-source .rpk with the community. Inspect your package locally in the browser to compute its SHA-256 and generate a ready-to-merge catalog entry.',
    catalogSubmitHeading: 'Want to list your QuickApp here?',
    catalogSubmitDesc:
      'Any developer can submit an open-source Band 9 .rpk release. Drop your .rpk file to auto-extract manifest metadata and SHA-256 — zero uploads, direct GitHub PR.',
    catalogHeading: 'QuickApp Catalog',
    bandbbsTitle: 'BandBBS Fallback',
    bandbbsNote: 'CN archive — check Global firmware',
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
    errorTitle: 'Unable to load catalog.json',
    retry: 'Retry',
    emptyTitle: 'No matching QuickApps',
    emptyDesc: 'Adjust your search terms or switch back to all categories.',
    clearFilters: 'Clear Filters',
    docsTocTitle: 'On This Page',
    docsSideNote: 'Need the Android installer first? Grab the signed zero-Internet APK from the Install tab.',
    goToInstall: 'Go to Install Tab',
    docsHeading: 'Documentation',
    docsLead:
      'Everything you need to run Band9 Manager alongside Play Store Mi Fitness, verify .rpk packages offline, and troubleshoot HyperOS Bluetooth connections.',
    docsSubmitHeading: 'Ready to publish your .rpk?',
    docsSubmitDesc:
      'Use the built-in client-side .rpk inspector to compute SHA-256 and generate a valid docs/data/catalog.json entry for your GitHub Pull Request.',
    handoffTitle: '3-Step Offline Handoff',
    handoff1: 'Download the .rpk from the official GitHub release above and copy its SHA-256.',
    handoff2: 'Open the downloaded file with Band9 Manager (or use Share → Band9 Manager).',
    handoff3: 'Tap Verify Clipboard inside the staging card, confirm the emerald match, and install.',
    footerNote:
      'Direct links to official open-source GitHub releases. Third-party .rpk binaries are never re-hosted without author permission.',
    footerRepo: 'GitHub',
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
    fRepoUrl: 'Repository URL (GitHub / GitLab / Codeberg)',
    fDownloadUrl: 'Direct Release .rpk URL (https://)',
    fDescription: 'Description',
    fDescriptionPlaceholder: 'Write a short description in English or Bahasa Indonesia…',
    fOfflineOnly: 'Runs fully offline (no companion phone app required)',
    openPr: 'Open GitHub PR',
    countFormat: (shown, total) => `${shown} of ${total} apps`,
    inspectOk: (meta) =>
      `Verified locally: ${meta.appName} (${meta.packageName}) · v${meta.versionName || '0'} (code ${meta.versionCode}) · ${formatBytes(meta.sizeBytes)}`,
    valReady: 'All checks passed — safe to copy JSON and open a GitHub PR.',
    valMissingRpk: 'Drop a local .rpk file first to verify manifest.json, exact sizeBytes, and SHA-256.',
    valPending: (n) => `${n} required check(s) remaining before Copy JSON and Open PR unlock.`,
    valUnsafe: 'Contains forbidden HTML, script, link, or control characters.',
    valNameReq: 'Enter a display name (2–48 plain-text characters, no URLs).',
    valPkgReq: 'Use reverse-domain format like com.author.app (letters, digits, underscores, dots).',
    valPkgMismatch: (pkg) => `Must match the inspected .rpk manifest packageName (${pkg}).`,
    valVersionReq: 'Enter a valid version like 1.0.0 or 1.2.3-beta.',
    valAuthorReq: 'Use 2–39 safe handle characters (letters, digits, spaces, ., _, -).',
    valCategoryReq: 'Choose one of the supported catalog categories.',
    valLicenseReq: 'Enter a valid license identifier like MIT, Apache-2.0, or GPL-3.0.',
    valRepoReq: 'Must be an https:// repository URL on github.com, gitlab.com, or codeberg.org (/owner/repo).',
    valDownloadReq: 'Must be a direct https:// release URL ending in .rpk on GitHub, GitLab, or Codeberg.',
    valDescReq: 'Write a plain-text description (8–220 characters, no HTML tags or links).',
    previewLogoWaiting: 'Drop .rpk to extract app logo',
    previewLogoExtracted: (path) => `Logo extracted (${path})`,
    previewLogoMissing: 'No raster icon found in .rpk — using vector badge',
    previewLogoNote: 'Live catalog card & Band 9 OLED preview. Extracted icons are sanitized via local canvas (64×64 PNG) before embedding.',
    themeToDark: 'Switch to dark theme',
    themeToLight: 'Switch to light theme',
    pageTitles: {
      install: 'Band9 Manager — Offline Android Installer',
      catalog: 'QuickApp Catalog — Band9 Manager',
      docs: 'Documentation — Band9 Manager',
    },
    installSteps: [
      {
        num: '01',
        title: 'Install Band9 Manager APK',
        desc: 'Download the signed zero-Internet APK above and allow installation on Android 8.0+ (API 26–36). Keep official Play Store Mi Fitness installed.',
        actionLabel: 'Check permissions & architecture →',
        actionTab: 'docs',
      },
      {
        num: '02',
        title: 'Import Mi Fitness log once',
        desc: 'Export a diagnostic log from Mi Fitness and open the .zip in Band9 Manager. Your AuthKey and historical battery snapshots are parsed completely offline.',
        actionLabel: 'Read HyperOS setup guide →',
        actionTab: 'docs',
      },
      {
        num: '03',
        title: 'Pick an .rpk and flash over Bluetooth',
        desc: 'Download any verified QuickApp from the Catalog tab, copy its SHA-256, open it with Band9 Manager, verify the emerald hash match, and install.',
        actionLabel: 'Browse QuickApp Catalog →',
        actionTab: 'catalog',
      },
    ],
    docsSections: [
      {
        id: 'setup-guide',
        tocLabel: 'HyperOS & Mi Fitness Setup',
        title: 'HyperOS & Mi Fitness Setup',
        intro:
          'Band9 Manager is designed to coexist cleanly with the official Google Play Store Mi Fitness app — no modded APK, no root access, and no cloud relay.',
        steps: [
          {
            title: 'Keep Play Store Mi Fitness paired normally',
            desc: 'Pair your Xiaomi Smart Band 9 inside the official Mi Fitness app once so notifications, firmware sync, and health data stay intact.',
          },
          {
            title: 'Export Mi Fitness diagnostic logs once',
            desc: 'In Mi Fitness, trigger diagnostic log export, then import the resulting .zip inside Band9 Manager. Both 3.33+ and 3.60+ redacted-MAC log formats are parsed locally to load your AuthKey and wearable battery history.',
          },
          {
            title: 'Pause Channel 5 contention only if needed',
            desc: 'On HyperOS, Mi Fitness aggressively reconnects to Bluetooth RFCOMM Channel 5 every few seconds. Use the built-in Mi Fitness App Info shortcut in Band9 Manager to temporarily disable Nearby Devices while flashing, then re-enable it afterward.',
          },
          {
            title: 'Download .rpk and open with Band9 Manager',
            desc: 'Open the Catalog tab (the in-app Catalog button jumps directly to ?tab=catalog), download a verified GitHub release .rpk, copy its SHA-256, and open or share the file into Band9 Manager.',
          },
        ],
        callout:
          'Band9 Manager automatically releases Bluetooth RFCOMM Channel 5 when you leave the app (onStop), so Mi Fitness resumes notifications and health sync without background battery drain.',
      },
      {
        id: 'offline-handoff',
        tocLabel: 'Offline SHA-256 Verification',
        title: 'Offline SHA-256 Verification Flow',
        intro:
          'Because Band9 Manager declares zero INTERNET permission, downloading happens in your browser while cryptographic verification and flashing happen completely offline.',
        steps: [
          {
            title: 'Copy SHA-256 from the catalog',
            desc: 'Tap Copy SHA-256 inside any app detail sheet before or after downloading the official GitHub Release .rpk file.',
          },
          {
            title: 'Stage via Open With or Share',
            desc: 'Tap the downloaded .rpk file and pick Band9 Manager. The app parses manifest.json safely (512 KB decompression cap) and computes the file SHA-256 locally in a staging card — it never auto-flashes blindly.',
          },
          {
            title: 'Confirm emerald match before flashing',
            desc: 'Tap Verify Clipboard on the staging card. A matching hash highlights emerald; a mismatch displays a red warning and requires explicit override confirmation.',
          },
        ],
      },
      {
        id: 'architecture',
        tocLabel: 'Permissions & Architecture',
        title: 'Zero-Internet Permissions & Architecture',
        intro:
          'Every permission declared in AndroidManifest.xml is auditable via aapt2 dump permissions and strictly scoped to local Bluetooth Classic SPP communication.',
        kv: [
          ['BLUETOOTH / BLUETOOTH_ADMIN', 'Legacy Bluetooth Classic RFCOMM access on Android 8–11 (maxSdkVersion 30).'],
          ['BLUETOOTH_CONNECT', 'Connects to your already-bonded Xiaomi Smart Band 9 on Android 12+ (API 31–36).'],
          ['BLUETOOTH_SCAN (neverForLocation)', 'Discovers bonded devices without requesting GPS or location permissions.'],
          ['INTERNET / FOREGROUND_SERVICE', 'Not declared. Zero network sockets, zero telemetry, zero persistent background wakelocks.'],
          ['Battery Health Telemetry', 'Computes honest discharge-cycle drain from local snapshots, Band 9 lastChargeTs, and optional Mi Fitness log imports.'],
        ],
      },
      {
        id: 'troubleshooting',
        tocLabel: 'Troubleshooting & FAQ',
        title: 'Troubleshooting & FAQ',
        intro: 'Verified fixes for common HyperOS and Xiaomi Smart Band 9 Global (M2345B1) edge cases.',
        faqs: [
          {
            q: 'Connection log shows "read failed, socket might closed or timeout, read ret: -1"',
            a: 'Play Store Mi Fitness 3.60+ retries RFCOMM Channel 5 every 2–4 seconds and respawns after Force Stop. Open the Mi Fitness shortcut inside Band9 Manager, temporarily switch off the Nearby Devices permission while installing/removing QuickApps, then turn it back on when finished.',
          },
          {
            q: 'Mi Fitness 3.60+ logs show only the last two MAC bytes (e.g., "71:06")',
            a: 'Band9 Manager automatically extracts the suffix MAC from Mi Fitness 3.60+ logs and resolves it against your phone’s bonded Bluetooth devices list once Bluetooth permission is granted.',
          },
          {
            q: 'Android says "App not installed as package conflicts with an existing package"',
            a: 'Release builds (v0.15.7+) use a persistent release signing key instead of the early debug key. Uninstall the older debug build once, install the release APK, and all future updates will upgrade in-place.',
          },
          {
            q: 'Why is the Delete button blocked on certain watchfaces?',
            a: 'Deleting the currently active or system-protected watchface can cause reboot loops on Vela OS. Switch to another watchface first before removing the old one.',
          },
        ],
      },
    ],
  },
  id: {
    skipToMain: 'Langsung ke konten',
    tabInstall: 'Install',
    tabCatalog: 'Katalog',
    tabDocs: 'Dokumentasi',
    navSubmit: 'Kirim .rpk',
    submitCta: 'Kirim .rpk Anda',
    submitJoinCta: 'Submit .rpk ke Katalog',
    heroTitle: 'QuickApp Terverifikasi untuk Band 9. Pasang Sepenuhnya Offline.',
    heroLead:
      'Pasang aplikasi pendamping Android tanpa izin Internet, jelajahi rilis .rpk open-source lengkap dengan SHA-256 asli, dan flash langsung lewat Bluetooth berdampingan dengan Mi Fitness Play Store.',
    downloadApk: 'Unduh APK Band9 Manager',
    exploreCatalog: 'Buka Katalog QuickApp',
    proofTitle: 'Bukti Tanpa Internet',
    noInternetBadge: 'NO INTERNET',
    apkShaLabel: 'SHA-256 APK',
    apkShaPending: 'Menunggu sinkronisasi rilis',
    copy: 'Salin',
    copied: 'Tersalin',
    copySha: 'Salin SHA-256',
    copyShareLink: 'Salin Tautan',
    copyJson: 'Salin JSON',
    installFlowHeading: 'Dari APK ke Band 9 dalam 3 Langkah',
    installFlowLead: 'Tanpa Mi Fitness modifikasi, tanpa root, dan tanpa akun cloud.',
    readFullDocs: 'Baca Dokumentasi Lengkap',
    contributeTitle: 'Punya QuickApp buatan sendiri untuk Band 9?',
    contributeDesc:
      'Bagikan file .rpk open-source Anda ke komunitas. Periksa paket langsung di browser untuk menghitung SHA-256 otomatis dan buat entri katalog siap Pull Request.',
    catalogSubmitHeading: 'Ingin aplikasi .rpk Anda masuk katalog ini?',
    catalogSubmitDesc:
      'Semua developer bisa mengirimkan rilis .rpk open-source untuk Band 9. Tarik file .rpk untuk membaca metadata manifest & SHA-256 secara lokal — tanpa upload file, langsung PR ke GitHub.',
    catalogHeading: 'Katalog QuickApp',
    bandbbsTitle: 'Cadangan BandBBS',
    bandbbsNote: 'Arsip CN — cek kompatibilitas Global',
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
    errorTitle: 'Gagal memuat catalog.json',
    retry: 'Coba Lagi',
    emptyTitle: 'Tidak ada QuickApp yang cocok',
    emptyDesc: 'Ubah kata kunci pencarian atau kembali ke semua kategori.',
    clearFilters: 'Reset Filter',
    docsTocTitle: 'Daftar Isi',
    docsSideNote: 'Belum pasang aplikasi Android-nya? Ambil APK bertanda tangan tanpa izin Internet di tab Install.',
    goToInstall: 'Ke Tab Install',
    docsHeading: 'Dokumentasi',
    docsLead:
      'Panduan lengkap menjalankan Band9 Manager berdampingan dengan Mi Fitness Play Store, verifikasi SHA-256 offline, serta solusi kendala Bluetooth di HyperOS.',
    docsSubmitHeading: 'Siap mempublikasikan .rpk Anda?',
    docsSubmitDesc:
      'Gunakan inspektor .rpk bawaan di browser untuk menghitung SHA-256 dan menghasilkan potongan JSON docs/data/catalog.json untuk GitHub Pull Request.',
    handoffTitle: '3 Langkah Handoff Offline',
    handoff1: 'Unduh file .rpk dari rilis resmi GitHub di atas lalu salin hash SHA-256.',
    handoff2: 'Buka file yang diunduh dengan Band9 Manager (atau pilih Bagikan → Band9 Manager).',
    handoff3: 'Ketuk Verify Clipboard di kartu staging, pastikan cocok (hijau), lalu pasang.',
    footerNote:
      'Tautan langsung ke rilis open-source resmi di GitHub. Binary .rpk pihak ketiga tidak pernah di-host ulang tanpa izin pembuatnya.',
    footerRepo: 'GitHub',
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
    fRepoUrl: 'URL Repositori (GitHub / GitLab / Codeberg)',
    fDownloadUrl: 'URL Unduhan .rpk Resmi (https://)',
    fDescription: 'Deskripsi',
    fDescriptionPlaceholder: 'Tulis deskripsi singkat bebas (Bahasa Indonesia atau Inggris)…',
    fOfflineOnly: 'Berjalan offline penuh (tanpa aplikasi pendamping di ponsel)',
    openPr: 'Buka PR GitHub',
    countFormat: (shown, total) => `${shown} dari ${total} aplikasi`,
    inspectOk: (meta) =>
      `Terverifikasi lokal: ${meta.appName} (${meta.packageName}) · v${meta.versionName || '0'} (code ${meta.versionCode}) · ${formatBytes(meta.sizeBytes)}`,
    valReady: 'Semua verifikasi lulus — aman untuk Salin JSON dan buka PR GitHub.',
    valMissingRpk: 'Masukkan file .rpk lokal dulu agar manifest.json, sizeBytes, dan SHA-256 terverifikasi.',
    valPending: (n) => `${n} kolom/verifikasi wajib perlu dilengkapi sebelum Salin JSON & Buka PR aktif.`,
    valUnsafe: 'Mengandung karakter HTML, skrip, tautan, atau karakter kontrol yang dilarang.',
    valNameReq: 'Isi nama tampilan (2–48 karakter teks biasa, tanpa URL).',
    valPkgReq: 'Gunakan format reverse-domain seperti com.author.app (huruf, angka, garis bawah, titik).',
    valPkgMismatch: (pkg) => `Harus sama dengan packageName dari manifest .rpk (${pkg}).`,
    valVersionReq: 'Isi versi valid seperti 1.0.0 atau 1.2.3-beta.',
    valAuthorReq: 'Gunakan 2–39 karakter nama/handle aman (huruf, angka, spasi, ., _, -).',
    valCategoryReq: 'Pilih salah satu kategori katalog yang tersedia.',
    valLicenseReq: 'Isi nama lisensi valid seperti MIT, Apache-2.0, atau GPL-3.0.',
    valRepoReq: 'Wajib URL https:// repositori di github.com, gitlab.com, atau codeberg.org (/owner/repo).',
    valDownloadReq: 'Wajib URL unduhan rilis langsung https:// berakhiran .rpk di GitHub, GitLab, atau Codeberg.',
    valDescReq: 'Tulis deskripsi teks biasa (8–220 karakter, tanpa tag HTML atau tautan).',
    previewLogoWaiting: 'Masukkan .rpk untuk ekstrak logo otomatis',
    previewLogoExtracted: (path) => `Logo terekstrak (${path})`,
    previewLogoMissing: 'Icon raster tidak ditemukan di .rpk — memakai ikon vektor',
    previewLogoNote: 'Pratinjau langsung kartu katalog & OLED Band 9. Logo hasil ekstrak dibersihkan via canvas lokal (PNG 64×64) sebelum masuk JSON.',
    themeToDark: 'Ganti ke tema gelap',
    themeToLight: 'Ganti ke tema terang',
    pageTitles: {
      install: 'Band9 Manager — Installer Android Offline',
      catalog: 'Katalog QuickApp — Band9 Manager',
      docs: 'Dokumentasi — Band9 Manager',
    },
    installSteps: [
      {
        num: '01',
        title: 'Pasang APK Band9 Manager',
        desc: 'Unduh APK resmi tanpa izin Internet di atas dan pasang di Android 8.0+ (API 26–36). Biarkan Mi Fitness resmi Play Store tetap terpasang.',
        actionLabel: 'Lihat detail izin & arsitektur →',
        actionTab: 'docs',
      },
      {
        num: '02',
        title: 'Impor log Mi Fitness sekali',
        desc: 'Ekspor log diagnostik dari Mi Fitness lalu impor file .zip ke Band9 Manager. AuthKey dan riwayat baterai terbaca sepenuhnya secara offline.',
        actionLabel: 'Baca panduan setup HyperOS →',
        actionTab: 'docs',
      },
      {
        num: '03',
        title: 'Pilih .rpk dan flash lewat Bluetooth',
        desc: 'Unduh QuickApp terverifikasi dari tab Katalog, salin SHA-256, buka dengan Band9 Manager, pastikan cocok hijau, lalu pasang ke Band 9.',
        actionLabel: 'Jelajahi Katalog QuickApp →',
        actionTab: 'catalog',
      },
    ],
    docsSections: [
      {
        id: 'setup-guide',
        tocLabel: 'Setup HyperOS & Mi Fitness',
        title: 'Setup HyperOS & Mi Fitness',
        intro:
          'Band9 Manager dirancang berjalan berdampingan dengan Mi Fitness resmi Play Store — tanpa APK modifikasi, tanpa root, dan tanpa relay cloud.',
        steps: [
          {
            title: 'Biarkan Mi Fitness Play Store tetap terhubung normal',
            desc: 'Pasangkan Xiaomi Smart Band 9 di aplikasi Mi Fitness resmi agar notifikasi, sinkronisasi firmware, dan data kesehatan tetap berjalan.',
          },
          {
            title: 'Ekspor log diagnostik Mi Fitness sekali',
            desc: 'Di Mi Fitness, lakukan ekspor log diagnostik lalu impor file .zip ke Band9 Manager. Format log versi 3.33+ maupun 3.60+ (MAC tersensor) dibaca lokal untuk mengambil AuthKey dan riwayat baterai.',
          },
          {
            title: 'Jeda rebutan Channel 5 hanya saat diperlukan',
            desc: 'Di HyperOS, Mi Fitness terus mencoba menyambung ulang RFCOMM Channel 5 setiap beberapa detik. Gunakan pintasan App Info Mi Fitness di dalam Band9 Manager untuk mematikan sementara izin Perangkat Terdekat (Nearby Devices) saat flashing, lalu nyalakan lagi setelah selesai.',
          },
          {
            title: 'Unduh .rpk dan buka dengan Band9 Manager',
            desc: 'Buka tab Katalog (tombol Catalog di aplikasi otomatis mengarah ke ?tab=catalog), unduh file .rpk dari rilis resmi GitHub, salin SHA-256, lalu buka atau bagikan file ke Band9 Manager.',
          },
        ],
        callout:
          'Band9 Manager otomatis melepas Bluetooth RFCOMM Channel 5 saat Anda keluar dari aplikasi (onStop), sehingga notifikasi dan sinkronisasi Mi Fitness langsung pulih tanpa menguras baterai.',
      },
      {
        id: 'offline-handoff',
        tocLabel: 'Verifikasi SHA-256 Offline',
        title: 'Alur Verifikasi SHA-256 Offline',
        intro:
          'Karena Band9 Manager memiliki 0 izin INTERNET, proses unduhan dilakukan lewat browser sementara verifikasi kriptografi dan pemasangan berlangsung 100% offline.',
        steps: [
          {
            title: 'Salin SHA-256 dari katalog',
            desc: 'Ketuk Salin SHA-256 pada detail aplikasi sebelum atau sesudah mengunduh file .rpk dari rilis resmi GitHub.',
          },
          {
            title: 'Staging lewat Buka Dengan atau Bagikan',
            desc: 'Ketuk file .rpk hasil unduhan lalu pilih Band9 Manager. Aplikasi membaca manifest.json secara aman (batas dekompresi 512 KB) dan menghitung SHA-256 lokal di kartu staging — tidak pernah auto-flash sembarangan.',
          },
          {
            title: 'Konfirmasi kecocokan hijau sebelum memasang',
            desc: 'Ketuk Verify Clipboard di kartu staging. Hash yang cocok menyala hijau; jika berbeda muncul peringatan merah yang mewajibkan konfirmasi ulang.',
          },
        ],
      },
      {
        id: 'architecture',
        tocLabel: 'Izin & Arsitektur',
        title: 'Izin Tanpa Internet & Arsitektur',
        intro:
          'Semua izin di AndroidManifest.xml dapat diaudit lewat aapt2 dump permissions dan dibatasi ketat untuk komunikasi Bluetooth Classic SPP lokal.',
        kv: [
          ['BLUETOOTH / BLUETOOTH_ADMIN', 'Akses Bluetooth Classic RFCOMM untuk Android 8–11 (maxSdkVersion 30).'],
          ['BLUETOOTH_CONNECT', 'Menghubungkan ke Xiaomi Smart Band 9 yang sudah ter-pair di Android 12+ (API 31–36).'],
          ['BLUETOOTH_SCAN (neverForLocation)', 'Memindai perangkat ter-pair tanpa meminta izin lokasi/GPS.'],
          ['INTERNET / FOREGROUND_SERVICE', 'Tidak dideklarasikan. Nol koneksi jaringan, nol telemetri, nol wakelock latar belakang.'],
          ['Telemetri Kesehatan Baterai', 'Menghitung laju konsumsi baterai secara jujur dari snapshot lokal, lastChargeTs Band 9, serta impor opsional riwayat log Mi Fitness.'],
        ],
      },
      {
        id: 'troubleshooting',
        tocLabel: 'Pemecahan Masalah & FAQ',
        title: 'Pemecahan Masalah & FAQ',
        intro: 'Solusi terverifikasi untuk kendala umum HyperOS dan Xiaomi Smart Band 9 Global (M2345B1).',
        faqs: [
          {
            q: 'Log koneksi menampilkan "read failed, socket might closed or timeout, read ret: -1"',
            a: 'Mi Fitness Play Store 3.60+ otomatis mencoba ulang RFCOMM Channel 5 setiap 2–4 detik dan aktif kembali setelah Paksa Berhenti. Gunakan tombol pintasan Mi Fitness di Band9 Manager, matikan sementara izin Perangkat Terdekat (Nearby Devices) selama memasang/menghapus QuickApp, lalu aktifkan kembali setelah selesai.',
          },
          {
            q: 'Log Mi Fitness 3.60+ hanya mencatat 2 byte terakhir MAC (mis. "71:06")',
            a: 'Band9 Manager otomatis mengekstrak akhiran MAC dari log Mi Fitness 3.60+ dan mencocokkannya dengan daftar perangkat Bluetooth ter-pair di ponsel Anda setelah izin Bluetooth diberikan.',
          },
          {
            q: 'Android menolak install dengan pesan "konflik dengan paket yang sudah ada"',
            a: 'Versi rilis (v0.15.7+) memakai kunci tanda tangan rilis permanen, berbeda dari versi debug awal. Hapus sekali versi debug lama, lalu pasang APK rilis — pembaruan berikutnya bisa langsung menimpa tanpa uninstall.',
          },
          {
            q: 'Kenapa tombol Hapus diblokir pada watchface tertentu?',
            a: 'Menghapus watchface yang sedang aktif atau bawaan sistem berisiko membuat Vela OS reboot loop. Ganti ke watchface lain dulu sebelum menghapus yang lama.',
          },
        ],
      },
    ],
  },
};

function resolveInitialTab() {
  const fromAttr = document.documentElement.dataset.tab;
  if (VALID_TABS.has(fromAttr)) return fromAttr;
  try {
    const params = new URLSearchParams(window.location.search);
    if (params.get('app')) return 'catalog';
    const qTab = (params.get('tab') || '').toLowerCase();
    if (VALID_TABS.has(qTab)) return qTab;
    const hash = (window.location.hash || '').replace(/^#/, '').toLowerCase();
    if (VALID_TABS.has(hash)) return hash;
    if (hash === 'setup') return 'docs';
  } catch {
    // Fallback to install.
  }
  return 'install';
}

const state = {
  lang: readStorage(LANG_STORAGE_KEY) === 'id' ? 'id' : 'en',
  theme: document.documentElement.dataset.theme === 'dark' ? 'dark' : 'light',
  tab: resolveInitialTab(),
  filter: 'all',
  query: '',
  catalog: null,
  activeDetailApp: null,
  inspectedRpk: null,
  touchedFields: new Set(),
  submitAttempted: false,
  submitValid: false,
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

function safeHttpsUrl(url) {
  if (typeof url !== 'string' || !/^https:\/\//i.test(url.trim())) return null;
  try {
    const parsed = new URL(url.trim());
    if (parsed.protocol !== 'https:' || parsed.username || parsed.password) return null;
    return parsed.href;
  } catch {
    return null;
  }
}

function validateTrustedRepoUrl(raw) {
  const safe = safeHttpsUrl(raw);
  if (!safe) return null;
  try {
    const u = new URL(safe);
    if (!TRUSTED_REPO_HOSTS.has(u.hostname.toLowerCase())) return null;
    if (u.search || u.hash) return null;
    const segments = u.pathname.split('/').filter(Boolean);
    if (segments.length < 2) return null;
    if (segments.some((s) => s === '.' || s === '..' || UNSAFE_TEXT_RE.test(s))) return null;
    return u.href;
  } catch {
    return null;
  }
}

function validateTrustedRpkUrl(raw) {
  const safe = safeHttpsUrl(raw);
  if (!safe) return null;
  try {
    const u = new URL(safe);
    const host = u.hostname.toLowerCase();
    if (!TRUSTED_DOWNLOAD_HOSTS.has(host)) return null;
    const segments = u.pathname.split('/').filter(Boolean);
    if (segments.some((s) => s === '.' || s === '..' || UNSAFE_TEXT_RE.test(s))) return null;
    if (!/\.rpk$/i.test(u.pathname)) return null;
    if (host === 'github.com') {
      // Must be /<owner>/<repo>/releases/download/<tag>/<file>.rpk
      if (segments.length < 6 || segments[2] !== 'releases' || segments[3] !== 'download') return null;
    } else if (segments.length < 3) {
      return null;
    }
    return u.href;
  } catch {
    return null;
  }
}

function isHexSha256(value) {
  return typeof value === 'string' && /^[0-9a-f]{64}$/i.test(value.trim());
}

function safeIconDataUrl(value) {
  if (typeof value !== 'string') return null;
  const trimmed = value.trim();
  if (!/^data:image\/(png|webp);base64,[A-Za-z0-9+/=]{16,24000}$/.test(trimmed)) return null;
  return trimmed;
}

async function sanitizeIconViaCanvas(iconBytes, iconMime) {
  if (!(iconBytes instanceof Uint8Array) || !iconMime || typeof document === 'undefined') {
    return { dataUrl: null, accentColor: '#22D3EE' };
  }
  const blob = new Blob([iconBytes], { type: iconMime });
  const objUrl = URL.createObjectURL(blob);
  try {
    const img = await new Promise((resolve, reject) => {
      const image = new Image();
      image.onload = () => resolve(image);
      image.onerror = () => reject(new Error('Failed to decode .rpk icon image.'));
      image.src = objUrl;
    });

    const renderToSize = (size) => {
      const canvas = document.createElement('canvas');
      canvas.width = size;
      canvas.height = size;
      const ctx = canvas.getContext('2d');
      ctx.clearRect(0, 0, size, size);
      const scale = Math.min(size / Math.max(1, img.naturalWidth), size / Math.max(1, img.naturalHeight));
      const w = Math.max(1, Math.round(img.naturalWidth * scale));
      const h = Math.max(1, Math.round(img.naturalHeight * scale));
      ctx.drawImage(img, Math.floor((size - w) / 2), Math.floor((size - h) / 2), w, h);
      return { canvas, ctx };
    };

    const { canvas, ctx } = renderToSize(64);
    let dataUrl = canvas.toDataURL('image/png');
    if (dataUrl.length > 22000) {
      dataUrl = renderToSize(48).canvas.toDataURL('image/png');
    }

    // Pick a vibrant dominant accent color from the icon pixels for the Band 9 OLED glow.
    let accentColor = '#22D3EE';
    try {
      const px = ctx.getImageData(0, 0, 64, 64).data;
      let bestScore = -1;
      let bestRgb = null;
      for (let i = 0; i < px.length; i += 16) {
        const a = px[i + 3];
        if (a < 180) continue;
        const r = px[i];
        const g = px[i + 1];
        const b = px[i + 2];
        const max = Math.max(r, g, b);
        const min = Math.min(r, g, b);
        const sat = max === 0 ? 0 : (max - min) / max;
        const lum = (0.299 * r + 0.587 * g + 0.114 * b) / 255;
        if (lum < 0.25 || lum > 0.9 || sat < 0.35) continue;
        const score = sat * (1 - Math.abs(lum - 0.58));
        if (score > bestScore) {
          bestScore = score;
          bestRgb = [r, g, b];
        }
      }
      if (bestRgb) {
        accentColor = `#${bestRgb.map((c) => c.toString(16).padStart(2, '0')).join('')}`;
      }
    } catch {
      // Fall back to cyan accent.
    }

    return { dataUrl: safeIconDataUrl(dataUrl), accentColor };
  } catch {
    return { dataUrl: null, accentColor: '#22D3EE' };
  } finally {
    URL.revokeObjectURL(objUrl);
  }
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

function buildTabUrl(tab, appId = null) {
  const params = new URLSearchParams();
  params.set('tab', tab);
  if (tab === 'catalog' && appId) {
    params.set('app', appId);
  }
  return `${window.location.pathname}?${params.toString()}`;
}

function switchTab(nextTab, { updateHistory = true, scrollToTop = true, preserveAppParam = false } = {}) {
  const tab = VALID_TABS.has(nextTab) ? nextTab : 'install';
  state.tab = tab;
  document.documentElement.dataset.tab = tab;

  document.querySelectorAll('.primary-tab[data-nav-tab]').forEach((link) => {
    const active = link.dataset.navTab === tab;
    if (active) {
      link.setAttribute('aria-current', 'page');
    } else {
      link.removeAttribute('aria-current');
    }
  });

  const titles = I18N[state.lang].pageTitles;
  if (titles && titles[tab]) {
    document.title = titles[tab];
  }

  if (updateHistory && window.history && typeof window.history.pushState === 'function') {
    const appId = preserveAppParam && state.activeDetailApp ? state.activeDetailApp.id : null;
    const targetUrl = buildTabUrl(tab, appId);
    if (`${window.location.pathname}${window.location.search}` !== targetUrl) {
      window.history.pushState({ tab }, '', targetUrl);
    }
  }

  if (tab === 'catalog') {
    requestAnimationFrame(() => updateFilterPill());
  }

  if (scrollToTop) {
    window.scrollTo({ top: 0, behavior: 'auto' });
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
 * Renders bespoke Band 9 192x490 AMOLED UI artwork inside the App Detail sheet.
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

  svgRoot.appendChild(svgEl('rect', { x: 0, y: 0, width: 192, height: 490, fill: '#000000' }));

  const defs = svgEl('defs', null,
    svgEl('radialGradient', { id: `oledGlow-${svgRoot.id}`, cx: '50%', cy: '18%', r: '58%' },
      svgEl('stop', { offset: '0%', 'stop-color': accent, 'stop-opacity': '0.18' }),
      svgEl('stop', { offset: '100%', 'stop-color': accent, 'stop-opacity': '0' })
    )
  );
  svgRoot.appendChild(defs);
  svgRoot.appendChild(svgEl('rect', { x: 0, y: 0, width: 192, height: 260, fill: `url(#oledGlow-${svgRoot.id})` }));

  const stageGroup = svgEl('g');

  stageGroup.appendChild(svgEl('text', {
    x: 96, y: 38, 'text-anchor': 'middle', fill: '#E2E8F0',
    'font-family': mono, 'font-size': 15, 'font-weight': 700, 'letter-spacing': '0.04em',
  }, timeText));

  stageGroup.appendChild(svgEl('rect', { x: 80, y: 47, width: 28, height: 7, rx: 3.5, fill: '#1E293B' }));
  stageGroup.appendChild(svgEl('rect', { x: 80, y: 47, width: 22, height: 7, rx: 3.5, fill: '#34D399' }));

  stageGroup.appendChild(svgEl('text', {
    x: 96, y: 92, 'text-anchor': 'middle', fill: accent,
    'font-family': sans, 'font-size': 17, 'font-weight': 800, 'letter-spacing': '0.02em',
  }, titleText));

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
    const safeLogo = safeIconDataUrl(app.iconDataUrl);
    if (safeLogo) {
      stageGroup.appendChild(svgEl('rect', { x: 46, y: 120, width: 100, height: 100, rx: 24, fill: '#0C121B', stroke: accent, 'stroke-width': 2 }));
      stageGroup.appendChild(svgEl('image', {
        x: 58, y: 132, width: 76, height: 76,
        href: safeLogo, preserveAspectRatio: 'xMidYMid meet',
      }));
      stageGroup.appendChild(svgEl('text', {
        x: 96, y: 248, 'text-anchor': 'middle', fill: '#F8FAFC',
        'font-family': mono, 'font-size': 16, 'font-weight': 800,
      }, `v${metricText.replace(/^v/i, '')}`));
      stageGroup.appendChild(svgEl('text', {
        x: 96, y: 268, 'text-anchor': 'middle', fill: '#94A3B8',
        'font-family': mono, 'font-size': 10, 'letter-spacing': '0.14em',
      }, metricLabel));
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
  }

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

  stageGroup.appendChild(svgEl('rect', { x: 24, y: 404, width: 144, height: 42, rx: 21, fill: accent }));
  stageGroup.appendChild(svgEl('text', {
    x: 96, y: 430, 'text-anchor': 'middle', fill: '#05080D',
    'font-family': sans, 'font-size': 13, 'font-weight': 800, 'letter-spacing': '0.06em',
  }, ctaText));

  stageGroup.appendChild(svgEl('rect', { x: 70, y: 468, width: 52, height: 4, rx: 2, fill: '#334155' }));

  svgRoot.appendChild(stageGroup);

  if (animate && typeof stageGroup.animate === 'function' && !prefersReducedMotion()) {
    stageGroup.style.transformOrigin = '96px 245px';
    stageGroup.animate(
      [
        { opacity: 0.25, transform: 'scale(0.96)' },
        { opacity: 1, transform: 'scale(1)' },
      ],
      { duration: 180, easing: 'cubic-bezier(0.23, 1, 0.32, 1)' }
    );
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

function renderInstallSteps() {
  if (!dom.installStepsGrid) return;
  clearNode(dom.installStepsGrid);
  const steps = I18N[state.lang].installSteps;
  steps.forEach((step) => {
    const li = el('li', { className: 'install-step' },
      el('span', { className: 'install-step-num', textContent: step.num }),
      el('h3', { className: 'install-step-title', textContent: step.title }),
      el('p', { className: 'install-step-desc', textContent: step.desc }),
      el('a', {
        className: 'install-step-action',
        href: `?tab=${step.actionTab}`,
        dataset: { navTab: step.actionTab },
        textContent: step.actionLabel,
      })
    );
    dom.installStepsGrid.appendChild(li);
  });
}

function renderDocumentation() {
  if (!dom.docsToc || !dom.docsContent) return;
  clearNode(dom.docsToc);
  clearNode(dom.docsContent);

  const sections = I18N[state.lang].docsSections;
  sections.forEach((sec) => {
    dom.docsToc.appendChild(
      el('a', {
        className: 'docs-toc-link',
        href: `#${sec.id}`,
        textContent: sec.tocLabel,
      })
    );

    const sectionEl = el('section', { className: 'doc-section', id: sec.id },
      el('h2', { className: 'doc-h2', textContent: sec.title }),
      el('p', { className: 'doc-p', textContent: sec.intro })
    );

    if (Array.isArray(sec.steps)) {
      const list = el('ol', { className: 'doc-steps' });
      sec.steps.forEach((step, idx) => {
        list.appendChild(
          el('li', { className: 'doc-step-item' },
            el('span', { className: 'doc-step-index', textContent: String(idx + 1) }),
            el('div', { className: 'doc-step-body' },
              el('h3', { className: 'doc-step-title', textContent: step.title }),
              el('p', { className: 'doc-step-desc', textContent: step.desc })
            )
          )
        );
      });
      sectionEl.appendChild(list);
    }

    if (sec.callout) {
      const infoIcon = svgEl('svg', {
        width: 16, height: 16, viewBox: '0 0 24 24', fill: 'none',
        stroke: 'currentColor', 'stroke-width': 1.9, 'stroke-linecap': 'round', 'stroke-linejoin': 'round', 'aria-hidden': 'true',
      }, svgEl('circle', { cx: 12, cy: 12, r: 9 }), svgEl('path', { d: 'M12 8v4M12 16h.01' }));
      sectionEl.appendChild(
        el('div', { className: 'doc-callout' }, infoIcon, el('p', { textContent: sec.callout }))
      );
    }

    if (Array.isArray(sec.kv)) {
      const dl = el('dl', { className: 'doc-kv-list' });
      sec.kv.forEach(([k, v]) => {
        dl.appendChild(
          el('div', { className: 'doc-kv-row' },
            el('dt', { textContent: k }),
            el('dd', { textContent: v })
          )
        );
      });
      sectionEl.appendChild(dl);
    }

    if (Array.isArray(sec.faqs)) {
      const faqWrap = el('div', { className: 'doc-faq-list' });
      sec.faqs.forEach((item, idx) => {
        const details = el('details', { className: 'doc-faq', open: idx === 0 },
          el('summary', { textContent: item.q }),
          el('div', { className: 'doc-faq-body' }, el('p', { textContent: item.a }))
        );
        faqWrap.appendChild(details);
      });
      sectionEl.appendChild(faqWrap);
    }

    dom.docsContent.appendChild(sectionEl);
  });
}

function applyLanguage(nextLang) {
  state.lang = nextLang === 'id' ? 'id' : 'en';
  document.documentElement.lang = state.lang;
  writeStorage(LANG_STORAGE_KEY, state.lang);

  if (dom.langSelect) {
    dom.langSelect.value = state.lang;
  }

  document.querySelectorAll('[data-i18n]').forEach((node) => {
    const key = node.dataset.i18n;
    const val = I18N[state.lang][key];
    if (typeof val === 'string') {
      node.textContent = val;
    }
  });

  const titles = I18N[state.lang].pageTitles;
  if (titles && titles[state.tab]) {
    document.title = titles[state.tab];
  }

  dom.searchInput.setAttribute('placeholder', t('searchPlaceholder'));
  dom.fDescription.setAttribute('placeholder', t('fDescriptionPlaceholder'));
  updateThemeButtonAria();
  renderApkProof();
  renderInstallSteps();
  renderDocumentation();

  if (state.catalog) {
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
  if (!activeTab || !dom.filterPill || activeTab.offsetWidth === 0) return;
  const left = activeTab.offsetLeft;
  const width = activeTab.offsetWidth;
  dom.filterPill.style.width = `${width}px`;
  dom.filterPill.style.transform = `translateX(${left}px)`;
  if (!dom.filterWrap.classList.contains('is-ready')) {
    requestAnimationFrame(() => dom.filterWrap.classList.add('is-ready'));
  }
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

  const safeLogo = safeIconDataUrl(app.iconDataUrl);
  const swatchInner = safeLogo
    ? el('img', { className: 'app-logo-img', src: safeLogo, alt: '', loading: 'lazy' })
    : makeMiniIcon(app.preview?.kind || app.id);

  return el('article', {
    className: `app-card${isSoon ? ' is-coming-soon' : ''}`,
    dataset: { appId: app.id },
  },
    el('div', { className: 'card-inner' },
      el('div', { className: 'card-top' },
        el('div', { className: 'card-title-block' },
          el('h3', { className: 'card-title', textContent: app.name }),
          el('p', { className: 'card-author', textContent: `${app.author} · ${app.category}` })
        ),
        el('div', { className: 'card-swatch' }, swatchInner)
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
  populateDetailDialog(app);

  if (syncUrl && window.history && typeof window.history.replaceState === 'function') {
    window.history.replaceState({ tab: state.tab }, '', buildTabUrl('catalog', app.id));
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

async function handleRpkFile(file) {
  if (!file) return;
  dom.inspectStatus.hidden = false;
  dom.inspectStatus.className = 'inspect-status';
  dom.inspectStatus.textContent = `Inspecting ${file.name}…`;

  try {
    const meta = await inspectRpkFile(file);
    let iconDataUrl = null;
    let iconAccent = '#22D3EE';
    if (meta.iconBytes && meta.iconMime) {
      const sanitized = await sanitizeIconViaCanvas(meta.iconBytes, meta.iconMime);
      iconDataUrl = sanitized.dataUrl;
      iconAccent = sanitized.accentColor;
    }
    state.inspectedRpk = { ...meta, iconDataUrl, iconAccent };
    dom.inspectStatus.className = 'inspect-status is-ok';
    dom.inspectStatus.textContent = I18N[state.lang].inspectOk(meta);

    if (!dom.fName.value.trim()) dom.fName.value = meta.appName;
    dom.fPackage.value = meta.packageName;
    if (meta.versionName) dom.fVersion.value = meta.versionName;
    state.touchedFields.add('f-package');
    if (meta.versionName) state.touchedFields.add('f-version');
    updateSubmitSnippet();
  } catch (err) {
    state.inspectedRpk = null;
    dom.inspectStatus.className = 'inspect-status is-error';
    dom.inspectStatus.textContent = err && err.message ? err.message : 'Failed to inspect .rpk archive.';
    updateSubmitSnippet();
  }
}

function normalizePlainText(value) {
  return String(value || '').replace(/\s+/g, ' ').trim();
}

function setFieldValidationState(input, errorMessage) {
  if (!input) return;
  const errorId = input.dataset.error;
  const errorNode = errorId ? document.getElementById(errorId) : null;
  const showError = Boolean(errorMessage) && (state.submitAttempted || state.touchedFields.has(input.id));

  if (typeof input.setCustomValidity === 'function') {
    input.setCustomValidity(errorMessage || '');
  }
  input.setAttribute('aria-invalid', showError ? 'true' : 'false');

  if (errorNode) {
    errorNode.textContent = showError ? errorMessage : '';
    errorNode.classList.toggle('is-visible', showError);
    if (showError) {
      input.setAttribute('aria-describedby', errorId);
    } else {
      input.removeAttribute('aria-describedby');
    }
  }
}

function validateSubmitForm() {
  const fields = [
    {
      input: dom.fName,
      check: (raw) => {
        const val = normalizePlainText(raw);
        if (UNSAFE_TEXT_RE.test(raw)) return t('valUnsafe');
        if (val.length < 2 || val.length > 48 || URL_IN_TEXT_RE.test(val)) return t('valNameReq');
        return '';
      },
    },
    {
      input: dom.fPackage,
      check: (raw) => {
        const val = raw.trim();
        if (UNSAFE_TEXT_RE.test(raw)) return t('valUnsafe');
        if (!PACKAGE_RE.test(val) || val.length > 80) return t('valPkgReq');
        if (state.inspectedRpk && state.inspectedRpk.packageName && val !== state.inspectedRpk.packageName) {
          return I18N[state.lang].valPkgMismatch(state.inspectedRpk.packageName);
        }
        return '';
      },
    },
    {
      input: dom.fVersion,
      check: (raw) => {
        const val = raw.trim();
        if (UNSAFE_TEXT_RE.test(raw)) return t('valUnsafe');
        if (!VERSION_RE.test(val) || val.length > 24) return t('valVersionReq');
        return '';
      },
    },
    {
      input: dom.fAuthor,
      check: (raw) => {
        const val = normalizePlainText(raw);
        if (UNSAFE_TEXT_RE.test(raw)) return t('valUnsafe');
        if (!AUTHOR_RE.test(val)) return t('valAuthorReq');
        return '';
      },
    },
    {
      input: dom.fCategory,
      check: (raw) => (VALID_CATEGORIES.has(raw) ? '' : t('valCategoryReq')),
    },
    {
      input: dom.fLicense,
      check: (raw) => {
        const val = raw.trim();
        if (UNSAFE_TEXT_RE.test(raw)) return t('valUnsafe');
        if (!LICENSE_RE.test(val)) return t('valLicenseReq');
        return '';
      },
    },
    {
      input: dom.fRepo,
      check: (raw) => {
        if (UNSAFE_TEXT_RE.test(raw)) return t('valUnsafe');
        return validateTrustedRepoUrl(raw) ? '' : t('valRepoReq');
      },
    },
    {
      input: dom.fDownload,
      check: (raw) => {
        if (UNSAFE_TEXT_RE.test(raw)) return t('valUnsafe');
        return validateTrustedRpkUrl(raw) ? '' : t('valDownloadReq');
      },
    },
    {
      input: dom.fDescription,
      check: (raw) => {
        const val = normalizePlainText(raw);
        if (UNSAFE_TEXT_RE.test(raw) || URL_IN_TEXT_RE.test(val)) return t('valUnsafe');
        if (val.length < 8 || val.length > 220) return t('valDescReq');
        return '';
      },
    },
  ];

  let invalidCount = 0;
  let firstInvalidInput = null;
  let hasUnsafeContent = false;

  for (const item of fields) {
    const err = item.check(item.input.value);
    setFieldValidationState(item.input, err);
    if (err) {
      invalidCount += 1;
      if (!firstInvalidInput) firstInvalidInput = item.input;
      if (err === t('valUnsafe')) hasUnsafeContent = true;
    }
  }

  const hasValidRpk = Boolean(
    state.inspectedRpk &&
    isHexSha256(state.inspectedRpk.sha256) &&
    Number.isFinite(state.inspectedRpk.sizeBytes) &&
    state.inspectedRpk.sizeBytes > 0
  );

  const totalRemaining = invalidCount + (hasValidRpk ? 0 : 1);
  return {
    isValid: totalRemaining === 0,
    hasValidRpk,
    invalidCount,
    totalRemaining,
    firstInvalidInput,
    hasUnsafeContent,
  };
}

function buildPrEntryObject() {
  const rawName = normalizePlainText(dom.fName.value) || state.inspectedRpk?.appName || 'My QuickApp';
  const rawPkg = dom.fPackage.value.trim() || state.inspectedRpk?.packageName || 'com.example.quickapp';
  const rawVersion = dom.fVersion.value.trim().replace(/^v/i, '') || state.inspectedRpk?.versionName || '1.0.0';
  const rawAuthor = normalizePlainText(dom.fAuthor.value) || 'your-handle';
  const category = VALID_CATEGORIES.has(dom.fCategory.value) ? dom.fCategory.value : 'utilities';
  const license = dom.fLicense.value.trim() || 'MIT';
  const repoUrl = validateTrustedRepoUrl(dom.fRepo.value);
  const downloadUrl = validateTrustedRpkUrl(dom.fDownload.value);
  const description = normalizePlainText(dom.fDescription.value) || 'Short description of your QuickApp.';
  const offlineOnly = Boolean(dom.fOffline.checked);
  const slug = rawName.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '') || 'quickapp';

  const badges = ['Open Source'];
  if (offlineOnly) badges.push('Offline-Only');
  badges.push('Global');

  const entry = {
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
    summary: { en: description, id: description },
    description: { en: description, id: description },
    notes: { en: '', id: '' },
    preview: {
      kind: 'custom-rpk',
      themeColor: state.inspectedRpk?.iconAccent || '#22D3EE',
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
  };
  if (state.inspectedRpk?.iconDataUrl) {
    entry.iconDataUrl = state.inspectedRpk.iconDataUrl;
  }
  return entry;
}

function updateSubmitLivePreview(entry) {
  if (!dom.submitBandSvg || !dom.submitLogoTile) return;
  dom.submitPreviewName.textContent = entry.name;
  dom.submitPreviewPkg.textContent = entry.packageName;

  clearNode(dom.submitLogoTile);
  const safeLogo = safeIconDataUrl(entry.iconDataUrl);
  if (safeLogo) {
    dom.submitLogoTile.appendChild(el('img', { className: 'app-logo-img', src: safeLogo, alt: '' }));
    dom.submitLogoBadge.className = 'badge badge-emerald';
    dom.submitLogoBadge.textContent = I18N[state.lang].previewLogoExtracted(state.inspectedRpk?.iconPath || 'icon');
  } else {
    dom.submitLogoTile.appendChild(makeMiniIcon(entry.id));
    dom.submitLogoBadge.className = state.inspectedRpk ? 'badge badge-orange' : 'badge';
    dom.submitLogoBadge.textContent = state.inspectedRpk ? t('previewLogoMissing') : t('previewLogoWaiting');
  }

  renderBandPreview(dom.submitBandSvg, entry, false);
}

function updateSubmitSnippet() {
  if (!dom.jsonOutput) return;
  const descLen = dom.fDescription.value.length;
  dom.descCounter.textContent = `${descLen} / 220`;

  const validation = validateSubmitForm();
  state.submitValid = validation.isValid;

  const entry = buildPrEntryObject();
  updateSubmitLivePreview(entry);
  dom.jsonOutput.textContent = JSON.stringify(entry, null, 2);

  dom.copyJsonBtn.classList.toggle('is-disabled', !validation.isValid);
  dom.copyJsonBtn.setAttribute('aria-disabled', String(!validation.isValid));
  dom.openPrBtn.classList.toggle('is-disabled', !validation.isValid);
  dom.openPrBtn.setAttribute('aria-disabled', String(!validation.isValid));

  dom.snippetWarn.hidden = false;
  if (validation.isValid) {
    dom.snippetWarn.className = 'snippet-warn is-valid';
    dom.snippetWarn.textContent = t('valReady');
  } else if (validation.hasUnsafeContent) {
    dom.snippetWarn.className = 'snippet-warn is-error';
    dom.snippetWarn.textContent = t('valUnsafe');
  } else if (!validation.hasValidRpk) {
    dom.snippetWarn.className = 'snippet-warn';
    dom.snippetWarn.textContent = t('valMissingRpk');
  } else {
    dom.snippetWarn.className = state.submitAttempted ? 'snippet-warn is-error' : 'snippet-warn';
    dom.snippetWarn.textContent = I18N[state.lang].valPending(validation.totalRemaining);
  }
}

function revealSubmitErrors() {
  state.submitAttempted = true;
  const validation = validateSubmitForm();
  updateSubmitSnippet();
  if (!validation.hasValidRpk) {
    dom.rpkDropzone.focus();
  } else if (validation.firstInvalidInput) {
    validation.firstInvalidInput.focus();
  }
  return validation.isValid;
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

    const params = new URLSearchParams(window.location.search);
    const deepAppId = params.get('app');
    const matchedDeepApp = deepAppId ? data.apps.find((a) => a.id === deepAppId) : null;

    renderCatalog();
    requestAnimationFrame(() => updateFilterPill());

    if (matchedDeepApp) {
      switchTab('catalog', { updateHistory: false, scrollToTop: false });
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
  dom.langSelect = document.getElementById('lang-select');
  dom.themeToggle = document.getElementById('theme-toggle');
  dom.apkDownloadBtn = document.getElementById('apk-download-btn');
  dom.apkVersionMeta = document.getElementById('apk-version-meta');
  dom.apkSizeMeta = document.getElementById('apk-size-meta');
  dom.apkDateMeta = document.getElementById('apk-date-meta');
  dom.apkPermissionsList = document.getElementById('apk-permissions-list');
  dom.apkShaValue = document.getElementById('apk-sha-value');
  dom.copyApkShaBtn = document.getElementById('copy-apk-sha-btn');

  dom.installStepsGrid = document.getElementById('install-steps-grid');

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

  dom.docsToc = document.getElementById('docs-toc');
  dom.docsContent = document.getElementById('docs-content');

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
  dom.submitBandSvg = document.getElementById('submit-band-svg');
  dom.submitLogoTile = document.getElementById('submit-logo-tile');
  dom.submitPreviewName = document.getElementById('submit-preview-name');
  dom.submitPreviewPkg = document.getElementById('submit-preview-pkg');
  dom.submitLogoBadge = document.getElementById('submit-logo-badge');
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
  dom.fDescription = document.getElementById('f-description');
  dom.descCounter = document.getElementById('desc-counter');
  dom.fOffline = document.getElementById('f-offline');
  dom.snippetWarn = document.getElementById('snippet-warn');
  dom.jsonOutput = document.getElementById('json-output');
  dom.copyJsonBtn = document.getElementById('copy-json-btn');
  dom.openPrBtn = document.getElementById('open-pr-btn');
}

function bindEvents() {
  document.addEventListener('click', (e) => {
    const submitTrigger = e.target.closest('[data-open-submit]');
    if (submitTrigger) {
      e.preventDefault();
      openSubmitDialog();
      return;
    }

    const tabLink = e.target.closest('a[data-nav-tab]');
    if (tabLink && !e.metaKey && !e.ctrlKey && !e.shiftKey && !e.altKey && e.button === 0) {
      e.preventDefault();
      switchTab(tabLink.dataset.navTab, { updateHistory: true, scrollToTop: true });
    }
  });

  window.addEventListener('popstate', () => {
    const params = new URLSearchParams(window.location.search);
    const qTab = (params.get('tab') || '').toLowerCase();
    const deepAppId = params.get('app');
    const targetTab = deepAppId ? 'catalog' : (VALID_TABS.has(qTab) ? qTab : 'install');
    switchTab(targetTab, { updateHistory: false, scrollToTop: false });

    if (deepAppId && state.catalog) {
      const app = state.catalog.apps.find((a) => a.id === deepAppId);
      if (app) openDetailDialog(app, false);
    } else if (dom.detailDialog.open) {
      closeDialogAnimated(dom.detailDialog);
    }
  });

  dom.themeToggle.addEventListener('click', () => {
    applyTheme(state.theme === 'dark' ? 'light' : 'dark');
  });

  dom.langSelect.addEventListener('change', () => {
    applyLanguage(dom.langSelect.value);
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
      window.history.replaceState({ tab: state.tab }, '', buildTabUrl(state.tab));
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
    const shareUrl = `${window.location.origin}${buildTabUrl('catalog', state.activeDetailApp.id)}`;
    if (await copyText(shareUrl)) {
      flashCopyFeedback(dom.detailShareBtn, t('copyShareLink'));
    }
  });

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

  dom.submitForm.addEventListener('blur', (e) => {
    if (e.target && e.target.id) {
      state.touchedFields.add(e.target.id);
      updateSubmitSnippet();
    }
  }, true);

  dom.submitForm.addEventListener('input', (e) => {
    if (e.target && e.target.id && (state.touchedFields.has(e.target.id) || UNSAFE_TEXT_RE.test(e.target.value))) {
      state.touchedFields.add(e.target.id);
    }
    updateSubmitSnippet();
  });

  dom.submitForm.addEventListener('change', (e) => {
    if (e.target && e.target.id) {
      state.touchedFields.add(e.target.id);
    }
    updateSubmitSnippet();
  });

  dom.copyJsonBtn.addEventListener('click', async () => {
    if (!state.submitValid) {
      revealSubmitErrors();
      return;
    }
    if (await copyText(dom.jsonOutput.textContent)) {
      flashCopyFeedback(dom.copyJsonBtn, t('copyJson'));
    }
  });

  dom.openPrBtn.addEventListener('click', (e) => {
    if (!state.submitValid) {
      e.preventDefault();
      revealSubmitErrors();
    }
  });

  window.addEventListener('resize', () => updateFilterPill(), { passive: true });
}

function init() {
  cacheDom();
  bindEvents();
  switchTab(state.tab, { updateHistory: false, scrollToTop: false });
  applyLanguage(state.lang);
  loadCatalog();
}

init();
