#define _GNU_SOURCE
#include "mem.h"

#include <ctype.h>
#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ptrace.h>
#include <sys/uio.h>
#include <sys/wait.h>
#include <unistd.h>

int tk_pid_of(const char *pkg) {
    if (!pkg || !*pkg) return 0;
    DIR *d = opendir("/proc");
    if (!d) return 0;
    int exact = 0, prefix = 0;
    struct dirent *de;
    size_t plen = strlen(pkg);
    while ((de = readdir(d)) != NULL) {
        if (!isdigit((unsigned char) de->d_name[0])) continue;
        char path[64];
        snprintf(path, sizeof(path), "/proc/%s/cmdline", de->d_name);
        int fd = open(path, O_RDONLY);
        if (fd < 0) continue;
        char cmd[256];
        ssize_t n = read(fd, cmd, sizeof(cmd) - 1);
        close(fd);
        if (n <= 0) continue;
        cmd[n] = 0;
        int pid = atoi(de->d_name);
        if (strcmp(cmd, pkg) == 0) {
            exact = pid;
            break;
        }
        if (strncmp(cmd, pkg, plen) == 0 && cmd[plen] == ':' && !prefix) {
            prefix = pid;
        }
    }
    closedir(d);
    return exact ? exact : prefix;
}

int tk_mem_read(int pid, uint64_t addr, void *buf, size_t len) {
    if (pid <= 0 || addr == 0 || len == 0 || !buf) return -1;
    struct iovec local = {buf, len};
    struct iovec remote = {(void *) (uintptr_t) addr, len};
    ssize_t n = process_vm_readv(pid, &local, 1, &remote, 1, 0);
    if (n == (ssize_t) len) return 0;

    char path[64];
    snprintf(path, sizeof(path), "/proc/%d/mem", pid);
    int fd = open(path, O_RDONLY | O_CLOEXEC);
    if (fd < 0) return -1;
    ssize_t r = pread(fd, buf, len, (off_t) addr);
    close(fd);
    return r == (ssize_t) len ? 0 : -1;
}

static int raw_pwrite(int pid, uint64_t addr, const void *buf, size_t len) {
    char path[64];
    snprintf(path, sizeof(path), "/proc/%d/mem", pid);
    int fd = open(path, O_RDWR | O_CLOEXEC);
    if (fd < 0) return -1;
    ssize_t r = pwrite(fd, buf, len, (off_t) addr);
    close(fd);
    return r == (ssize_t) len ? 0 : -1;
}

int tk_mem_write(int pid, uint64_t addr, const void *buf, size_t len) {
    if (pid <= 0 || addr == 0 || len == 0 || !buf) return -1;
    struct iovec local = {(void *) buf, len};
    struct iovec remote = {(void *) (uintptr_t) addr, len};
    ssize_t n = process_vm_writev(pid, &local, 1, &remote, 1, 0);
    if (n == (ssize_t) len) return 0;

    if (raw_pwrite(pid, addr, buf, len) == 0) return 0;

    /* Fallback cho trang read-only (text patch): attach tạm để kernel cho ghi COW. */
    if (ptrace(PTRACE_ATTACH, pid, 0, 0) == 0) {
        int st = 0;
        waitpid(pid, &st, 0);
        int ok = raw_pwrite(pid, addr, buf, len);
        ptrace(PTRACE_DETACH, pid, 0, 0);
        if (ok == 0) return 0;
    }
    return -1;
}

int tk_read_u8(int pid, uint64_t a, uint8_t *v) { return tk_mem_read(pid, a, v, 1); }

int tk_read_u16(int pid, uint64_t a, uint16_t *v) { return tk_mem_read(pid, a, v, 2); }

int tk_read_u32(int pid, uint64_t a, uint32_t *v) { return tk_mem_read(pid, a, v, 4); }

int tk_read_u64(int pid, uint64_t a, uint64_t *v) { return tk_mem_read(pid, a, v, 8); }

int tk_read_f32(int pid, uint64_t a, float *v) { return tk_mem_read(pid, a, v, 4); }

int tk_write_u8(int pid, uint64_t a, uint8_t v) { return tk_mem_write(pid, a, &v, 1); }

int tk_write_u16(int pid, uint64_t a, uint16_t v) { return tk_mem_write(pid, a, &v, 2); }

int tk_write_u32(int pid, uint64_t a, uint32_t v) { return tk_mem_write(pid, a, &v, 4); }

int tk_write_u64(int pid, uint64_t a, uint64_t v) { return tk_mem_write(pid, a, &v, 8); }

int tk_write_f32(int pid, uint64_t a, float v) { return tk_mem_write(pid, a, &v, 4); }

int tk_module_base(int pid, const char *soname, uint64_t *base, uint64_t *size) {
    if (pid <= 0 || !soname) return -1;
    char path[64];
    snprintf(path, sizeof(path), "/proc/%d/maps", pid);
    FILE *f = fopen(path, "r");
    if (!f) return -1;
    char line[512];
    int found = 0;
    uint64_t best = 0, max_end = 0;
    while (fgets(line, sizeof(line), f)) {
        unsigned long start = 0, end = 0, off = 0;
        char perms[8] = {0};
        if (sscanf(line, "%lx-%lx %7s %lx", &start, &end, perms, &off) != 4) continue;
        char *p = strchr(line, '/');
        if (!p) continue;
        char *nl = strchr(p, '\n');
        if (nl) *nl = 0;
        if (!strstr(p, soname)) continue;
        found = 1;
        uint64_t b = (off == 0) ? (uint64_t) start : ((uint64_t) start - (uint64_t) off);
        if (best == 0 || b < best) best = b;
        if ((uint64_t) end > max_end) max_end = (uint64_t) end;
    }
    fclose(f);
    if (!found) return -1;
    *base = best;
    if (size) *size = max_end > best ? max_end - best : 0;
    return 0;
}

int tk_resolve_chain(int pid, uint64_t module_base, const uint64_t *chain, int n, uint64_t *out) {
    if (!chain || n <= 0 || chain[0] == 0 || module_base == 0) return -1;
    uint64_t addr = module_base + chain[0];
    for (int i = 1; i < n; i++) {
        uint64_t v = 0;
        if (tk_mem_read(pid, addr, &v, 8) != 0) return -2;
        if (v == 0) return -3;
        addr = v + chain[i];
    }
    if (out) *out = addr;
    return 0;
}
