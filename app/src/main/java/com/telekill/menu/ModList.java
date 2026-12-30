package com.telekill.menu;

/**
 * 3 mods duy nhất của menu. Key phải khớp với engine C (telekill.c đọc state.cfg)
 * và lag.cfg (fakelag.* / telekill.* / freeze.*).
 */
public final class ModList {

    public static final class Mod {
        public final String key;
        public final String name;
        public final String desc;

        Mod(String key, String name, String desc) {
            this.key = key;
            this.name = name;
            this.desc = desc;
        }
    }

    public static final Mod[] MODS = {
            new Mod("fakelag", "Fake Lag", "Ping WiFi nhảy 800-900ms, địch khựng lại"),
            new Mod("telekill", "TeleKill", "Địch thấy bạn đứng im một chỗ, bạn chạy bắn bình thường"),
            new Mod("freeze", "Freeze", "Đóng băng kẻ địch lại để bạn bắn"),
    };

    private ModList() {
    }
}
