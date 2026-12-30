#include "mods.h"
#include "mem.h"

#include <math.h>
#include <stdio.h>
#include <string.h>

#define TK_MAX_ENEMIES 256

typedef struct {
    uint64_t ptr;
    float x, y, z;
} tk_lock;

static tk_lock g_locks[TK_MAX_ENEMIES];
static int g_lock_count = 0;
static int g_freeze_v2_prev = 0;

void tk_mods_reset(void) {
    g_lock_count = 0;
    g_freeze_v2_prev = 0;
}

static int state_on(const tk_kv *st, const char *key) {
    return tk_kv_i64(st, key, 0) != 0;
}

static int local_obj(int pid, uint64_t base, tk_profile *p, uint64_t *out) {
    if (p->local_len <= 0) return -1;
    return tk_resolve_chain(pid, base, p->local_chain, p->local_len, out);
}

static uint64_t enemy_array(int pid, uint64_t base, tk_profile *p, int *count) {
    *count = 0;
    if (p->enemy_len <= 0) return 0;
    uint64_t list = 0;
    if (tk_resolve_chain(pid, base, p->enemy_chain, p->enemy_len, &list) != 0 || !list) return 0;
    uint64_t arr = 0;
    if (tk_mem_read(pid, list + p->enemy_items_off, &arr, 8) != 0 || !arr) return 0;
    int32_t n = 0;
    if (tk_mem_read(pid, list + p->enemy_count_off, &n, 4) != 0) return 0;
    if (n < 0) n = 0;
    if (n > TK_MAX_ENEMIES) n = TK_MAX_ENEMIES;
    *count = n;
    return arr;
}

static uint64_t enemy_at(int pid, tk_profile *p, uint64_t arr, int idx) {
    uint64_t stride = p->enemy_stride ? p->enemy_stride : 8;
    uint64_t e = 0;
    if (tk_mem_read(pid, arr + (uint64_t) idx * stride, &e, 8) != 0) return 0;
    if (e && p->enemy_obj_add) e += p->enemy_obj_add;
    return e;
}

static int enemy_alive(int pid, tk_profile *p, uint64_t e) {
    if (!p->enemy_alive_off) return 1;
    uint8_t v = 0;
    if (tk_read_u8(pid, e + p->enemy_alive_off, &v) != 0) return 0;
    return v == p->enemy_alive_val;
}

static int read_pos(int pid, uint64_t obj, uint64_t off, float out[3]) {
    if (!off) return -1;
    return tk_mem_read(pid, obj + off, out, 12);
}

static int write_pos(int pid, uint64_t obj, uint64_t off, const float v[3]) {
    if (!off) return -1;
    return tk_mem_write(pid, obj + off, v, 12);
}

static float dist3(const float a[3], const float b[3]) {
    float dx = a[0] - b[0], dy = a[1] - b[1], dz = a[2] - b[2];
    return sqrtf(dx * dx + dy * dy + dz * dz);
}

/* Tìm enemy gần local nhất (chỉ khi có local pos + enemy pos). Trả về con trỏ enemy hoặc 0. */
static uint64_t nearest_enemy(int pid, tk_profile *p, uint64_t arr, int count, const float lp[3],
                              float *out_dist) {
    uint64_t best = 0;
    float best_d = 1e30f;
    for (int i = 0; i < count; i++) {
        uint64_t e = enemy_at(pid, p, arr, i);
        if (!e || !enemy_alive(pid, p, e)) continue;
        float ep[3];
        if (read_pos(pid, e, p->enemy_pos_off, ep) != 0) continue;
        float d = dist3(ep, lp);
        if (d > 0.05f && d < best_d) {
            best_d = d;
            best = e;
        }
    }
    if (out_dist) *out_dist = best_d;
    return best;
}

static void handle_freeze(int pid, tk_profile *p, uint64_t arr, int count, const float lp[3], int has_local) {
    if (!p->enemy_speed_off) return;
    for (int i = 0; i < count; i++) {
        uint64_t e = enemy_at(pid, p, arr, i);
        if (!e || !enemy_alive(pid, p, e)) continue;
        if (p->freeze_range > 0.0f && has_local && p->enemy_pos_off) {
            float ep[3];
            if (read_pos(pid, e, p->enemy_pos_off, ep) == 0 && dist3(ep, lp) > p->freeze_range) continue;
        }
        tk_write_f32(pid, e + p->enemy_speed_off, 0.0f);
    }
}

static void handle_freeze_v2(int pid, tk_profile *p, uint64_t arr, int count, int enabled) {
    if (!enabled) {
        if (g_freeze_v2_prev) {
            g_lock_count = 0;
            g_freeze_v2_prev = 0;
        }
        return;
    }
    g_freeze_v2_prev = 1;
    if (!p->enemy_pos_off) return;
    for (int i = 0; i < count; i++) {
        uint64_t e = enemy_at(pid, p, arr, i);
        if (!e || !enemy_alive(pid, p, e)) continue;
        float ep[3];
        if (read_pos(pid, e, p->enemy_pos_off, ep) != 0) continue;
        int found = -1;
        for (int k = 0; k < g_lock_count; k++) {
            if (g_locks[k].ptr == e) {
                found = k;
                break;
            }
        }
        if (found < 0) {
            if (g_lock_count < TK_MAX_ENEMIES) {
                found = g_lock_count++;
                g_locks[found].ptr = e;
                g_locks[found].x = ep[0];
                g_locks[found].y = ep[1];
                g_locks[found].z = ep[2];
            }
        }
        if (found >= 0) {
            float lock[3] = {g_locks[found].x, g_locks[found].y, g_locks[found].z};
            write_pos(pid, e, p->enemy_pos_off, lock);
        }
        if (p->enemy_speed_off) tk_write_f32(pid, e + p->enemy_speed_off, 0.0f);
    }
}

static void handle_telekill(int pid, tk_profile *p, uint64_t arr, int count, uint64_t local,
                            const float lp[3], int has_local) {
    if (!local || !has_local || !p->enemy_pos_off || !p->local_pos_off) return;
    float best_d = 1e30f;
    uint64_t best = nearest_enemy(pid, p, arr, count, lp, &best_d);
    if (!best || best_d > p->telekill_range) return;
    float ep[3];
    if (read_pos(pid, best, p->enemy_pos_off, ep) != 0) return;
    float tp[3] = {ep[0] + p->telekill_dx, ep[1] + p->telekill_dy, ep[2] + p->telekill_dz};
    write_pos(pid, local, p->local_pos_off, tp);
    if (p->local_yaw_off || p->local_pitch_off) {
        float dx = ep[0] - lp[0], dy = ep[1] - lp[1], dz = ep[2] - lp[2];
        if (p->local_yaw_off) {
            float yaw = atan2f(dx, dy) * 57.29578f;
            tk_write_f32(pid, local + p->local_yaw_off, yaw);
        }
        if (p->local_pitch_off) {
            float h = sqrtf(dx * dx + dy * dy);
            float pitch = -atan2f(dz, h) * 57.29578f;
            tk_write_f32(pid, local + p->local_pitch_off, pitch);
        }
    }
    if (p->local_attack_off) tk_write_u8(pid, local + p->local_attack_off, 1);
    if (p->enemy_health_off) tk_write_f32(pid, best + p->enemy_health_off, 0.0f);
}

static void apply_generic(int pid, uint64_t base, tk_profile *p, const tk_kv *state, uint64_t local,
                          uint64_t arr, int count) {
    for (int i = 0; i < p->action_count; i++) {
        tk_action *a = &p->actions[i];
        int on = state_on(state, a->key);
        if (a->scope == TK_SCOPE_STATIC) {
            if (on && !a->prev_on && a->blen > 0 && a->offset) {
                uint64_t addr = base + a->offset;
                if (!a->saved) {
                    if (tk_mem_read(pid, addr, a->orig, (size_t) a->blen) == 0) a->saved = 1;
                }
                tk_mem_write(pid, addr, a->bytes, (size_t) a->blen);
            } else if (!on && a->prev_on && a->saved && a->offset) {
                tk_mem_write(pid, base + a->offset, a->orig, (size_t) a->blen);
                a->saved = 0;
            }
            a->prev_on = on;
            continue;
        }
        a->prev_on = on;
        if (!on || !a->offset) continue;

        if (a->scope == TK_SCOPE_LOCAL) {
            if (!local) continue;
            uint64_t addr = local + a->offset;
            switch (a->type) {
                case TK_T_U16: tk_write_u16(pid, addr, (uint16_t) a->ival); break;
                case TK_T_U32: tk_write_u32(pid, addr, a->ival); break;
                case TK_T_F32: tk_write_f32(pid, addr, a->fval); break;
                case TK_T_BYTES:
                    if (a->blen > 0) tk_mem_write(pid, addr, a->bytes, (size_t) a->blen);
                    break;
                default: tk_write_u8(pid, addr, (uint8_t) a->ival); break;
            }
        } else if (a->scope == TK_SCOPE_ENEMY) {
            for (int k = 0; k < count; k++) {
                uint64_t e = enemy_at(pid, p, arr, k);
                if (!e || !enemy_alive(pid, p, e)) continue;
                uint64_t addr = e + a->offset;
                switch (a->type) {
                    case TK_T_U16: tk_write_u16(pid, addr, (uint16_t) a->ival); break;
                    case TK_T_U32: tk_write_u32(pid, addr, a->ival); break;
                    case TK_T_F32: tk_write_f32(pid, addr, a->fval); break;
                    case TK_T_BYTES:
                        if (a->blen > 0) tk_mem_write(pid, addr, a->bytes, (size_t) a->blen);
                        break;
                    default: tk_write_u8(pid, addr, (uint8_t) a->ival); break;
                }
            }
        }
    }
}

void tk_apply_mods(int pid, uint64_t base, tk_profile *p, const tk_kv *state, tk_stats *st) {
    st->attached = 1;
    st->ready = p->ready_count;
    st->enemy_count = 0;
    st->note[0] = 0;

    uint64_t local = 0;
    int has_local = (local_obj(pid, base, p, &local) == 0 && local != 0);
    int count = 0;
    uint64_t arr = enemy_array(pid, base, p, &count);
    st->enemy_count = count;

    float lp[3] = {0, 0, 0};
    int has_lp = 0;
    if (has_local && p->local_pos_off) {
        if (read_pos(pid, local, p->local_pos_off, lp) == 0) has_lp = 1;
    }

    int active = 0;

    /* ---- các mod đặc biệt ---- */
    if (state_on(state, "freeze")) {
        active++;
        if (arr && count) handle_freeze(pid, p, arr, count, lp, has_lp);
    }

    if (state_on(state, "freeze_v2")) {
        active++;
        if (arr && count) handle_freeze_v2(pid, p, arr, count, 1);
    } else {
        handle_freeze_v2(pid, p, 0, 0, 0);
    }

    if (state_on(state, "ghost") && p->local_ghost_off) {
        active++;
        if (local) tk_write_u8(pid, local + p->local_ghost_off, 1);
    } else if (p->local_ghost_off) {
        if (local) tk_write_u8(pid, local + p->local_ghost_off, 0);
    }

    if (state_on(state, "teleport") && local && p->local_pos_off) {
        active++;
        float tx = tk_kv_f32(state, "tele_x", 0.0f);
        float ty = tk_kv_f32(state, "tele_y", 0.0f);
        float tz = tk_kv_f32(state, "tele_z", 0.0f);
        int near = (int) tk_kv_i64(state, "tele_near", 0);
        int did = 0;
        if (near && arr && count && has_lp) {
            float d = 0;
            uint64_t e = nearest_enemy(pid, p, arr, count, lp, &d);
            if (e) {
                float ep[3];
                if (read_pos(pid, e, p->enemy_pos_off, ep) == 0) {
                    write_pos(pid, local, p->local_pos_off, ep);
                    did = 1;
                }
            }
        }
        if (!did && (tx != 0.0f || ty != 0.0f || tz != 0.0f)) {
            float tp[3] = {tx, ty, tz};
            write_pos(pid, local, p->local_pos_off, tp);
        }
    }

    if (state_on(state, "telekill_v2")) {
        active++;
        if (arr && count) handle_telekill(pid, p, arr, count, local, lp, has_lp);
    }

    if (state_on(state, "speed_hack") && local && p->local_speed_off) {
        active++;
        tk_write_f32(pid, local + p->local_speed_off, p->speed_value);
    }

    if (state_on(state, "high_jump") && local && p->local_jump_off) {
        active++;
        tk_write_f32(pid, local + p->local_jump_off, p->jump_value);
    }

    if (state_on(state, "fly") && local && p->local_pos_off) {
        active++;
        float v[3];
        if (read_pos(pid, local, p->local_pos_off, v) == 0) {
            v[1] += p->fly_step;
            write_pos(pid, local, p->local_pos_off, v);
        }
    }

    if (state_on(state, "no_clip") && local && p->local_noclip_off) {
        active++;
        tk_write_u8(pid, local + p->local_noclip_off, 1);
    } else if (p->local_noclip_off == 0) {
        /* không cấu hình -> bỏ qua */
    }

    if (state_on(state, "infinite_ammo") && local && p->local_ammo_off) {
        active++;
        tk_write_u32(pid, local + p->local_ammo_off, 9999u);
    }

    /* đếm các mod generic đang bật (chỉ để hiển thị) */
    for (int i = 0; i < p->action_count; i++) {
        if (state_on(state, p->actions[i].key)) active++;
    }
    apply_generic(pid, base, p, state, local, arr, count);

    st->active = active;
    if (p->ready_count == 0) {
        snprintf(st->note, sizeof(st->note), "offsets.cfg trống — chưa cấu hình offset");
    } else {
        snprintf(st->note, sizeof(st->note), "ok");
    }
}
