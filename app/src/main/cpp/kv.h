#ifndef TELEKILL_KV_H
#define TELEKILL_KV_H

#include <stdint.h>

#define TK_KV_MAX 512
#define TK_KV_KEY 64
#define TK_KV_VAL 160

typedef struct {
    char k[TK_KV_KEY];
    char v[TK_KV_VAL];
} tk_kv_pair;

typedef struct {
    tk_kv_pair p[TK_KV_MAX];
    int n;
} tk_kv;

/* Load file "key = value" (dòng trống / # / ; bị bỏ qua). Trả về số cặp đã đọc. */
int tk_kv_load(tk_kv *kv, const char *path);

const char *tk_kv_get(const tk_kv *kv, const char *key);
uint64_t tk_kv_u64(const tk_kv *kv, const char *key, uint64_t def);
int64_t tk_kv_i64(const tk_kv *kv, const char *key, int64_t def);
float tk_kv_f32(const tk_kv *kv, const char *key, float def);

/* "01 02 ab cd" hoặc "0x0102abcd" -> bytes. Trả về số byte. */
int tk_kv_bytes(const char *s, uint8_t *out, int max_out);

#endif
