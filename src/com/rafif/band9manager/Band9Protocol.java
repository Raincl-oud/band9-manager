package com.rafif.band9manager;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.CRC32;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Pure-Java implementation of Xiaomi Smart Band 9 (Vela OS) SPP/L1 V2 protocol,
 * miwear-auth cryptography, WearPacket Protobuf codec (QuickApps, WatchFaces,
 * System telemetry, Raw Probe, bounded tree dumper), MASS .rpk framing, and
 * Mi Fitness About log credential extraction.
 *
 * Zero android.* imports so it runs directly on desktop JDK 17 tests.
 */
public final class Band9Protocol {

    public static final byte[] SPP_LINK_MAGIC = new byte[]{(byte) 0xBA, (byte) 0xDC, (byte) 0xFE};
    public static final byte SPP_LINK_TRAILER = (byte) 0xEF;
    public static final byte[] L1_MAGIC = new byte[]{(byte) 0xA5, (byte) 0xA5};

    // Exact 22-byte Session Config TLV request (subcmd=0x01, v1.0.0, 64512 PDU, 32 credits, 10000 ms)
    public static final byte[] L1_SESSION_CONFIG_REQ = hexToBytes(
            "01"
                    + "010300010000"
                    + "02020000fc"
                    + "0302002000"
                    + "0402001027"
    );

    // WearPacket Type IDs
    public static final int TYPE_ACCOUNT = 1;
    public static final int TYPE_SYSTEM = 2;
    public static final int TYPE_WATCH_FACE = 4;
    public static final int TYPE_THIRDPARTY_APP = 20;
    public static final int TYPE_MASS = 22;

    // System sub-IDs
    public static final int SYS_GET_DEVICE_STATUS = 1;
    public static final int SYS_GET_DEVICE_INFO = 2;
    public static final int SYS_GET_STORAGE_INFO = 62;
    public static final int SYS_UNSOLICITED_BATTERY = 97;

    // WatchFace sub-IDs
    public static final int WF_GET_INSTALLED_LIST = 0;
    public static final int WF_SET_WATCH_FACE = 1;
    public static final int WF_REMOVE_WATCH_FACE = 2;

    // ThirdpartyApp sub-IDs
    public static final int TPA_GET_INSTALLED_LIST = 0;
    public static final int TPA_PREPARE_INSTALL_APP = 1;
    public static final int TPA_REPORT_INSTALL_RESULT = 2;
    public static final int TPA_REMOVE_APP = 3;
    public static final int TPA_LAUNCH_APP = 4;

    // Battery ChargeStatus enum
    public static final int CHARGE_UNKNOWN = 0;
    public static final int CHARGE_CHARGING = 1;
    public static final int CHARGE_NOT_CHARGING = 2;
    public static final int CHARGE_FULL = 3;

    // Tree dumper & raw probe safety bounds
    public static final int MAX_RAW_EXTRA_BYTES = 4096;
    public static final int TREE_MAX_DEPTH = 6;
    public static final int TREE_MAX_FIELDS = 256;
    public static final int TREE_MAX_OUTPUT_CHARS = 12_000;
    public static final int TREE_MAX_HEX_PREVIEW_BYTES = 32;
    private static final int TREE_MAX_UTF8_BYTES = 256;

    private Band9Protocol() {}

    // =========================================================================
    // 1. Strict Standard Protobuf Wire Encoder / Decoder (proto2)
    // =========================================================================

    public static byte[] pbEncodeVarint(long value) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(10);
        long v = value;
        while (true) {
            int b = (int) (v & 0x7FL);
            v >>>= 7;
            if (v != 0L) {
                out.write(b | 0x80);
            } else {
                out.write(b);
                break;
            }
        }
        return out.toByteArray();
    }

    public static byte[] pbFieldVarint(int fieldNum, long value) {
        return concat(pbEncodeVarint(((long) fieldNum << 3) | 0L), pbEncodeVarint(value));
    }

    public static byte[] pbFieldBytes(int fieldNum, byte[] data) {
        byte[] safe = data != null ? data : new byte[0];
        return concat(
                pbEncodeVarint(((long) fieldNum << 3) | 2L),
                pbEncodeVarint(safe.length),
                safe
        );
    }

    public static byte[] pbFieldString(int fieldNum, String text) {
        String safe = text != null ? text : "";
        return pbFieldBytes(fieldNum, safe.getBytes(StandardCharsets.UTF_8));
    }

    public static byte[] pbFieldFloat32(int fieldNum, float value) {
        byte[] f = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putFloat(value).array();
        return concat(pbEncodeVarint(((long) fieldNum << 3) | 5L), f);
    }

    public static final class PbField {
        public final int fieldNum;
        public final int wireType;
        public final long varintVal;
        public final byte[] bytesVal;

        public PbField(int wireType, long varintVal, byte[] bytesVal) {
            this(0, wireType, varintVal, bytesVal);
        }

        public PbField(int fieldNum, int wireType, long varintVal, byte[] bytesVal) {
            this.fieldNum = fieldNum;
            this.wireType = wireType;
            this.varintVal = varintVal;
            this.bytesVal = bytesVal;
        }
    }

    private static final class VarintRead {
        final long value;
        final int nextPos;

        VarintRead(long value, int nextPos) {
            this.value = value;
            this.nextPos = nextPos;
        }
    }

    private static VarintRead readVarintStrict(byte[] data, int start, int end) {
        long val = 0L;
        int pos = start;
        int shift = 0;
        for (int count = 0; count < 10; count++) {
            if (pos >= end) {
                throw new IllegalArgumentException("Truncated varint at offset " + start);
            }
            int b = data[pos++] & 0xFF;
            if (count == 9 && (b & 0xFE) != 0) {
                throw new IllegalArgumentException("Varint overflow at offset " + start);
            }
            val |= (long) (b & 0x7F) << shift;
            if ((b & 0x80) == 0) {
                return new VarintRead(val, pos);
            }
            shift += 7;
        }
        throw new IllegalArgumentException("Varint exceeds 10 bytes at offset " + start);
    }

    public static Map<Integer, List<PbField>> pbDecodeFields(byte[] data) {
        if (data == null) throw new IllegalArgumentException("Null protobuf payload");
        Map<Integer, List<PbField>> fields = new HashMap<>();
        int i = 0;
        int n = data.length;
        while (i < n) {
            VarintRead tagRead = readVarintStrict(data, i, n);
            i = tagRead.nextPos;
            long tag = tagRead.value;
            int wireType = (int) (tag & 0x07L);
            long rawFieldNum = tag >>> 3;
            if (rawFieldNum == 0L || rawFieldNum > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("Invalid protobuf field number: " + rawFieldNum);
            }
            int fieldNum = (int) rawFieldNum;
            PbField entry;
            if (wireType == 0) {
                VarintRead vr = readVarintStrict(data, i, n);
                i = vr.nextPos;
                entry = new PbField(fieldNum, 0, vr.value, null);
            } else if (wireType == 1) {
                if (i + 8 > n) throw new IllegalArgumentException("Truncated fixed64");
                entry = new PbField(fieldNum, 1, 0L, Arrays.copyOfRange(data, i, i + 8));
                i += 8;
            } else if (wireType == 2) {
                VarintRead lr = readVarintStrict(data, i, n);
                i = lr.nextPos;
                long len = lr.value;
                if (len < 0L || len > (long) (n - i)) {
                    throw new IllegalArgumentException("Truncated length-delimited field " + fieldNum + ": len=" + len);
                }
                int ilen = (int) len;
                entry = new PbField(fieldNum, 2, 0L, Arrays.copyOfRange(data, i, i + ilen));
                i += ilen;
            } else if (wireType == 5) {
                if (i + 4 > n) throw new IllegalArgumentException("Truncated fixed32");
                entry = new PbField(fieldNum, 5, 0L, Arrays.copyOfRange(data, i, i + 4));
                i += 4;
            } else {
                throw new IllegalArgumentException("Unsupported protobuf wireType " + wireType);
            }
            fields.computeIfAbsent(fieldNum, k -> new ArrayList<>()).add(entry);
        }
        return fields;
    }

    public static Long pbGetVarint(Map<Integer, List<PbField>> fields, int fieldNum) {
        List<PbField> list = fields.get(fieldNum);
        if (list == null) return null;
        for (PbField f : list) {
            if (f.wireType == 0) return f.varintVal;
        }
        return null;
    }

    public static byte[] pbGetBytes(Map<Integer, List<PbField>> fields, int fieldNum) {
        List<PbField> list = fields.get(fieldNum);
        if (list == null) return null;
        for (PbField f : list) {
            if (f.wireType == 2) return f.bytesVal;
        }
        return null;
    }

    public static String pbGetString(Map<Integer, List<PbField>> fields, int fieldNum) {
        byte[] raw = pbGetBytes(fields, fieldNum);
        return raw != null ? new String(raw, StandardCharsets.UTF_8) : null;
    }

    // =========================================================================
    // 2. SPP Link Version Probe (BA DC FE ... EF)
    // =========================================================================

    public static final class SppLinkFrame {
        public final int channel;
        public final boolean flag1;
        public final boolean flag2;
        public final int op;
        public final int seq;
        public final int mode;
        public final byte[] payload;

        public SppLinkFrame(int channel, boolean flag1, boolean flag2, int op, int seq, int mode, byte[] payload) {
            this.channel = channel;
            this.flag1 = flag1;
            this.flag2 = flag2;
            this.op = op;
            this.seq = seq;
            this.mode = mode;
            this.payload = payload;
        }
    }

    public static byte[] encodeSppLinkProbe(int seq) {
        return encodeSppLinkFrame(0, true, true, 0, seq & 0xFF, 0, new byte[0]);
    }

    public static byte[] encodeSppLinkFrame(
            int channel, boolean flag1, boolean flag2, int op, int seq, int mode, byte[] payload
    ) {
        int flagsAndCh = (channel & 0x3FFF) | (flag1 ? 0x4000 : 0) | (flag2 ? 0x8000 : 0);
        ByteBuffer bb = ByteBuffer.allocate(payload.length + 11).order(ByteOrder.LITTLE_ENDIAN);
        bb.put(SPP_LINK_MAGIC);
        bb.putShort((short) flagsAndCh);
        bb.putShort((short) (payload.length + 3));
        bb.put((byte) (op & 0xFF));
        bb.put((byte) (seq & 0xFF));
        bb.put((byte) (mode & 0xFF));
        bb.put(payload);
        bb.put(SPP_LINK_TRAILER);
        return bb.array();
    }

    public static final class SppLinkDecoder {
        private byte[] buf = new byte[0];

        public List<SppLinkFrame> feed(byte[] chunk, int off, int len) {
            buf = append(buf, chunk, off, len);
            List<SppLinkFrame> out = new ArrayList<>();
            while (buf.length >= 11) {
                int idx = indexOf(buf, SPP_LINK_MAGIC);
                if (idx < 0) {
                    int keep = Math.min(2, buf.length);
                    buf = Arrays.copyOfRange(buf, buf.length - keep, buf.length);
                    break;
                }
                if (idx > 0) {
                    buf = Arrays.copyOfRange(buf, idx, buf.length);
                }
                if (buf.length < 11) break;
                int flagsAndCh = (buf[3] & 0xFF) | ((buf[4] & 0xFF) << 8);
                int bodyLen = (buf[5] & 0xFF) | ((buf[6] & 0xFF) << 8);
                if (bodyLen < 3 || bodyLen > 65539) {
                    buf = Arrays.copyOfRange(buf, 1, buf.length);
                    continue;
                }
                int payloadLen = bodyLen - 3;
                int totalLen = 11 + payloadLen;
                if (buf.length < totalLen) break;
                if (buf[totalLen - 1] != SPP_LINK_TRAILER) {
                    buf = Arrays.copyOfRange(buf, 1, buf.length);
                    continue;
                }
                int op = buf[7] & 0xFF;
                int seq = buf[8] & 0xFF;
                int mode = buf[9] & 0xFF;
                byte[] payload = Arrays.copyOfRange(buf, 10, 10 + payloadLen);
                buf = Arrays.copyOfRange(buf, totalLen, buf.length);
                out.add(new SppLinkFrame(
                        flagsAndCh & 0x3FFF,
                        (flagsAndCh & 0x4000) != 0,
                        (flagsAndCh & 0x8000) != 0,
                        op, seq, mode, payload
                ));
            }
            return out;
        }
    }

    // =========================================================================
    // 3. CRC-16/ARC (0xA001) & Xiaomi L1 Framing (0xA5 0xA5)
    // =========================================================================

    public static int crc16Arc(byte[] data) {
        int crc = 0x0000;
        for (byte b : data) {
            crc ^= (b & 0xFF);
            for (int bit = 0; bit < 8; bit++) {
                crc = ((crc & 1) != 0) ? ((crc >>> 1) ^ 0xA001) : (crc >>> 1);
            }
        }
        return crc & 0xFFFF;
    }

    public static byte[] encodeL1Frame(int frameType, int seq, byte[] payload) {
        if (payload.length > 0xFC00) {
            throw new IllegalArgumentException("L1 payload too large: " + payload.length);
        }
        int crc = payload.length > 0 ? crc16Arc(payload) : 0;
        ByteBuffer bb = ByteBuffer.allocate(8 + payload.length).order(ByteOrder.LITTLE_ENDIAN);
        bb.put(L1_MAGIC);
        bb.put((byte) (frameType & 0x0F));
        bb.put((byte) (seq & 0xFF));
        bb.putShort((short) payload.length);
        bb.putShort((short) crc);
        bb.put(payload);
        return bb.array();
    }

    public static byte[] encodeL1Ack(int seq) {
        return encodeL1Frame(1, seq, new byte[0]);
    }

    public static byte[] encodeL1DataFrame(int seq, int channel, int subFlags, byte[] body) {
        byte[] payload = new byte[2 + body.length];
        payload[0] = (byte) (channel & 0xFF);
        payload[1] = (byte) (subFlags & 0xFF);
        System.arraycopy(body, 0, payload, 2, body.length);
        return encodeL1Frame(3, seq, payload);
    }

    public static final class L1Config {
        public final int subcmd;
        public final String version;
        public final int maxPdu;
        public final int credits;
        public final int timeoutMs;

        public L1Config(int subcmd, String version, int maxPdu, int credits, int timeoutMs) {
            this.subcmd = subcmd;
            this.version = version;
            this.maxPdu = maxPdu;
            this.credits = credits;
            this.timeoutMs = timeoutMs;
        }

        @Override
        public String toString() {
            return String.format(
                    Locale.US,
                    "v%s, maxPdu=%d B, credits=%d, timeout=%d ms",
                    version, maxPdu, credits, timeoutMs
            );
        }
    }

    public static L1Config parseL1ConfigTlv(byte[] payload) {
        if (payload == null || payload.length == 0) {
            return new L1Config(0, "unknown", 32768, 3, 10000);
        }
        int subcmd = payload[0] & 0xFF;
        String version = "unknown";
        int maxPdu = 32768;
        int credits = 3;
        int timeoutMs = 10000;
        int i = 1;
        while (i + 3 <= payload.length) {
            int tag = payload[i] & 0xFF;
            int tlen = (payload[i + 1] & 0xFF) | ((payload[i + 2] & 0xFF) << 8);
            int valStart = i + 3;
            if (valStart + tlen > payload.length) break;
            if (tag == 1 && tlen == 3) {
                version = (payload[valStart] & 0xFF) + "."
                        + (payload[valStart + 1] & 0xFF) + "."
                        + (payload[valStart + 2] & 0xFF);
            } else if (tag == 2 && tlen == 2) {
                maxPdu = (payload[valStart] & 0xFF) | ((payload[valStart + 1] & 0xFF) << 8);
            } else if (tag == 3 && tlen == 2) {
                credits = (payload[valStart] & 0xFF) | ((payload[valStart + 1] & 0xFF) << 8);
            } else if (tag == 4 && tlen == 2) {
                timeoutMs = (payload[valStart] & 0xFF) | ((payload[valStart + 1] & 0xFF) << 8);
            }
            i = valStart + tlen;
        }
        return new L1Config(subcmd, version, maxPdu, credits, timeoutMs);
    }

    public static final class L1Frame {
        public final int type;
        public final int seq;
        public final byte[] payload;

        public L1Frame(int type, int seq, byte[] payload) {
            this.type = type;
            this.seq = seq;
            this.payload = payload;
        }
    }

    public static final class L1StreamDecoder {
        private byte[] buf = new byte[0];

        public void reset() {
            buf = new byte[0];
        }

        public List<L1Frame> feed(byte[] chunk, int off, int len) {
            buf = append(buf, chunk, off, len);
            List<L1Frame> frames = new ArrayList<>();
            while (buf.length >= 8) {
                int idx = indexOf(buf, L1_MAGIC);
                if (idx < 0) {
                    if (buf.length > 0 && buf[buf.length - 1] == (byte) 0xA5) {
                        buf = new byte[]{(byte) 0xA5};
                    } else {
                        buf = new byte[0];
                    }
                    break;
                }
                if (idx > 0) {
                    buf = Arrays.copyOfRange(buf, idx, buf.length);
                }
                if (buf.length < 8) break;
                int ftype = buf[2] & 0x0F;
                int seq = buf[3] & 0xFF;
                if (ftype == 1) {
                    buf = Arrays.copyOfRange(buf, 8, buf.length);
                    frames.add(new L1Frame(1, seq, new byte[0]));
                    continue;
                }
                int plen = (buf[4] & 0xFF) | ((buf[5] & 0xFF) << 8);
                int expectedCrc = (buf[6] & 0xFF) | ((buf[7] & 0xFF) << 8);
                if (plen > 0xFC00) {
                    buf = Arrays.copyOfRange(buf, 1, buf.length);
                    continue;
                }
                if (buf.length < 8 + plen) break;
                byte[] payload = Arrays.copyOfRange(buf, 8, 8 + plen);
                buf = Arrays.copyOfRange(buf, 8 + plen, buf.length);
                int actualCrc = plen > 0 ? crc16Arc(payload) : 0;
                if (actualCrc != expectedCrc) {
                    throw new IllegalStateException(String.format(
                            Locale.US,
                            "L1 CRC mismatch (type=%d, seq=%d): got 0x%04x, expected 0x%04x",
                            ftype, seq, actualCrc, expectedCrc
                    ));
                }
                frames.add(new L1Frame(ftype, seq, payload));
            }
            return frames;
        }
    }

    // =========================================================================
    // 4. MiWear Cryptography (HKDF "miwear-auth", RFC 3610 AES-128-CCM-4B, AES-CTR)
    // =========================================================================

    public static final class MiWearSessionKeys {
        public final byte[] decryptKey;   // 16 B (Band -> Phone)
        public final byte[] encryptKey;   // 16 B (Phone -> Band)
        public final byte[] decryptNonce; // 4 B
        public final byte[] encryptNonce; // 4 B

        public MiWearSessionKeys(byte[] decryptKey, byte[] encryptKey, byte[] decryptNonce, byte[] encryptNonce) {
            this.decryptKey = decryptKey;
            this.encryptKey = encryptKey;
            this.decryptNonce = decryptNonce;
            this.encryptNonce = encryptNonce;
        }
    }

    public static byte[] hmacSha256(byte[] key, byte[] msg) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(msg);
    }

    public static MiWearSessionKeys deriveMiWearKeys(byte[] authKey, byte[] phoneNonce, byte[] watchNonce)
            throws GeneralSecurityException {
        if (authKey.length != 16 || phoneNonce.length != 16 || watchNonce.length != 16) {
            throw new IllegalArgumentException("authKey, phoneNonce, and watchNonce must each be 16 bytes");
        }
        byte[] prk = hmacSha256(concat(phoneNonce, watchNonce), authKey);
        byte[] info = "miwear-auth".getBytes(StandardCharsets.US_ASCII);
        ByteArrayOutputStream okm = new ByteArrayOutputStream(64);
        byte[] prev = new byte[0];
        int counter = 1;
        while (okm.size() < 64) {
            prev = hmacSha256(prk, concat(prev, info, new byte[]{(byte) counter}));
            okm.write(prev, 0, prev.length);
            counter++;
        }
        byte[] out = okm.toByteArray();
        return new MiWearSessionKeys(
                Arrays.copyOfRange(out, 0, 16),
                Arrays.copyOfRange(out, 16, 32),
                Arrays.copyOfRange(out, 32, 36),
                Arrays.copyOfRange(out, 36, 40)
        );
    }

    public static byte[] buildCcmNonce(int counter, byte[] nonce4) {
        if (nonce4.length != 4 || counter < 0) {
            throw new IllegalArgumentException("Invalid CCM nonce input");
        }
        return ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
                .put(nonce4)
                .putInt(0)
                .putInt(counter)
                .array();
    }

    public static byte[] aesCcmEncrypt4B(byte[] key16, byte[] nonce12, byte[] plaintext)
            throws GeneralSecurityException {
        if (key16.length != 16 || nonce12.length != 12) {
            throw new IllegalArgumentException("AES-128-CCM requires 16-byte key and 12-byte nonce");
        }
        Cipher ecb = Cipher.getInstance("AES/ECB/NoPadding");
        ecb.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key16, "AES"));

        int mLen = plaintext.length;
        byte[] b0 = new byte[16];
        b0[0] = 0x0A;
        System.arraycopy(nonce12, 0, b0, 1, 12);
        b0[13] = (byte) ((mLen >>> 16) & 0xFF);
        b0[14] = (byte) ((mLen >>> 8) & 0xFF);
        b0[15] = (byte) (mLen & 0xFF);

        byte[] x = ecb.doFinal(b0);
        for (int off = 0; off < mLen; off += 16) {
            int chunk = Math.min(16, mLen - off);
            for (int j = 0; j < chunk; j++) {
                x[j] ^= plaintext[off + j];
            }
            x = ecb.doFinal(x);
        }

        byte[] a = new byte[16];
        a[0] = 0x02;
        System.arraycopy(nonce12, 0, a, 1, 12);
        byte[] s0 = ecb.doFinal(a);

        byte[] out = new byte[mLen + 4];
        int ctr = 1;
        for (int off = 0; off < mLen; off += 16) {
            a[13] = (byte) ((ctr >>> 16) & 0xFF);
            a[14] = (byte) ((ctr >>> 8) & 0xFF);
            a[15] = (byte) (ctr & 0xFF);
            byte[] si = ecb.doFinal(a);
            int chunk = Math.min(16, mLen - off);
            for (int j = 0; j < chunk; j++) {
                out[off + j] = (byte) (plaintext[off + j] ^ si[j]);
            }
            ctr++;
        }
        for (int j = 0; j < 4; j++) {
            out[mLen + j] = (byte) (x[j] ^ s0[j]);
        }
        return out;
    }

    public static byte[] aesCtrV2Crypt(byte[] key16, byte[] data) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/CTR/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key16, "AES"), new IvParameterSpec(key16));
        return cipher.doFinal(data);
    }

    // =========================================================================
    // 5. WearPacket Envelope & Auth Builders/Parsers
    // =========================================================================

    public static final class WearPacketHeader {
        public final int type;
        public final int id;
        public final Integer errorCode; // null if field 100 absent

        public WearPacketHeader(int type, int id, Integer errorCode) {
            this.type = type;
            this.id = id;
            this.errorCode = errorCode;
        }

        public boolean isOk() {
            return errorCode == null || errorCode == 0;
        }

        @Override
        public String toString() {
            return errorCode == null
                    ? (type + "/" + id)
                    : (type + "/" + id + " err=" + errorCode);
        }
    }

    public static WearPacketHeader parseWearPacketHeader(byte[] pkt) {
        if (pkt == null || pkt.length == 0) return null;
        try {
            Map<Integer, List<PbField>> top = pbDecodeFields(pkt);
            Long t = pbGetVarint(top, 1);
            Long st = pbGetVarint(top, 2);
            if (t == null || st == null) return null;
            Long err = pbGetVarint(top, 100);
            return new WearPacketHeader(t.intValue(), st.intValue(), err != null ? err.intValue() : null);
        } catch (RuntimeException e) {
            return null;
        }
    }

    public static byte[] buildAuthStep1Packet(byte[] phoneNonce) {
        byte[] inner = pbFieldBytes(1, phoneNonce);
        byte[] account = pbFieldBytes(30, inner);
        return concat(pbFieldVarint(1, 1), pbFieldVarint(2, 26), pbFieldBytes(3, account));
    }

    public static final class AuthStep2Reply {
        public final byte[] watchNonce;
        public final byte[] watchHmac;

        public AuthStep2Reply(byte[] watchNonce, byte[] watchHmac) {
            this.watchNonce = watchNonce;
            this.watchHmac = watchHmac;
        }
    }

    public static AuthStep2Reply parseAuthStep2Packet(byte[] pkt) {
        try {
            Map<Integer, List<PbField>> top = pbDecodeFields(pkt);
            Long t = pbGetVarint(top, 1);
            Long st = pbGetVarint(top, 2);
            if (t == null || st == null || t != 1L || st != 26L) return null;
            byte[] accRaw = pbGetBytes(top, 3);
            if (accRaw == null) return null;
            byte[] respRaw = pbGetBytes(pbDecodeFields(accRaw), 31);
            if (respRaw == null) return null;
            Map<Integer, List<PbField>> resp = pbDecodeFields(respRaw);
            byte[] watchNonce = pbGetBytes(resp, 1);
            byte[] watchHmac = pbGetBytes(resp, 2);
            if (watchNonce != null && watchHmac != null && watchNonce.length == 16 && watchHmac.length == 32) {
                return new AuthStep2Reply(watchNonce, watchHmac);
            }
            return null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    public static byte[] buildPhoneInfoProto(boolean asIos, float osVer, String model, int capability, String region) {
        if (asIos) {
            return concat(
                    pbFieldVarint(1, 1),
                    pbFieldString(3, model),
                    pbFieldVarint(4, -1L)
            );
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeAll(out, pbFieldVarint(1, 0));
        writeAll(out, pbFieldFloat32(2, osVer));
        if (model != null && !model.isEmpty()) writeAll(out, pbFieldString(3, model));
        if (capability != 0) writeAll(out, pbFieldVarint(4, capability));
        writeAll(out, pbFieldString(5, region));
        return out.toByteArray();
    }

    public static byte[] buildAuthStep3Packet(
            MiWearSessionKeys keys, byte[] phoneNonce, byte[] watchNonce,
            boolean asIos, float osVer, String model
    ) throws GeneralSecurityException {
        String country = Locale.getDefault().getCountry();
        String region = (country != null && country.length() == 2) ? country.toUpperCase(Locale.US) : "CN";
        byte[] phoneInfo = buildPhoneInfoProto(asIos, osVer, model, 0x6E8, region);
        byte[] encInfo = aesCcmEncrypt4B(keys.encryptKey, buildCcmNonce(0, keys.encryptNonce), phoneInfo);
        byte[] appHmac = hmacSha256(keys.encryptKey, concat(phoneNonce, watchNonce));
        byte[] step3 = concat(pbFieldBytes(1, appHmac), pbFieldBytes(2, encInfo));
        byte[] account = pbFieldBytes(32, step3);
        return concat(pbFieldVarint(1, 1), pbFieldVarint(2, 27), pbFieldBytes(3, account));
    }

    public static Integer parseAuthStep4Status(byte[] pkt) {
        try {
            Map<Integer, List<PbField>> top = pbDecodeFields(pkt);
            Long t = pbGetVarint(top, 1);
            Long st = pbGetVarint(top, 2);
            if (t == null || st == null || t != 1L || st != 27L) return null;
            byte[] accRaw = pbGetBytes(top, 3);
            if (accRaw == null) return null;
            byte[] confirmRaw = pbGetBytes(pbDecodeFields(accRaw), 33);
            if (confirmRaw == null) return null;
            Long status = pbGetVarint(pbDecodeFields(confirmRaw), 1);
            return status != null ? status.intValue() : 0;
        } catch (RuntimeException e) {
            return null;
        }
    }

    // =========================================================================
    // 6. System Telemetry (2/1 Status, 2/2 Device Info, 2/62 Storage)
    // =========================================================================

    public static byte[] buildDeviceStatusRequest() {
        return concat(pbFieldVarint(1, TYPE_SYSTEM), pbFieldVarint(2, SYS_GET_DEVICE_STATUS));
    }

    public static byte[] buildDeviceInfoProbe() {
        return concat(pbFieldVarint(1, TYPE_SYSTEM), pbFieldVarint(2, SYS_GET_DEVICE_INFO));
    }

    public static byte[] buildStorageInfoRequest() {
        return concat(pbFieldVarint(1, TYPE_SYSTEM), pbFieldVarint(2, SYS_GET_STORAGE_INFO));
    }

    public static boolean isDeviceInfoResponse(byte[] pkt) {
        WearPacketHeader hdr = parseWearPacketHeader(pkt);
        return hdr != null && hdr.type == TYPE_SYSTEM && hdr.id == SYS_GET_DEVICE_INFO;
    }

    public static final class DeviceStatus {
        public final int capacity;     // 0..100
        public final int chargeStatus; // 0..3
        public final int chargeState;  // ChargeInfo.state
        public final long lastChargeTs; // unix sec uint32, 0 if absent

        public DeviceStatus(int capacity, int chargeStatus, int chargeState, long lastChargeTs) {
            this.capacity = capacity;
            this.chargeStatus = chargeStatus;
            this.chargeState = chargeState;
            this.lastChargeTs = lastChargeTs;
        }

        public String chargeStatusLabel() {
            switch (chargeStatus) {
                case CHARGE_CHARGING:
                    return "CHARGING";
                case CHARGE_NOT_CHARGING:
                    return "DISCHARGING";
                case CHARGE_FULL:
                    return "FULL";
                default:
                    return "UNKNOWN";
            }
        }
    }

    public static DeviceStatus parseDeviceStatusResponse(byte[] pkt) {
        try {
            Map<Integer, List<PbField>> top = pbDecodeFields(pkt);
            Long t = pbGetVarint(top, 1);
            Long st = pbGetVarint(top, 2);
            if (t == null || st == null || t != TYPE_SYSTEM
                    || (st != SYS_GET_DEVICE_STATUS && st != SYS_UNSOLICITED_BATTERY)) {
                return null;
            }
            byte[] sysRaw = pbGetBytes(top, 4);
            if (sysRaw == null) return null;
            byte[] dsRaw = pbGetBytes(pbDecodeFields(sysRaw), 2);
            if (dsRaw == null) return null;
            byte[] batRaw = pbGetBytes(pbDecodeFields(dsRaw), 1);
            if (batRaw == null) return null;
            Map<Integer, List<PbField>> bat = pbDecodeFields(batRaw);
            Long cap = pbGetVarint(bat, 1);
            if (cap == null || cap < 0L || cap > 100L) return null;
            Long csRaw = pbGetVarint(bat, 2);
            int cs = (csRaw != null && csRaw >= 0L && csRaw <= 3L) ? csRaw.intValue() : CHARGE_UNKNOWN;
            int chargeState = 0;
            long lastChargeTs = 0L;
            byte[] ciRaw = pbGetBytes(bat, 3);
            if (ciRaw != null) {
                Map<Integer, List<PbField>> ci = pbDecodeFields(ciRaw);
                Long state = pbGetVarint(ci, 1);
                Long ts = pbGetVarint(ci, 2);
                if (state != null) chargeState = state.intValue();
                if (ts != null) lastChargeTs = ts & 0xFFFFFFFFL;
            }
            return new DeviceStatus(cap.intValue(), cs, chargeState, lastChargeTs);
        } catch (RuntimeException e) {
            return null;
        }
    }

    public static final class DeviceInfo {
        public final String serialNumber;
        public final String firmwareVersion;
        public final String imei;
        public final String model;
        public final String productDevice;

        public DeviceInfo(String serialNumber, String firmwareVersion, String imei, String model, String productDevice) {
            this.serialNumber = serialNumber != null ? serialNumber : "";
            this.firmwareVersion = firmwareVersion != null ? firmwareVersion : "";
            this.imei = imei != null ? imei : "";
            this.model = model != null ? model : "";
            this.productDevice = productDevice != null ? productDevice : "";
        }
    }

    public static DeviceInfo parseDeviceInfoResponse(byte[] pkt) {
        try {
            Map<Integer, List<PbField>> top = pbDecodeFields(pkt);
            Long t = pbGetVarint(top, 1);
            Long st = pbGetVarint(top, 2);
            if (t == null || st == null || t != TYPE_SYSTEM || st != SYS_GET_DEVICE_INFO) return null;
            byte[] sysRaw = pbGetBytes(top, 4);
            if (sysRaw == null) return null;
            byte[] infoRaw = pbGetBytes(pbDecodeFields(sysRaw), 3);
            if (infoRaw == null) return null;
            Map<Integer, List<PbField>> info = pbDecodeFields(infoRaw);
            return new DeviceInfo(
                    pbGetString(info, 1),
                    pbGetString(info, 2),
                    pbGetString(info, 3),
                    pbGetString(info, 4),
                    pbGetString(info, 5)
            );
        } catch (RuntimeException e) {
            return null;
        }
    }

    public static String redactSerial(String serial) {
        if (serial == null || serial.isEmpty()) return "\u2014";
        if (serial.length() <= 4) return "****";
        return "****" + serial.substring(serial.length() - 4);
    }

    public static final class StorageInfo {
        public final long usedBytes;
        public final long totalBytes;
        public final long freeBytes;
        public final double usedRatio;

        public StorageInfo(long usedBytes, long totalBytes) {
            this.usedBytes = Math.max(0L, usedBytes);
            this.totalBytes = Math.max(0L, totalBytes);
            this.freeBytes = Math.max(0L, this.totalBytes - this.usedBytes);
            this.usedRatio = this.totalBytes > 0L
                    ? Math.min(1.0, Math.max(0.0, (double) this.usedBytes / (double) this.totalBytes))
                    : 0.0;
        }
    }

    public static StorageInfo parseStorageInfoResponse(byte[] pkt) {
        try {
            Map<Integer, List<PbField>> top = pbDecodeFields(pkt);
            Long t = pbGetVarint(top, 1);
            Long st = pbGetVarint(top, 2);
            if (t == null || st == null || t != TYPE_SYSTEM || st != SYS_GET_STORAGE_INFO) return null;
            byte[] sysRaw = pbGetBytes(top, 4);
            if (sysRaw == null) return null;
            byte[] stRaw = pbGetBytes(pbDecodeFields(sysRaw), 44);
            if (stRaw == null) return null;
            Map<Integer, List<PbField>> s = pbDecodeFields(stRaw);
            Long used = pbGetVarint(s, 1);
            Long total = pbGetVarint(s, 2);
            if (used == null && total == null) return null;
            return new StorageInfo(used != null ? used : 0L, total != null ? total : 0L);
        } catch (RuntimeException e) {
            return null;
        }
    }

    public static String formatBytes(long bytes) {
        if (bytes < 0L) bytes = 0L;
        if (bytes < 1024L) return bytes + " B";
        if (bytes < 1024L * 1024L) {
            return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        }
        return String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0));
    }

    // =========================================================================
    // 7. QuickApp Management (20/0 List, 20/1 Prep, 20/2 Result, 20/3 Remove, 20/4 Launch)
    // =========================================================================

    public static final class QuickAppItem {
        public final String packageName;
        public final byte[] fingerprint; // nullable; preserved verbatim
        public final long versionCode;   // uint32 stored as unsigned long
        public final boolean canRemove;  // defaults false when omitted
        public final String appName;

        public QuickAppItem(String packageName, byte[] fingerprint, long versionCode, boolean canRemove, String appName) {
            this.packageName = packageName != null ? packageName : "";
            this.fingerprint = fingerprint != null ? Arrays.copyOf(fingerprint, fingerprint.length) : null;
            this.versionCode = versionCode & 0xFFFFFFFFL;
            this.canRemove = canRemove;
            this.appName = appName != null ? appName : "";
        }

        public String displayName() {
            return appName.isEmpty() ? packageName : appName;
        }
    }

    public static byte[] buildQuickAppListRequest() {
        return concat(pbFieldVarint(1, TYPE_THIRDPARTY_APP), pbFieldVarint(2, TPA_GET_INSTALLED_LIST));
    }

    public static List<QuickAppItem> parseQuickAppListResponse(byte[] pkt) {
        try {
            Map<Integer, List<PbField>> top = pbDecodeFields(pkt);
            Long t = pbGetVarint(top, 1);
            Long st = pbGetVarint(top, 2);
            if (t == null || st == null || t != TYPE_THIRDPARTY_APP || st != TPA_GET_INSTALLED_LIST) {
                return null;
            }
            Long err = pbGetVarint(top, 100);
            if (err != null && err != 0L) return null;
            List<QuickAppItem> items = new ArrayList<>();
            byte[] tpaRaw = pbGetBytes(top, 22);
            if (tpaRaw == null) return items;
            byte[] listRaw = pbGetBytes(pbDecodeFields(tpaRaw), 1);
            if (listRaw == null) return items;
            Map<Integer, List<PbField>> listMsg = pbDecodeFields(listRaw);
            List<PbField> entries = listMsg.get(1);
            if (entries == null) return items;
            for (PbField entry : entries) {
                if (entry.wireType != 2 || entry.bytesVal == null) continue;
                Map<Integer, List<PbField>> m = pbDecodeFields(entry.bytesVal);
                String pkg = pbGetString(m, 1);
                if (pkg == null || pkg.isEmpty()) continue;
                byte[] fp = pbGetBytes(m, 2); // null if omitted; byte[0] if empty bytes present
                Long vc = pbGetVarint(m, 3);
                Long canRem = pbGetVarint(m, 4);
                String name = pbGetString(m, 5);
                items.add(new QuickAppItem(
                        pkg,
                        fp,
                        vc != null ? (vc & 0xFFFFFFFFL) : 0L,
                        canRem != null && canRem != 0L,
                        name != null ? name : ""
                ));
            }
            return items;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static byte[] buildBasicInfo(String packageName, byte[] fingerprint) {
        if (fingerprint != null) {
            return concat(pbFieldString(1, packageName), pbFieldBytes(2, fingerprint));
        }
        return pbFieldString(1, packageName);
    }

    public static byte[] buildRemoveQuickAppRequest(String packageName, byte[] fingerprint) {
        if (packageName == null || packageName.isEmpty()) {
            throw new IllegalArgumentException("packageName is required");
        }
        byte[] basic = buildBasicInfo(packageName, fingerprint);
        byte[] tpa = pbFieldBytes(5, basic);
        return concat(pbFieldVarint(1, TYPE_THIRDPARTY_APP), pbFieldVarint(2, TPA_REMOVE_APP), pbFieldBytes(22, tpa));
    }

    public static byte[] buildLaunchQuickAppRequest(String packageName, byte[] fingerprint, String uri) {
        if (packageName == null || packageName.isEmpty()) {
            throw new IllegalArgumentException("packageName is required");
        }
        byte[] basic = buildBasicInfo(packageName, fingerprint);
        byte[] launch = concat(pbFieldBytes(1, basic), pbFieldString(2, uri != null ? uri : ""));
        byte[] tpa = pbFieldBytes(6, launch);
        return concat(pbFieldVarint(1, TYPE_THIRDPARTY_APP), pbFieldVarint(2, TPA_LAUNCH_APP), pbFieldBytes(22, tpa));
    }

    public static byte[] buildRpkPreparePacket(String pkg, int versionCode, int totalBytes) {
        byte[] inner = concat(
                pbFieldString(1, pkg),
                pbFieldVarint(2, versionCode),
                pbFieldVarint(3, totalBytes)
        );
        byte[] tpa = pbFieldBytes(2, inner);
        return concat(pbFieldVarint(1, TYPE_THIRDPARTY_APP), pbFieldVarint(2, TPA_PREPARE_INSTALL_APP), pbFieldBytes(22, tpa));
    }

    public static final class RpkPrepareReply {
        public final int status;
        public final Integer sliceSize;

        public RpkPrepareReply(int status, Integer sliceSize) {
            this.status = status;
            this.sliceSize = sliceSize;
        }
    }

    public static RpkPrepareReply parseRpkPrepareResponse(byte[] pkt) {
        try {
            Map<Integer, List<PbField>> top = pbDecodeFields(pkt);
            Long t = pbGetVarint(top, 1);
            Long st = pbGetVarint(top, 2);
            if (t == null || st == null || t != TYPE_THIRDPARTY_APP || st != TPA_PREPARE_INSTALL_APP) return null;
            byte[] tpaRaw = pbGetBytes(top, 22);
            if (tpaRaw == null) return null;
            byte[] respRaw = pbGetBytes(pbDecodeFields(tpaRaw), 3);
            if (respRaw == null) return null;
            Map<Integer, List<PbField>> resp = pbDecodeFields(respRaw);
            Long status = pbGetVarint(resp, 1);
            if (status == null) return null;
            Long slice = pbGetVarint(resp, 2);
            return new RpkPrepareReply(status.intValue(), slice != null ? slice.intValue() : null);
        } catch (RuntimeException e) {
            return null;
        }
    }

    public static byte[] buildMassPreparePacket(byte[] rpkMd5, int totalBytes) {
        byte[] inner = concat(
                pbFieldVarint(1, 0x40),
                pbFieldBytes(2, rpkMd5),
                pbFieldVarint(3, totalBytes)
        );
        byte[] mass = pbFieldBytes(1, inner);
        return concat(pbFieldVarint(1, TYPE_MASS), pbFieldVarint(2, 0), pbFieldBytes(24, mass));
    }

    public static final class MassPrepareReply {
        public final int status;
        public final int resumeOffset;
        public final Integer sliceSize;
        public final byte[] md5;

        public MassPrepareReply(int status, int resumeOffset, Integer sliceSize, byte[] md5) {
            this.status = status;
            this.resumeOffset = resumeOffset;
            this.sliceSize = sliceSize;
            this.md5 = md5;
        }
    }

    public static MassPrepareReply parseMassPrepareResponse(byte[] pkt) {
        try {
            Map<Integer, List<PbField>> top = pbDecodeFields(pkt);
            Long t = pbGetVarint(top, 1);
            Long st = pbGetVarint(top, 2);
            if (t == null || st == null || t != TYPE_MASS || st != 0L) return null;
            byte[] massRaw = pbGetBytes(top, 24);
            if (massRaw == null) return null;
            byte[] respRaw = pbGetBytes(pbDecodeFields(massRaw), 2);
            if (respRaw == null) return null;
            Map<Integer, List<PbField>> resp = pbDecodeFields(respRaw);
            Long status = pbGetVarint(resp, 2);
            if (status == null) return null;
            Long resume = pbGetVarint(resp, 4);
            Long slice = pbGetVarint(resp, 5);
            byte[] md5 = pbGetBytes(resp, 1);
            return new MassPrepareReply(
                    status.intValue(),
                    resume != null ? resume.intValue() : 0,
                    slice != null ? slice.intValue() : null,
                    md5
            );
        } catch (RuntimeException e) {
            return null;
        }
    }

    public static final class RpkInstallResult {
        public final int status;
        public final String packageName;

        public RpkInstallResult(int status, String packageName) {
            this.status = status;
            this.packageName = packageName;
        }
    }

    public static RpkInstallResult parseRpkInstallResult(byte[] pkt) {
        try {
            Map<Integer, List<PbField>> top = pbDecodeFields(pkt);
            Long t = pbGetVarint(top, 1);
            Long st = pbGetVarint(top, 2);
            if (t == null || st == null || t != TYPE_THIRDPARTY_APP || st != TPA_REPORT_INSTALL_RESULT) return null;
            byte[] tpaRaw = pbGetBytes(top, 22);
            if (tpaRaw == null) return null;
            byte[] resRaw = pbGetBytes(pbDecodeFields(tpaRaw), 4);
            if (resRaw == null) return null;
            Map<Integer, List<PbField>> res = pbDecodeFields(resRaw);
            Long status = pbGetVarint(res, 1);
            if (status == null) return null;
            String pkg = pbGetString(res, 2);
            if (pkg == null || pkg.isEmpty()) {
                byte[] appRaw = pbGetBytes(res, 3);
                if (appRaw != null) {
                    pkg = pbGetString(pbDecodeFields(appRaw), 1);
                }
            }
            return new RpkInstallResult(status.intValue(), pkg != null ? pkg : "");
        } catch (RuntimeException e) {
            return null;
        }
    }

    // =========================================================================
    // 8. WatchFace Management (4/0 List, 4/1 Set, 4/2 Remove)
    // =========================================================================

    public static final class WatchFaceItem {
        public final String id;
        public final String name;
        public final boolean isCurrent;
        public final boolean canRemove;  // defaults false when omitted
        public final Long versionCode;   // nullable when omitted

        public WatchFaceItem(String id, String name, boolean isCurrent, boolean canRemove, Long versionCode) {
            this.id = id != null ? id : "";
            this.name = name != null ? name : "";
            this.isCurrent = isCurrent;
            this.canRemove = canRemove;
            this.versionCode = versionCode;
        }

        public String displayName() {
            return name.isEmpty() ? id : name;
        }
    }

    public static byte[] buildWatchFaceListRequest() {
        return concat(pbFieldVarint(1, TYPE_WATCH_FACE), pbFieldVarint(2, WF_GET_INSTALLED_LIST));
    }

    public static List<WatchFaceItem> parseWatchFaceListResponse(byte[] pkt) {
        try {
            Map<Integer, List<PbField>> top = pbDecodeFields(pkt);
            Long t = pbGetVarint(top, 1);
            Long st = pbGetVarint(top, 2);
            if (t == null || st == null || t != TYPE_WATCH_FACE || st != WF_GET_INSTALLED_LIST) {
                return null;
            }
            Long err = pbGetVarint(top, 100);
            if (err != null && err != 0L) return null;
            List<WatchFaceItem> items = new ArrayList<>();
            byte[] wfRaw = pbGetBytes(top, 6);
            if (wfRaw == null) return items;
            byte[] listRaw = pbGetBytes(pbDecodeFields(wfRaw), 1);
            if (listRaw == null) return items;
            Map<Integer, List<PbField>> listMsg = pbDecodeFields(listRaw);
            List<PbField> entries = listMsg.get(1);
            if (entries == null) return items;
            for (PbField entry : entries) {
                if (entry.wireType != 2 || entry.bytesVal == null) continue;
                Map<Integer, List<PbField>> m = pbDecodeFields(entry.bytesVal);
                String id = pbGetString(m, 1);
                if (id == null || id.isEmpty()) continue;
                String name = pbGetString(m, 2);
                Long isCur = pbGetVarint(m, 3);
                Long canRem = pbGetVarint(m, 4);
                Long vc = pbGetVarint(m, 5); // nullable when omitted
                items.add(new WatchFaceItem(
                        id,
                        name != null ? name : "",
                        isCur != null && isCur != 0L,
                        canRem != null && canRem != 0L,
                        vc
                ));
            }
            return items;
        } catch (RuntimeException e) {
            return null;
        }
    }

    public static byte[] buildSetWatchFaceRequest(String id) {
        if (id == null || id.isEmpty()) throw new IllegalArgumentException("Watchface id is required");
        byte[] wf = pbFieldString(2, id);
        return concat(pbFieldVarint(1, TYPE_WATCH_FACE), pbFieldVarint(2, WF_SET_WATCH_FACE), pbFieldBytes(6, wf));
    }

    public static byte[] buildRemoveWatchFaceRequest(String id) {
        if (id == null || id.isEmpty()) throw new IllegalArgumentException("Watchface id is required");
        byte[] wf = pbFieldString(2, id);
        return concat(pbFieldVarint(1, TYPE_WATCH_FACE), pbFieldVarint(2, WF_REMOVE_WATCH_FACE), pbFieldBytes(6, wf));
    }

    /**
     * Returns null if header doesn't match (4, expectedId).
     * Returns Boolean.FALSE if field 100 != 0 OR field 6.4 is missing or 0.
     * Returns Boolean.TRUE only when field 6.4 is explicitly present and != 0.
     */
    public static Boolean parseWatchFaceActionSuccess(byte[] pkt, int expectedId) {
        try {
            Map<Integer, List<PbField>> top = pbDecodeFields(pkt);
            Long t = pbGetVarint(top, 1);
            Long st = pbGetVarint(top, 2);
            if (t == null || st == null || t != TYPE_WATCH_FACE || st != expectedId) return null;
            Long err = pbGetVarint(top, 100);
            if (err != null && err != 0L) return Boolean.FALSE;
            byte[] wfRaw = pbGetBytes(top, 6);
            if (wfRaw == null) return Boolean.FALSE;
            Long ok = pbGetVarint(pbDecodeFields(wfRaw), 4);
            return ok != null && ok != 0L ? Boolean.TRUE : Boolean.FALSE;
        } catch (RuntimeException e) {
            return null;
        }
    }

    // =========================================================================
    // 9. Raw Hex Probe & Bounded Generic Protobuf Tree Dumper
    // =========================================================================

    public static byte[] parseHexStrict(String hex) {
        if (hex == null) return new byte[0];
        String cleaned = hex.replaceAll("\\s+", "");
        if (cleaned.isEmpty()) return new byte[0];
        if ((cleaned.length() & 1) != 0) {
            throw new IllegalArgumentException("Hex payload must have an even number of digits");
        }
        int len = cleaned.length();
        byte[] out = new byte[len / 2];
        for (int i = 0; i < len; i += 2) {
            int hi = Character.digit(cleaned.charAt(i), 16);
            int lo = Character.digit(cleaned.charAt(i + 1), 16);
            if (hi < 0 || lo < 0) {
                throw new IllegalArgumentException("Invalid hex character at position " + i);
            }
            out[i / 2] = (byte) ((hi << 4) | lo);
        }
        return out;
    }

    public static byte[] buildRawWearPacket(int type, int id, byte[] rawExtraFields) {
        if (type < 0 || id < 0) {
            throw new IllegalArgumentException("Packet type and id must be non-negative");
        }
        byte[] extra = rawExtraFields != null ? rawExtraFields : new byte[0];
        if (extra.length > MAX_RAW_EXTRA_BYTES) {
            throw new IllegalArgumentException("Extra payload exceeds " + MAX_RAW_EXTRA_BYTES + " bytes");
        }
        return concat(pbFieldVarint(1, type), pbFieldVarint(2, id), extra);
    }

    private static final class DumpState {
        final StringBuilder sb = new StringBuilder();
        int fieldsEmitted = 0;
        boolean truncated = false;

        boolean canEmitMore() {
            if (truncated) return false;
            if (fieldsEmitted >= TREE_MAX_FIELDS || sb.length() >= TREE_MAX_OUTPUT_CHARS) {
                truncated = true;
                sb.append("<truncated>\n");
                return false;
            }
            return true;
        }

        void appendLine(String line) {
            if (truncated) return;
            if (sb.length() + line.length() + 1 > TREE_MAX_OUTPUT_CHARS) {
                truncated = true;
                sb.append("<truncated>\n");
                return;
            }
            sb.append(line).append('\n');
        }
    }

    public static String dumpProtobufTree(byte[] data) {
        if (data == null || data.length == 0) return "<empty>\n";
        DumpState state = new DumpState();
        dumpMessage(data, 0, state);
        return state.sb.toString();
    }

    private static void dumpMessage(byte[] data, int depth, DumpState state) {
        String indent = repeat("  ", depth);
        int i = 0;
        int n = data.length;
        while (i < n) {
            if (!state.canEmitMore()) return;
            int fieldOffset = i;
            try {
                VarintRead tagRead = readVarintStrict(data, i, n);
                i = tagRead.nextPos;
                long rawFieldNum = tagRead.value >>> 3;
                int wireType = (int) (tagRead.value & 0x07L);
                if (rawFieldNum == 0L || rawFieldNum > Integer.MAX_VALUE) {
                    state.appendLine(indent + "<malformed at offset " + fieldOffset + ": " + (n - fieldOffset) + " B>");
                    return;
                }
                int fieldNum = (int) rawFieldNum;
                state.fieldsEmitted++;

                if (wireType == 0) {
                    VarintRead vr = readVarintStrict(data, i, n);
                    i = vr.nextPos;
                    state.appendLine(indent + fieldNum + ": varint " + vr.value + " (0x" + Long.toHexString(vr.value) + ")");
                } else if (wireType == 1) {
                    if (i + 8 > n) {
                        state.appendLine(indent + "<malformed at offset " + fieldOffset + ": " + (n - fieldOffset) + " B>");
                        return;
                    }
                    byte[] slice = Arrays.copyOfRange(data, i, i + 8);
                    i += 8;
                    state.appendLine(indent + fieldNum + ": fixed64 " + bytesToHex(slice));
                } else if (wireType == 2) {
                    VarintRead lr = readVarintStrict(data, i, n);
                    i = lr.nextPos;
                    if (lr.value < 0L || lr.value > (long) (n - i)) {
                        state.appendLine(indent + "<malformed at offset " + fieldOffset + ": " + (n - fieldOffset) + " B>");
                        return;
                    }
                    int ilen = (int) lr.value;
                    byte[] slice = Arrays.copyOfRange(data, i, i + ilen);
                    i += ilen;
                    if (ilen == 0) {
                        state.appendLine(indent + fieldNum + ": \"\" (0 B)");
                    } else if (isStrictPrintableUtf8(slice)) {
                        state.appendLine(indent + fieldNum + ": \"" + new String(slice, StandardCharsets.UTF_8) + "\"");
                    } else if (depth < TREE_MAX_DEPTH && isValidProtobufMessage(slice)) {
                        state.appendLine(indent + fieldNum + ": {");
                        dumpMessage(slice, depth + 1, state);
                        if (!state.truncated) {
                            state.appendLine(indent + "}");
                        }
                    } else {
                        int previewLen = Math.min(TREE_MAX_HEX_PREVIEW_BYTES, ilen);
                        String hex = bytesToHex(Arrays.copyOf(slice, previewLen));
                        String suffix = ilen > previewLen ? "..." : "";
                        state.appendLine(indent + fieldNum + ": bytes[" + ilen + "] = " + hex + suffix);
                    }
                } else if (wireType == 5) {
                    if (i + 4 > n) {
                        state.appendLine(indent + "<malformed at offset " + fieldOffset + ": " + (n - fieldOffset) + " B>");
                        return;
                    }
                    byte[] slice = Arrays.copyOfRange(data, i, i + 4);
                    i += 4;
                    state.appendLine(indent + fieldNum + ": fixed32 " + bytesToHex(slice));
                } else {
                    state.appendLine(indent + "<malformed at offset " + fieldOffset + ": " + (n - fieldOffset) + " B>");
                    return;
                }
            } catch (IllegalArgumentException e) {
                state.appendLine(indent + "<malformed at offset " + fieldOffset + ": " + (n - fieldOffset) + " B>");
                return;
            }
        }
    }

    private static boolean isStrictPrintableUtf8(byte[] slice) {
        if (slice.length == 0 || slice.length > TREE_MAX_UTF8_BYTES) return false;
        CharsetDecoder dec = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            CharBuffer cb = dec.decode(ByteBuffer.wrap(slice));
            for (int i = 0; i < cb.length(); i++) {
                char c = cb.charAt(i);
                if (c < 0x20 || c == 0x7F) return false;
            }
            return true;
        } catch (CharacterCodingException e) {
            return false;
        }
    }

    public static boolean isValidProtobufMessage(byte[] data) {
        if (data == null || data.length == 0) return false;
        int i = 0;
        int n = data.length;
        int fieldCount = 0;
        try {
            while (i < n) {
                VarintRead tagRead = readVarintStrict(data, i, n);
                i = tagRead.nextPos;
                long fieldNum = tagRead.value >>> 3;
                int wireType = (int) (tagRead.value & 0x07L);
                if (fieldNum == 0L || fieldNum > Integer.MAX_VALUE) return false;
                if (wireType == 0) {
                    i = readVarintStrict(data, i, n).nextPos;
                } else if (wireType == 1) {
                    if (i + 8 > n) return false;
                    i += 8;
                } else if (wireType == 2) {
                    VarintRead lr = readVarintStrict(data, i, n);
                    i = lr.nextPos;
                    if (lr.value < 0L || lr.value > (long) (n - i)) return false;
                    i += (int) lr.value;
                } else if (wireType == 5) {
                    if (i + 4 > n) return false;
                    i += 4;
                } else {
                    return false;
                }
                fieldCount++;
            }
            return fieldCount >= 1 && i == n;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static String repeat(String s, int count) {
        StringBuilder sb = new StringBuilder(s.length() * count);
        for (int i = 0; i < count; i++) sb.append(s);
        return sb.toString();
    }

    // =========================================================================
    // 10. RPK Metadata & MASS Part Stream Builder
    // =========================================================================

    public static final class RpkInfo {
        public final String packageName;
        public final int versionCode;
        public final String versionName;
        public final byte[] rawBytes;
        public final byte[] md5;
        public final String sha256Hex;
        public final String iconPath;   // nullable
        public final byte[] iconBytes;  // nullable; validated PNG/JPEG/WebP <= 256 KB

        public RpkInfo(String packageName, int versionCode, String versionName, byte[] rawBytes, byte[] md5) {
            this(packageName, versionCode, versionName, rawBytes, md5, computeSha256HexQuiet(rawBytes), null, null);
        }

        public RpkInfo(String packageName, int versionCode, String versionName, byte[] rawBytes, byte[] md5, String sha256Hex) {
            this(packageName, versionCode, versionName, rawBytes, md5, sha256Hex, null, null);
        }

        public RpkInfo(String packageName, int versionCode, String versionName, byte[] rawBytes, byte[] md5,
                       String sha256Hex, String iconPath, byte[] iconBytes) {
            this.packageName = packageName;
            this.versionCode = versionCode;
            this.versionName = versionName;
            this.rawBytes = rawBytes;
            this.md5 = md5;
            this.sha256Hex = sha256Hex != null ? sha256Hex.toLowerCase(Locale.US) : "";
            this.iconPath = iconPath;
            this.iconBytes = (iconBytes != null && isSupportedRasterImage(iconBytes))
                    ? Arrays.copyOf(iconBytes, iconBytes.length) : null;
        }
    }

    public static boolean isSupportedRasterImage(byte[] bytes) {
        if (bytes == null || bytes.length < 12 || bytes.length > 256 * 1024) return false;
        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if ((bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G'
                && (bytes[4] & 0xFF) == 0x0D && (bytes[5] & 0xFF) == 0x0A
                && (bytes[6] & 0xFF) == 0x1A && (bytes[7] & 0xFF) == 0x0A) {
            return true;
        }
        // JPEG: FF D8 FF
        if ((bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF) {
            return true;
        }
        // WebP: RIFF....WEBP
        if (bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') {
            return true;
        }
        return false;
    }

    static String normalizeSafeZipRelPath(String rawPath) {
        if (rawPath == null) return null;
        String p = rawPath.trim().replace('\\', '/');
        while (p.startsWith("/")) p = p.substring(1);
        while (p.startsWith("./")) p = p.substring(2);
        if (p.isEmpty() || p.length() > 160) return null;
        String[] parts = p.split("/");
        for (String seg : parts) {
            if (seg.isEmpty() || ".".equals(seg) || "..".equals(seg)) return null;
        }
        return p;
    }

    private static String computeSha256HexQuiet(byte[] raw) {
        if (raw == null) return "";
        try {
            return bytesToHex(MessageDigest.getInstance("SHA-256").digest(raw));
        } catch (GeneralSecurityException e) {
            return "";
        }
    }

    public enum Sha256MatchStatus {
        MATCH,
        MISMATCH,
        NO_HASH
    }

    private static final Pattern RE_SHA256_TOKEN = Pattern.compile("(?i)\\b([0-9a-f]{64})\\b");
    private static final Pattern RE_SHA256_PREFIX = Pattern.compile("(?i)^sha[-_]?256\\s*[:=]?\\s*");
    private static final Pattern RE_HEX_64 = Pattern.compile("(?i)^[0-9a-f]{64}$");

    public static Sha256MatchStatus compareSha256Text(String expectedSha256Hex, String clipboardText) {
        if (expectedSha256Hex == null) return Sha256MatchStatus.NO_HASH;
        String expected = expectedSha256Hex.trim().toLowerCase(Locale.US);
        if (!RE_HEX_64.matcher(expected).matches()) return Sha256MatchStatus.NO_HASH;
        if (clipboardText == null) return Sha256MatchStatus.NO_HASH;
        String trimmed = clipboardText.trim();
        if (trimmed.isEmpty()) return Sha256MatchStatus.NO_HASH;

        boolean foundAny = false;
        Matcher m = RE_SHA256_TOKEN.matcher(trimmed);
        while (m.find()) {
            foundAny = true;
            if (expected.equals(m.group(1).toLowerCase(Locale.US))) {
                return Sha256MatchStatus.MATCH;
            }
        }
        String collapsed = RE_SHA256_PREFIX.matcher(trimmed).replaceFirst("").replaceAll("\\s+", "").toLowerCase(Locale.US);
        if (RE_HEX_64.matcher(collapsed).matches()) {
            return expected.equals(collapsed) ? Sha256MatchStatus.MATCH : Sha256MatchStatus.MISMATCH;
        }
        return foundAny ? Sha256MatchStatus.MISMATCH : Sha256MatchStatus.NO_HASH;
    }

    public static String truncateSha256(String sha256Hex) {
        if (sha256Hex == null || sha256Hex.length() < 16) return sha256Hex != null ? sha256Hex : "\u2014";
        return sha256Hex.substring(0, 8) + "\u2026" + sha256Hex.substring(sha256Hex.length() - 8);
    }

    private static final Pattern RE_MANIFEST_PKG = Pattern.compile("\"package\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern RE_MANIFEST_VER_NAME = Pattern.compile("\"versionName\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern RE_MANIFEST_VER_CODE = Pattern.compile("\"versionCode\"\\s*:\\s*(\\d+)");
    private static final Pattern RE_MANIFEST_ICON = Pattern.compile("\"icon\"\\s*:\\s*\"([^\"]+)\"");

    public static RpkInfo loadRpkBytes(byte[] raw) throws IOException, GeneralSecurityException {
        if (raw == null || raw.length < 4 || raw[0] != 'P' || raw[1] != 'K' || raw.length >= 67_108_865) {
            throw new IllegalArgumentException("Invalid .rpk file (must be a valid ZIP <= 64 MiB)");
        }
        String manifestJson = null;
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(raw))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if ("manifest.json".equals(normalizeSafeZipRelPath(entry.getName()))) {
                    byte[] mBytes = readAllBytesBounded(zis, 512 * 1024);
                    if (mBytes == null) {
                        throw new IllegalArgumentException("manifest.json inside .rpk exceeds 512 KB limit");
                    }
                    manifestJson = new String(mBytes, StandardCharsets.UTF_8);
                    break;
                }
            }
        }
        if (manifestJson == null) {
            throw new IllegalArgumentException("manifest.json missing inside .rpk");
        }
        Matcher mPkg = RE_MANIFEST_PKG.matcher(manifestJson);
        Matcher mCode = RE_MANIFEST_VER_CODE.matcher(manifestJson);
        Matcher mName = RE_MANIFEST_VER_NAME.matcher(manifestJson);
        Matcher mIcon = RE_MANIFEST_ICON.matcher(manifestJson);
        if (!mPkg.find() || !mCode.find()) {
            throw new IllegalArgumentException("manifest.json missing valid package or versionCode");
        }
        String pkg = mPkg.group(1).trim();
        int verCode = Integer.parseInt(mCode.group(1));
        String verName = mName.find() ? mName.group(1).trim() : String.valueOf(verCode);

        List<String> iconCandidates = new ArrayList<>();
        if (mIcon.find()) {
            String safeIcon = normalizeSafeZipRelPath(mIcon.group(1));
            if (safeIcon != null) iconCandidates.add(safeIcon);
        }
        iconCandidates.add("common/logo.png");
        iconCandidates.add("assets/icon.png");
        iconCandidates.add("icon.png");

        String foundIconPath = null;
        byte[] foundIconBytes = null;
        int bestPriority = Integer.MAX_VALUE;
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(raw))) {
            ZipEntry entry;
            int scanned = 0;
            while ((entry = zis.getNextEntry()) != null && scanned < 2048) {
                scanned++;
                if (entry.isDirectory()) continue;
                String norm = normalizeSafeZipRelPath(entry.getName());
                if (norm == null) continue;
                int prio = -1;
                for (int i = 0; i < iconCandidates.size(); i++) {
                    if (iconCandidates.get(i).equalsIgnoreCase(norm)) {
                        prio = i;
                        break;
                    }
                }
                if (prio >= 0 && prio < bestPriority) {
                    byte[] img = readAllBytesBounded(zis, 256 * 1024);
                    if (img != null && isSupportedRasterImage(img)) {
                        foundIconPath = norm;
                        foundIconBytes = img;
                        bestPriority = prio;
                        if (prio == 0) break;
                    }
                }
            }
        } catch (IOException ignored) {
            // Optional icon extraction must never block valid .rpk loading
        }

        byte[] md5 = MessageDigest.getInstance("MD5").digest(raw);
        String sha256Hex = bytesToHex(MessageDigest.getInstance("SHA-256").digest(raw));
        return new RpkInfo(pkg, verCode, verName, raw, md5, sha256Hex, foundIconPath, foundIconBytes);
    }

    public static List<byte[]> buildMassParts(RpkInfo rpk, int resumeOffset, int sliceSize) {
        if (resumeOffset < 0 || resumeOffset >= rpk.rawBytes.length) {
            throw new IllegalArgumentException("Invalid resumeOffset " + resumeOffset);
        }
        int step = sliceSize > 0 ? sliceSize : 4096;
        int remLen = rpk.rawBytes.length - resumeOffset;
        byte[] header22 = ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN)
                .put((byte) 0x00)
                .put((byte) 0x40)
                .put(rpk.md5)
                .putInt(remLen)
                .array();

        CRC32 crc32 = new CRC32();
        crc32.update(header22);
        crc32.update(rpk.rawBytes, resumeOffset, remLen);
        int crcVal = (int) crc32.getValue();

        byte[] stream = new byte[22 + remLen + 4];
        System.arraycopy(header22, 0, stream, 0, 22);
        System.arraycopy(rpk.rawBytes, resumeOffset, stream, 22, remLen);
        ByteBuffer.wrap(stream, 22 + remLen, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(crcVal);

        int totalParts = (stream.length + step - 1) / step;
        if (totalParts > 65535) {
            throw new IllegalArgumentException("Too many MASS parts: " + totalParts);
        }
        List<byte[]> parts = new ArrayList<>(totalParts);
        for (int idx = 0; idx < totalParts; idx++) {
            int start = idx * step;
            int chunkLen = Math.min(step, stream.length - start);
            byte[] part = new byte[4 + chunkLen];
            part[0] = (byte) (totalParts & 0xFF);
            part[1] = (byte) ((totalParts >>> 8) & 0xFF);
            int partNum = idx + 1;
            part[2] = (byte) (partNum & 0xFF);
            part[3] = (byte) ((partNum >>> 8) & 0xFF);
            System.arraycopy(stream, start, part, 4, chunkLen);
            parts.add(part);
        }
        return parts;
    }

    // =========================================================================
    // 11. Mi Fitness About Log Parser (.zip / .gz / .log / .txt)
    // =========================================================================

    public static final class DeviceCredential {
        public final String mac;
        public final List<byte[]> keys; // newest first
        public final String name;
        public final String model;
        public final String lastTs;

        public DeviceCredential(String mac, List<byte[]> keys, String name, String model, String lastTs) {
            this.mac = mac;
            this.keys = keys;
            this.name = name != null ? name : "";
            this.model = model != null ? model : "";
            this.lastTs = lastTs != null ? lastTs : "";
        }
    }

    private static final Pattern RE_TS = Pattern.compile("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}(?:\\.\\d{3})?");
    private static final Pattern RE_MAC_JSON = Pattern.compile("[\"']mac[\"']\\s*:\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_MAC_KV = Pattern.compile("\\bmac\\s*=\\s*[\"']?([0-9a-f:-]{4,17})", Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_MAC_BARE = Pattern.compile("\\b(?:[0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}\\b");
    private static final Pattern RE_ENCRYPT_KEY_JSON = Pattern.compile("[\"']encryptKey[\"']\\s*:\\s*[\"']([0-9a-fA-F]{32})[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_KEY_JSON = Pattern.compile("[\"'](?:encryptKey|authKey|token)[\"']\\s*:\\s*[\"']([0-9a-fA-F]{32})[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_KEY_KV = Pattern.compile("\\b(?:encryptKey|authKey|token)\\s*=\\s*[\"']?([0-9a-fA-F]{32})", Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_NAME_JSON = Pattern.compile("[\"']name[\"']\\s*:\\s*[\"']([^\"']*)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_NAME_KV = Pattern.compile("\\bname\\s*=\\s*[\"']?([^,'\"\\]]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_MODEL_JSON = Pattern.compile("[\"']model[\"']\\s*:\\s*[\"']([^\"']*)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_MODEL_KV = Pattern.compile("\\bmodel\\s*=\\s*[\"']?([^,'\"\\]]+)", Pattern.CASE_INSENSITIVE);

    public static final String MAC_SUFFIX_PREFIX = "SUFFIX:";

    public static boolean isSuffixMac(String mac) {
        return mac != null && mac.startsWith(MAC_SUFFIX_PREFIX) && mac.length() == MAC_SUFFIX_PREFIX.length() + 5;
    }

    public static String normalizeMacSuffix(String raw) {
        if (raw == null) return null;
        StringBuilder sb = new StringBuilder(4);
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if ((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F')) {
                sb.append(Character.toUpperCase(c));
            }
        }
        if (sb.length() < 4) return null;
        String tail4 = sb.substring(sb.length() - 4);
        return tail4.substring(0, 2) + ":" + tail4.substring(2, 4);
    }

    public static DeviceCredential resolveSuffixCredential(DeviceCredential cred, java.util.Collection<String> bondedMacs) {
        if (cred == null || !isSuffixMac(cred.mac) || bondedMacs == null || bondedMacs.isEmpty()) return cred;
        String suffix = ":" + cred.mac.substring(MAC_SUFFIX_PREFIX.length());
        for (String full : bondedMacs) {
            if (full != null && full.toUpperCase(Locale.US).endsWith(suffix)) {
                return new DeviceCredential(full.toUpperCase(Locale.US), cred.keys, cred.name, cred.model, cred.lastTs);
            }
        }
        return cred;
    }

    public static String normalizeMac(String raw) {
        if (raw == null) return null;
        StringBuilder sb = new StringBuilder(12);
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if ((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F')) {
                sb.append(Character.toUpperCase(c));
            }
        }
        if (sb.length() != 12) return null;
        return sb.substring(0, 2) + ":" + sb.substring(2, 4) + ":" + sb.substring(4, 6) + ":"
                + sb.substring(6, 8) + ":" + sb.substring(8, 10) + ":" + sb.substring(10, 12);
    }

    public static String redactMac(String mac) {
        if (mac == null) return "XX:XX:XX:XX:??:??";
        if (isSuffixMac(mac)) {
            return "XX:XX:XX:XX:" + mac.substring(MAC_SUFFIX_PREFIX.length());
        }
        String[] parts = mac.split(":");
        return parts.length == 6 ? ("XX:XX:XX:XX:" + parts[4] + ":" + parts[5]) : "XX:XX:XX:XX:??:??";
    }

    private static final class Accumulator {
        String lastTs = "";
        final Map<String, String> keyToTs = new LinkedHashMap<>();
        String name = "";
        String model = "";
    }

    public static List<DeviceCredential> parseMiFitnessLogBytes(byte[] raw) throws IOException {
        Map<String, Accumulator> found = new HashMap<>();
        if (raw.length >= 2 && raw[0] == 'P' && raw[1] == 'K') {
            try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(raw))) {
                ZipEntry entry;
                while ((entry = zis.getNextEntry()) != null) {
                    if (entry.isDirectory()) continue;
                    byte[] entryData = readAllBytesBounded(zis, 64 * 1024 * 1024);
                    if (entryData == null) continue;
                    parseSingleStream(entryData, found);
                }
            }
        } else {
            parseSingleStream(raw, found);
        }

        // Merge any redacted MAC suffix entries (Mi Fitness 3.60+ "mac": "71:06") into matching full MACs if present
        List<String> suffixKeys = new ArrayList<>();
        for (String k : found.keySet()) {
            if (isSuffixMac(k)) suffixKeys.add(k);
        }
        for (String sk : suffixKeys) {
            String tail = ":" + sk.substring(MAC_SUFFIX_PREFIX.length());
            String fullMatch = null;
            for (String k : found.keySet()) {
                if (!isSuffixMac(k) && k.endsWith(tail)) {
                    fullMatch = k;
                    break;
                }
            }
            if (fullMatch != null) {
                Accumulator src = found.remove(sk);
                Accumulator dst = found.get(fullMatch);
                if (src != null && dst != null) {
                    if (src.lastTs.compareTo(dst.lastTs) > 0) dst.lastTs = src.lastTs;
                    for (Map.Entry<String, String> ke : src.keyToTs.entrySet()) {
                        String prev = dst.keyToTs.get(ke.getKey());
                        if (prev == null || ke.getValue().compareTo(prev) >= 0) {
                            dst.keyToTs.put(ke.getKey(), ke.getValue());
                        }
                    }
                    if (dst.name.isEmpty() && !src.name.isEmpty()) dst.name = src.name;
                    if (dst.model.isEmpty() && !src.model.isEmpty()) dst.model = src.model;
                }
            }
        }

        List<Map.Entry<String, Accumulator>> entries = new ArrayList<>(found.entrySet());
        entries.sort((a, b) -> b.getValue().lastTs.compareTo(a.getValue().lastTs));

        List<DeviceCredential> out = new ArrayList<>(entries.size());
        for (Map.Entry<String, Accumulator> e : entries) {
            Accumulator acc = e.getValue();
            List<Map.Entry<String, String>> kEntries = new ArrayList<>(acc.keyToTs.entrySet());
            kEntries.sort((a, b) -> b.getValue().compareTo(a.getValue()));
            List<byte[]> keys = new ArrayList<>(kEntries.size());
            for (Map.Entry<String, String> ke : kEntries) {
                keys.add(hexToBytes(ke.getKey()));
            }
            out.add(new DeviceCredential(e.getKey(), keys, acc.name, acc.model, acc.lastTs));
        }
        return out;
    }

    private static void parseSingleStream(byte[] data, Map<String, Accumulator> found) {
        InputStream in = new ByteArrayInputStream(data);
        try {
            if (data.length >= 2 && data[0] == (byte) 0x1F && data[1] == (byte) 0x8B) {
                in = new GZIPInputStream(in);
            }
            try (BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (!line.contains("Key") && !line.contains("key") && !line.contains("token") && !line.contains("Token")) {
                        continue;
                    }
                    String keyHex = firstGroup(RE_ENCRYPT_KEY_JSON, line);
                    if (keyHex == null) keyHex = firstGroup(RE_KEY_JSON, line);
                    if (keyHex == null) keyHex = firstGroup(RE_KEY_KV, line);
                    if (keyHex == null) continue;
                    keyHex = keyHex.toLowerCase(Locale.US);

                    String macRaw = firstGroup(RE_MAC_JSON, line);
                    if (macRaw == null) macRaw = firstGroup(RE_MAC_KV, line);
                    if (macRaw == null) macRaw = firstMatch(RE_MAC_BARE, line);
                    String mac = normalizeMac(macRaw);
                    if (mac == null) {
                        String suffix = normalizeMacSuffix(macRaw);
                        if (suffix != null) {
                            mac = MAC_SUFFIX_PREFIX + suffix;
                        } else {
                            continue;
                        }
                    }

                    String ts = firstMatch(RE_TS, line);
                    if (ts == null) ts = "";
                    String name = firstGroup(RE_NAME_JSON, line);
                    if (name == null) name = firstGroup(RE_NAME_KV, line);
                    String model = firstGroup(RE_MODEL_JSON, line);
                    if (model == null) model = firstGroup(RE_MODEL_KV, line);

                    Accumulator acc = found.computeIfAbsent(mac, k -> new Accumulator());
                    if (ts.compareTo(acc.lastTs) > 0) acc.lastTs = ts;
                    String prevKeyTs = acc.keyToTs.get(keyHex);
                    if (prevKeyTs == null || ts.compareTo(prevKeyTs) >= 0) {
                        acc.keyToTs.put(keyHex, ts);
                    }
                    if (name != null && !name.trim().isEmpty()) acc.name = name.trim();
                    if (model != null && !model.trim().isEmpty()) acc.model = model.trim();
                }
            }
        } catch (IOException ignored) {
            // Skip malformed nested gzip/log members gracefully
        }
    }

    private static String firstGroup(Pattern p, String line) {
        Matcher m = p.matcher(line);
        return m.find() ? m.group(1) : null;
    }

    private static String firstMatch(Pattern p, String line) {
        Matcher m = p.matcher(line);
        return m.find() ? m.group(0) : null;
    }

    // =========================================================================
    // 11b. Mi Fitness Historical Wearable Battery Parser (3.33.6i & 3.60.0i)
    // =========================================================================

    private static final Pattern RE_BAT_SYNC_ENGINE = Pattern.compile(
            "^(\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}).*sync battery[^\\n\\r]{0,32}?battery=(\\d{1,3})\\b",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern RE_BAT_INFO_CLASS = Pattern.compile(
            "^(\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}).*BatteryInfo\\(battery=(\\d{1,3}),\\s*chargeStatu[es]\\s*=\\s*(\\d)(?:[^)\\n\\r]*time=(\\d{10,13}))?"
    );
    private static final Pattern RE_BAT_JSON_FULL = Pattern.compile(
            "\"isChargeFull\"\\s*:\\s*true|\"state\"\\s*:\\s*3\\b"
    );
    private static final Pattern RE_BAT_JSON_CHARGE_TS = Pattern.compile(
            "\"chargeInfo\"\\s*:\\s*\\{[^}]*\"timestamp\"\\s*:\\s*(\\d{10,13})"
    );
    private static final int BAT_MAX_ENTRY_BYTES = 32 * 1024 * 1024;
    private static final int BAT_MAX_TOTAL_BYTES = 64 * 1024 * 1024;
    private static final long BAT_MAX_BACKFILL_AGE_SEC = 60L * 86400L;

    public static List<BatteryStats.BatterySnapshot> parseMiFitnessBatteryHistory(byte[] raw) throws IOException {
        return parseMiFitnessBatteryHistory(raw, TimeZone.getDefault());
    }

    public static List<BatteryStats.BatterySnapshot> parseMiFitnessBatteryHistory(byte[] raw, TimeZone tz) throws IOException {
        if (raw == null || raw.length == 0) return new ArrayList<>();
        TimeZone zone = tz != null ? tz : TimeZone.getDefault();
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
        sdf.setTimeZone(zone);
        sdf.setLenient(false);

        List<BatteryStats.BatterySnapshot> rawPoints = new ArrayList<>();
        List<Long> fullChargeTs = new ArrayList<>();

        if (raw.length >= 2 && raw[0] == 'P' && raw[1] == 'K') {
            int totalRead = 0;
            try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(raw))) {
                ZipEntry entry;
                while ((entry = zis.getNextEntry()) != null) {
                    if (entry.isDirectory()) continue;
                    int remaining = BAT_MAX_TOTAL_BYTES - totalRead;
                    if (remaining <= 0) break;
                    int cap = Math.min(BAT_MAX_ENTRY_BYTES, remaining);
                    byte[] entryData = readAllBytesBounded(zis, cap);
                    if (entryData == null) continue;
                    totalRead += entryData.length;
                    parseBatteryStream(entryData, sdf, rawPoints, fullChargeTs);
                }
            }
        } else {
            parseBatteryStream(raw, sdf, rawPoints, fullChargeTs);
        }

        if (rawPoints.isEmpty()) return new ArrayList<>();

        // Causal full-charge timestamp backfill (never use future timestamps)
        if (!fullChargeTs.isEmpty()) {
            fullChargeTs.sort(Long::compareTo);
            List<BatteryStats.BatterySnapshot> backfilled = new ArrayList<>(rawPoints.size());
            for (BatteryStats.BatterySnapshot s : rawPoints) {
                long lct = s.lastChargeTs;
                if (lct == 0L) {
                    long best = 0L;
                    for (Long ct : fullChargeTs) {
                        if (ct <= s.capturedAtSec) {
                            if (s.capturedAtSec - ct <= BAT_MAX_BACKFILL_AGE_SEC) {
                                best = ct;
                            }
                        } else {
                            break;
                        }
                    }
                    lct = best;
                }
                backfilled.add(new BatteryStats.BatterySnapshot(s.capturedAtSec, s.capacity, s.chargeStatus, lct));
            }
            rawPoints = backfilled;
        }

        return BatteryStats.mergeSnapshots(new ArrayList<>(), rawPoints);
    }

    private static void parseBatteryStream(
            byte[] data,
            SimpleDateFormat sdf,
            List<BatteryStats.BatterySnapshot> outPoints,
            List<Long> outFullChargeTs
    ) {
        InputStream in = new ByteArrayInputStream(data);
        try {
            if (data.length >= 2 && data[0] == (byte) 0x1F && data[1] == (byte) 0x8B) {
                in = new GZIPInputStream(in);
            }
            try (BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String line;
                int bytesRead = 0;
                while ((line = br.readLine()) != null) {
                    bytesRead += line.length() + 1;
                    if (bytesRead > BAT_MAX_ENTRY_BYTES) break;
                    boolean hasBatteryInfoWord = line.contains("batteryInfo");
                    boolean hasSyncBat = line.contains("sync battery") || line.contains("Sync battery");
                    boolean hasBatClass = line.contains("BatteryInfo(");
                    if (!hasBatteryInfoWord && !hasSyncBat && !hasBatClass) continue;

                    if (hasBatteryInfoWord && RE_BAT_JSON_FULL.matcher(line).find()) {
                        Matcher mc = RE_BAT_JSON_CHARGE_TS.matcher(line);
                        if (mc.find()) {
                            long ts = normalizeEpochSec(Long.parseLong(mc.group(1)));
                            if (ts > 0L) outFullChargeTs.add(ts);
                        }
                    }

                    if (hasBatClass) {
                        Matcher m = RE_BAT_INFO_CLASS.matcher(line);
                        if (m.find()) {
                            long logSec = parseLogSec(sdf, m.group(1));
                            int cap = parseIntSafe(m.group(2), -1);
                            int csRaw = parseIntSafe(m.group(3), 0);
                            int cs = (csRaw >= 0 && csRaw <= 3) ? csRaw : CHARGE_UNKNOWN;
                            long lct = 0L;
                            if (m.group(4) != null) {
                                long parsed = normalizeEpochSec(Long.parseLong(m.group(4)));
                                if (parsed > 0L && parsed <= logSec + 300L) {
                                    lct = parsed;
                                }
                            }
                            if (logSec > 0L && cap >= 0 && cap <= 100) {
                                outPoints.add(new BatteryStats.BatterySnapshot(logSec, cap, cs, lct));
                            }
                            continue;
                        }
                    }

                    if (hasSyncBat) {
                        Matcher m = RE_BAT_SYNC_ENGINE.matcher(line);
                        if (m.find()) {
                            long logSec = parseLogSec(sdf, m.group(1));
                            int cap = parseIntSafe(m.group(2), -1);
                            if (logSec > 0L && cap >= 0 && cap <= 100) {
                                outPoints.add(new BatteryStats.BatterySnapshot(logSec, cap, CHARGE_UNKNOWN, 0L));
                            }
                        }
                    }
                }
            }
        } catch (IOException | NumberFormatException ignored) {
            // Skip malformed nested gzip/log members gracefully
        }
    }

    private static long parseLogSec(SimpleDateFormat sdf, String tsStr) {
        try {
            Date d = sdf.parse(tsStr);
            return d != null ? d.getTime() / 1000L : 0L;
        } catch (ParseException e) {
            return 0L;
        }
    }

    private static long normalizeEpochSec(long val) {
        if (val >= 1_000_000_000_000L) {
            return val / 1000L;
        }
        return val > 0L ? val : 0L;
    }

    private static int parseIntSafe(String s, int fallback) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    // =========================================================================
    // 12. Byte Helpers
    // =========================================================================

    public static byte[] hexToBytes(String hex) {
        int len = hex.length();
        byte[] out = new byte[len / 2];
        for (int i = 0; i < len; i += 2) {
            out[i / 2] = (byte) ((Character.digit(hex.charAt(i), 16) << 4)
                    + Character.digit(hex.charAt(i + 1), 16));
        }
        return out;
    }

    public static String bytesToHex(byte[] data) {
        StringBuilder sb = new StringBuilder(data.length * 2);
        for (byte b : data) {
            sb.append(String.format(Locale.US, "%02x", b & 0xFF));
        }
        return sb.toString();
    }

    public static byte[] concat(byte[]... parts) {
        int total = 0;
        for (byte[] p : parts) total += p.length;
        byte[] out = new byte[total];
        int pos = 0;
        for (byte[] p : parts) {
            System.arraycopy(p, 0, out, pos, p.length);
            pos += p.length;
        }
        return out;
    }

    private static void writeAll(ByteArrayOutputStream out, byte[] data) {
        out.write(data, 0, data.length);
    }

    private static byte[] append(byte[] existing, byte[] chunk, int off, int len) {
        byte[] out = new byte[existing.length + len];
        System.arraycopy(existing, 0, out, 0, existing.length);
        System.arraycopy(chunk, off, out, existing.length, len);
        return out;
    }

    private static int indexOf(byte[] haystack, byte[] needle) {
        outer:
        for (int i = 0; i <= haystack.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) continue outer;
            }
            return i;
        }
        return -1;
    }

    public static byte[] readAllBytes(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] tmp = new byte[8192];
        int n;
        while ((n = in.read(tmp)) >= 0) {
            out.write(tmp, 0, n);
        }
        return out.toByteArray();
    }

    public static byte[] readAllBytesBounded(InputStream in, int maxBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] tmp = new byte[8192];
        int total = 0;
        int n;
        while ((n = in.read(tmp)) >= 0) {
            total += n;
            if (total > maxBytes) return null;
            out.write(tmp, 0, n);
        }
        return out.toByteArray();
    }
}
