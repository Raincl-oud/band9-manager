/**
 * Zero-dependency client-side .rpk (ZIP) inspector & Web Crypto SHA-256 hasher.
 * Reads EOCD -> Central Directory -> Local File Header -> root manifest.json
 * plus optional raster app icon (PNG/JPEG/WebP) strictly in memory with hard safety caps.
 */

const MAX_RPK_BYTES = 16 * 1024 * 1024;
const MAX_MANIFEST_BYTES = 512 * 1024;
const MAX_ICON_BYTES = 512 * 1024;
const MAX_ZIP_ENTRIES = 2048;
const EOCD_SIGNATURE = 0x06054b50;
const CD_SIGNATURE = 0x02014b50;
const LFH_SIGNATURE = 0x04034b50;
const EOCD_MIN_LEN = 22;
const EOCD_MAX_SEARCH = 65557; // 22 + 65535 max comment

const utf8Decoder = new TextDecoder('utf-8', { fatal: false });

function normalizeEntryPath(rawPath) {
  let path = String(rawPath || '').replace(/\\/g, '/').trim();
  while (path.startsWith('./')) {
    path = path.slice(2);
  }
  return path;
}

function normalizeIconRelPath(rawPath) {
  if (typeof rawPath !== 'string') return null;
  let path = rawPath.replace(/\\/g, '/').trim();
  while (path.startsWith('/')) path = path.slice(1);
  while (path.startsWith('./')) path = path.slice(2);
  if (!path || path.length > 160) return null;
  const parts = path.split('/');
  if (parts.some((seg) => !seg || seg === '.' || seg === '..')) return null;
  return path;
}

function isUnsafePath(path) {
  if (!path || path.startsWith('/')) return true;
  const parts = path.split('/');
  return parts.some((segment) => segment === '..');
}

function detectRasterMime(bytes) {
  if (!(bytes instanceof Uint8Array) || bytes.byteLength < 12 || bytes.byteLength > MAX_ICON_BYTES) {
    return null;
  }
  // PNG: 89 50 4E 47 0D 0A 1A 0A
  if (
    bytes[0] === 0x89 && bytes[1] === 0x50 && bytes[2] === 0x4e && bytes[3] === 0x47 &&
    bytes[4] === 0x0d && bytes[5] === 0x0a && bytes[6] === 0x1a && bytes[7] === 0x0a
  ) {
    return 'image/png';
  }
  // JPEG: FF D8 FF
  if (bytes[0] === 0xff && bytes[1] === 0xd8 && bytes[2] === 0xff) {
    return 'image/jpeg';
  }
  // WebP: RIFF....WEBP
  if (
    bytes[0] === 0x52 && bytes[1] === 0x49 && bytes[2] === 0x46 && bytes[3] === 0x46 &&
    bytes[8] === 0x57 && bytes[9] === 0x45 && bytes[10] === 0x42 && bytes[11] === 0x50
  ) {
    return 'image/webp';
  }
  return null;
}

function bytesToHex(bytes) {
  const hex = new Array(bytes.length);
  for (let i = 0; i < bytes.length; i += 1) {
    hex[i] = bytes[i].toString(16).padStart(2, '0');
  }
  return hex.join('');
}

async function computeSha256Hex(buffer) {
  const subtle = globalThis.crypto && globalThis.crypto.subtle;
  if (!subtle || typeof subtle.digest !== 'function') {
    throw new Error('SHA-256 requires HTTPS or localhost');
  }
  const digest = await subtle.digest('SHA-256', buffer);
  return bytesToHex(new Uint8Array(digest));
}

function findEocdOffset(view, len) {
  if (len < EOCD_MIN_LEN) {
    throw new Error('File is too small to be a valid .rpk archive.');
  }
  const minOffset = Math.max(0, len - EOCD_MAX_SEARCH);
  for (let offset = len - EOCD_MIN_LEN; offset >= minOffset; offset -= 1) {
    if (view.getUint32(offset, true) !== EOCD_SIGNATURE) {
      continue;
    }
    const commentLen = view.getUint16(offset + 20, true);
    if (offset + EOCD_MIN_LEN + commentLen <= len) {
      return offset;
    }
  }
  throw new Error('ZIP End of Central Directory (EOCD) record not found.');
}

async function inflateDeflateRawBounded(compressedBytes, maxOutputBytes, label = 'entry') {
  if (typeof globalThis.DecompressionStream !== 'function') {
    throw new Error(
      'This browser does not support DecompressionStream("deflate-raw"). Use a modern browser to inspect compressed .rpk files.'
    );
  }

  let stream;
  try {
    stream = new globalThis.DecompressionStream('deflate-raw');
  } catch {
    throw new Error('deflate-raw decompression is unavailable in this browser.');
  }

  const writer = stream.writable.getWriter();
  const reader = stream.readable.getReader();

  const writePromise = (async () => {
    try {
      await writer.write(compressedBytes);
      await writer.close();
    } catch (err) {
      try {
        await writer.abort(err);
      } catch {
        // Ignore secondary abort failure.
      }
      throw err;
    }
  })();
  writePromise.catch(() => {});

  const chunks = [];
  let total = 0;

  try {
    while (true) {
      const { value, done } = await reader.read();
      if (done) break;
      if (!value || value.byteLength === 0) continue;
      total += value.byteLength;
      if (total > maxOutputBytes) {
        await reader.cancel(`${label} exceeds maximum allowed uncompressed size.`);
        throw new Error(`${label} exceeds the ${Math.round(maxOutputBytes / 1024)} KB decompressed safety cap.`);
      }
      chunks.push(value);
    }
  } finally {
    reader.releaseLock();
  }

  await writePromise;

  const out = new Uint8Array(total);
  let pos = 0;
  for (const chunk of chunks) {
    out.set(chunk, pos);
    pos += chunk.byteLength;
  }
  return out;
}

function indexCentralDirectory(view, bytes, eocdOffset, len) {
  const diskNumber = view.getUint16(eocdOffset + 4, true);
  const cdDisk = view.getUint16(eocdOffset + 6, true);
  const entriesOnDisk = view.getUint16(eocdOffset + 8, true);
  const totalEntries = view.getUint16(eocdOffset + 10, true);
  const cdSize = view.getUint32(eocdOffset + 12, true);
  const cdOffset = view.getUint32(eocdOffset + 16, true);

  if (
    totalEntries === 0xffff ||
    entriesOnDisk === 0xffff ||
    diskNumber === 0xffff ||
    cdDisk === 0xffff ||
    cdSize === 0xffffffff ||
    cdOffset === 0xffffffff
  ) {
    throw new Error('ZIP64 archives are not supported for .rpk packages.');
  }

  if (diskNumber !== 0 || cdDisk !== 0) {
    throw new Error('Multi-disk ZIP archives are not supported.');
  }

  if (totalEntries > MAX_ZIP_ENTRIES) {
    throw new Error(`Archive contains too many entries (${totalEntries} > ${MAX_ZIP_ENTRIES}).`);
  }

  if (cdOffset > len || cdSize > len - cdOffset) {
    throw new Error('Corrupt ZIP Central Directory bounds.');
  }

  const cdEnd = cdOffset + cdSize;
  let pos = cdOffset;
  const entries = new Map();

  for (let i = 0; i < totalEntries; i += 1) {
    if (pos + 46 > cdEnd) {
      throw new Error('Truncated ZIP Central Directory entry.');
    }
    if (view.getUint32(pos, true) !== CD_SIGNATURE) {
      throw new Error('Invalid ZIP Central Directory signature.');
    }

    const compressionMethod = view.getUint16(pos + 10, true);
    const compressedSize = view.getUint32(pos + 20, true);
    const uncompressedSize = view.getUint32(pos + 24, true);
    const nameLen = view.getUint16(pos + 28, true);
    const extraLen = view.getUint16(pos + 30, true);
    const commentLen = view.getUint16(pos + 32, true);
    const localHeaderOffset = view.getUint32(pos + 42, true);

    const nextPos = pos + 46 + nameLen + extraLen + commentLen;
    if (nextPos > cdEnd) {
      throw new Error('Truncated ZIP entry metadata.');
    }

    const nameBytes = bytes.subarray(pos + 46, pos + 46 + nameLen);
    const normalizedName = normalizeEntryPath(utf8Decoder.decode(nameBytes));

    if (isUnsafePath(normalizedName)) {
      throw new Error(`Unsafe archive path detected: "${normalizedName}".`);
    }

    if (
      compressedSize !== 0xffffffff &&
      uncompressedSize !== 0xffffffff &&
      localHeaderOffset !== 0xffffffff &&
      !normalizedName.endsWith('/')
    ) {
      entries.set(normalizedName.toLowerCase(), {
        path: normalizedName,
        compressionMethod,
        compressedSize,
        uncompressedSize,
        localHeaderOffset,
      });
    }

    pos = nextPos;
  }

  return entries;
}

async function readZipEntryBytes(view, bytes, entry, len, maxBytes, label) {
  const { compressionMethod, compressedSize, uncompressedSize, localHeaderOffset } = entry;

  if (uncompressedSize > maxBytes) {
    throw new Error(`${label} exceeds the ${Math.round(maxBytes / 1024)} KB cap (${uncompressedSize} bytes).`);
  }

  if (localHeaderOffset + 30 > len) {
    throw new Error('Truncated ZIP Local File Header.');
  }
  if (view.getUint32(localHeaderOffset, true) !== LFH_SIGNATURE) {
    throw new Error('Invalid ZIP Local File Header signature.');
  }

  const localNameLen = view.getUint16(localHeaderOffset + 26, true);
  const localExtraLen = view.getUint16(localHeaderOffset + 28, true);
  const dataStart = localHeaderOffset + 30 + localNameLen + localExtraLen;

  if (dataStart > len || compressedSize > len - dataStart) {
    throw new Error(`Compressed ${label} extends past end of file.`);
  }

  const payload = bytes.subarray(dataStart, dataStart + compressedSize);

  if (compressionMethod === 0) {
    if (compressedSize > maxBytes) {
      throw new Error(`Stored ${label} exceeds the ${Math.round(maxBytes / 1024)} KB safety cap.`);
    }
    return payload.slice();
  }

  if (compressionMethod === 8) {
    return inflateDeflateRawBounded(payload, maxBytes, label);
  }

  throw new Error(`Unsupported ZIP compression method (${compressionMethod}) for ${label}.`);
}

function parseManifestMetadata(manifestText) {
  let manifest;
  try {
    manifest = JSON.parse(manifestText);
  } catch {
    throw new Error('manifest.json contains invalid JSON.');
  }

  if (!manifest || typeof manifest !== 'object' || Array.isArray(manifest)) {
    throw new Error('manifest.json must be a JSON object.');
  }

  const packageName = typeof manifest.package === 'string' ? manifest.package.trim() : '';
  if (!packageName) {
    throw new Error('manifest.json is missing a non-empty "package" string.');
  }

  const appName =
    typeof manifest.name === 'string' && manifest.name.trim()
      ? manifest.name.trim()
      : packageName;

  const versionName =
    manifest.versionName !== undefined && manifest.versionName !== null
      ? String(manifest.versionName).trim()
      : '';

  const parsedCode = Number(manifest.versionCode);
  const versionCode = Number.isFinite(parsedCode) ? Math.trunc(parsedCode) : 0;

  const iconPath = normalizeIconRelPath(manifest.icon);

  return { packageName, appName, versionName, versionCode, iconPath };
}

/**
 * Inspects a browser File/Blob containing a Xiaomi Vela .rpk archive.
 * Extracts root manifest.json, computes SHA-256, and optionally extracts the
 * validated raster icon (PNG/JPEG/WebP) declared in manifest.json.
 */
export async function inspectRpkFile(file) {
  if (!file || typeof file.arrayBuffer !== 'function') {
    throw new Error('Please provide a valid .rpk file.');
  }

  const sizeBytes = Number(file.size);
  if (!Number.isFinite(sizeBytes) || sizeBytes <= 0) {
    throw new Error('The selected .rpk file is empty.');
  }
  if (sizeBytes > MAX_RPK_BYTES) {
    throw new Error('The selected .rpk file exceeds the 16 MB inspection limit.');
  }

  const buffer = await file.arrayBuffer();
  const actualSize = buffer.byteLength;
  if (actualSize <= 0 || actualSize > MAX_RPK_BYTES) {
    throw new Error('Invalid .rpk file size.');
  }

  const sha256 = await computeSha256Hex(buffer);

  const bytes = new Uint8Array(buffer);
  const view = new DataView(buffer);
  const eocdOffset = findEocdOffset(view, actualSize);
  const entries = indexCentralDirectory(view, bytes, eocdOffset, actualSize);
  const manifestEntry = entries.get('manifest.json');
  if (!manifestEntry) {
    throw new Error('Root manifest.json was not found inside this .rpk archive.');
  }

  const manifestBytes = await readZipEntryBytes(view, bytes, manifestEntry, actualSize, MAX_MANIFEST_BYTES, 'manifest.json');
  const manifestText = utf8Decoder.decode(manifestBytes);
  const meta = parseManifestMetadata(manifestText);

  const candidates = [];
  if (meta.iconPath) candidates.push(meta.iconPath);
  candidates.push('common/logo.png', 'assets/icon.png', 'icon.png');

  let extractedIconPath = null;
  let iconMime = null;
  let iconBytes = null;

  for (const cand of candidates) {
    const iconEntry = entries.get(cand.toLowerCase());
    if (!iconEntry) continue;
    try {
      const rawIcon = await readZipEntryBytes(view, bytes, iconEntry, actualSize, MAX_ICON_BYTES, iconEntry.path);
      const mime = detectRasterMime(rawIcon);
      if (mime) {
        extractedIconPath = iconEntry.path;
        iconMime = mime;
        iconBytes = rawIcon;
        break;
      }
    } catch {
      // Optional icon extraction never blocks valid .rpk inspection.
    }
  }

  return {
    packageName: meta.packageName,
    appName: meta.appName,
    versionName: meta.versionName,
    versionCode: meta.versionCode,
    sizeBytes: actualSize,
    sha256,
    iconPath: extractedIconPath,
    iconMime,
    iconBytes,
  };
}
