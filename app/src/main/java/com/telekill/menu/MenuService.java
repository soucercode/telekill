package com.telekill.menu;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;

/**
 * Foreground service:
 *  - Bong bóng logo nổi: chạm = hiện/ẩn menu + mở Free Fire VN; giữ = mở game; kéo = di chuyển.
 *  - Thanh 3 icon nút nổi (LAG / TK / FRZ): chạm 1 lần = bật/tắt ngay mod đó (không cần mở menu);
 *    kéo = di chuyển cả thanh; icon sáng xanh = đang bật.
 *  - Panel menu 3 mods: kéo thanh tiêu đề để di chuyển, ẩn/hiện bằng bong bóng logo.
 */
public final class MenuService extends Service {

    private static final String CHANNEL_ID = "telekill_menu";
    private static final int NOTIF_ID = 7301;

    private static final String[] QUICK_LABELS = {"LAG", "TK", "FRZ"};

    private WindowManager wm;
    private MenuView view;
    private WindowManager.LayoutParams lp;
    private ImageView bubble;
    private WindowManager.LayoutParams lpBubble;
    private LinearLayout quickBar;
    private WindowManager.LayoutParams lpQuick;
    private final TextView[] quickViews = new TextView[ModList.MODS.length];
    private final boolean[] quickState = new boolean[ModList.MODS.length];
    private StateStore store;
    private boolean menuVisible = false;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Runnable statusTick = new Runnable() {
        @Override
        public void run() {
            refreshStatus();
            refreshQuick();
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
        int h = Math.min((int) (dm.heightPixels * 0.68f), dp(292));

        view = new MenuView(this, new MenuView.Listener() {
            @Override
            public void onToggle(ModList.Mod mod, boolean enabled) {
                store.setBool(mod.key, enabled);
                refreshQuick();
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
        for (int i = 0; i < ModList.MODS.length; i++) {
            view.setState(ModList.MODS[i].key, store.getBool(ModList.MODS[i].key));
        }

        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        lp = new WindowManager.LayoutParams(w, h, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = dp(8);
        lp.y = dp(110);
        // Panel được thêm vào WindowManager khi bấm bong bóng (tránh cửa sổ vô hình chặn cảm ứng hộp thoại hệ thống)
        menuVisible = false;

        addBubble(type);
        addQuickBar(type);
        refreshQuick();
        handler.post(statusTick);
    }

    private void addBubble(int type) {
        bubble = new ImageView(this);
        bubble.setImageResource(R.mipmap.ic_launcher_round);
        bubble.setScaleType(ImageView.ScaleType.CENTER_CROP);
        bubble.setAlpha(0.96f);
        bubble.setContentDescription("Telekill menu");
        int size = dp(54);
        lpBubble = new WindowManager.LayoutParams(size, size, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        lpBubble.gravity = Gravity.TOP | Gravity.START;
        lpBubble.x = dp(8);
        lpBubble.y = dp(70);

        final int slop = ViewConfiguration.get(this).getScaledTouchSlop();
        bubble.setOnTouchListener(new View.OnTouchListener() {
            float downRawX, downRawY;
            int startX, startY;
            boolean moved;
            boolean longFired;

            final Runnable longPress = new Runnable() {
                @Override
                public void run() {
                    if (!moved) {
                        longFired = true;
                        launchGame();
                    }
                }
            };

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downRawX = e.getRawX();
                        downRawY = e.getRawY();
                        startX = lpBubble.x;
                        startY = lpBubble.y;
                        moved = false;
                        longFired = false;
                        handler.postDelayed(longPress, 550);
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = e.getRawX() - downRawX;
                        float dy = e.getRawY() - downRawY;
                        if (!moved && (Math.abs(dx) > slop || Math.abs(dy) > slop)) {
                            moved = true;
                            handler.removeCallbacks(longPress);
                        }
                        if (moved) {
                            lpBubble.x = startX + (int) dx;
                            lpBubble.y = startY + (int) dy;
                            try {
                                wm.updateViewLayout(bubble, lpBubble);
                            } catch (Exception ignored) {
                            }
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        handler.removeCallbacks(longPress);
                        if (!moved && !longFired) {
                            onBubbleTap();
                        }
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        handler.removeCallbacks(longPress);
                        return true;
                }
                return true;
            }
        });

        try {
            wm.addView(bubble, lpBubble);
        } catch (Exception ignored) {
        }
    }

    /** Thanh 3 icon nút nổi: chạm = bật/tắt mod ngay, kéo = di chuyển. */
    private void addQuickBar(int type) {
        quickBar = new LinearLayout(this);
        quickBar.setOrientation(LinearLayout.VERTICAL);
        final int slop = ViewConfiguration.get(this).getScaledTouchSlop();
        for (int i = 0; i < ModList.MODS.length; i++) {
            final int idx = i;
            TextView tv = new TextView(this);
            tv.setText(QUICK_LABELS[i]);
            tv.setTextSize(10f);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
            tv.setGravity(Gravity.CENTER);
            tv.setIncludeFontPadding(false);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(48), dp(48));
            if (i > 0) plp.topMargin = dp(6);
            tv.setLayoutParams(plp);
            tv.setContentDescription(ModList.MODS[i].name);
            tv.setOnTouchListener(new View.OnTouchListener() {
                float downRawX, downRawY;
                int startX, startY;
                boolean moved;

                @Override
                public boolean onTouch(View v, MotionEvent e) {
                    switch (e.getActionMasked()) {
                        case MotionEvent.ACTION_DOWN:
                            downRawX = e.getRawX();
                            downRawY = e.getRawY();
                            startX = lpQuick.x;
                            startY = lpQuick.y;
                            moved = false;
                            return true;
                        case MotionEvent.ACTION_MOVE:
                            float dx = e.getRawX() - downRawX;
                            float dy = e.getRawY() - downRawY;
                            if (!moved && (Math.abs(dx) > slop || Math.abs(dy) > slop)) {
                                moved = true;
                            }
                            if (moved) {
                                lpQuick.x = startX + (int) dx;
                                lpQuick.y = startY + (int) dy;
                                try {
                                    wm.updateViewLayout(quickBar, lpQuick);
                                } catch (Exception ignored) {
                                }
                            }
                            return true;
                        case MotionEvent.ACTION_UP:
                            if (!moved) toggleQuick(idx);
                            return true;
                        case MotionEvent.ACTION_CANCEL:
                            return true;
                    }
                    return true;
                }
            });
            quickViews[i] = tv;
            quickBar.addView(tv);
        }

        lpQuick = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        lpQuick.gravity = Gravity.TOP | Gravity.START;
        DisplayMetrics dm = getResources().getDisplayMetrics();
        lpQuick.x = dm.widthPixels - dp(64);
        lpQuick.y = dp(200);
        try {
            wm.addView(quickBar, lpQuick);
        } catch (Exception ignored) {
        }
    }

    private void toggleQuick(int idx) {
        if (idx < 0 || idx >= ModList.MODS.length) return;
        ModList.Mod m = ModList.MODS[idx];
        boolean on = !store.getBool(m.key);
        store.setBool(m.key, on);
        if (view != null) view.setState(m.key, on);
        paintQuick(idx, on);
        Toast.makeText(this, m.name + (on ? ": BẬT" : ": TẮT"), Toast.LENGTH_SHORT).show();
    }

    private void paintQuick(int idx, boolean on) {
        TextView tv = quickViews[idx];
        if (tv == null) return;
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(on ? 0xFF00E5FF : 0xE60A0F1B);
        g.setStroke(dp(2), on ? 0xFFFFFFFF : 0xFF00E5FF);
        tv.setBackground(g);
        tv.setTextColor(on ? 0xFF04121A : 0xFF00E5FF);
        quickState[idx] = on;
    }

    private void refreshQuick() {
        if (store == null) return;
        for (int i = 0; i < ModList.MODS.length; i++) {
            boolean on = store.getBool(ModList.MODS[i].key);
            if (on != quickState[i] || quickViews[i].getBackground() == null) {
                paintQuick(i, on);
            }
        }
    }

    /** Chạm bong bóng: đang hiện menu -> ẩn; đang ẩn -> hiện menu + mở Free Fire VN. */
    private void onBubbleTap() {
        if (menuVisible) {
            hideMenu();
        } else {
            showMenu();
            launchGame();
        }
    }

    private void showMenu() {
        if (view != null && !menuVisible) {
            try {
                wm.addView(view, lp);
                menuVisible = true;
            } catch (Exception ignored) {
            }
        }
    }

    private void hideMenu() {
        if (view != null && menuVisible) {
            try {
                wm.removeView(view);
            } catch (Exception ignored) {
            }
            menuVisible = false;
        }
    }

    /** Mở Free Fire VN (com.garena.ffvn). Bấm bong bóng logo khi menu ẩn hoặc giữ bong bóng. */
    private void launchGame() {
        try {
            Intent li = getPackageManager().getLaunchIntentForPackage(RootShell.TARGET_PKG);
            if (li != null) {
                li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                startActivity(li);
            } else {
                Toast.makeText(this, "Chưa cài Free Fire VN (" + RootShell.TARGET_PKG + ")", Toast.LENGTH_SHORT).show();
            }
        } catch (Exception e) {
            Toast.makeText(this, "Không mở được game: " + e, Toast.LENGTH_SHORT).show();
        }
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
                .setContentText("3 nút nổi LAG / TK / FRZ đang chạy • chạm để bật/tắt")
                .setSmallIcon(R.mipmap.ic_launcher)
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
            if (menuVisible) {
                try {
                    wm.removeView(view);
                } catch (Exception ignored) {
                }
            }
            view = null;
        }
        if (bubble != null) {
            try {
                wm.removeView(bubble);
            } catch (Exception ignored) {
            }
            bubble = null;
        }
        if (quickBar != null) {
            try {
                wm.removeView(quickBar);
            } catch (Exception ignored) {
            }
            quickBar = null;
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
