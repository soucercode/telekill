#ifndef TELEKILL_PROC_H
#define TELEKILL_PROC_H

/* Tìm pid của game theo package (ưu tiên process chính, fallback process phụ). */
int tk_pid_of(const char *pkg);

/* UID thật của process (đọc /proc/<pid>/status). Trả về -1 nếu lỗi. */
int tk_uid_of(int pid);

/*
 * Quét /proc/<pid>/net/udp + udp6 để lấy các cổng UDP mà process đang dùng.
 * Chỉ lấy socket thuộc uid của game, bỏ qua DNS (53). Trả về số cổng ghi vào out.
 */
int tk_game_udp_ports(int pid, int uid, int *out, int max);

#endif
