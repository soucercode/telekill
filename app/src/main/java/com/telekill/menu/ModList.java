package com.telekill.menu;

/**
 * Danh sách 36 mods của menu. Thứ tự và key phải khớp với engine C (cpp/mods.c + offsets.cfg).
 * 5 chức năng chính (Freeze, Ghost, Teleport, Freeze V2, TeleKill V2) được engine xử lý riêng;
 * các mod còn lại chạy qua bảng action trong offsets.cfg (act.<key>.*).
 */
public final class ModList {

    public static final class Mod {
        public final String key;
        public final String name;
        public final String desc;
        public final String cat;
        public final boolean premium;

        Mod(String key, String name, String desc, String cat, boolean premium) {
            this.key = key;
            this.name = name;
            this.desc = desc;
            this.cat = cat;
            this.premium = premium;
        }
    }

    public static final String[] TABS = {"ALL", "COMBAT", "MOVE", "VISUAL", "EXTRA", "NET"};

    public static final Mod[] MODS = {
            new Mod("freeze", "Freeze", "Đóng băng kẻ địch", "COMBAT", true),
            new Mod("ghost", "Ghost", "Ẩn thân khỏi kẻ địch", "MOVE", true),
            new Mod("teleport", "Teleport", "Dịch chuyển tức thời", "MOVE", true),
            new Mod("freeze_v2", "Freeze V2", "Đóng băng bản nâng cấp (khoá vị trí)", "COMBAT", true),
            new Mod("telekill_v2", "TeleKill V2", "Dịch chuyển nhanh + hạ gục mục tiêu gần nhất", "COMBAT", true),

            new Mod("speed_hack", "Speed Hack", "Tăng tốc độ di chuyển", "MOVE", false),
            new Mod("fly", "Fly", "Bay lên theo từng tick", "MOVE", true),
            new Mod("high_jump", "High Jump", "Nhảy cao", "MOVE", false),
            new Mod("no_clip", "No Clip", "Đi xuyên vật thể", "MOVE", true),
            new Mod("fast_land", "Fast Land", "Tiếp đất nhanh", "MOVE", false),

            new Mod("infinite_ammo", "Infinite Ammo", "Vô hạn đạn", "COMBAT", false),
            new Mod("no_reload", "No Reload", "Không cần nạp đạn", "COMBAT", false),
            new Mod("rapid_fire", "Rapid Fire", "Bắn siêu nhanh", "COMBAT", true),
            new Mod("no_recoil", "No Recoil", "Không giật súng", "COMBAT", false),
            new Mod("no_spread", "No Spread", "Không tản đạn", "COMBAT", false),
            new Mod("magic_bullet", "Magic Bullet", "Đạn xuyên & tự trúng", "COMBAT", true),
            new Mod("auto_headshot", "Auto Headshot", "Tự ngắm đầu", "COMBAT", true),
            new Mod("one_shot", "One Shot Kill", "Một phát hạ gục", "COMBAT", true),
            new Mod("enemy_weak", "Enemy Low HP", "Kẻ địch máu thấp", "COMBAT", false),
            new Mod("instant_heal", "Instant Heal", "Hồi máu tức thời", "COMBAT", false),
            new Mod("auto_revive", "Auto Revive", "Tự hồi sinh", "COMBAT", true),
            new Mod("fast_medkit", "Fast Medkit", "Dùng medkit nhanh", "EXTRA", false),
            new Mod("gloo_long", "Gloo Wall Long", "Tường băng dài", "EXTRA", false),
            new Mod("infinite_grenade", "Infinite Grenade", "Vô hạn lựu đạn", "COMBAT", false),

            new Mod("fov_unlock", "FOV Unlock", "Mở góc nhìn rộng", "VISUAL", false),
            new Mod("wallhack", "Wallhack", "Xuyên tường thấy địch", "VISUAL", true),
            new Mod("enemy_radar", "Enemy Radar", "Đếm / định vị kẻ địch", "VISUAL", false),
            new Mod("black_sky", "Black Sky", "Trời tối", "VISUAL", false),
            new Mod("white_sky", "White Sky", "Trời sáng", "VISUAL", false),
            new Mod("fast_switch", "Fast Switch", "Đổi súng nhanh", "COMBAT", false),
            new Mod("aim_lock", "Freeze Aim", "Khóa hướng ngắm", "COMBAT", false),
            new Mod("silent_aim", "Silent Aim", "Ngắm im lặng", "COMBAT", true),
            new Mod("high_damage", "High Damage", "Sát thương cao", "COMBAT", true),

            new Mod("speed_loot", "Speed Loot", "Nhặt đồ nhanh", "MOVE", false),
            new Mod("network_boost", "Network Boost", "Tối ưu kết nối / tick gameplay", "NET", true),
            new Mod("premium_unlock", "Premium Unlock", "Mở khóa tính năng Premium", "EXTRA", true),
    };

    private ModList() {
    }
}
