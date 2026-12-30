package com.telekill.menu;

import android.content.Context;
import android.content.pm.ApplicationInfo;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * Chạy RootDaemon (Java) bằng app_process dưới quyền root (su).
 * RootDaemon nạp libtelekill.so và gọi nativeRun(statePath, package).
 */
public final class RootShell {

    public static final String TARGET_PKG = "com.garena.ffvn"; // Free Fire VN
    public static final String DAEMON_CLASS = "com.telekill.menu.RootDaemon";

    private RootShell() {
    }

    public static String shell(String cmd, int timeoutSec) {
        StringBuilder sb = new StringBuilder();
        try {
            Process p = new ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    sb.append(line).append('\n');
                }
            }
            if (!p.waitFor(timeoutSec, TimeUnit.SECONDS)) {
                p.destroy();
                sb.append("[timeout]");
            }
        } catch (Exception e) {
            sb.append("[err] ").append(e);
        }
        return sb.toString().trim();
    }

    public static boolean isRoot() {
        String out = shell("id", 4);
        return out.contains("uid=0");
    }

    /** Trả về chuỗi log để hiển thị; daemon chạy nền nên hàm trả về ngay. */
    public static String startDaemon(Context ctx) {
        try {
            ApplicationInfo ai = ctx.getApplicationInfo();
            File files = ctx.getFilesDir();
            String lib = new File(ai.nativeLibraryDir, "libtelekill.so").getAbsolutePath();
            String apk = ai.sourceDir;
            String state = new File(files, StateStore.STATE_FILE).getAbsolutePath();
            String log = new File(files, "daemon.log").getAbsolutePath();

            shell("pkill -f " + DAEMON_CLASS, 2);

            String cmd = "CLASSPATH='" + apk + "' app_process /system/bin " + DAEMON_CLASS
                    + " '" + lib + "' '" + state + "' '" + TARGET_PKG + "' > '" + log + "' 2>&1 &";
            return shell(cmd, 4);
        } catch (Exception e) {
            return "[err] " + e;
        }
    }

    public static String stopDaemon() {
        return shell("pkill -f " + DAEMON_CLASS, 3);
    }
}
