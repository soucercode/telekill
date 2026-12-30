#include "profile.h"
#include "kv.h"

#include <stdio.h>
#include <stdlib.h>
#include <string.h>

static tk_kv g_kv;

static int parse_chain(const tk_kv *kv, const char *key, uint64_t *out, int maxn) {
    const char *v = tk_kv_get(kv, key);
    if (!v || !*v) return 0;
    int n = 0;
    const char *p = v;
    while (*p && n < maxn) {
        char *end = NULL;
        unsigned long long x = strtoull(p, &end, 0);
        if (end == p) break;
        out[n++] = (uint64_t) x;
        p = end;
        while (*p == ',' || *p == ' ' || *p == '\t') p++;
    }
    return n;
}

static uint64_t get_off(const tk_kv *kv, const char *key, uint64_t def) {
    return tk_kv_u64(kv, key, def);
}

void tk_profile_load(tk_profile *p, const char *cfg_path) {
    int prev_actions = p->action_count;
    tk_action prev[TK_MAX_ACTIONS];
    if (prev_actions > TK_MAX_ACTIONS) prev_actions = TK_MAX_ACTIONS;
    if (prev_actions > 0) {
        memcpy(prev, p->actions, sizeof(tk_action) * (size_t) prev_actions);
    }

    tk_kv_load(&g_kv, cfg_path ? cfg_path : "");
    const tk_kv *kv = &g_kv;
    memset(p, 0, sizeof(*p));

    p->local_len = parse_chain(kv, "local.chain", p->local_chain, TK_MAX_CHAIN);
    p->enemy_len = parse_chain(kv, "enemy.chain", p->enemy_chain, TK_MAX_CHAIN);

    p->enemy_items_off = get_off(kv, "enemy.items_off", 0x10);
    p->enemy_count_off = get_off(kv, "enemy.count_off", 0x18);
    p->enemy_stride = get_off(kv, "enemy.stride", 8);
    p->enemy_obj_add = get_off(kv, "enemy.obj_add", 0);
    p->enemy_pos_off = get_off(kv, "enemy.pos_off", 0);
    p->enemy_speed_off = get_off(kv, "enemy.speed_off", 0);
    p->enemy_health_off = get_off(kv, "enemy.health_off", 0);
    p->enemy_alive_off = get_off(kv, "enemy.alive_off", 0);
    p->enemy_alive_val = (uint8_t) tk_kv_u64(kv, "enemy.alive_val", 1);

    p->local_pos_off = get_off(kv, "local.pos_off", 0);
    p->local_speed_off = get_off(kv, "local.speed_off", 0);
    p->local_jump_off = get_off(kv, "local.jump_off", 0);
    p->local_ghost_off = get_off(kv, "local.ghost_off", 0);
    p->local_noclip_off = get_off(kv, "local.noclip_off", 0);
    p->local_attack_off = get_off(kv, "local.attack_off", 0);
    p->local_health_off = get_off(kv, "local.health_off", 0);
    p->local_ammo_off = get_off(kv, "local.ammo_off", 0);
    p->local_reload_off = get_off(kv, "local.reload_off", 0);
    p->local_yaw_off = get_off(kv, "local.yaw_off", 0);
    p->local_pitch_off = get_off(kv, "local.pitch_off", 0);
    p->local_fov_off = get_off(kv, "local.fov_off", 0);

    p->speed_value = tk_kv_f32(kv, "speed.value", 2.0f);
    p->jump_value = tk_kv_f32(kv, "jump.value", 3.0f);
    p->fly_step = tk_kv_f32(kv, "fly.step", 0.12f);
    p->telekill_range = tk_kv_f32(kv, "telekill.range", 60.0f);
    p->freeze_range = tk_kv_f32(kv, "freeze.range", 0.0f);
    p->telekill_dx = tk_kv_f32(kv, "telekill.dx", 0.0f);
    p->telekill_dy = tk_kv_f32(kv, "telekill.dy", 0.4f);
    p->telekill_dz = tk_kv_f32(kv, "telekill.dz", 0.0f);

    /* -------- thu thập các mod key có cấu hình act.<key>.* -------- */
    char keys[TK_MAX_ACTIONS][40];
    int nkeys = 0;
    for (int i = 0; i < kv->n; i++) {
        const char *k = kv->p[i].k;
        if (strncmp(k, "act.", 4) != 0) continue;
        const char *start = k + 4;
        const char *dot = strchr(start, '.');
        if (!dot) continue;
        size_t len = (size_t) (dot - start);
        if (len == 0 || len >= 40) continue;
        char name[40];
        memcpy(name, start, len);
        name[len] = 0;
        int exists = 0;
        for (int j = 0; j < nkeys; j++) {
            if (strcmp(keys[j], name) == 0) {
                exists = 1;
                break;
            }
        }
        if (!exists && nkeys < TK_MAX_ACTIONS) {
            snprintf(keys[nkeys++], 40, "%s", name);
        }
    }

    for (int i = 0; i < nkeys; i++) {
        tk_action *a = &p->actions[p->action_count];
        memset(a, 0, sizeof(*a));
        snprintf(a->key, sizeof(a->key), "%s", keys[i]);
        char buf[96];

        snprintf(buf, sizeof(buf), "act.%s.scope", a->key);
        const char *sc = tk_kv_get(kv, buf);
        a->scope = TK_SCOPE_LOCAL;
        if (sc) {
            if (strcmp(sc, "enemy") == 0) a->scope = TK_SCOPE_ENEMY;
            else if (strcmp(sc, "static") == 0) a->scope = TK_SCOPE_STATIC;
        }

        snprintf(buf, sizeof(buf), "act.%s.type", a->key);
        const char *ty = tk_kv_get(kv, buf);
        a->type = TK_T_U8;
        if (ty) {
            if (strcmp(ty, "u16") == 0) a->type = TK_T_U16;
            else if (strcmp(ty, "u32") == 0) a->type = TK_T_U32;
            else if (strcmp(ty, "f32") == 0) a->type = TK_T_F32;
            else if (strcmp(ty, "bytes") == 0) a->type = TK_T_BYTES;
        }

        snprintf(buf, sizeof(buf), "act.%s.offset", a->key);
        a->offset = tk_kv_u64(kv, buf, 0);

        snprintf(buf, sizeof(buf), "act.%s.value", a->key);
        a->fval = tk_kv_f32(kv, buf, 0.0f);
        a->ival = (uint32_t) tk_kv_u64(kv, buf, (a->type == TK_T_F32) ? 0 : 1);

        snprintf(buf, sizeof(buf), "act.%s.bytes", a->key);
        a->blen = tk_kv_bytes(tk_kv_get(kv, buf), a->bytes, (int) sizeof(a->bytes));

        /* khôi phục trạng thái saved/orig/prev_on nếu action cũ cùng key */
        for (int j = 0; j < prev_actions; j++) {
            if (strcmp(prev[j].key, a->key) == 0) {
                a->saved = prev[j].saved;
                a->prev_on = prev[j].prev_on;
                memcpy(a->orig, prev[j].orig, sizeof(a->orig));
                break;
            }
        }
        if (a->offset == 0 && a->blen == 0) continue; /* action rỗng: bỏ */
        p->action_count++;
    }

    p->ready_count = 0;
    if (p->local_len > 0) p->ready_count++;
    if (p->enemy_len > 0) p->ready_count++;
    if (p->local_pos_off) p->ready_count++;
    if (p->enemy_pos_off) p->ready_count++;
    if (p->enemy_speed_off) p->ready_count++;
    if (p->enemy_health_off) p->ready_count++;
    if (p->local_speed_off) p->ready_count++;
    if (p->local_ghost_off) p->ready_count++;

    snprintf(p->summary, sizeof(p->summary),
             "local=%d enemy=%d lpos=%d epos=%d espd=%d ehp=%d acts=%d ready=%d",
             p->local_len, p->enemy_len, p->local_pos_off ? 1 : 0, p->enemy_pos_off ? 1 : 0,
             p->enemy_speed_off ? 1 : 0, p->enemy_health_off ? 1 : 0,
             p->action_count, p->ready_count);
}
