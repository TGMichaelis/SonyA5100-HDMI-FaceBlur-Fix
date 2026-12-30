package com.a5100.nofacesmooth;

import android.content.Context;
import android.content.res.AssetManager;
import android.util.Log;

import java.io.BufferedReader;
import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;

/**
 * Extracts a5100_nofacesmooth.ko + autorun.sh from APK assets into private filesDir
 * and reads live module/autostart/log status.
 */
public final class ModDeployer {
    private static final String TAG = "A5100HdmiFix";

    public static final String FLASH_DIR = "/data/local/mods";
    public static final String EXPECTED_KERNEL = "3.0.27_nl-rt106";
    private static final String SYSFS_MOD_DIR = "/sys/module/a5100_nofacesmooth";
    private static final String ASSET_PREFIX = "mods/";
    private static final String VERSION_FILE = "version.txt";

    private static final String[] PAYLOAD_FILES = new String[] {
        "a5100_nofacesmooth.ko",
        "autorun.sh"
    };

    private ModDeployer() {}

    public static File getAppModsDir(Context ctx) {
        File dir = ctx.getFilesDir();
        if (dir == null) {
            dir = new File("/data/data/com.a5100.nofacesmooth/files");
        }
        return dir;
    }

    public static synchronized String ensureDeployed(Context ctx, boolean force) {
        AssetManager assets = ctx.getAssets();
        String bundledVer = readAssetText(assets, ASSET_PREFIX + VERSION_FILE);
        if (bundledVer == null || bundledVer.length() == 0) {
            return "Missing bundled mods/version.txt";
        }

        File dir = getAppModsDir(ctx);
        if (!force && isUpToDate(dir, bundledVer)) {
            return null;
        }

        if (!dir.exists() && !dir.mkdirs()) {
            return "Failed to create " + dir.getPath();
        }

        for (int i = 0; i < PAYLOAD_FILES.length; i++) {
            String name = PAYLOAD_FILES[i];
            String err = copyAssetAtomically(assets, ASSET_PREFIX + name, new File(dir, name));
            if (err != null) {
                return err;
            }
        }

        String verErr = copyAssetAtomically(
                assets, ASSET_PREFIX + VERSION_FILE, new File(dir, VERSION_FILE));
        if (verErr != null) {
            return verErr;
        }

        Log.i(TAG, "Deployed payloads (" + bundledVer + ") to " + dir.getPath());
        return null;
    }

    private static boolean isUpToDate(File dir, String bundledVer) {
        if (!dir.isDirectory()) {
            return false;
        }
        String installedVer = readTrimmedFile(new File(dir, VERSION_FILE).getPath());
        if (installedVer == null || !installedVer.equals(bundledVer)) {
            return false;
        }
        for (int i = 0; i < PAYLOAD_FILES.length; i++) {
            File f = new File(dir, PAYLOAD_FILES[i]);
            if (!f.isFile() || f.length() <= 0L) {
                return false;
            }
        }
        return true;
    }

    private static String copyAssetAtomically(AssetManager assets, String assetPath, File dst) {
        File tmp = new File(dst.getParentFile(), dst.getName() + ".tmp");
        InputStream in = null;
        FileOutputStream out = null;
        try {
            in = assets.open(assetPath);
            out = new FileOutputStream(tmp);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) >= 0) {
                if (n > 0) {
                    out.write(buf, 0, n);
                }
            }
            out.flush();
            try {
                out.getFD().sync();
            } catch (IOException ignored) {
            }
            closeQuietly(out);
            out = null;
            closeQuietly(in);
            in = null;

            if (dst.exists() && !dst.delete()) {
                return "Cannot replace " + dst.getPath();
            }
            if (!tmp.renameTo(dst)) {
                return "Cannot rename " + tmp.getName();
            }
            return null;
        } catch (IOException e) {
            Log.e(TAG, "Deploy error for " + assetPath, e);
            if (tmp.exists()) {
                tmp.delete();
            }
            return "Failed to extract " + dst.getName() + ": " + e.getMessage();
        } finally {
            closeQuietly(out);
            closeQuietly(in);
        }
    }

    private static String readAssetText(AssetManager assets, String assetPath) {
        InputStream in = null;
        BufferedReader br = null;
        try {
            in = assets.open(assetPath);
            br = new BufferedReader(new InputStreamReader(in, "UTF-8"));
            String line = br.readLine();
            return line != null ? line.trim() : null;
        } catch (IOException e) {
            Log.e(TAG, "Cannot read asset " + assetPath, e);
            return null;
        } finally {
            closeQuietly(br);
            closeQuietly(in);
        }
    }

    public static String getKernelRelease() {
        String rel = readTrimmedFile("/proc/sys/kernel/osrelease");
        return rel != null ? rel : "unknown";
    }

    public static boolean isExpectedKernel() {
        return EXPECTED_KERNEL.equals(getKernelRelease());
    }

    public static boolean isPatchLoaded() {
        return new File(SYSFS_MOD_DIR).isDirectory();
    }

    public static String getInstalledVersion(Context ctx) {
        String s = readTrimmedFile(new File(getAppModsDir(ctx), VERSION_FILE).getPath());
        return (s != null && s.length() > 0) ? s : "not deployed";
    }

    public static boolean isAutoStartDisabled(Context ctx) {
        return new File(getAppModsDir(ctx), "disabled").exists()
                || new File(FLASH_DIR, "a5100_hdmi_disabled").exists();
    }

    public static boolean setAutoStartDisabled(Context ctx, boolean disable) {
        File dir = getAppModsDir(ctx);
        if (!dir.exists()) {
            dir.mkdirs();
        }
        File flag = new File(dir, "disabled");
        boolean ok;
        if (disable) {
            FileOutputStream out = null;
            try {
                out = new FileOutputStream(flag);
                out.write("1\n".getBytes("UTF-8"));
                out.flush();
                ok = true;
            } catch (IOException e) {
                Log.e(TAG, "Cannot write disabled flag", e);
                ok = false;
            } finally {
                closeQuietly(out);
            }
        } else {
            ok = !flag.exists() || flag.delete();
        }
        if (NativeShell.isAvailable() && isExpectedKernel()) {
            NativeShell.execAutorun(ctx, disable ? "disable" : "enable");
        }
        return ok;
    }

    public static boolean isBootLoopGuardTripped() {
        return new File(FLASH_DIR, ".a5100_hdmi_pending").exists();
    }

    public static String getBootLogTail(Context ctx, int maxLines) {
        File f = new File(getAppModsDir(ctx), "boot.log");
        if (!f.isFile()) {
            return "(no boot.log yet)";
        }
        FileInputStream in = null;
        BufferedReader br = null;
        try {
            in = new FileInputStream(f);
            br = new BufferedReader(new InputStreamReader(in, "UTF-8"));
            List<String> lines = new ArrayList<String>();
            String line;
            while ((line = br.readLine()) != null) {
                lines.add(line);
            }
            if (lines.size() == 0) {
                return "(boot.log is empty)";
            }
            int start = lines.size() - maxLines;
            if (start < 0) start = 0;
            StringBuilder sb = new StringBuilder();
            for (int i = start; i < lines.size(); i++) {
                if (i > start) sb.append('\n');
                sb.append(lines.get(i));
            }
            return sb.toString();
        } catch (IOException e) {
            return "(cannot read boot.log: " + e.getMessage() + ")";
        } finally {
            closeQuietly(br);
            closeQuietly(in);
        }
    }

    public static String readTrimmedFile(String path) {
        File f = new File(path);
        if (!f.isFile()) {
            return null;
        }
        FileInputStream in = null;
        BufferedReader br = null;
        try {
            in = new FileInputStream(f);
            br = new BufferedReader(new InputStreamReader(in, "UTF-8"));
            String line = br.readLine();
            return line != null ? line.trim() : "";
        } catch (IOException e) {
            return null;
        } finally {
            closeQuietly(br);
            closeQuietly(in);
        }
    }

    private static void closeQuietly(Closeable c) {
        if (c != null) {
            try {
                c.close();
            } catch (IOException ignored) {
            }
        }
    }
}
