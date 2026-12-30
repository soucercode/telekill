package com.telekill.menu;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Ghi file state.cfg trong filesDir của app. RootDaemon (chạy bằng app_process dưới quyền root)
 * sẽ đọc cùng file này mỗi tick để biết mod nào đang bật.
 */
public final class StateStore {

    public static final String STATE_FILE = "state.cfg";
    public static final String OFFSETS_FILE = "offsets.cfg";

    private final File file;
    private final LinkedHashMap<String, String> values = new LinkedHashMap<>();

    public StateStore(Context ctx) {
        this.file = new File(ctx.getFilesDir(), STATE_FILE);
        for (ModList.Mod m : ModList.MODS) {
            values.put(m.key, "0");
        }
        values.put("tele_x", "0");
        values.put("tele_y", "0");
        values.put("tele_z", "0");
        values.put("tele_near", "0");
        flush();
        ensureOffsets(ctx);
    }

    public synchronized boolean getBool(String key) {
        return "1".equals(values.get(key));
    }

    public synchronized float getFloat(String key) {
        try {
            return Float.parseFloat(values.get(key));
        } catch (Exception e) {
            return 0f;
        }
    }

    public synchronized void setBool(String key, boolean on) {
        values.put(key, on ? "1" : "0");
        flush();
    }

    public synchronized void set(String key, String value) {
        values.put(key, value == null ? "" : value);
        flush();
    }

    public File file() {
        return file;
    }

    private void flush() {
        StringBuilder sb = new StringBuilder();
        sb.append("# telekill state - sinh boi app, RootDaemon doc moi tick\n");
        for (Map.Entry<String, String> e : values.entrySet()) {
            sb.append(e.getKey()).append('=').append(e.getValue()).append('\n');
        }
        File tmp = new File(file.getParentFile(), STATE_FILE + ".tmp");
        try (OutputStreamWriter w = new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8)) {
            w.write(sb.toString());
        } catch (Exception ignored) {
        }
        //noinspection ResultOfMethodCallIgnored
        tmp.renameTo(file);
        try {
            // root daemon (uid 0) doc duoc; cac app khac khong doc duoc vi filesDir la 0700
            //noinspection ResultOfMethodCallIgnored
            file.setReadable(true, false);
        } catch (Exception ignored) {
        }
    }

    /** Copy offsets.cfg mau tu assets ra filesDir neu chua co. */
    public static File ensureOffsets(Context ctx) {
        File out = new File(ctx.getFilesDir(), OFFSETS_FILE);
        if (out.exists() && out.length() > 0) {
            return out;
        }
        try (InputStream in = ctx.getAssets().open("offsets.cfg");
             FileOutputStream fos = new FileOutputStream(out)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                fos.write(buf, 0, n);
            }
        } catch (Exception ignored) {
        }
        return out;
    }
}
