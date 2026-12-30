#ifndef TELEKILL_PROFILE_H
#define TELEKILL_PROFILE_H

#include <stdint.h>

#define TK_MAX_CHAIN 8
#define TK_MAX_ACTIONS 48

enum {
    TK_SCOPE_LOCAL = 0,
    TK_SCOPE_ENEMY = 1,
    TK_SCOPE_STATIC = 2
};

enum {
    TK_T_U8 = 0,
    TK_T_U16 = 1,
    TK_T_U32 = 2,
    TK_T_F32 = 3,
    TK_T_BYTES = 4
};

typedef struct {
    char key[40];
    int scope;
    int type;
    uint64_t offset;      /* field offset (local/enemy) hoặc RVA (static) */
    uint32_t ival;
    float fval;
    uint8_t bytes[24];
    int blen;
    int saved;            /* static: đã lưu byte gốc chưa */
    uint8_t orig[24];
    int prev_on;
} tk_action;

typedef struct {
    uint64_t local_chain[TK_MAX_CHAIN];
    int local_len;
    uint64_t enemy_chain[TK_MAX_CHAIN];
    int enemy_len;

    uint64_t enemy_items_off;   /* List<T>: offset trỏ tới array (mặc định 0x10) */
    uint64_t enemy_count_off;   /* List<T>: offset chứa size (mặc định 0x18) */
    uint64_t enemy_stride;      /* kích thước 1 phần tử mảng (mặc định 8) */
    uint64_t enemy_obj_add;     /* cộng thêm vào con trỏ phần tử (nếu cần) */
    uint64_t enemy_pos_off;     /* Vector3 (3 float) */
    uint64_t enemy_speed_off;   /* float */
    uint64_t enemy_health_off;  /* float */
    uint64_t enemy_alive_off;   /* u8 (0 = bỏ qua tuỳ chọn) */
    uint8_t enemy_alive_val;

    uint64_t local_pos_off;     /* Vector3 */
    uint64_t local_speed_off;   /* float */
    uint64_t local_jump_off;    /* float */
    uint64_t local_ghost_off;   /* u8 flag */
    uint64_t local_noclip_off;  /* u8 flag */
    uint64_t local_attack_off;  /* u8 flag */
    uint64_t local_health_off;  /* float */
    uint64_t local_ammo_off;    /* u32 */
    uint64_t local_reload_off;  /* u8 */
    uint64_t local_yaw_off;     /* float (degrees) */
    uint64_t local_pitch_off;   /* float (degrees) */
    uint64_t local_fov_off;     /* float */

    float speed_value;          /* speed_hack: giá trị ghi vào local_speed_off */
    float jump_value;           /* high_jump: giá trị ghi vào local_jump_off */
    float fly_step;             /* fly: mỗi tick cộng vào pos.y */
    float telekill_range;       /* bán kính chọn mục tiêu TeleKill V2 */
    float freeze_range;         /* 0 = tất cả */
    float telekill_dx, telekill_dy, telekill_dz; /* offset khi teleport tới địch */

    int action_count;
    tk_action actions[TK_MAX_ACTIONS];

    int ready_count;
    char summary[192];
} tk_profile;

void tk_profile_load(tk_profile *p, const char *cfg_path);

#endif
