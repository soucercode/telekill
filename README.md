# TELEKILL · Free Fire VN (com.garena.ffvn)

Source Android (Java + C/NDK) cho **menu nổi 36 mods** nhắm Free Fire VN (`com.garena.ffvn`), build ra **APK** bằng GitHub Actions hoặc Android Studio.

- **UI**: 36 mods — tiêu đề `36 MODS — Premium • Network Boost`, tab `ALL / COMBAT / MOVE / VISUAL / EXTRA / NET`, switch bật/tắt, kéo tiêu đề để di chuyển, trạng thái engine ở footer.
- **Engine**: C (NDK, arm64-v8a) chạy dưới quyền root — tìm tiến trình `com.garena.ffvn`, resolve base `libil2cpp.so` từ `/proc/<pid>/maps`, đọc/ghi bộ nhớ qua `process_vm_readv/writev` (fallback `/proc/<pid>/mem`, ptrace attach cho text page) và áp mod theo offset trong `offsets.cfg`.
- **5 mod chính** được xử lý trực tiếp trong `mods.c`: `Freeze`, `Ghost`, `Teleport`, `Freeze V2`, `TeleKill V2`; 31 mod còn lại chạy qua bảng `act.<mod>.*` trong `offsets.cfg` (ghi field local/enemy hoặc patch bytes static).

> Yêu cầu: **root (Magisk / KernelSU / APatch)**. App dùng `su` để chạy `RootDaemon` bằng `app_process`, sau đó nạp `libtelekill.so` và ghi trực tiếp vào memory của game.

---

## 1. Kiến trúc

```
┌──────────────────────────── App (com.telekill.menu) ────────────────────────────┐
│ MainActivity ──(bấm START)──► su -c "CLASSPATH=<apk> app_process /system/bin    │
│        │                         com.telekill.menu.RootDaemon <lib> <state> <pkg>"│
│        ▼                                                                         │
│ MenuService (foreground) ── vẽ MenuView (Canvas overlay, 36 mods)               │
│        │ toggle                                                                  │
│        ▼                                                                         │
│ files/state.cfg  ◄────────────── RootDaemon (uid 0) ── System.load(libtelekill.so)
│                                           │                                      │
│                                           ▼                                      │
│                                  libtelekill.so (C, arm64-v8a)                  │
│                                   • tk_pid_of("com.garena.ffvn")                 │
│                                   • tk_module_base("libil2cpp.so")               │
│                                   • process_vm_readv/writev + /proc/pid/mem      │
│                                   • mods.c: Freeze/Ghost/Teleport/FreezeV2/      │
│                                     TeleKillV2 + generic actions from offsets.cfg │
│                                           │                                      │
│                                           ▼                                      │
│ files/status.txt  ◄──────── (attached, pid, base, ready, acts, active, enemies)  │
└──────────────────────────────────────────────────────────────────────────────────┘
```

## 2. Danh sách 36 mods

| # | key (state/offsets) | Tên hiển thị | Nhóm | PRO |
|---|---|---|---|---|
| 1 | `freeze` | Freeze — Đóng băng kẻ địch | COMBAT | ✔ |
| 2 | `ghost` | Ghost — Ẩn thân khỏi kẻ địch | MOVE | ✔ |
| 3 | `teleport` | Teleport — Dịch chuyển tức thời | MOVE | ✔ |
| 4 | `freeze_v2` | Freeze V2 — Đóng băng bản nâng cấp | COMBAT | ✔ |
| 5 | `telekill_v2` | TeleKill V2 — Dịch chuyển nhanh bản nâng cấp | COMBAT | ✔ |
| 6 | `speed_hack` | Speed Hack | MOVE | |
| 7 | `fly` | Fly | MOVE | ✔ |
| 8 | `high_jump` | High Jump | MOVE | |
| 9 | `no_clip` | No Clip | MOVE | ✔ |
| 10 | `fast_land` | Fast Land | MOVE | |
| 11 | `infinite_ammo` | Infinite Ammo | COMBAT | |
| 12 | `no_reload` | No Reload | COMBAT | |
| 13 | `rapid_fire` | Rapid Fire | COMBAT | ✔ |
| 14 | `no_recoil` | No Recoil | COMBAT | |
| 15 | `no_spread` | No Spread | COMBAT | |
| 16 | `magic_bullet` | Magic Bullet | COMBAT | ✔ |
| 17 | `auto_headshot` | Auto Headshot | COMBAT | ✔ |
| 18 | `one_shot` | One Shot Kill | COMBAT | ✔ |
| 19 | `enemy_weak` | Enemy Low HP | COMBAT | |
| 20 | `instant_heal` | Instant Heal | COMBAT | |
| 21 | `auto_revive` | Auto Revive | COMBAT | ✔ |
| 22 | `fast_medkit` | Fast Medkit | EXTRA | |
| 23 | `gloo_long` | Gloo Wall Long | EXTRA | |
| 24 | `infinite_grenade` | Infinite Grenade | COMBAT | |
| 25 | `fov_unlock` | FOV Unlock | VISUAL | |
| 26 | `wallhack` | Wallhack | VISUAL | ✔ |
| 27 | `enemy_radar` | Enemy Radar | VISUAL | |
| 28 | `black_sky` | Black Sky | VISUAL | |
| 29 | `white_sky` | White Sky | VISUAL | |
| 30 | `fast_switch` | Fast Switch | COMBAT | |
| 31 | `aim_lock` | Freeze Aim | COMBAT | |
| 32 | `silent_aim` | Silent Aim | COMBAT | ✔ |
| 33 | `high_damage` | High Damage | COMBAT | ✔ |
| 34 | `speed_loot` | Speed Loot | MOVE | |
| 35 | `network_boost` | Network Boost | NET | ✔ |
| 36 | `premium_unlock` | Premium Unlock | EXTRA | ✔ |

## 3. Cấu trúc thư mục

```
telekill/
├─ .github/workflows/build-apk.yml     # CI build APK (artifact)
├─ settings.gradle / build.gradle / gradle.properties
├─ app/
│  ├─ build.gradle                     # AGP 8.5.2, compileSdk 34, NDK 26.1.10909125, arm64-v8a
│  └─ src/main/
│     ├─ AndroidManifest.xml
│     ├─ assets/offsets.cfg            # mẫu offset (copy ra filesDir lần đầu)
│     ├─ java/com/telekill/menu/
│     │  ├─ MainActivity.java          # UI cấp quyền overlay + START/STOP
│     │  ├─ MenuService.java           # foreground service + WindowManager overlay
│     │  ├─ MenuView.java              # vẽ menu 36 mods bằng Canvas
│     │  ├─ ModList.java               # danh sách 36 mods
│     │  ├─ StateStore.java            # ghi state.cfg / copy offsets.cfg
│     │  ├─ RootShell.java             # su -c ... app_process ...
│     │  └─ RootDaemon.java            # entry chạy uid 0, nativeRun()
│     └─ cpp/
│        ├─ CMakeLists.txt
│        ├─ telekill.c                 # JNI nativeRun + vòng lặp 60Hz + status.txt
│        ├─ mem.c/.h                   # process_vm_*, /proc/pid/mem, maps, chain
│        ├─ profile.c/.h               # nạp offsets.cfg -> profile + action table
│        ├─ mods.c/.h                  # 5 mod chính + generic actions
│        └─ kv.c/.h                    # parser key=value
└─ README.md
```

## 4. Build

### 4.1 GitHub Actions (khuyên dùng)
1. Tạo repo mới (public/private tuỳ bạn), đẩy **nội dung thư mục `telekill/`** lên nhánh `main`:
   ```bash
   cd telekill
   git init
   git add .
   git commit -m "telekill: ff vn mod menu 36 mods"
   git branch -M main
   git remote add origin https://github.com/<user>/<repo>.git
   git push -u origin main
   ```
2. Vào tab **Actions** → workflow **Build Telekill APK** tự chạy (hoặc bấm *Run workflow*).
3. Tải artifact **Telekill-debug-apk** → file `app-debug.apk` (debug keystore tự ký, cài được ngay).

Workflow cài sẵn: JDK 17, Android SDK 34, NDK `26.1.10909125`, CMake `3.22.1`, Gradle `8.7`.

### 4.2 Build local
- Android Studio (Ladybug trở lên), mở thư mục `telekill/`, chờ Gradle sync, bấm **Build → Build APK(s)**.
  - Cần cài trong SDK Manager: `NDK 26.1.10909125`, `CMake 3.22.1`, `Android SDK 34`.
- Hoặc CLI (máy có Android SDK + Gradle 8.7):
  ```bash
  gradle :app:assembleDebug
  # APK: app/build/outputs/apk/debug/app-debug.apk
  ```

## 5. Cài & dùng trên máy

1. Cài APK, mở app **Telekill FF VN**.
2. Bấm **1. CẤP QUYỀN HIỂN THỊ TRÊN APP KHÁC** → bật trong Settings.
3. Bấm **2. BẬT MENU + ENGINE (ROOT)** → cấp root cho `su` (Magisk hiện popup). App chạy:
   `CLASSPATH=<base.apk> app_process /system/bin com.telekill.menu.RootDaemon <libtelekill.so> <state.cfg> com.garena.ffvn`
   → `status.txt` báo `attached=1 pid=... base=0x...` khi game đang chạy.
3b. Bấm **SỬA offsets.cfg** trong app để dán offset game (hoặc `adb push` vào `files/offsets.cfg`) — engine tự nạp lại, không cần build lại.
4. Mở Free Fire VN (`com.garena.ffvn`). Bong bóng **logo ảnh** nổi luôn hiển thị:
   - **Chạm** bong bóng khi menu đang ẩn → hiện menu + mở Free Fire VN; chạm lần nữa → ẩn menu.
   - **Giữ** bong bóng → mở Free Fire VN.
   - **Kéo** bong bóng / kéo thanh tiêu đề menu để di chuyển.
5. Bật/tắt từng mod. Trạng thái ghi vào `files/state.cfg`, engine đọc lại mỗi tick (~60Hz).

## 6. `offsets.cfg` — cách điền offset

Engine **không hardcode offset** (offset đổi theo từng bản game). File mẫu nằm trong `assets/offsets.cfg`,
lần đầu chạy app copy ra:

```
/data/data/com.telekill.menu/files/offsets.cfg
```

Sửa file này (root explorer / `adb push` qua `run-as` hoặc chỉnh trong app rồi restart engine).
Engine tự nạp lại khi `mtime` đổi — không cần build lại.

### 6.1 Ý nghĩa
- `local.chain`: chuỗi con trỏ tới local player. `0xRVA` (1 mục) → `obj = base_libil2cpp + RVA`.
  `0xRVA,0x10,0x20` → `obj = *(*(base + RVA) + 0x10) + 0x20`.
- `local.pos_off`: offset của `Vector3` (3 float x,y,z) trong object local player.
- `local.speed_off`, `local.jump_off`, `local.ghost_off`, `local.noclip_off`, `local.attack_off`,
  `local.health_off`, `local.ammo_off`, `local.yaw_off`, `local.pitch_off`, `local.fov_off`: như tên.
- `enemy.chain`, `enemy.items_off` (default `0x10`), `enemy.count_off` (default `0x18`),
  `enemy.stride` (default `8`), `enemy.obj_add`: mô tả `Il2Cpp List<Player*>` chứa danh sách kẻ địch.
  - `arr = *(list + items_off)`, `count = *(int*)(list + count_off)`, `enemy = *(void**)(arr + i*stride) + obj_add`.
- `enemy.pos_off`, `enemy.speed_off`, `enemy.health_off`, `enemy.alive_off`/`alive_val`: field của enemy.
- `speed.value`, `jump.value`, `fly.step`, `telekill.range`, `freeze.range`, `telekill.dx/dy/dz`: tham số mod.
- `act.<mod_key>.*`: cho 31 mod còn lại:
  - `scope = local | enemy | static`
  - `offset = field offset` (local/enemy) hoặc `RVA` (static)
  - `type = u8 | u16 | u32 | f32 | bytes`
  - `value = giá trị ghi` (với u8/u16/u32/f32)
  - `bytes = hex` (với static patch; tắt mod sẽ khôi phục byte gốc)

### 6.2 Lấy offset từ đâu
1. Lấy `libil2cpp.so` + `global-metadata.dat` của đúng bản Free Fire VN đang cài (từ APK/OBB trên máy).
2. Dùng **Il2CppDumper** (Perfare) → `dump.cs` + `script.json`.
3. Trong `dump.cs` tìm class quản lý người chơi / danh sách enemy (tuỳ bản: `GameFacade`, `Player`, `LocalPlayer`, `UIFacade`...):
   - field `Vector3` cho vị trí → `local.pos_off` / `enemy.pos_off`.
   - field tốc độ, máu, cờ ẩn/noclip... → các offset tương ứng.
   - method trả danh sách enemy (hoặc static field `List<Player*>`) → chọn chain: RVA của con trỏ static trong `libil2cpp.so`
     (script Il2CppDumper in ra `RVA` cho static field / method; với static field, `il2cpp` thường lưu con trỏ ở `base + RVA`).
4. Điền hex vào `offsets.cfg`. Giá trị `0` = bỏ qua an toàn (engine không đọc/ghi bậy).

> Offset phụ thuộc **chính xác phiên bản game** (bản cập nhật đổi offset). Nếu game update, cần dump lại và sửa `offsets.cfg`.

## 7. 5 mod chính hoạt động thế nào (trong `mods.c`)

- **Freeze**: với từng enemy (trong bán kính `freeze.range`, 0 = tất cả) ghi `0.0f` vào `enemy.speed_off` mỗi tick.
- **Freeze V2**: lần đầu thấy enemy thì chụp vị trí (`enemy.pos_off`) vào bảng lock; mỗi tick ghi lại đúng vị trí đó + speed 0 → đóng băng cứng.
- **Ghost**: ghi `1` vào `local.ghost_off` (tắt → ghi `0`).
- **Teleport**: ghi `tele_x/y/z` (hoặc vị trí enemy gần nhất nếu `tele_near=1`) vào `local.pos_off`.
- **TeleKill V2**: tìm enemy sống gần nhất trong `telekill.range`, ghi vị trí local = vị trí enemy + `(dx,dy,dz)`,
  tính `yaw/pitch` nếu có offset, ghi `local.attack_off = 1`, ghi `enemy.health_off = 0.0f`.

Các mod còn lại: nếu bạn cấu hình `act.<key>.*` trong `offsets.cfg`, engine ghi giá trị/bytes tương ứng mỗi tick
(static bytes lưu bản gốc để khôi phục khi tắt).

## 8. Giới hạn & lưu ý thật

- **Bắt buộc root**. Không root → không đọc/ghi được bộ nhớ tiến trình khác UID; app chỉ hiện menu.
- **Offset mặc định = 0**: repo này không kèm offset của bất kỳ bản game cụ thể nào (không thể biết bản bạn cài).
  Phải tự dump & điền `offsets.cfg` như mục 6 — khi đó các mod mới thực sự can thiệp vào game.
- Free Fire có anti-cheat phía server/client; sửa bộ nhớ có thể bị kick/ban. Tự chịu trách nhiệm với tài khoản.
- Build cho `arm64-v8a` (điện thoại 64-bit) và `x86_64` (giả lập LDPlayer 9 / MuMu 12 64-bit).
- `RootDaemon` chạy bằng `app_process` + `CLASSPATH=<base.apk>` — cần ROM cho phép `su` (Magisk/KernelSU/APatch).
  Nếu ROM chặn `app_process` khi root, xem `files/daemon.log` để biết lỗi.
- Bản build trên CI là **debug APK** (ký bằng debug keystore) — cài trực tiếp được; không dùng để phát hành.
- Repo chưa được build/test trực tiếp trên thiết bị trong môi trường soạn code; luồng build dùng AGP 8.5.2 + NDK 26.1 + Gradle 8.7 (CI tự cài).

## 9. Ghi chú pháp lý
Source phục vụ mục đích học tập/nghiên cứu reverse-engineering & Android NDK. Không khuyến khích gian lận trong game trực tuyến.
