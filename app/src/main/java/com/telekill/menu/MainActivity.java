package com.telekill.menu;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

public final class MainActivity extends Activity {

    private TextView tvStatus;
    private TextView tvEngine;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            refresh();
            handler.postDelayed(this, 1500);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        new StateStore(this); // init state.cfg + copy lag.cfg from assets
        setContentView(buildUi());
    }

    private View buildUi() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(0xFF0A0F1B);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(28), dp(20), dp(24));
        sv.addView(root, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.mipmap.ic_launcher);
        LinearLayout.LayoutParams lpLogo = new LinearLayout.LayoutParams(dp(72), dp(72));
        root.addView(logo, lpLogo);

        TextView title = new TextView(this);
        title.setText("TELEKILL · FF VN");
        title.setTextColor(0xFF00E5FF);
        title.setTextSize(24);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("3 MODS — Fake Lag • TeleKill • Freeze\ncom.garena.ffvn (Free Fire VN) • cần root (Magisk)");
        sub.setTextColor(0xFFFFC857);
        sub.setTextSize(12);
        sub.setPadding(0, dp(4), 0, dp(14));
        root.addView(sub);

        tvStatus = new TextView(this);
        tvStatus.setTextColor(0xFFE5E7EB);
        tvStatus.setTextSize(13);
        tvStatus.setLineSpacing(dp(3), 1f);
        root.addView(tvStatus);

        root.addView(btn("1. CẤP QUYỀN HIỂN THỊ TRÊN APP KHÁC", 0xFF1C2A44, v -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
                Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()));
                startActivity(i);
            } else {
                toast("Đã có quyền overlay");
            }
        }));

        root.addView(btn("2. BẬT MENU + ENGINE (ROOT)", 0xFF00B8D4, v -> startAll()));

        root.addView(btn("3. DỪNG ENGINE", 0xFFFF2D6F, v -> new Thread(() -> {
            final String out = RootShell.stopDaemon();
            runOnUiThread(() -> toast("Đã dừng: " + out));
        }).start()));

        root.addView(btn("DỪNG MENU NỔI", 0xFF2B3648, v -> {
            stopService(new Intent(this, MenuService.class));
            toast("Đã tắt menu nổi");
        }));

        root.addView(btn("SỬA lag.cfg (thời gian lag)", 0xFF3B2F63, v -> editLag()));

        tvEngine = new TextView(this);
        tvEngine.setTextColor(0xFF8695AC);
        tvEngine.setTextSize(12);
        tvEngine.setPadding(0, dp(16), 0, dp(8));
        root.addView(tvEngine);

        TextView help = new TextView(this);
        help.setTextColor(0xFF8695AC);
        help.setTextSize(12);
        help.setLineSpacing(dp(3), 1f);
        help.setText("HƯỚNG DẪN NHANH\n"
                + "• Bước 1 → cấp quyền overlay.\n"
                + "• Bước 2 → cấp root (Magisk) cho app; engine chạy nền chờ game com.garena.ffvn.\n"
                + "• Sau khi bật engine, 3 nút nổi LAG / TK / FRZ hiện ngay trên màn hình: chạm 1 lần để bật/tắt, kéo để di chuyển, không cần mở menu.\n"
                + "• Fake Lag (LAG): ping WiFi nhảy ~800-900ms, địch khựng lại để bạn bắn.\n"
                + "• TeleKill (TK): địch thấy bạn đứng im ở chỗ cũ, bạn vẫn chạy bắn bình thường.\n"
                + "• Freeze (FRZ): địch đơ lại trên màn hình bạn để bạn bắn.\n"
                + "• Chỉnh thời gian lag trong lag.cfg (nút SỬA lag.cfg) nếu muốn nặng/nhẹ hơn.");
        root.addView(help);
        return sv;
    }

    private Button btn(String text, int color, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(Color.WHITE);
        b.setTextSize(13);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setAllCaps(false);
        b.setBackgroundColor(color);
        b.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(50));
        lp.topMargin = dp(12);
        b.setLayoutParams(lp);
        b.setOnClickListener(l);
        return b;
    }

    private void startAll() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            toast("Chưa có quyền overlay — bấm bước 1 trước");
            return;
        }
        Intent i = new Intent(this, MenuService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i);
        else startService(i);
        tvEngine.setText("Đang xin root và chạy engine...");
        new Thread(() -> {
            final boolean root = RootShell.isRoot();
            final String out = root ? RootShell.startDaemon(this) : "Không có root (su thất bại)";
            runOnUiThread(() -> {
                tvEngine.setText(root ? ("Đã chạy engine (root).\n" + out) : out);
                refresh();
            });
        }).start();
    }

    private void refresh() {
        boolean overlay = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this);
        File cfg = new File(getFilesDir(), StateStore.LAG_FILE);
        String daemonLog = readSmall(new File(getFilesDir(), "daemon.log"), 1200);
        String status = readSmall(new File(getFilesDir(), "status.txt"), 300);
        tvStatus.setText("Quyền overlay: " + (overlay ? "OK" : "CHƯA CÓ")
                + "\nRoot: kiểm tra khi bấm Bước 2"
                + "\nCấu hình lag: " + cfg.getAbsolutePath()
                + "\n\n[status.txt]\n" + (status.isEmpty() ? "(chưa có)" : status)
                + "\n\n[daemon.log]\n" + (daemonLog.isEmpty() ? "(chưa có)" : daemonLog));
    }

    private void editLag() {
        final File f = StateStore.ensureLag(this);
        EditText et = new EditText(this);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        et.setTypeface(Typeface.MONOSPACE);
        et.setTextSize(11);
        et.setText(readAll(f));
        int pad = dp(10);
        FrameLayout fl = new FrameLayout(this);
        fl.setPadding(pad, pad, pad, pad);
        fl.addView(et);
        new AlertDialog.Builder(this)
                .setTitle("lag.cfg")
                .setView(fl)
                .setPositiveButton("LƯU", (d, w) -> {
                    try (FileOutputStream fo = new FileOutputStream(f)) {
                        fo.write(et.getText().toString().getBytes(StandardCharsets.UTF_8));
                        toast("Đã lưu lag.cfg — engine tự nạp lại");
                    } catch (Exception e) {
                        toast("Lỗi ghi: " + e);
                    }
                })
                .setNegativeButton("HUỶ", null)
                .show();
    }

    private String readAll(File f) {
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[(int) Math.min(f.length(), 1 << 20)];
            int n = in.read(buf);
            return n > 0 ? new String(buf, 0, n, StandardCharsets.UTF_8) : "";
        } catch (Exception e) {
            return "";
        }
    }

    private String readSmall(File f, int max) {
        if (!f.exists()) return "";
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[max];
            int n = in.read(buf);
            return n > 0 ? new String(buf, 0, n, StandardCharsets.UTF_8).trim() : "";
        } catch (Exception e) {
            return "";
        }
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(tick);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(tick);
        super.onPause();
    }
}
