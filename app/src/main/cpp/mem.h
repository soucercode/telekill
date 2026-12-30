#ifndef TELEKILL_MEM_H
#define TELEKILL_MEM_H

#include <stdint.h>
#include <stddef.h>

int tk_pid_of(const char *pkg);

int tk_mem_read(int pid, uint64_t addr, void *buf, size_t len);
int tk_mem_write(int pid, uint64_t addr, const void *buf, size_t len);

int tk_read_u8(int pid, uint64_t addr, uint8_t *v);
int tk_read_u16(int pid, uint64_t addr, uint16_t *v);
int tk_read_u32(int pid, uint64_t addr, uint32_t *v);
int tk_read_u64(int pid, uint64_t addr, uint64_t *v);
int tk_read_f32(int pid, uint64_t addr, float *v);

int tk_write_u8(int pid, uint64_t addr, uint8_t v);
int tk_write_u16(int pid, uint64_t addr, uint16_t v);
int tk_write_u32(int pid, uint64_t addr, uint32_t v);
int tk_write_u64(int pid, uint64_t addr, uint64_t v);
int tk_write_f32(int pid, uint64_t addr, float v);

/* Tìm base (và size) của module (vd "libil2cpp.so") theo /proc/<pid>/maps */
int tk_module_base(int pid, const char *soname, uint64_t *base, uint64_t *size);

/* chain[0] là RVA trong module; sau đó: addr = *(addr) + chain[i] */
int tk_resolve_chain(int pid, uint64_t module_base, const uint64_t *chain, int n, uint64_t *out);

#endif
