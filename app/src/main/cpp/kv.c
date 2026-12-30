#include "kv.h"

#include <ctype.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

static char *trim(char *s) {
    while (*s && isspace((unsigned char) *s)) s++;
    char *e = s + strlen(s);
    while (e > s && isspace((unsigned char) e[-1])) *--e = 0;
    return s;
}

int tk_kv_load(tk_kv *kv, const char *path) {
    kv->n = 0;
    FILE *f = fopen(path, "r");
    if (!f) return 0;
    char line[512];
    while (fgets(line, sizeof(line), f)) {
        char *hash = strchr(line, '#');
        if (hash) *hash = 0;
        char *semi = strchr(line, ';');
        if (semi) *semi = 0;
        char *s = trim(line);
        if (*s == 0) continue;
        char *eq = strchr(s, '=');
        if (!eq) continue;
        *eq = 0;
        char *k = trim(s);
        char *v = trim(eq + 1);
        if (*k == 0) continue;
        if (kv->n >= TK_KV_MAX) break;
        tk_kv_pair *p = &kv->p[kv->n++];
        snprintf(p->k, sizeof(p->k), "%s", k);
        snprintf(p->v, sizeof(p->v), "%s", v);
    }
    fclose(f);
    return kv->n;
}

const char *tk_kv_get(const tk_kv *kv, const char *key) {
    /* duyệt ngược để key khai báo sau ghi đè key trước */
    for (int i = kv->n - 1; i >= 0; i--) {
        if (strcmp(kv->p[i].k, key) == 0) return kv->p[i].v;
    }
    return NULL;
}

uint64_t tk_kv_u64(const tk_kv *kv, const char *key, uint64_t def) {
    const char *v = tk_kv_get(kv, key);
    if (!v || !*v) return def;
    char *end = NULL;
    unsigned long long x = strtoull(v, &end, 0);
    if (end == v) return def;
    return (uint64_t) x;
}

int64_t tk_kv_i64(const tk_kv *kv, const char *key, int64_t def) {
    const char *v = tk_kv_get(kv, key);
    if (!v || !*v) return def;
    char *end = NULL;
    long long x = strtoll(v, &end, 0);
    if (end == v) return def;
    return (int64_t) x;
}

float tk_kv_f32(const tk_kv *kv, const char *key, float def) {
    const char *v = tk_kv_get(kv, key);
    if (!v || !*v) return def;
    char *end = NULL;
    float x = strtof(v, &end);
    if (end == v) return def;
    return x;
}

static int hexval(char c) {
    if (c >= '0' && c <= '9') return c - '0';
    if (c >= 'a' && c <= 'f') return c - 'a' + 10;
    if (c >= 'A' && c <= 'F') return c - 'A' + 10;
    return -1;
}

int tk_kv_bytes(const char *s, uint8_t *out, int max_out) {
    int n = 0;
    if (!s) return 0;
    if (s[0] == '0' && (s[1] == 'x' || s[1] == 'X')) {
        s += 2;
        size_t len = strlen(s);
        if (len % 2) return 0;
        for (size_t i = 0; i + 1 < len && n < max_out; i += 2) {
            int hi = hexval(s[i]), lo = hexval(s[i + 1]);
            if (hi < 0 || lo < 0) return n;
            out[n++] = (uint8_t) ((hi << 4) | lo);
        }
        return n;
    }
    /* dạng "01 02 AB cd" hoặc "01,02" */
    int hi = -1;
    for (const char *p = s; *p && n < max_out; p++) {
        int h = hexval(*p);
        if (h < 0) {
            hi = -1;
            continue;
        }
        if (hi < 0) {
            hi = h;
        } else {
            out[n++] = (uint8_t) ((hi << 4) | h);
            hi = -1;
        }
    }
    return n;
}
