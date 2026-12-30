package com.telekill.menu;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

/**
 * Menu nổi 3 mods vẽ hoàn toàn bằng Canvas (không phụ thuộc layout/resource).
 * - Kéo thanh tiêu đề để di chuyển cửa sổ
 * - Chạm vào dòng để bật/tắt mod
 */
public final class MenuView extends View {

    public interface Listener {
        void onToggle(ModList.Mod mod, boolean enabled);

        void onDragBy(float dx, float dy);
    }

    private static final int MODE_NONE = 0;
    private static final int MODE_DRAG = 1;
    private static final int MODE_ROW = 2;

    private static final int C_BG = 0xF20A0F1B;
    private static final int C_HEADER_1 = 0xFF111C33;
    private static final int C_HEADER_2 = 0xFF0A0F1B;
    private static final int C_ROW = 0xFF111827;
    private static final int C_ROW_ON = 0xFF0E2A34;
    private static final int C_CYAN = 0xFF00E5FF;
    private static final int C_GOLD = 0xFFFFC857;
    private static final int C_TEXT = 0xFFE5E7EB;
    private static final int C_SUB = 0xFF8695AC;
    private static final int C_OFF = 0xFF2B3648;
    private static final int C_BORDER = 0x3300E5FF;

    private final Listener listener;
    private final float density;
    private final boolean[] states = new boolean[ModList.MODS.length];

    private final Paint pBg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pHeader = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pSub = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pRow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pSwitchOff = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pSwitchOn = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pKnob = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pFooter = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF r = new RectF();
    private LinearGradient headerGrad;

    private int mode = MODE_NONE;
    private float lastX, lastY;
    private ModList.Mod pendingMod = null;
    private String statusText = "engine: chưa chạy";
    private String statusColor = "gray";

    private float headerH, rowH, footerH, listTop, listBottom;

    public MenuView(Context ctx, Listener listener) {
        super(ctx);
        this.listener = listener;
        this.density = ctx.getResources().getDisplayMetrics().density;
        headerH = dp(66);
        rowH = dp(58);
        footerH = dp(30);
        pBg.setColor(C_BG);
        pRow.setColor(C_ROW);
        pSwitchOff.setColor(C_OFF);
        pSwitchOn.setColor(C_CYAN);
        pKnob.setColor(Color.WHITE);
        pStroke.setStyle(Paint.Style.STROKE);
        pStroke.setStrokeWidth(dp(1));
        pStroke.setColor(C_BORDER);
        pFooter.setColor(0xCC070B14);
        setLayerType(LAYER_TYPE_SOFTWARE, null);
    }

    private float dp(float v) {
        return v * density;
    }

    public void setState(String key, boolean on) {
        for (int i = 0; i < ModList.MODS.length; i++) {
            if (ModList.MODS[i].key.equals(key)) {
                states[i] = on;
                break;
            }
        }
        invalidate();
    }

    public void setStatus(String text, boolean attached) {
        this.statusText = text;
        this.statusColor = attached ? "ok" : "err";
        invalidate();
    }

    public int activeCount() {
        int c = 0;
        for (boolean b : states) if (b) c++;
        return c;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        headerGrad = new LinearGradient(0, 0, w, headerH, C_HEADER_1, C_HEADER_2, Shader.TileMode.CLAMP);
        pHeader.setShader(headerGrad);
        listTop = headerH + dp(4);
        listBottom = h - footerH;
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth();
        int h = getHeight();

        r.set(0, 0, w, h);
        c.drawRoundRect(r, dp(16), dp(16), pBg);
        c.save();
        Path clip = new Path();
        clip.addRoundRect(r, dp(16), dp(16), Path.Direction.CW);
        c.clipPath(clip);

        // header
        r.set(0, 0, w, headerH);
        c.drawRect(r, pHeader);
        pText.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        pText.setTextSize(dp(17));
        pText.setColor(C_TEXT);
        c.drawText("TELEKILL", dp(14), dp(26), pText);
        float tw = pText.measureText("TELEKILL");
        pText.setColor(C_CYAN);
        pText.setTextSize(dp(13));
        c.drawText(" · FF VN", dp(14) + tw, dp(26), pText);

        pSub.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        pSub.setTextSize(dp(10.5f));
        pSub.setColor(C_GOLD);
        c.drawText("3 MODS — Fake Lag • TeleKill • Freeze", dp(14), dp(44), pSub);

        pSub.setTypeface(Typeface.DEFAULT);
        pSub.setTextSize(dp(9));
        pSub.setColor(C_SUB);
        c.drawText(String.format(java.util.Locale.US, "active: %d/3  •  kéo tiêu đề để di chuyển",
                activeCount()), dp(14), dp(58), pSub);

        // list
        c.save();
        c.clipRect(0, listTop, w, listBottom);
        pText.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        for (int i = 0; i < ModList.MODS.length; i++) {
            float top = listTop + i * rowH;
            if (top + rowH < listTop || top > listBottom) continue;
            ModList.Mod m = ModList.MODS[i];
            boolean on = states[i];
            r.set(dp(10), top + dp(3), w - dp(10), top + rowH - dp(3));
            pRow.setColor(on ? C_ROW_ON : C_ROW);
            c.drawRoundRect(r, dp(10), dp(10), pRow);
            if (on) {
                pStroke.setColor(0x6600E5FF);
                c.drawRoundRect(r, dp(10), dp(10), pStroke);
                pStroke.setColor(C_BORDER);
            }

            pText.setTextSize(dp(13.5f));
            pText.setColor(C_TEXT);
            float nameX = dp(20);
            c.drawText(m.name, nameX, top + dp(23), pText);

            pSub.setTextSize(dp(10f));
            pSub.setColor(C_SUB);
            pSub.setTypeface(Typeface.DEFAULT);
            c.drawText(m.desc, nameX, top + dp(41), pSub);

            // switch
            float sw = dp(42), sh = dp(22);
            float sx = w - dp(20) - sw;
            float sy = top + (rowH - sh) / 2f;
            r.set(sx, sy, sx + sw, sy + sh);
            c.drawRoundRect(r, sh / 2f, sh / 2f, on ? pSwitchOn : pSwitchOff);
            float kx = on ? (sx + sw - sh / 2f) : (sx + sh / 2f);
            c.drawCircle(kx, sy + sh / 2f, sh / 2f - dp(2.5f), pKnob);
        }
        c.restore();

        // footer status
        r.set(0, h - footerH, w, h);
        c.drawRect(r, pFooter);
        pSub.setTextSize(dp(9.5f));
        pSub.setColor("ok".equals(statusColor) ? C_CYAN : C_SUB);
        c.drawText(statusText, dp(12), h - dp(10), pSub);

        c.restore();
        r.set(0, 0, w, h);
        c.drawRoundRect(r, dp(16), dp(16), pStroke);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX();
        float y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lastX = x;
                lastY = y;
                pendingMod = null;
                if (y < headerH) {
                    mode = MODE_DRAG;
                } else if (y >= listTop && y < listBottom) {
                    mode = MODE_ROW;
                    int idx = (int) ((y - listTop) / rowH);
                    if (idx >= 0 && idx < ModList.MODS.length) pendingMod = ModList.MODS[idx];
                } else {
                    mode = MODE_NONE;
                }
                return true;
            case MotionEvent.ACTION_MOVE:
                if (mode == MODE_DRAG) {
                    float dx = x - lastX;
                    float dy = y - lastY;
                    lastX = x;
                    lastY = y;
                    listener.onDragBy(dx, dy);
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (mode == MODE_ROW && pendingMod != null && e.getActionMasked() == MotionEvent.ACTION_UP) {
                    for (int i = 0; i < ModList.MODS.length; i++) {
                        if (ModList.MODS[i] == pendingMod) {
                            states[i] = !states[i];
                            listener.onToggle(pendingMod, states[i]);
                            invalidate();
                            break;
                        }
                    }
                }
                mode = MODE_NONE;
                pendingMod = null;
                return true;
        }
        return true;
    }
}
