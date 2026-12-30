#ifndef TELEKILL_LAG_H
#define TELEKILL_LAG_H

#define TK_MAX_PORTS 32

/*
 * Lag engine mức mạng (iptables): chặn UDP của đúng UID game trong các cửa sổ thời gian
 * để tạo độ trễ (Fake Lag), giữ vị trí cũ (TeleKill) hoặc đóng băng cập nhật (Freeze).
 *
 * - OUT: rule ở chain OUTPUT của filter table:  -m owner --uid-owner <uid> -p udp -j TK_OUT
 * - IN : rule ở chain INPUT  :  -p udp --dport <cổng game> -j TK_IN
 * Bật/tắt drop bằng cách chèn/xoá "-j DROP" trong 2 chain TK_OUT / TK_IN.
 */
typedef struct {
    int uid;                    /* uid game đã cài rule (0 = chưa cài) */
    int installed;              /* đã có chain + jump rule chưa */
    int v4, v6;                 /* có iptables / ip6tables dùng được? */
    char bin4[64];
    char bin6[64];
    int drop_out, drop_in;      /* trạng thái drop hiện tại */
    int ports[TK_MAX_PORTS];    /* cổng UDP game đã gắn rule IN */
    int nports;
    int owner_ok;               /* -m owner hoạt động */
    char err[128];              /* lỗi gần nhất (rỗng = ok) */
} tk_lag;

void tk_lag_init(tk_lag *l);

/* Cài chain + jump rule cho uid + danh sách cổng. Trả về 0 nếu OK (outbound hoạt động). */
int tk_lag_install(tk_lag *l, int uid, const int *ports, int nports);

/* Đổi trạng thái drop (chỉ fork iptables khi trạng thái thực sự thay đổi). */
void tk_lag_set_drop(tk_lag *l, int out, int in);

/* Gỡ toàn bộ rule/chain của app (dùng khi tắt hết mod hoặc dừng daemon). */
void tk_lag_remove(tk_lag *l);

#endif
