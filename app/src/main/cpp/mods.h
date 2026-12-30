#ifndef TELEKILL_MODS_H
#define TELEKILL_MODS_H

#include <stdint.h>
#include "profile.h"
#include "kv.h"

typedef struct {
    int attached;
    int active;
    int enemy_count;
    int ready;
    char note[160];
} tk_stats;

void tk_apply_mods(int pid, uint64_t module_base, tk_profile *p, const tk_kv *state, tk_stats *st);
void tk_mods_reset(void);

#endif
