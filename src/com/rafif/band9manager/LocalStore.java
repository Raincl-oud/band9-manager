package com.rafif.band9manager;

import android.content.Context;
import android.content.SharedPreferences;
import com.rafif.band9manager.Band9Protocol.DeviceCredential;
import com.rafif.band9manager.BatteryStats.BatterySnapshot;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Private SharedPreferences persistence for saved Mi Fitness credentials,
 * auth preferences, and the 120-entry battery telemetry ring buffer.
 * Zero backup (android:allowBackup="false").
 */
public final class LocalStore {

    private static final String PREFS_NAME = "band9_manager_store";
    private static final String KEY_CRED_MAC = "cred_mac";
    private static final String KEY_CRED_KEYS = "cred_keys_hex";
    private static final String KEY_CRED_NAME = "cred_name";
    private static final String KEY_CRED_MODEL = "cred_model";
    private static final String KEY_CRED_LAST_TS = "cred_last_ts";
    private static final String KEY_FORCE_IOS = "pref_force_ios_auth";
    private static final String KEY_BATTERY_LOG = "battery_snapshots_v1";

    private final SharedPreferences prefs;
    private final File iconsDir;

    public LocalStore(Context context) {
        Context app = context.getApplicationContext();
        this.prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        this.iconsDir = new File(app.getFilesDir(), "app_icons");
    }

    public void saveCredential(DeviceCredential cred) {
        if (cred == null || cred.mac == null || cred.keys == null || cred.keys.isEmpty()) return;
        StringBuilder keysHex = new StringBuilder();
        for (int i = 0; i < cred.keys.size(); i++) {
            if (i > 0) keysHex.append(',');
            keysHex.append(Band9Protocol.bytesToHex(cred.keys.get(i)));
        }
        prefs.edit()
                .putString(KEY_CRED_MAC, cred.mac)
                .putString(KEY_CRED_KEYS, keysHex.toString())
                .putString(KEY_CRED_NAME, cred.name != null ? cred.name : "")
                .putString(KEY_CRED_MODEL, cred.model != null ? cred.model : "")
                .putString(KEY_CRED_LAST_TS, cred.lastTs != null ? cred.lastTs : "")
                .apply();
    }

    public DeviceCredential loadCredential() {
        String mac = prefs.getString(KEY_CRED_MAC, null);
        String keysCsv = prefs.getString(KEY_CRED_KEYS, null);
        if (mac == null || mac.isEmpty() || keysCsv == null || keysCsv.isEmpty()) return null;
        List<byte[]> keys = new ArrayList<>();
        for (String part : keysCsv.split(",")) {
            String trimmed = part.trim();
            if (trimmed.length() == 32) {
                try {
                    keys.add(Band9Protocol.parseHexStrict(trimmed));
                } catch (IllegalArgumentException ignored) {
                    // Skip corrupted key entry
                }
            }
        }
        if (keys.isEmpty()) return null;
        return new DeviceCredential(
                mac,
                keys,
                prefs.getString(KEY_CRED_NAME, ""),
                prefs.getString(KEY_CRED_MODEL, ""),
                prefs.getString(KEY_CRED_LAST_TS, "")
        );
    }

    public void clearCredential() {
        prefs.edit()
                .remove(KEY_CRED_MAC)
                .remove(KEY_CRED_KEYS)
                .remove(KEY_CRED_NAME)
                .remove(KEY_CRED_MODEL)
                .remove(KEY_CRED_LAST_TS)
                .apply();
    }

    public boolean isForceIosAuth() {
        return prefs.getBoolean(KEY_FORCE_IOS, false);
    }

    public void setForceIosAuth(boolean enabled) {
        prefs.edit().putBoolean(KEY_FORCE_IOS, enabled).apply();
    }

    public List<BatterySnapshot> loadBatterySnapshots() {
        return BatteryStats.deserialize(prefs.getString(KEY_BATTERY_LOG, null));
    }

    public void saveBatterySnapshots(List<BatterySnapshot> snapshots) {
        prefs.edit().putString(KEY_BATTERY_LOG, BatteryStats.serialize(snapshots)).apply();
    }

    public void clearBatterySnapshots() {
        prefs.edit().remove(KEY_BATTERY_LOG).apply();
    }

    public void saveAppIcon(String packageName, byte[] imageBytes) {
        if (packageName == null || packageName.trim().isEmpty()) return;
        if (!Band9Protocol.isSupportedRasterImage(imageBytes)) return;
        File target = iconFileFor(packageName);
        if (target == null) return;
        if (!iconsDir.exists() && !iconsDir.mkdirs()) return;
        File tmp = new File(iconsDir, target.getName() + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            fos.write(imageBytes);
            fos.getFD().sync();
        } catch (IOException e) {
            tmp.delete();
            return;
        }
        if (!tmp.renameTo(target)) {
            try (FileOutputStream fos = new FileOutputStream(target)) {
                fos.write(imageBytes);
            } catch (IOException ignored) {
                // Best-effort local cache
            }
            tmp.delete();
        }
    }

    public byte[] loadAppIconBytes(String packageName) {
        File target = iconFileFor(packageName);
        if (target == null || !target.isFile() || target.length() <= 0 || target.length() > 256 * 1024) {
            return null;
        }
        try (FileInputStream fis = new FileInputStream(target);
             ByteArrayOutputStream bos = new ByteArrayOutputStream((int) target.length())) {
            byte[] buf = new byte[4096];
            int n;
            int total = 0;
            while ((n = fis.read(buf)) > 0) {
                total += n;
                if (total > 256 * 1024) return null;
                bos.write(buf, 0, n);
            }
            byte[] out = bos.toByteArray();
            return Band9Protocol.isSupportedRasterImage(out) ? out : null;
        } catch (IOException e) {
            return null;
        }
    }

    public void deleteAppIcon(String packageName) {
        File target = iconFileFor(packageName);
        if (target != null && target.exists()) {
            target.delete();
        }
    }

    private File iconFileFor(String packageName) {
        if (packageName == null) return null;
        String key = packageName.trim().toLowerCase(Locale.US);
        if (key.isEmpty()) return null;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(key.getBytes(StandardCharsets.UTF_8));
            return new File(iconsDir, Band9Protocol.bytesToHex(digest) + ".img");
        } catch (NoSuchAlgorithmException e) {
            return null;
        }
    }
}
