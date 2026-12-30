#include "proc.h"

#include <ctype.h>
#include <dirent.h>
#include <fcntl.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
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

int tk_uid_of(int pid) {
    if (pid <= 0) return -1;
    char path[64];
    snprintf(path, sizeof(path), "/proc/%d/status", pid);
    FILE *f = fopen(path, "r");
    if (!f) return -1;
    char line[256];
    int uid = -1;
    while (fgets(line, sizeof(line), f)) {
        if (strncmp(line, "Uid:", 4) == 0) {
            uid = atoi(line + 4);
            break;
        }
    }
    fclose(f);
    return uid;
}

static int parse_udp_file(const char *path, int uid, int *out, int n, int max) {
    FILE *f = fopen(path, "r");
    if (!f) return n;
    char line[512];
    int first = 1;
    while (fgets(line, sizeof(line), f)) {
        if (first) {
            first = 0;
            continue; /* header */
        }
        char *save = NULL;
        char *tok = strtok_r(line, " \t\r\n", &save);
        int idx = 0, suid = -1, port = 0;
        while (tok) {
            if (idx == 1) {
                char *c = strrchr(tok, ':');
                if (c) port = (int) strtol(c + 1, NULL, 16);
            } else if (idx == 7) {
                suid = atoi(tok);
                break;
            }
            tok = strtok_r(NULL, " \t\r\n", &save);
            idx++;
        }
        if (suid != uid || port <= 0 || port == 53) continue;
        int dup = 0;
        for (int i = 0; i < n; i++) {
            if (out[i] == port) {
                dup = 1;
                break;
            }
        }
        if (!dup && n < max) out[n++] = port;
    }
    fclose(f);
    return n;
}

int tk_game_udp_ports(int pid, int uid, int *out, int max) {
    if (pid <= 0 || uid < 0 || !out || max <= 0) return 0;
    char path[64];
    snprintf(path, sizeof(path), "/proc/%d/net/udp", pid);
    int n = parse_udp_file(path, uid, out, 0, max);
    snprintf(path, sizeof(path), "/proc/%d/net/udp6", pid);
    n = parse_udp_file(path, uid, out, n, max);
    return n;
}
