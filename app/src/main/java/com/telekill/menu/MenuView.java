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

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Menu nổi 36 mods vẽ hoàn toàn bằng Canvas (không phụ thuộc layout/resource).
 * - Kéo thanh tiêu đề để di chuyển cửa sổ
 * - Tab danh mục: ALL / COMBAT / MOVE / VISUAL / EXTRA / NET
 * - Chạm vào dòng để bật/tắt mod
 */
public final class MenuView extends View {

    public interface Listener {
        void onToggle(ModList.Mod mod, boolean enabled);

        void onDragBy(float dx, float dy);
    }

    private static final int MODE_NONE = 0;
    private static final int MODE_DRAG = 1;
    private static final int MODE_TAB = 2;
    private static final int MODE_ROW = 3;
    private static final int MODE_SCROLL = 4;

    private static final int C_BG = 0xF20A0F1B;
    private static final int C_HEADER_1 = 0xFF111C33;
    private static final int C_HEADER_2 = 0xFF0A0F1B;
    private static final int C_ROW = 0xFF111827;
    private static final int C_ROW_ON = 0xFF0E2A34;
    private static final int C_CYAN = 0xFF00E5FF;
    private static final int C_PINK = 0xFFFF2D6F;
    private static final int C_GOLD = 0xFFFFC857;
    private static final int C_TEXT = 0xFFE5E7EB;
    private static final int C_SUB = 0xFF8695AC;
    private static final int C_OFF = 0xFF2B3648;
    private static final int C_BORDER = 0x3300E5FF;

    private final Listener listener;
    private final float density;
    private final List<ModList.Mod> shown = new ArrayList<>();
    private final boolean[] states = new boolean[ModList.MODS.length];

    private final Paint pBg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pHeader = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pSub = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pAccent = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pRow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pSwitchOff = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pSwitchOn = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pKnob = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pBadge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pTabOn = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pFooter = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF r = new RectF();
    private LinearGradient headerGrad;

    private int tab = 0;
    private float scrollY = 0f;
    private float maxScroll = 0f;
    private int mode = MODE_NONE;
    private float lastX, lastY, downY;
    private int pendingTab = 0;
    private ModList.Mod pendingMod = null;
    private String statusText = "engine: chưa chạy";
    private String statusColor = "gray";

    private float headerH, tabH, rowH, footerH, listTop, listBottom, tabW;

    public MenuView(Context ctx, Listener listener) {
        super(ctx);
        this.listener = listener;
        this.density = ctx.getResources().getDisplayMetrics().density;
        headerH = dp(66);
        tabH = dp(34);
        rowH = dp(58);
        footerH = dp(30);
        pBg.setColor(C_BG);
        pRow.setColor(C_ROW);
        pSwitchOff.setColor(C_OFF);
        pSwitchOn.setColor(C_CYAN);
        pKnob.setColor(Color.WHITE);
        pBadge.setColor(C_PINK);
        pTabOn.setColor(C_CYAN);
        pAccent.setColor(C_CYAN);
        pFooter.setColor(0xCC070B14);
        pStroke.setStyle(Paint.Style.STROKE);
        pStroke.setStrokeWidth(dp(1));
        pStroke.setColor(C_BORDER);
        setLayerType(LAYER_TYPE_SOFTWARE, null);
        rebuild();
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

    private int indexOf(ModList.Mod m) {
        for (int i = 0; i < ModList.MODS.length; i++) {
            if (ModList.MODS[i] == m) return i;
        }
        return -1;
    }

    private void rebuild() {
        shown.clear();
        String cat = ModList.TABS[tab];
        for (ModList.Mod m : ModList.MODS) {
            if (tab == 0 || m.cat.equals(cat)) shown.add(m);
        }
        scrollY = 0f;
        maxScroll = 0f;
        recalcMax();
    }

    private void recalcMax() {
        if (listBottom > listTop) {
            maxScroll = Math.max(0f, shown.size() * rowH - (listBottom - listTop));
            if (scrollY > maxScroll) scrollY = maxScroll;
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        headerGrad = new LinearGradient(0, 0, w, headerH, C_HEADER_1, C_HEADER_2, Shader.TileMode.CLAMP);
        pHeader.setShader(headerGrad);
        tabW = w / (float) ModList.TABS.length;
        listTop = headerH + tabH + dp(4);
        listBottom = h - footerH;
        recalcMax();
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
        c.drawText("36 MODS — Premium • Network Boost", dp(14), dp(44), pSub);

        pSub.setTypeface(Typeface.DEFAULT);
        pSub.setTextSize(dp(9));
        pSub.setColor(C_SUB);
        c.drawText(String.format(Locale.US, "active: %d/36  •  kéo tiêu đề để di chuyển", activeCount()), dp(14), dp(58), pSub);

        // tabs
        pText.setTextSize(dp(10f));
        pText.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        for (int i = 0; i < ModList.TABS.length; i++) {
            float left = i * tabW;
            r.set(left + dp(4), headerH + dp(5), left + tabW - dp(4), headerH + tabH - dp(3));
            if (i == tab) {
                c.drawRoundRect(r, dp(8), dp(8), pTabOn);
                pText.setColor(0xFF04121A);
            } else {
                pText.setColor(C_SUB);
            }
            String t = ModList.TABS[i];
            float tx = r.centerX() - pText.measureText(t) / 2f;
            float ty = r.centerY() + pText.getTextSize() / 3f;
            c.drawText(t, tx, ty, pText);
        }

        // list
        c.save();
        c.clipRect(0, listTop, w, listBottom);
        pText.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        for (int i = 0; i < shown.size(); i++) {
            float top = listTop + i * rowH - scrollY;
            if (top + rowH < listTop || top > listBottom) continue;
            ModList.Mod m = shown.get(i);
            boolean on = states[indexOf(m)];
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
            float nameY = top + dp(23);
            c.drawText(m.name, nameX, nameY, pText);
            float nameW = pText.measureText(m.name);

            if (m.premium) {
                pBadge.setColor(m.cat.equals("NET") ? C_GOLD : C_PINK);
                r.set(nameX + nameW + dp(6), top + dp(11), nameX + nameW + dp(36), top + dp(23));
                c.drawRoundRect(r, dp(5), dp(5), pBadge);
                Paint pt = new Paint(Paint.ANTI_ALIAS_FLAG);
                pt.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
                pt.setTextSize(dp(7.5f));
                pt.setColor(0xFF12060B);
                float pw = pt.measureText("PRO");
                c.drawText("PRO", r.centerX() - pw / 2f, r.centerY() + dp(2.6f), pt);
            }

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
                downY = y;
                pendingMod = null;
                if (y < headerH) {
                    mode = MODE_DRAG;
                } else if (y < listTop) {
                    mode = MODE_TAB;
                    pendingTab = Math.max(0, Math.min(ModList.TABS.length - 1, (int) (x / tabW)));
                } else if (y < listBottom) {
                    mode = MODE_ROW;
                    int idx = (int) ((y - listTop + scrollY) / rowH);
                    if (idx >= 0 && idx < shown.size()) pendingMod = shown.get(idx);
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
                } else if (mode == MODE_ROW) {
                    if (Math.abs(y - downY) > dp(9)) {
                        mode = MODE_SCROLL;
                        pendingMod = null;
                    }
                } else if (mode == MODE_SCROLL) {
                    float dy = y - lastY;
                    lastY = y;
                    scrollY -= dy;
                    if (scrollY < 0) scrollY = 0;
                    if (scrollY > maxScroll) scrollY = maxScroll;
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (mode == MODE_TAB) {
                    tab = pendingTab;
                    rebuild();
                    invalidate();
                } else if (mode == MODE_ROW && pendingMod != null && e.getActionMasked() == MotionEvent.ACTION_UP) {
                    int idx = indexOf(pendingMod);
                    if (idx >= 0) {
                        states[idx] = !states[idx];
                        listener.onToggle(pendingMod, states[idx]);
                        invalidate();
                    }
                }
                mode = MODE_NONE;
                pendingMod = null;
                return true;
        }
        return true;
    }
}
