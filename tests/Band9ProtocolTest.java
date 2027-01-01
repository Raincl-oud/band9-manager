import com.rafif.band9manager.Band9Protocol;
import com.rafif.band9manager.Band9Protocol.AuthStep2Reply;
import com.rafif.band9manager.Band9Protocol.DeviceCredential;
import com.rafif.band9manager.Band9Protocol.DeviceInfo;
import com.rafif.band9manager.Band9Protocol.DeviceStatus;
import com.rafif.band9manager.Band9Protocol.L1Config;
import com.rafif.band9manager.Band9Protocol.L1Frame;
import com.rafif.band9manager.Band9Protocol.L1StreamDecoder;
import com.rafif.band9manager.Band9Protocol.MiWearSessionKeys;
import com.rafif.band9manager.Band9Protocol.PbField;
import com.rafif.band9manager.Band9Protocol.QuickAppItem;
import com.rafif.band9manager.Band9Protocol.RpkInfo;
import com.rafif.band9manager.Band9Protocol.RpkInstallResult;
import com.rafif.band9manager.Band9Protocol.Sha256MatchStatus;
import com.rafif.band9manager.Band9Protocol.SppLinkDecoder;
import com.rafif.band9manager.Band9Protocol.SppLinkFrame;
import com.rafif.band9manager.Band9Protocol.StorageInfo;
import com.rafif.band9manager.Band9Protocol.WatchFaceItem;
import com.rafif.band9manager.Band9Protocol.WearPacketHeader;
import com.rafif.band9manager.BatteryStats;
import com.rafif.band9manager.BatteryStats.AppendResult;
import com.rafif.band9manager.BatteryStats.BatterySnapshot;
import com.rafif.band9manager.BatteryStats.DrainSummary;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.zip.CRC32;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Self-contained desktop JDK 17 verification suite for Band9Protocol and BatteryStats.
 */
public final class Band9ProtocolTest {

    private static int passed = 0;

    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAIL: " + msg);
    }

    private static void runTest(String name, ThrowingRunnable r) throws Exception {
        r.run();
        passed++;
        System.out.println("  [PASS] " + name);
    }

    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    public static void main(String[] args) throws Exception {
        final String rpkArg = args.length > 0 ? args[0] : null;
        // 5 original hardware-vector & core tests
        runTest("SppLinkProbeHardwareVectors", Band9ProtocolTest::testSppLinkProbeHardwareVectors);
        runTest("L1HardwareCrcAndTlv", Band9ProtocolTest::testL1HardwareCrcAndTlv);
        runTest("MiWearCryptoAndRfc3610Ccm", Band9ProtocolTest::testMiWearCryptoAndRfc3610Ccm);
        runTest("MassPartsAgainstCompiledRpk", () -> testMassPartsAgainstCompiledRpk(rpkArg));
        runTest("MiFitnessLogParser", Band9ProtocolTest::testMiFitnessLogParser);

        // New Band9 Manager protocol tests
        runTest("DecoderStrictness", Band9ProtocolTest::testDecoderStrictness);
        runTest("WearPacketHeaderAndField100", Band9ProtocolTest::testWearPacketHeaderAndField100);
        runTest("QuickAppListRemoveLaunch", Band9ProtocolTest::testQuickAppListRemoveLaunch);
        runTest("WatchFaceListSetRemove", Band9ProtocolTest::testWatchFaceListSetRemove);
        runTest("DeviceStatusAndUnsolicited97", Band9ProtocolTest::testDeviceStatusAndUnsolicited97);
        runTest("DeviceInfoAndSerialRedaction", Band9ProtocolTest::testDeviceInfoAndSerialRedaction);
        runTest("StorageInfoAndGuards", Band9ProtocolTest::testStorageInfoAndGuards);
        runTest("RpkInstallResultFallbackAppItem", Band9ProtocolTest::testRpkInstallResultFallbackAppItem);
        runTest("RawHexProbeValidation", Band9ProtocolTest::testRawHexProbeValidation);
        runTest("ProtobufTreeDumperBounds", Band9ProtocolTest::testProtobufTreeDumperBounds);

        // BatteryStats tests
        runTest("BatteryStatsSerializationAndRingBuffer", Band9ProtocolTest::testBatteryStatsSerializationAndRingBuffer);
        runTest("BatteryStatsDeduplicationAndOrder", Band9ProtocolTest::testBatteryStatsDeduplicationAndOrder);
        runTest("BatteryStatsDischargeSegmentationAndGuards", Band9ProtocolTest::testBatteryStatsDischargeSegmentationAndGuards);
        runTest("MiFitness360RedactedMacLogParser", Band9ProtocolTest::testMiFitness360RedactedMacLogParser);

        // Phase 2 tests
        runTest("RpkSha256AndClipboardMatcher", Band9ProtocolTest::testRpkSha256AndClipboardMatcher);
        runTest("RpkIconExtractionAndSafety", Band9ProtocolTest::testRpkIconExtractionAndSafety);
        runTest("MiFitnessBatteryHistoryParser", Band9ProtocolTest::testMiFitnessBatteryHistoryParser);
        runTest("BatteryStatsMergeAndLastChargeFallback", Band9ProtocolTest::testBatteryStatsMergeAndLastChargeFallback);

        System.out.println("ALL " + passed + " TESTS PASSED!");
    }

    private static void testSppLinkProbeHardwareVectors() {
        byte[] tx = Band9Protocol.encodeSppLinkProbe(2);
        check(
                Band9Protocol.bytesToHex(tx).equals("badcfe00c00300000200ef"),
                "BA DC FE TX mismatch: " + Band9Protocol.bytesToHex(tx)
        );
        byte[] liveRx = Band9Protocol.hexToBytes("badcfe00000600010200020061ef");
        SppLinkDecoder dec = new SppLinkDecoder();
        List<SppLinkFrame> frames = dec.feed(liveRx, 0, liveRx.length);
        check(frames.size() == 1, "Expected 1 BA DC FE RX frame");
        SppLinkFrame f = frames.get(0);
        check(f.op == 1 && f.seq == 2 && f.payload.length == 3, "Unexpected BA DC FE header");
        check((f.payload[0] & 0xFF) == 2 && (f.payload[2] & 0xFF) == 97, "Expected v2.0.97");
    }

    private static void testL1HardwareCrcAndTlv() {
        int txCrc = Band9Protocol.crc16Arc(Band9Protocol.L1_SESSION_CONFIG_REQ);
        check(txCrc == 0x4D1D, String.format("Expected 0x4D1D, got 0x%04x", txCrc));

        byte[] bandCfg = Band9Protocol.hexToBytes("0201030002006102020000800302000300040200803e");
        int rxCrc = Band9Protocol.crc16Arc(bandCfg);
        check(rxCrc == 0x3D5D, String.format("Expected 0x3D5D, got 0x%04x", rxCrc));

        byte[] frame = Band9Protocol.encodeL1Frame(2, 0, bandCfg);
        L1StreamDecoder dec = new L1StreamDecoder();
        List<L1Frame> out = new ArrayList<>();
        for (int i = 0; i < frame.length; i += 7) {
            out.addAll(dec.feed(frame, i, Math.min(7, frame.length - i)));
        }
        check(out.size() == 1 && out.get(0).type == 2, "L1 fragmented decode failed");
        L1Config cfg = Band9Protocol.parseL1ConfigTlv(out.get(0).payload);
        check("2.0.97".equals(cfg.version) && cfg.maxPdu == 32768 && cfg.credits == 3 && cfg.timeoutMs == 16000,
                "Unexpected L1Config: " + cfg);
    }

    private static void testMiWearCryptoAndRfc3610Ccm() throws Exception {
        byte[] authKey = Band9Protocol.hexToBytes("00112233445566778899aabbccddeeff");
        byte[] phoneNonce = Band9Protocol.hexToBytes("0102030405060708090a0b0c0d0e0f10");
        byte[] watchNonce = Band9Protocol.hexToBytes("100f0e0d0c0b0a090807060504030201");

        MiWearSessionKeys keys = Band9Protocol.deriveMiWearKeys(authKey, phoneNonce, watchNonce);
        check(keys.decryptKey.length == 16 && keys.encryptKey.length == 16, "Session key lengths");

        byte[] sample = "band9-probe-payload-1234567890".getBytes(StandardCharsets.UTF_8);
        byte[] ct = Band9Protocol.aesCtrV2Crypt(keys.encryptKey, sample);
        byte[] pt = Band9Protocol.aesCtrV2Crypt(keys.encryptKey, ct);
        check(Arrays.equals(pt, sample), "AES-CTR roundtrip failed");

        byte[] step1 = Band9Protocol.buildAuthStep1Packet(phoneNonce);
        check(step1.length == 27, "Unexpected step1 length: " + step1.length);

        byte[] step3 = Band9Protocol.buildAuthStep3Packet(keys, phoneNonce, watchNonce, false, 34.0f, "Band9DevPC");
        check(step3.length > 50, "Step3 too short");

        byte[] watchHmac = Band9Protocol.hmacSha256(keys.decryptKey, Band9Protocol.concat(watchNonce, phoneNonce));
        byte[] fakeStep2 = Band9Protocol.concat(
                Band9Protocol.pbFieldVarint(1, 1),
                Band9Protocol.pbFieldVarint(2, 26),
                Band9Protocol.pbFieldBytes(3, Band9Protocol.pbFieldBytes(31, Band9Protocol.concat(
                        Band9Protocol.pbFieldBytes(1, watchNonce),
                        Band9Protocol.pbFieldBytes(2, watchHmac)
                )))
        );
        AuthStep2Reply parsed2 = Band9Protocol.parseAuthStep2Packet(fakeStep2);
        check(parsed2 != null && Arrays.equals(parsed2.watchNonce, watchNonce), "Step2 parse failed");
    }

    private static void testMassPartsAgainstCompiledRpk(String rpkArg) throws Exception {
        byte[] rpkBytes;
        if (rpkArg != null && !rpkArg.isEmpty()) {
            Path p = Paths.get(rpkArg);
            rpkBytes = Files.readAllBytes(p);
        } else {
            ByteArrayOutputStream zBuf = new ByteArrayOutputStream();
            try (ZipOutputStream zos = new ZipOutputStream(zBuf)) {
                zos.putNextEntry(new ZipEntry("manifest.json"));
                zos.write("{\"package\":\"com.rafif.test\",\"versionName\":\"1.0.0\",\"versionCode\":3}".getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
                zos.putNextEntry(new ZipEntry("payload.bin"));
                byte[] filler = new byte[9000];
                Arrays.fill(filler, (byte) 0x5A);
                zos.write(filler);
                zos.closeEntry();
            }
            rpkBytes = zBuf.toByteArray();
        }
        RpkInfo rpk = Band9Protocol.loadRpkBytes(rpkBytes);
        check(rpk.packageName != null && !rpk.packageName.isEmpty(), "Empty RPK package");
        List<byte[]> parts = Band9Protocol.buildMassParts(rpk, 0, 4096);
        check(parts.size() >= 1, "Expected >= 1 MASS part");

        ByteArrayOutputStream stream = new ByteArrayOutputStream();
        for (int i = 0; i < parts.size(); i++) {
            byte[] part = parts.get(i);
            ByteBuffer bb = ByteBuffer.wrap(part, 0, 4).order(ByteOrder.LITTLE_ENDIAN);
            check((bb.getShort() & 0xFFFF) == parts.size(), "Part total mismatch");
            check((bb.getShort() & 0xFFFF) == i + 1, "Part index mismatch");
            stream.write(part, 4, part.length - 4);
        }
        byte[] full = stream.toByteArray();
        check(full.length == 22 + rpk.rawBytes.length + 4, "Stream length mismatch");
        CRC32 crc = new CRC32();
        crc.update(full, 0, full.length - 4);
        int tailCrc = ByteBuffer.wrap(full, full.length - 4, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
        check((int) crc.getValue() == tailCrc, "MASS CRC-32 mismatch");
    }

    private static void testMiFitnessLogParser() throws Exception {
        String logContent = ""
                + "2026-12-30 10:00:00.100 INFO {\"mac\":\"AA:BB:CC:DD:EE:FF\",\"encryptKey\":\"00000000000000000000000000000001\",\"model\":\"miwear.watch.n66gl\"}\n"
                + "2026-12-31 17:34:00.158 INFO DeviceInfo(mac=AA:BB:CC:DD:EE:FF, encryptKey=11111111111111111111111111111112, name=Xiaomi Smart Band 9)\n";
        ByteArrayOutputStream gzBuf = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(gzBuf)) {
            gz.write(logContent.getBytes(StandardCharsets.UTF_8));
        }
        ByteArrayOutputStream zipBuf = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(zipBuf)) {
            zos.putNextEntry(new ZipEntry("XiaomiFit.device.log.gz"));
            zos.write(gzBuf.toByteArray());
            zos.closeEntry();
        }
        List<DeviceCredential> creds = Band9Protocol.parseMiFitnessLogBytes(zipBuf.toByteArray());
        check(creds.size() == 1, "Expected 1 credential");
        DeviceCredential c = creds.get(0);
        check("AA:BB:CC:DD:EE:FF".equals(c.mac), "MAC normalize failed");
        check(c.keys.size() == 2, "Expected 2 ordered keys");
        check(Band9Protocol.bytesToHex(c.keys.get(0)).equals("11111111111111111111111111111112"), "Newest key must come first");
        check("XX:XX:XX:XX:EE:FF".equals(Band9Protocol.redactMac(c.mac)), "MAC redaction failed");
    }

    private static void expectThrow(Runnable r, String label) {
        try {
            r.run();
        } catch (IllegalArgumentException e) {
            return;
        }
        throw new AssertionError("FAIL: expected IllegalArgumentException for " + label);
    }

    private static void testDecoderStrictness() {
        // fieldNum == 0 must reject
        expectThrow(() -> Band9Protocol.pbDecodeFields(new byte[]{0x00, 0x01}), "fieldNum=0");
        // wire types 3, 4, 6, 7 must reject
        expectThrow(() -> Band9Protocol.pbDecodeFields(new byte[]{0x0B}), "wireType=3");
        expectThrow(() -> Band9Protocol.pbDecodeFields(new byte[]{0x0C}), "wireType=4");
        expectThrow(() -> Band9Protocol.pbDecodeFields(new byte[]{0x0E}), "wireType=6");
        expectThrow(() -> Band9Protocol.pbDecodeFields(new byte[]{0x0F}), "wireType=7");
        // truncated length-delimited
        expectThrow(() -> Band9Protocol.pbDecodeFields(new byte[]{0x0A, 0x05, 0x01, 0x02}), "truncated bytes");
        // varint > 10 bytes
        byte[] badVarint = new byte[12];
        Arrays.fill(badVarint, (byte) 0x80);
        expectThrow(() -> Band9Protocol.pbDecodeFields(Band9Protocol.concat(new byte[]{0x08}, badVarint)), "varint > 10B");
    }

    private static void testWearPacketHeaderAndField100() {
        byte[] ok = Band9Protocol.buildQuickAppListRequest();
        WearPacketHeader hOk = Band9Protocol.parseWearPacketHeader(ok);
        check(hOk != null && hOk.type == 20 && hOk.id == 0 && hOk.errorCode == null && hOk.isOk(), "OK header");

        byte[] err = Band9Protocol.concat(ok, Band9Protocol.pbFieldVarint(100, 42));
        WearPacketHeader hErr = Band9Protocol.parseWearPacketHeader(err);
        check(hErr != null && hErr.errorCode != null && hErr.errorCode == 42 && !hErr.isOk(), "Error code 42");

        check(Band9Protocol.parseWearPacketHeader(Band9Protocol.pbFieldVarint(1, 20)) == null, "Missing id returns null");
    }

    private static void testQuickAppListRemoveLaunch() {
        // 20/0 empty list (missing 22)
        byte[] emptyResp = Band9Protocol.concat(Band9Protocol.pbFieldVarint(1, 20), Band9Protocol.pbFieldVarint(2, 0));
        List<QuickAppItem> empty = Band9Protocol.parseQuickAppListResponse(emptyResp);
        check(empty != null && empty.isEmpty(), "Empty 20/0 should return empty list");

        // 20/0 with 3 items: removable w/ fp, locked w/ omitted can_remove & empty fp, skipped empty pkg
        byte[] fp1 = new byte[]{(byte) 0xDE, (byte) 0xAD, (byte) 0xBE, (byte) 0xEF};
        byte[] item1 = Band9Protocol.concat(
                Band9Protocol.pbFieldString(1, "com.example.calc"),
                Band9Protocol.pbFieldBytes(2, fp1),
                Band9Protocol.pbFieldVarint(3, 0x80000001L), // > Integer.MAX_VALUE uint32
                Band9Protocol.pbFieldVarint(4, 1),
                Band9Protocol.pbFieldString(5, "Calculator")
        );
        byte[] item2 = Band9Protocol.concat(
                Band9Protocol.pbFieldString(1, "com.xiaomi.sys"),
                Band9Protocol.pbFieldBytes(2, new byte[0]), // explicit empty bytes
                Band9Protocol.pbFieldVarint(3, 12)
                // field 4 omitted -> defaults false
                // field 5 omitted -> defaults ""
        );
        byte[] itemSkipped = Band9Protocol.pbFieldString(5, "NoPkg");
        byte[] item3 = Band9Protocol.pbFieldString(1, "com.example.nofp"); // no field 2 -> fingerprint == null

        byte[] listMsg = Band9Protocol.concat(
                Band9Protocol.pbFieldBytes(1, item1),
                Band9Protocol.pbFieldBytes(1, item2),
                Band9Protocol.pbFieldBytes(1, itemSkipped),
                Band9Protocol.pbFieldBytes(1, item3)
        );
        byte[] pkt = Band9Protocol.concat(
                Band9Protocol.pbFieldVarint(1, 20),
                Band9Protocol.pbFieldVarint(2, 0),
                Band9Protocol.pbFieldBytes(22, Band9Protocol.pbFieldBytes(1, listMsg))
        );
        List<QuickAppItem> items = Band9Protocol.parseQuickAppListResponse(pkt);
        check(items != null && items.size() == 3, "Expected 3 valid QuickApps");
        check("com.example.calc".equals(items.get(0).packageName)
                && Arrays.equals(fp1, items.get(0).fingerprint)
                && items.get(0).versionCode == 0x80000001L
                && items.get(0).canRemove
                && "Calculator".equals(items.get(0).displayName()), "Item 0 mismatch");
        check("com.xiaomi.sys".equals(items.get(1).packageName)
                && items.get(1).fingerprint != null && items.get(1).fingerprint.length == 0
                && !items.get(1).canRemove
                && "com.xiaomi.sys".equals(items.get(1).displayName()), "Item 1 mismatch");
        check(items.get(2).fingerprint == null && !items.get(2).canRemove, "Item 2 null fp mismatch");

        // 20/3 remove request emits field 2 for byte[0], omits for null
        byte[] remEmptyFp = Band9Protocol.buildRemoveQuickAppRequest("com.xiaomi.sys", new byte[0]);
        Map<Integer, List<PbField>> remTop = Band9Protocol.pbDecodeFields(remEmptyFp);
        check(Band9Protocol.pbGetVarint(remTop, 1) == 20L && Band9Protocol.pbGetVarint(remTop, 2) == 3L, "20/3 header");
        byte[] remBasic = Band9Protocol.pbGetBytes(Band9Protocol.pbDecodeFields(Band9Protocol.pbGetBytes(remTop, 22)), 5);
        check(Band9Protocol.pbDecodeFields(remBasic).containsKey(2), "20/3 must emit field 2 when fp is byte[0]");

        byte[] remNullFp = Band9Protocol.buildRemoveQuickAppRequest("com.example.nofp", null);
        byte[] remBasic2 = Band9Protocol.pbGetBytes(Band9Protocol.pbDecodeFields(
                Band9Protocol.pbGetBytes(Band9Protocol.pbDecodeFields(remNullFp), 22)), 5);
        check(!Band9Protocol.pbDecodeFields(remBasic2).containsKey(2), "20/3 omits field 2 when fp is null");

        // 20/4 launch always encodes field 2 uri ("" when null)
        byte[] launchPkt = Band9Protocol.buildLaunchQuickAppRequest("com.example.calc", fp1, null);
        Map<Integer, List<PbField>> lTop = Band9Protocol.pbDecodeFields(launchPkt);
        check(Band9Protocol.pbGetVarint(lTop, 1) == 20L && Band9Protocol.pbGetVarint(lTop, 2) == 4L, "20/4 header");
        byte[] launchMsg = Band9Protocol.pbGetBytes(Band9Protocol.pbDecodeFields(Band9Protocol.pbGetBytes(lTop, 22)), 6);
        Map<Integer, List<PbField>> lm = Band9Protocol.pbDecodeFields(launchMsg);
        check(lm.containsKey(2) && "".equals(Band9Protocol.pbGetString(lm, 2)), "20/4 must encode empty uri field 2");
    }

    private static void testWatchFaceListSetRemove() {
        byte[] wf1 = Band9Protocol.concat(
                Band9Protocol.pbFieldString(1, "wf_active_01"),
                Band9Protocol.pbFieldString(2, "Obsidian Dial"),
                Band9Protocol.pbFieldVarint(3, 1),
                Band9Protocol.pbFieldVarint(4, 0),
                Band9Protocol.pbFieldVarint(5, 3),
                Band9Protocol.pbFieldVarint(17, 999), // unknown future field
                Band9Protocol.pbFieldString(20, "extra-meta")
        );
        byte[] wf2 = Band9Protocol.concat(
                Band9Protocol.pbFieldString(1, "wf_custom_02"),
                Band9Protocol.pbFieldString(2, "Minimal"),
                Band9Protocol.pbFieldVarint(4, 1)
                // is_current omitted -> false; version_code omitted -> null
        );
        byte[] pkt = Band9Protocol.concat(
                Band9Protocol.pbFieldVarint(1, 4),
                Band9Protocol.pbFieldVarint(2, 0),
                Band9Protocol.pbFieldBytes(6, Band9Protocol.pbFieldBytes(1, Band9Protocol.concat(
                        Band9Protocol.pbFieldBytes(1, wf1),
                        Band9Protocol.pbFieldBytes(1, wf2)
                )))
        );
        List<WatchFaceItem> faces = Band9Protocol.parseWatchFaceListResponse(pkt);
        check(faces != null && faces.size() == 2, "Expected 2 watchfaces");
        check(faces.get(0).isCurrent && !faces.get(0).canRemove && Long.valueOf(3L).equals(faces.get(0).versionCode), "wf1");
        check(!faces.get(1).isCurrent && faces.get(1).canRemove && faces.get(1).versionCode == null, "wf2 null versionCode");

        // 4/1 & 4/2 request shape: 6.2 direct string
        byte[] setReq = Band9Protocol.buildSetWatchFaceRequest("wf_custom_02");
        Map<Integer, List<PbField>> sTop = Band9Protocol.pbDecodeFields(setReq);
        check(Band9Protocol.pbGetVarint(sTop, 1) == 4L && Band9Protocol.pbGetVarint(sTop, 2) == 1L, "4/1 header");
        check("wf_custom_02".equals(Band9Protocol.pbGetString(Band9Protocol.pbDecodeFields(Band9Protocol.pbGetBytes(sTop, 6)), 2)), "6.2 direct id");

        byte[] remReq = Band9Protocol.buildRemoveWatchFaceRequest("wf_custom_02");
        Map<Integer, List<PbField>> rTop = Band9Protocol.pbDecodeFields(remReq);
        check(Band9Protocol.pbGetVarint(rTop, 1) == 4L && Band9Protocol.pbGetVarint(rTop, 2) == 2L, "4/2 header");

        // parseWatchFaceActionSuccess requires explicit 6.4 == 1 and no field 100
        byte[] okReply = Band9Protocol.concat(
                Band9Protocol.pbFieldVarint(1, 4),
                Band9Protocol.pbFieldVarint(2, 1),
                Band9Protocol.pbFieldBytes(6, Band9Protocol.pbFieldVarint(4, 1))
        );
        check(Boolean.TRUE.equals(Band9Protocol.parseWatchFaceActionSuccess(okReply, 1)), "4/1 explicit true");
        check(Band9Protocol.parseWatchFaceActionSuccess(okReply, 2) == null, "4/1 vs 4/2 header mismatch");

        byte[] missingField4 = Band9Protocol.concat(
                Band9Protocol.pbFieldVarint(1, 4),
                Band9Protocol.pbFieldVarint(2, 2),
                Band9Protocol.pbFieldBytes(6, new byte[0])
        );
        check(Boolean.FALSE.equals(Band9Protocol.parseWatchFaceActionSuccess(missingField4, 2)), "missing 6.4 -> false");

        byte[] withErr100 = Band9Protocol.concat(okReply, Band9Protocol.pbFieldVarint(100, 5));
        check(Boolean.FALSE.equals(Band9Protocol.parseWatchFaceActionSuccess(withErr100, 1)), "field 100 != 0 -> false");
    }

    private static void testDeviceStatusAndUnsolicited97() {
        byte[] bat = Band9Protocol.concat(
                Band9Protocol.pbFieldVarint(1, 84),
                Band9Protocol.pbFieldVarint(2, 2),
                Band9Protocol.pbFieldBytes(3, Band9Protocol.concat(
                        Band9Protocol.pbFieldVarint(1, 1),
                        Band9Protocol.pbFieldVarint(2, 0x90000000L) // uint32 > Integer.MAX_VALUE
                ))
        );
        byte[] pkt21 = Band9Protocol.concat(
                Band9Protocol.pbFieldVarint(1, 2),
                Band9Protocol.pbFieldVarint(2, 1),
                Band9Protocol.pbFieldBytes(4, Band9Protocol.pbFieldBytes(2, Band9Protocol.pbFieldBytes(1, bat)))
        );
        DeviceStatus ds = Band9Protocol.parseDeviceStatusResponse(pkt21);
        check(ds != null && ds.capacity == 84 && ds.chargeStatus == 2 && ds.lastChargeTs == 0x90000000L, "2/1 status");

        byte[] pkt97 = Band9Protocol.concat(
                Band9Protocol.pbFieldVarint(1, 2),
                Band9Protocol.pbFieldVarint(2, 97),
                Band9Protocol.pbFieldBytes(4, Band9Protocol.pbFieldBytes(2, Band9Protocol.pbFieldBytes(1, bat)))
        );
        check(Band9Protocol.parseDeviceStatusResponse(pkt97) != null, "2/97 battery push accepted");

        // Out-of-range capacity 101 rejected
        byte[] badBat = Band9Protocol.pbFieldVarint(1, 101);
        byte[] badPkt = Band9Protocol.concat(
                Band9Protocol.pbFieldVarint(1, 2),
                Band9Protocol.pbFieldVarint(2, 1),
                Band9Protocol.pbFieldBytes(4, Band9Protocol.pbFieldBytes(2, Band9Protocol.pbFieldBytes(1, badBat)))
        );
        check(Band9Protocol.parseDeviceStatusResponse(badPkt) == null, "capacity > 100 rejected");

        // Unknown charge status maps to 0
        byte[] unkBat = Band9Protocol.concat(Band9Protocol.pbFieldVarint(1, 50), Band9Protocol.pbFieldVarint(2, 99));
        byte[] unkPkt = Band9Protocol.concat(
                Band9Protocol.pbFieldVarint(1, 2),
                Band9Protocol.pbFieldVarint(2, 1),
                Band9Protocol.pbFieldBytes(4, Band9Protocol.pbFieldBytes(2, Band9Protocol.pbFieldBytes(1, unkBat)))
        );
        DeviceStatus unkDs = Band9Protocol.parseDeviceStatusResponse(unkPkt);
        check(unkDs != null && unkDs.chargeStatus == 0, "unknown charge_status -> 0");
    }

    private static void testDeviceInfoAndSerialRedaction() {
        byte[] infoMsg = Band9Protocol.concat(
                Band9Protocol.pbFieldString(1, "12345/AB9988"),
                Band9Protocol.pbFieldString(2, "1.3.204"),
                Band9Protocol.pbFieldString(3, "861234567890123"),
                Band9Protocol.pbFieldString(4, "miwear.watch.n66gl"),
                Band9Protocol.pbFieldString(5, "n66gl")
        );
        byte[] pkt = Band9Protocol.concat(
                Band9Protocol.pbFieldVarint(1, 2),
                Band9Protocol.pbFieldVarint(2, 2),
                Band9Protocol.pbFieldBytes(4, Band9Protocol.pbFieldBytes(3, infoMsg))
        );
        DeviceInfo info = Band9Protocol.parseDeviceInfoResponse(pkt);
        check(info != null && "1.3.204".equals(info.firmwareVersion) && "miwear.watch.n66gl".equals(info.model), "2/2 info");
        check("\u2014".equals(Band9Protocol.redactSerial(null)), "null serial -> em dash");
        check("\u2014".equals(Band9Protocol.redactSerial("")), "empty serial -> em dash");
        check("****".equals(Band9Protocol.redactSerial("ABCD")), "4-char serial -> ****");
        check("****9988".equals(Band9Protocol.redactSerial("12345/AB9988")), "last 4 visible");
    }

    private static void testStorageInfoAndGuards() {
        byte[] st = Band9Protocol.concat(
                Band9Protocol.pbFieldVarint(1, 6_000_000L),
                Band9Protocol.pbFieldVarint(2, 16_000_000L)
        );
        byte[] pkt = Band9Protocol.concat(
                Band9Protocol.pbFieldVarint(1, 2),
                Band9Protocol.pbFieldVarint(2, 62),
                Band9Protocol.pbFieldBytes(4, Band9Protocol.pbFieldBytes(44, st))
        );
        StorageInfo s = Band9Protocol.parseStorageInfoResponse(pkt);
        check(s != null && s.freeBytes == 10_000_000L && Math.abs(s.usedRatio - 0.375) < 0.0001, "2/62 storage");

        StorageInfo zeroTotal = new StorageInfo(100L, 0L);
        check(zeroTotal.freeBytes == 0L && zeroTotal.usedRatio == 0.0, "zero total guard");

        StorageInfo overUsed = new StorageInfo(500L, 400L);
        check(overUsed.freeBytes == 0L && overUsed.usedRatio == 1.0, "over used guard");
    }

    private static void testRpkInstallResultFallbackAppItem() {
        byte[] appItem = Band9Protocol.pbFieldString(1, "com.example.fallback");
        byte[] res = Band9Protocol.concat(Band9Protocol.pbFieldVarint(1, 0), Band9Protocol.pbFieldBytes(3, appItem));
        byte[] pkt = Band9Protocol.concat(
                Band9Protocol.pbFieldVarint(1, 20),
                Band9Protocol.pbFieldVarint(2, 2),
                Band9Protocol.pbFieldBytes(22, Band9Protocol.pbFieldBytes(4, res))
        );
        RpkInstallResult r = Band9Protocol.parseRpkInstallResult(pkt);
        check(r != null && r.status == 0 && "com.example.fallback".equals(r.packageName), "20/2 AppItem fallback");
    }

    private static void testRawHexProbeValidation() {
        check(Band9Protocol.parseHexStrict("  \n\t ").length == 0, "whitespace empty hex");
        byte[] h = Band9Protocol.parseHexStrict("0A 0b fF");
        check(Arrays.equals(h, new byte[]{0x0A, 0x0B, (byte) 0xFF}), "hex strict parse");
        expectThrow(() -> Band9Protocol.parseHexStrict("ABC"), "odd hex length");
        expectThrow(() -> Band9Protocol.parseHexStrict("0G"), "non-hex digit");

        byte[] rawPkt = Band9Protocol.buildRawWearPacket(2, 90, h);
        check(rawPkt.length == 7 && rawPkt[4] == 0x0A, "raw probe concat");
        expectThrow(() -> Band9Protocol.buildRawWearPacket(-1, 0, new byte[0]), "negative type");
        expectThrow(() -> Band9Protocol.buildRawWearPacket(2, 0, new byte[4097]), "oversized extra payload");
    }

    private static void testProtobufTreeDumperBounds() {
        // ASCII string "hi" should NOT be mis-expanded as nested protobuf
        byte[] pkt = Band9Protocol.concat(
                Band9Protocol.pbFieldVarint(1, 20),
                Band9Protocol.pbFieldString(2, "hi"),
                Band9Protocol.pbFieldBytes(3, new byte[0]),
                Band9Protocol.pbFieldBytes(4, new byte[]{(byte) 0xFF, 0x00, (byte) 0xAB})
        );
        String dump = Band9Protocol.dumpProtobufTree(pkt);
        check(dump.contains("2: \"hi\""), "printable string stays quoted: " + dump);
        check(dump.contains("3: \"\" (0 B)"), "empty bytes label: " + dump);
        check(dump.contains("4: bytes[3] = ff00ab"), "binary hex preview: " + dump);

        // Deep nesting stops cleanly without throwing
        byte[] nested = Band9Protocol.pbFieldVarint(1, 7);
        for (int i = 0; i < 12; i++) {
            nested = Band9Protocol.pbFieldBytes(1, nested);
        }
        String deepDump = Band9Protocol.dumpProtobufTree(nested);
        check(deepDump.contains("bytes["), "max depth falls back to hex preview");

        // Garbage bytes never throw
        String garbage = Band9Protocol.dumpProtobufTree(new byte[]{0x0F, (byte) 0xFF, (byte) 0x80});
        check(garbage.contains("<malformed"), "garbage handled gracefully");

        // > 256 fields triggers <truncated>
        ByteArrayOutputStream many = new ByteArrayOutputStream();
        for (int i = 1; i <= 300; i++) {
            byte[] f = Band9Protocol.pbFieldVarint(i, i);
            many.write(f, 0, f.length);
        }
        String manyDump = Band9Protocol.dumpProtobufTree(many.toByteArray());
        check(manyDump.contains("<truncated>") && manyDump.length() <= Band9Protocol.TREE_MAX_OUTPUT_CHARS + 32,
                "field/char bound enforced");
    }

    private static void testBatteryStatsSerializationAndRingBuffer() {
        List<BatterySnapshot> list = new ArrayList<>();
        long base = 1_700_000_000L;
        for (int i = 0; i < 140; i++) {
            AppendResult ar = BatteryStats.appendSnapshot(list, new BatterySnapshot(base + i * 1800L, 100 - (i % 50), 2, base - 3600L));
            list = ar.snapshots;
        }
        check(list.size() == BatteryStats.MAX_SNAPSHOTS, "ring buffer capped at 120");
        String ser = BatteryStats.serialize(list);
        check(ser.startsWith("v1\n"), "v1 header required");
        List<BatterySnapshot> deser = BatteryStats.deserialize(ser + "bad,line\n1,150,2,0\n");
        check(deser.size() == BatteryStats.MAX_SNAPSHOTS, "deserialize ignores malformed/invalid rows");
        check(BatteryStats.deserialize("v99\n100,50,2,0\n").isEmpty(), "unknown version -> empty");
    }

    private static void testBatteryStatsDeduplicationAndOrder() {
        long t0 = 1_700_000_000L;
        List<BatterySnapshot> list = new ArrayList<>();
        AppendResult r1 = BatteryStats.appendSnapshot(list, new BatterySnapshot(t0, 80, 2, t0 - 1000L));
        check(r1.changed && r1.snapshots.size() == 1, "first snapshot appended");

        // Same cap/status/lastChargeTs within 900s -> deduped
        AppendResult r2 = BatteryStats.appendSnapshot(r1.snapshots, new BatterySnapshot(t0 + 600L, 80, 2, t0 - 1000L));
        check(!r2.changed && r2.snapshots.size() == 1, "duplicate within 15m skipped");

        // Out-of-order past timestamp -> rejected
        AppendResult rPast = BatteryStats.appendSnapshot(r2.snapshots, new BatterySnapshot(t0 - 10L, 79, 2, t0 - 1000L));
        check(!rPast.changed && rPast.snapshots.size() == 1, "past timestamp rejected");

        // Exact 900s window boundary -> appended
        AppendResult r3 = BatteryStats.appendSnapshot(r2.snapshots, new BatterySnapshot(t0 + 900L, 80, 2, t0 - 1000L));
        check(r3.changed && r3.snapshots.size() == 2, "at 900s appended");
    }

    private static void testBatteryStatsDischargeSegmentationAndGuards() {
        long t0 = 1_700_000_000L;
        // Cycle 1: 90% -> 80% over 1 day (valid estimate: 10%/day, 10 days)
        // Interrupted by CHARGING snapshot
        // Cycle 2: 99% -> 98% over 1 hour (< 2h guard -> falls back to Cycle 1!)
        List<BatterySnapshot> mixed = Arrays.asList(
                new BatterySnapshot(t0, 90, 2, t0 - 7200L),
                new BatterySnapshot(t0 + 86400L, 80, 2, t0 - 7200L),
                new BatterySnapshot(t0 + 90000L, 85, 1, t0 + 90000L), // CHARGING
                new BatterySnapshot(t0 + 93600L, 99, 2, t0 + 90000L),
                new BatterySnapshot(t0 + 97200L, 98, 2, t0 + 90000L)
        );
        DrainSummary sum = BatteryStats.computeDrainSummary(mixed);
        check(sum.hasEstimate && Math.abs(sum.drainPctPerDay - 10.0) < 0.01 && Math.abs(sum.estimatedFullDays - 10.0) < 0.01,
                "Expected 10%/day, 10d from Cycle 1");

        // Unobserved recharge (+3% jump > +2% tolerance) splits cycle; +2% rebound does not
        List<BatterySnapshot> rebound = Arrays.asList(
                new BatterySnapshot(t0, 80, 2, 0L),
                new BatterySnapshot(t0 + 3600L, 82, 2, 0L), // +2% tolerated
                new BatterySnapshot(t0 + 10800L, 76, 2, 0L)
        );
        check(BatteryStats.segmentDischargeCycles(rebound).size() == 1, "+2% rebound stays in same cycle");

        List<BatterySnapshot> jump = Arrays.asList(
                new BatterySnapshot(t0, 80, 2, 0L),
                new BatterySnapshot(t0 + 3600L, 83, 2, 0L), // +3% breaks cycle
                new BatterySnapshot(t0 + 10800L, 76, 2, 0L)
        );
        check(BatteryStats.segmentDischargeCycles(jump).size() == 2, "+3% jump splits cycle");

        // Zero drop over >= 2h with lastChargeTs == 0 -> insufficientDrop = true, never NaN/Infinity displayed as estimate
        List<BatterySnapshot> flat = Arrays.asList(
                new BatterySnapshot(t0, 75, 2, 0L),
                new BatterySnapshot(t0 + 10800L, 75, 2, 0L)
        );
        DrainSummary flatSum = BatteryStats.computeDrainSummary(flat);
        check(!flatSum.hasEstimate && flatSum.insufficientDrop && Double.isNaN(flatSum.estimatedFullDays),
                "zero drop must set insufficientDrop without Infinity");

        // Zero drop over >= 2h WITH valid lastChargeTs -> 1-connect fromLastCharge fallback triggers
        List<BatterySnapshot> flatWithLastCharge = Arrays.asList(
                new BatterySnapshot(t0, 75, 2, t0 - 86400L),
                new BatterySnapshot(t0 + 10800L, 75, 2, t0 - 86400L)
        );
        DrainSummary fallbackSum = BatteryStats.computeDrainSummary(flatWithLastCharge);
        check(fallbackSum.hasEstimate && fallbackSum.fromLastCharge && fallbackSum.startCapacity == 100 && fallbackSum.endCapacity == 75,
                "valid lastChargeTs should trigger fromLastCharge fallback");
    }

    private static void testMiFitness360RedactedMacLogParser() throws Exception {
        String jsonLine = "2027-01-01 00:26:47.018|3.60.0i|I|XiaomiFit|{\"device\":{\"detail\":{\"authKey\":null,\"beaconKey\":\"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\",\"encryptKey\":\"0123456789abcdef0123456789abcdef\",\"token\":\"0123456789abcdef0123456789abcdef\"},\"mac\":\"71:06\",\"model\":\"miwear.watch.n66gl\",\"name\":\"Xiaomi Smart Band 9\"}}";
        List<DeviceCredential> creds = Band9Protocol.parseMiFitnessLogBytes(jsonLine.getBytes(StandardCharsets.UTF_8));
        check(creds.size() == 1, "Expected 1 suffix credential from 3.60.0i redacted MAC log");
        DeviceCredential c = creds.get(0);
        check(Band9Protocol.isSuffixMac(c.mac) && "SUFFIX:71:06".equals(c.mac), "Expected SUFFIX:71:06, got " + c.mac);
        check("XX:XX:XX:XX:71:06".equals(Band9Protocol.redactMac(c.mac)), "Redacted suffix MAC");
        check(c.keys.size() == 1 && "0123456789abcdef0123456789abcdef".equals(Band9Protocol.bytesToHex(c.keys.get(0))), "Expected encryptKey");

        DeviceCredential resolved = Band9Protocol.resolveSuffixCredential(c, Arrays.asList("11:22:33:44:55:66", "AA:BB:CC:DD:71:06"));
        check("AA:BB:CC:DD:71:06".equals(resolved.mac) && !Band9Protocol.isSuffixMac(resolved.mac), "Expected suffix resolved to bonded MAC");
    }

    private static void testRpkSha256AndClipboardMatcher() throws Exception {
        ByteArrayOutputStream zBuf = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(zBuf)) {
            zos.putNextEntry(new ZipEntry("manifest.json"));
            zos.write("{\"package\":\"com.example.hash\",\"versionName\":\"1.0.0\",\"versionCode\":1}".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        RpkInfo info = Band9Protocol.loadRpkBytes(zBuf.toByteArray());
        check(info.sha256Hex != null && info.sha256Hex.length() == 64, "sha256Hex must be 64 chars");
        check(info.sha256Hex.equals(info.sha256Hex.toLowerCase(java.util.Locale.US)), "sha256Hex must be lowercase");

        String upper = info.sha256Hex.toUpperCase(java.util.Locale.US);
        check(Band9Protocol.compareSha256Text(info.sha256Hex, info.sha256Hex) == Sha256MatchStatus.MATCH, "exact match");
        check(Band9Protocol.compareSha256Text(info.sha256Hex, "  sha256: " + upper + "\n") == Sha256MatchStatus.MATCH, "prefix + uppercase match");
        check(Band9Protocol.compareSha256Text(info.sha256Hex, "file.rpk " + info.sha256Hex + " ok") == Sha256MatchStatus.MATCH, "embedded token match");

        String other = "0000000000000000000000000000000000000000000000000000000000000000";
        check(Band9Protocol.compareSha256Text(info.sha256Hex, other) == Sha256MatchStatus.MISMATCH, "mismatch");
        check(Band9Protocol.compareSha256Text(info.sha256Hex, "not a hash at all") == Sha256MatchStatus.NO_HASH, "no hash text");
        check(Band9Protocol.compareSha256Text(info.sha256Hex, "") == Sha256MatchStatus.NO_HASH, "empty clipboard");
        check(Band9Protocol.compareSha256Text("bad", info.sha256Hex) == Sha256MatchStatus.NO_HASH, "bad expected");
    }

    private static void testMiFitnessBatteryHistoryParser() throws Exception {
        TimeZone utc = TimeZone.getTimeZone("UTC");
        String logText = ""
                // Phone battery noise line must be ignored
                + "2026-12-20 10:00:00.000 INFO PhoneBattery level=99, charging=false\n"
                // 3.33.6i BatteryInfo with typo chargeStatue= and 13-digit ms timestamp
                + "2026-12-20 12:00:00.123 INFO Device-Sync BatteryInfo(battery=88, chargeStatue=2, time=1797681600000)\n"
                // 3.60.0i JSON batteryInfo full charge timestamp (2026-12-21 00:00:00 UTC = 1797811200)
                + "2026-12-21 00:00:00.000 INFO {\"batteryInfo\":{\"isChargeFull\":true,\"chargeInfo\":{\"state\":3,\"timestamp\":1797811200}}}\n"
                // 3.60.0i SyncEngine line AFTER full charge (should get causal backfill!)
                + "2026-12-22 00:00:00.500 INFO SyncEngine sync battery done, battery=90\n"
                // Future full-charge timestamp (must NOT backfill earlier snapshot!)
                + "2026-12-23 00:00:00.000 INFO {\"batteryInfo\":{\"isChargeFull\":true,\"chargeInfo\":{\"state\":3,\"timestamp\":1797984000}}}\n"
                // Invalid capacity 150 ignored
                + "2026-12-22 02:00:00.000 INFO SyncEngine sync battery done, battery=150\n";

        ByteArrayOutputStream gzBuf = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(gzBuf)) {
            gz.write(logText.getBytes(StandardCharsets.UTF_8));
        }
        ByteArrayOutputStream zipBuf = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(zipBuf)) {
            zos.putNextEntry(new ZipEntry("XiaomiFit.device.log.gz"));
            zos.write(gzBuf.toByteArray());
            zos.closeEntry();
        }
        List<BatterySnapshot> snaps = Band9Protocol.parseMiFitnessBatteryHistory(zipBuf.toByteArray(), utc);
        check(snaps.size() == 2, "Expected 2 wearable snapshots (phone/invalid ignored), got " + snaps.size());
        check(snaps.get(0).capacity == 88 && snaps.get(0).chargeStatus == 2 && snaps.get(0).lastChargeTs == 1797681600L,
                "3.33.6i BatteryInfo ms->sec normalization failed");
        check(snaps.get(1).capacity == 90 && snaps.get(1).lastChargeTs == 1797811200L,
                "3.60.0i causal full-charge backfill failed: " + snaps.get(1).lastChargeTs);
    }

    private static void testBatteryStatsMergeAndLastChargeFallback() {
        long t0 = 1_700_000_000L;
        List<BatterySnapshot> bare = Arrays.asList(
                new BatterySnapshot(t0, 80, Band9Protocol.CHARGE_UNKNOWN, 0L)
        );
        List<BatterySnapshot> rich = Arrays.asList(
                new BatterySnapshot(t0, 80, Band9Protocol.CHARGE_NOT_CHARGING, t0 - 86400L)
        );
        List<BatterySnapshot> merged = BatteryStats.mergeSnapshots(bare, rich);
        check(merged.size() == 1, "Same-second merge should dedup to 1");
        check(merged.get(0).chargeStatus == Band9Protocol.CHARGE_NOT_CHARGING && merged.get(0).lastChargeTs == t0 - 86400L,
                "Richer record must win tie-break");

        // 1-connect fallback: 80% after 2 days (172800s) -> 10%/day, 10 days
        DrainSummary fb = BatteryStats.computeDrainSummary(Arrays.asList(
                new BatterySnapshot(t0, 80, Band9Protocol.CHARGE_NOT_CHARGING, t0 - 172800L)
        ));
        check(fb.hasEstimate && fb.fromLastCharge && fb.sampleCount == 1
                && Math.abs(fb.drainPctPerDay - 10.0) < 0.01
                && Math.abs(fb.estimatedFullDays - 10.0) < 0.01,
                "1-connect fallback math mismatch");

        // Excluded when CHARGING
        DrainSummary chg = BatteryStats.computeDrainSummary(Arrays.asList(
                new BatterySnapshot(t0, 80, Band9Protocol.CHARGE_CHARGING, t0 - 172800L)
        ));
        check(!chg.hasEstimate, "CHARGING must not trigger fromLastCharge fallback");

        // Excluded when capacity == 100
        DrainSummary fullCap = BatteryStats.computeDrainSummary(Arrays.asList(
                new BatterySnapshot(t0, 100, Band9Protocol.CHARGE_NOT_CHARGING, t0 - 172800L)
        ));
        check(!fullCap.hasEstimate, "capacity=100 must not trigger fallback");

        // Excluded when span < 7200s or > 60d
        DrainSummary tooShort = BatteryStats.computeDrainSummary(Arrays.asList(
                new BatterySnapshot(t0, 95, Band9Protocol.CHARGE_NOT_CHARGING, t0 - 3600L)
        ));
        check(!tooShort.hasEstimate, "span < 2h must not trigger fallback");
        DrainSummary tooOld = BatteryStats.computeDrainSummary(Arrays.asList(
                new BatterySnapshot(t0, 50, Band9Protocol.CHARGE_NOT_CHARGING, t0 - (61L * 86400L))
        ));
        check(!tooOld.hasEstimate, "span > 60d must not trigger fallback");
    }

    private static void testRpkIconExtractionAndSafety() throws Exception {
        byte[] fakePng = new byte[] {
                (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A,
                0x00, 0x00, 0x00, 0x0D, 'I', 'H', 'D', 'R'
        };
        ByteArrayOutputStream rpkWithIcon = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(rpkWithIcon)) {
            zos.putNextEntry(new ZipEntry("manifest.json"));
            zos.write("{\"package\":\"com.test.iconapp\",\"versionName\":\"1.0.0\",\"versionCode\":2,\"icon\":\"/common/logo.png\"}"
                    .getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            zos.putNextEntry(new ZipEntry("common/logo.png"));
            zos.write(fakePng);
            zos.closeEntry();
        }
        RpkInfo info = Band9Protocol.loadRpkBytes(rpkWithIcon.toByteArray());
        check("common/logo.png".equals(info.iconPath), "Expected extracted iconPath common/logo.png, got " + info.iconPath);
        check(info.iconBytes != null && Arrays.equals(info.iconBytes, fakePng), "Expected exact PNG bytes extracted");

        // Unsafe traversal path & non-image payload must be safely ignored
        ByteArrayOutputStream rpkUnsafe = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(rpkUnsafe)) {
            zos.putNextEntry(new ZipEntry("manifest.json"));
            zos.write("{\"package\":\"com.test.unsafe\",\"versionName\":\"1.0.0\",\"versionCode\":1,\"icon\":\"../../etc/passwd\"}"
                    .getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            zos.putNextEntry(new ZipEntry("icon.png"));
            zos.write("<svg onload=alert(1)></svg>".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        RpkInfo unsafeInfo = Band9Protocol.loadRpkBytes(rpkUnsafe.toByteArray());
        check(unsafeInfo.iconBytes == null && unsafeInfo.iconPath == null, "Non-raster SVG and traversal icon path must be rejected");
    }
}
