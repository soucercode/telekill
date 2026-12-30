# TELEKILL · Free Fire VN (com.garena.ffvn)

Menu nổi Android (Java + C/NDK) với **đúng 3 mods** cho Free Fire VN (`com.garena.ffvn`):

| # | key | Tên | Tác dụng |
|---|---|---|---|
| 1 | `fakelag` | **Fake Lag** | Bóp băng thông UDP của game theo nhịp → ping WiFi nhảy ~800–900ms, địch khựng lại để bạn bắn |
| 2 | `telekill` | **TeleKill** | Giữ gần như liên tục vị trí cũ gửi lên server → địch thấy bạn đứng im một chỗ, bạn vẫn chạy bắn bình thường |
| 3 | `freeze` | **Freeze** | Chặn cả chiều nhận → kẻ địch đứng đơ trên màn hình bạn để bạn bắn |

Toàn bộ 3 mod có **2 engine**:
- **Có root**: engine C chặn UDP qua `iptables` (theo UID game hoặc theo cổng UDP) — chặn được cả TCP/UDP, mọi lúc.
- **Không root**: engine **VPN cục bộ** (`LagVpnService`, dùng `VpnService` của Android, không cần server ngoài, không cần root). VPN chỉ bắt lưu lượng của đúng app `com.garena.ffvn`, rồi relay UDP + TCP qua socket được `protect()` và áp đúng lịch lag của từng mod. Máy có root vẫn có thể chọn tay nút **BẬT CHẾ ĐỘ VPN** nếu muốn.

> Root là tuỳ chọn: có root → iptables; không root → tự chuyển sang VPN và hỏi quyền VPN (bấm OK).

---

## 1. Nguyên lý hoạt động

```
┌──────────────────────────── App (com.telekill.menu) ────────────────────────────┐
│ MainActivity ──(bấm START)──► su -c "CLASSPATH=<apk> app_process /system/bin    │
│        │                         com.telekill.menu.RootDaemon <lib> <state> <pkg>"│
│        ▼                                                                         │
│ MenuService (foreground) ── vẽ MenuView (Canvas overlay, 3 mods) + bong bóng logo│
│        │ toggle                                                                  │
│        ▼                                                                         │
│ files/state.cfg  ◄────────────── RootDaemon (uid 0) ── System.load(libtelekill.so)
│ files/lag.cfg    ◄──────────────┐         │                                      │
│                                           ▼                                      │
│                                  libtelekill.so (C, arm64-v8a / x86_64)          │
│                                   • tk_pid_of("com.garena.ffvn")                 │
│                                   • tk_uid_of(pid) + tk_game_udp_ports(pid)      │
│                                   • lag.c: iptables chain TK_OUT / TK_IN        │
│                                     - OUTPUT: -m owner --uid-owner <uid> -p udp │
│                                       -j TK_OUT                                   │
│                                     - INPUT : -p udp --dport <cổng game> -j TK_IN│
│                                   • theo chu kỳ drop_ms/pass_ms của từng mod:    │
│                                     chèn "-j DROP" vào TK_OUT/TK_IN rồi xoá ra   │
│                                           │                                      │
│                                           ▼                                      │
│ files/status.txt  ◄──────── (attached, pid, uid, on, out, in, ports, mods, note)│
└──────────────────────────────────────────────────────────────────────────────────┘
```

- **Fake Lag**: chỉ drop chiều **OUT** theo nhịp (mặc định 700ms drop / 350ms pass) → gói tin game bị giữ lại rồi xả một loạt, ping hiển thị nhảy ~800–900ms, địch bị khựng.
- **TeleKill**: drop chiều **OUT** gần như liên tục (mặc định 900ms drop / 100ms pass) → server/địch chỉ nhận vị trí cũ của bạn (chỗ bạn đứng lúc bật), trong khi client bạn vẫn chạy bình thường; cửa sổ pass 100ms để đạn/đồng bộ thoát ra.
- **Freeze**: drop cả **OUT + IN** (mặc định 800ms drop / 200ms pass) → client bạn ngừng nhận cập nhật vị trí địch nên địch đứng đơ trên màn hình để bạn bắn.

`TK_OUT` / `TK_IN` được bật/tắt bằng cách chèn hoặc xoá rule `-j DROP` bên trong chain — chỉ fork `iptables` khi trạng thái đổi, không fork mỗi tick. Khi tắt hết mod hoặc dừng engine, toàn bộ chain + rule được gỡ sạch.

---

## 2. Cấu trúc thư mục

```
telekill/
├─ .github/workflows/build-apk.yml     # CI build APK (artifact)
├─ settings.gradle / build.gradle / gradle.properties
├─ app/
│  ├─ build.gradle                     # AGP 8.5.2, compileSdk 34, NDK 26.1.10909125
│  └─ src/main/
│     ├─ AndroidManifest.xml
│     ├─ assets/lag.cfg                # thời gian lag từng mod (copy ra filesDir lần đầu)
│     ├─ java/com/telekill/menu/
│     │  ├─ MainActivity.java          # cấp quyền overlay + START/STOP + sửa lag.cfg
│     │  ├─ MenuService.java           # foreground service + overlay + bong bóng logo
│     │  ├─ MenuView.java              # vẽ menu 3 mods bằng Canvas
│     │  ├─ ModList.java               # danh sách 3 mods
│     │  ├─ StateStore.java            # ghi state.cfg / copy lag.cfg
│     │  ├─ RootShell.java             # su -c ... app_process ...
│     │  └─ RootDaemon.java            # entry chạy uid 0, nativeRun()
│     └─ cpp/
│        ├─ CMakeLists.txt
│        ├─ telekill.c                 # JNI nativeRun + vòng lặp 60Hz + tính pha lag + status.txt
│        ├─ lag.c/.h                   # engine iptables (chain TK_OUT/TK_IN, drop/pass)
│        ├─ proc.c/.h                  # tìm pid, uid, cổng UDP của game
│        └─ kv.c/.h                    # parser key=value
└─ README.md
```

## 3. Build

### 3.1 GitHub Actions (khuyên dùng)
1. Đẩy nội dung thư mục `telekill/` lên repo, nhánh `main`.
2. Vào tab **Actions** → workflow **Build Telekill APK** tự chạy (hoặc bấm *Run workflow*).
3. Tải artifact **Telekill-debug-apk** → file `app-debug.apk`.

Workflow cài sẵn: JDK 17, Android SDK 34, NDK `26.1.10909125`, CMake `3.22.1`, Gradle `8.7`.

### 3.2 Build local
- Android Studio (Ladybug trở lên), mở thư mục `telekill/`, chờ Gradle sync, bấm **Build → Build APK(s)**.
  - Cần cài trong SDK Manager: `NDK 26.1.10909125`, `CMake 3.22.1`, `Android SDK 34`.
- Hoặc CLI (máy có Android SDK + Gradle 8.7):
  ```bash
  gradle :app:assembleDebug
  # APK: app/build/outputs/apk/debug/app-debug.apk
  ```

## 4. Cài & dùng trên máy

1. Cài APK, mở app **Telekill FF VN**.
2. Bấm **1. CẤP QUYỀN HIỂN THỊ TRÊN APP KHÁC** → bật trong Settings.
3. Bấm **2. BẬT MENU + ENGINE (ROOT / TỰ ĐỘNG)**:
   - Máy **có root** → cấp root cho `su` (Magisk hiện popup) → chạy engine iptables.
   - Máy **không root** → tự chuyển sang chế độ VPN, hiện hộp thoại xin quyền VPN → bấm **OK**. (Hoặc bấm thẳng nút **BẬT CHẾ ĐỘ VPN (KHÔNG CẦN ROOT)**.)
4. Mở Free Fire VN (`com.garena.ffvn`). Trên màn hình luôn có:
   - **3 nút nổi `LAG` / `TK` / `FRZ`** (mép phải): **chạm 1 lần = bật/tắt ngay mod đó** (không cần mở menu), nút sáng xanh = đang bật; **kéo** để di chuyển cả thanh.
   - **Bong bóng logo**: **Chạm** → hiện/ẩn panel menu + mở Free Fire VN; **Giữ** → mở Free Fire VN; **Kéo** → di chuyển.
   - Trong panel: kéo thanh tiêu đề để di chuyển, chạm dòng để bật/tắt.
5. Vào trận, bật/tắt **Fake Lag / TeleKill / Freeze** bằng 3 nút nổi. Trạng thái ghi vào `files/state.cfg`, engine đọc lại mỗi tick.
6. Footer menu + `files/status.txt` báo trạng thái, ví dụ:
   `attached=1 pid=12345 uid=10321 on=1 out=1 in=0 ports=3 | fakelag=1 telekill=0 freeze=0 | ok`
   Nếu lỗi, `daemon.log` (hiện trong app) ghi rõ lý do: `[telekill] rules FAILED: ...`.

## 5. `lag.cfg` — chỉnh độ lag

File mẫu nằm trong `assets/lag.cfg`, lần đầu chạy app copy ra:

```
/data/data/com.telekill.menu/files/lag.cfg
```

Sửa trực tiếp trong app (nút **SỬA lag.cfg**) hoặc `adb push`; engine tự nạp lại khi `mtime` đổi — không cần build lại.

| key | mặc định | ý nghĩa |
|---|---|---|
| `fakelag.drop_ms` | 700 | thời gian chặn UDP mỗi chu kỳ (ping càng cao) |
| `fakelag.pass_ms` | 350 | thời gian mở cho gói tin đi |
| `telekill.drop_ms` | 900 | thời gian giữ vị trí cũ gửi lên server |
| `telekill.pass_ms` | 100 | cửa sổ để đạn/đồng bộ thoát ra |
| `freeze.drop_ms` | 800 | thời gian chặn cả 2 chiều (địch đơ) |
| `freeze.pass_ms` | 200 | cửa sổ đồng bộ |

Giới hạn an toàn: mỗi giá trị bị kẹp trong khoảng 10–6000ms.

## 6. Chế độ không root (VPN) — giới hạn thật

- VPN cục bộ bắt toàn bộ IPv4 của app game trong lúc bật engine (UDP gameplay/DNS + TCP lobby). Khi ở trong trận, bạn có thể bật/tắt LAG/TK/FRZ bằng 3 nút nổi.
- Luôn **bật engine VPN trước khi mở game** (để phiên UDP của game được tạo xuyên qua relay và giữ nguyên source port); sau đó vào trận bật/tắt LAG/TK/FRZ bằng 3 nút nổi. Bật VPN giữa lúc đang trong trận có thể làm đứt phiên UDP hiện tại.
- Relay TCP trong `LagVpnService.java` là bản gọn (đủ cho các request HTTP/API ngắn của lobby). Nếu game có luồng TCP dài/đặc biệt bị đứng, gửi lại `status.txt`/mô tả để xử lý tiếp.
- Hỗ trợ cả IPv4 và IPv6 trong VPN.
- **Bật VPN trước, rồi tắt hẳn game (vuốt khỏi đa nhiệm) và mở lại**: socket game mở trước khi VPN bật vẫn bám mạng WiFi/4G cũ, đi thẳng không qua VPN nên mod sẽ không có tác dụng.
- `status.txt` ở chế độ VPN có thêm bộ đếm: `pkts=<gói vào tun> dO=<gói out bị drop> dI=<gói in bị drop>`; `vpn.log` ghi `stats ...` mỗi 1.5s. Nếu `pkts=0` nghĩa là game không đi qua VPN; nếu `pkts>0` mà `dO=0` khi đang bật mod nghĩa là mod chưa được nhận.
- Khi tắt hết mod, VPN vẫn được duy trì để có thể bật lại ngay bằng 3 nút nổi; bấm **3. DỪNG ENGINE** (hoặc tắt VPN trong Settings) để gỡ hoàn toàn.

## 7. Giới hạn & lưu ý thật

- Chế độ root **bắt buộc thiết bị có `iptables`** (hầu hết ROM Android đều có `/system/bin/iptables`; hỗ trợ thêm `ip6tables` nếu có).
- Nếu kernel/ROM không hỗ trợ `-m owner --uid-owner`, engine tự fallback sang rule theo cổng UDP của game (`OUTPUT -p udp --sport` / `INPUT -p udp --dport`), dò cổng mỗi giây. Nếu vẫn thất bại, `daemon.log`/`status.txt` báo `iptables that bai` / `chua co cong UDP game`.
- Nếu daemon bị kill cứng (`kill -9`) đúng lúc đang drop, rule có thể còn sót; bấm **DỪNG ENGINE** hoặc khởi động lại engine để engine tự dọn (`-F/-X` chain).
- Free Fire dùng UDP cho gameplay; nếu game chuyển sang giao thức khác thì lag engine không tác dụng.
- Can thiệp mạng/bộ nhớ có thể bị anti-cheat phát hiện → tự chịu trách nhiệm với tài khoản.
- Build cho `arm64-v8a` (điện thoại 64-bit) và `x86_64` (giả lập LDPlayer 9 / MuMu 12 64-bit).
- Bản build trên CI là **debug APK** (ký bằng debug keystore) — cài trực tiếp được; không dùng để phát hành.

## 7. Ghi chú pháp lý
Source phục vụ mục đích học tập/nghiên cứu Android NDK & mạng máy tính. Không khuyến khích gian lận trong game trực tuyến.
