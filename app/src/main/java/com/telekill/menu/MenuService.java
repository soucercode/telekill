package com.telekill.menu;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.WindowManager;

import java.io.File;
import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;

public final class MenuService extends Service {

    private static final String CHANNEL_ID = "telekill_menu";
    private static final int NOTIF_ID = 7301;

    private WindowManager wm;
    private MenuView view;
    private WindowManager.LayoutParams lp;
    private StateStore store;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Runnable statusTick = new Runnable() {
        @Override
        public void run() {
            refreshStatus();
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        store = new StateStore(this);
        startForegroundCompat();
        wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int w = Math.min(dm.widthPixels - dp(12), dp(356));
        int h = Math.min((int) (dm.heightPixels * 0.68f), dp(610));

        view = new MenuView(this, new MenuView.Listener() {
            @Override
            public void onToggle(ModList.Mod mod, boolean enabled) {
                store.setBool(mod.key, enabled);
            }

            @Override
            public void onDragBy(float dx, float dy) {
                lp.x += (int) dx;
                lp.y += (int) dy;
                try {
                    wm.updateViewLayout(view, lp);
                } catch (Exception ignored) {
                }
            }
        });
        for (ModList.Mod m : ModList.MODS) {
            view.setState(m.key, store.getBool(m.key));
        }

        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        lp = new WindowManager.LayoutParams(w, h, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = dp(8);
        lp.y = dp(80);
        try {
            wm.addView(view, lp);
        } catch (Exception ignored) {
        }
        handler.post(statusTick);
    }

    private void startForegroundCompat() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "Telekill Menu",
                    NotificationManager.IMPORTANCE_LOW);
            nm.createNotificationChannel(ch);
        }
        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        b.setContentTitle("Telekill FF VN")
                .setContentText("Menu 36 mods đang chạy")
                .setSmallIcon(android.R.drawable.stat_sys_warning)
                .setOngoing(true);
        startForeground(NOTIF_ID, b.build());
    }

    private void refreshStatus() {
        if (view == null) return;
        File f = new File(getFilesDir(), "status.txt");
        if (!f.exists()) {
            view.setStatus("engine: chưa chạy — mở app, bấm START (root)", false);
            return;
        }
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[512];
            int n = in.read(buf);
            String s = n > 0 ? new String(buf, 0, n, StandardCharsets.UTF_8).trim() : "";
            if (s.isEmpty()) {
                view.setStatus("engine: đang khởi động...", false);
                return;
            }
            boolean attached = s.contains("attached=1");
            if (s.length() > 72) s = s.substring(0, 72) + "…";
            view.setStatus(s, attached);
        } catch (Exception e) {
            view.setStatus("engine: lỗi đọc status", false);
        }
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(statusTick);
        if (view != null) {
            try {
                wm.removeView(view);
            } catch (Exception ignored) {
            }
            view = null;
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
