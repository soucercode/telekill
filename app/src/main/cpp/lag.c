#define _GNU_SOURCE
#include "lag.h"

#include <errno.h>
#include <fcntl.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/wait.h>
#include <unistd.h>

static int runv(const char *bin, const char *const *args) {
    int n = 0;
    while (args[n]) n++;
    if (n == 0) return -1;
    pid_t pid = fork();
    if (pid < 0) return -1;
    if (pid == 0) {
        int dn = open("/dev/null", O_RDWR);
        if (dn >= 0) {
            dup2(dn, 0);
            dup2(dn, 1);
            dup2(dn, 2);
            if (dn > 2) close(dn);
        }
        const char *argv[24];
        argv[0] = bin;
        int c = n < 22 ? n : 22;
        for (int i = 0; i < c; i++) argv[i + 1] = args[i];
        argv[c + 1] = NULL;
        execv(bin, (char *const *) argv);
        _exit(127);
    }
    int st = 0;
    long waited = 0;
    for (;;) {
        pid_t r = waitpid(pid, &st, WNOHANG);
        if (r == pid) break;
        if (r < 0) {
            if (errno == EINTR) continue;
            kill(pid, SIGKILL);
            return -1;
        }
        if (waited >= 1500) {
            /* iptables treo (xtables lock...) -> kill de vong lap khong bi ket */
            kill(pid, SIGKILL);
            waitpid(pid, &st, 0);
            return -1;
        }
        usleep(10000);
        waited += 10;
    }
    if (WIFEXITED(st)) return WEXITSTATUS(st);
    return -1;
}

/* Chạy iptables; nếu bản iptables cũ không hiểu "-w" thì thử lại không có "-w". */
static int ipt(const char *bin, const char *const *args) {
    if (!bin || !*bin || !args[0]) return -1;
    int rc = runv(bin, args);
    if (rc != 0 && strcmp(args[0], "-w") == 0) rc = runv(bin, args + 1);
    return rc;
}

static void pick_bin(const char *const *cands, char *out, size_t outsz) {
    out[0] = 0;
    for (int i = 0; cands[i]; i++) {
        if (access(cands[i], X_OK) == 0) {
            snprintf(out, outsz, "%s", cands[i]);
            return;
        }
    }
}

void tk_lag_init(tk_lag *l) {
    static const char *const c4[] = {"/system/bin/iptables", "/vendor/bin/iptables",
                                     "/system/xbin/iptables", NULL};
    static const char *const c6[] = {"/system/bin/ip6tables", "/vendor/bin/ip6tables",
                                     "/system/xbin/ip6tables", NULL};
    memset(l, 0, sizeof(*l));
    pick_bin(c4, l->bin4, sizeof(l->bin4));
    pick_bin(c6, l->bin6, sizeof(l->bin6));
    l->v4 = l->bin4[0] != 0;
    l->v6 = l->bin6[0] != 0;
    if (!l->v4 && !l->v6) snprintf(l->err, sizeof(l->err), "khong thay iptables");
}

/*
 * Cài rule cho 1 binary (iptables hoặc ip6tables):
 *  1) Thử cách chuẩn: OUTPUT -m owner --uid-owner <uid> -p udp -j TK_OUT  (bắt mọi UDP của game)
 *  2) Nếu kernel/ROM không có -m owner: fallback theo cổng UDP đã dò được:
 *        OUTPUT -p udp --sport <port> -j TK_OUT
 *        INPUT  -p udp --dport <port> -j TK_IN
 * Trả về 0 nếu outbound đã chặn được (owner hoặc sport), -1 nếu không.
 */
static int install_one(const char *bin, int uid, const int *ports, int nports) {
    char uidb[16];
    snprintf(uidb, sizeof(uidb), "%d", uid);

    const char *a_chain_out[] = {"-w", "-N", "TK_OUT", NULL};
    const char *a_flush_out[] = {"-w", "-F", "TK_OUT", NULL};
    const char *a_chain_in[] = {"-w", "-N", "TK_IN", NULL};
    const char *a_flush_in[] = {"-w", "-F", "TK_IN", NULL};
    ipt(bin, a_chain_out);
    ipt(bin, a_flush_out);
    ipt(bin, a_chain_in);
    ipt(bin, a_flush_in);

    const char *a_del_jump[] = {"-w", "-D", "OUTPUT", "-m", "owner", "--uid-owner", uidb,
                                "-p", "udp", "-j", "TK_OUT", NULL};
    ipt(bin, a_del_jump);
    const char *a_add_jump[] = {"-w", "-I", "OUTPUT", "1", "-m", "owner", "--uid-owner", uidb,
                                "-p", "udp", "-j", "TK_OUT", NULL};
    int owner_ok = (ipt(bin, a_add_jump) == 0);

    int out_ok = owner_ok;
    int added = 0;
    for (int i = 0; i < nports && i < TK_MAX_PORTS; i++) {
        if (ports[i] <= 0) continue;
        char pb[8];
        snprintf(pb, sizeof(pb), "%d", ports[i]);

        const char *a_del_in[] = {"-w", "-D", "INPUT", "-p", "udp", "--dport", pb, "-j", "TK_IN", NULL};
        const char *a_del_out[] = {"-w", "-D", "OUTPUT", "-p", "udp", "--sport", pb, "-j", "TK_OUT", NULL};
        ipt(bin, a_del_in);
        ipt(bin, a_del_out);

        const char *a_add_in[] = {"-w", "-A", "INPUT", "-p", "udp", "--dport", pb, "-j", "TK_IN", NULL};
        if (ipt(bin, a_add_in) == 0) added++;

        if (!owner_ok) {
            const char *a_add_out[] = {"-w", "-A", "OUTPUT", "-p", "udp", "--sport", pb, "-j", "TK_OUT", NULL};
            if (ipt(bin, a_add_out) == 0) {
                out_ok = 1;
                added++;
            }
        }
    }
    if (!out_ok && !added) return -1;
    if (!out_ok) return -1;
    return 0;
}

static void remove_one(const char *bin, int uid, const int *ports, int nports) {
    if (!bin || !*bin) return;
    char uidb[16];
    snprintf(uidb, sizeof(uidb), "%d", uid);

    const char *a_d1[] = {"-w", "-D", "TK_OUT", "-j", "DROP", NULL};
    const char *a_d2[] = {"-w", "-D", "TK_IN", "-j", "DROP", NULL};
    ipt(bin, a_d1);
    ipt(bin, a_d2);
    if (uid > 0) {
        const char *a_jump[] = {"-w", "-D", "OUTPUT", "-m", "owner", "--uid-owner", uidb,
                                "-p", "udp", "-j", "TK_OUT", NULL};
        ipt(bin, a_jump);
    }
    for (int i = 0; i < nports && i < TK_MAX_PORTS; i++) {
        if (ports[i] <= 0) continue;
        char pb[8];
        snprintf(pb, sizeof(pb), "%d", ports[i]);
        const char *a_in[] = {"-w", "-D", "INPUT", "-p", "udp", "--dport", pb, "-j", "TK_IN", NULL};
        const char *a_out[] = {"-w", "-D", "OUTPUT", "-p", "udp", "--sport", pb, "-j", "TK_OUT", NULL};
        ipt(bin, a_in);
        ipt(bin, a_out);
    }
    const char *a_f1[] = {"-w", "-F", "TK_OUT", NULL};
    const char *a_x1[] = {"-w", "-X", "TK_OUT", NULL};
    const char *a_f2[] = {"-w", "-F", "TK_IN", NULL};
    const char *a_x2[] = {"-w", "-X", "TK_IN", NULL};
    ipt(bin, a_f1);
    ipt(bin, a_x1);
    ipt(bin, a_f2);
    ipt(bin, a_x2);
}

int tk_lag_install(tk_lag *l, int uid, const int *ports, int nports) {
    if (!l || uid <= 0) return -1;
    if (l->installed) tk_lag_remove(l);
    l->err[0] = 0;
    l->owner_ok = 0;

    int ok4 = 0, ok6 = 0;
    if (l->v4 && install_one(l->bin4, uid, ports, nports) == 0) ok4 = 1;
    if (l->v6) {
        if (install_one(l->bin6, uid, ports, nports) == 0) ok6 = 1;
        else remove_one(l->bin6, uid, ports, nports);
    }
    if (!ok4 && !ok6) {
        if (!l->v4 && !l->v6) snprintf(l->err, sizeof(l->err), "khong thay iptables");
        else if (nports <= 0) snprintf(l->err, sizeof(l->err), "chua co cong UDP game");
        else snprintf(l->err, sizeof(l->err), "iptables that bai");
        l->uid = 0;
        l->installed = 0;
        l->nports = 0;
        l->drop_out = 0;
        l->drop_in = 0;
        return -1;
    }
    l->uid = uid;
    l->installed = 1;
    l->owner_ok = 1;
    l->drop_out = 0;
    l->drop_in = 0;
    l->nports = 0;
    for (int i = 0; i < nports && i < TK_MAX_PORTS; i++) {
        if (ports[i] > 0) l->ports[l->nports++] = ports[i];
    }
    return 0;
}

static void set_drop_one(const char *bin, int in_chain, int on) {
    if (!bin || !*bin) return;
    if (in_chain) {
        if (on) {
            const char *a[] = {"-w", "-I", "TK_IN", "1", "-j", "DROP", NULL};
            ipt(bin, a);
        } else {
            const char *a[] = {"-w", "-D", "TK_IN", "-j", "DROP", NULL};
            ipt(bin, a);
        }
    } else {
        if (on) {
            const char *a[] = {"-w", "-I", "TK_OUT", "1", "-j", "DROP", NULL};
            ipt(bin, a);
        } else {
            const char *a[] = {"-w", "-D", "TK_OUT", "-j", "DROP", NULL};
            ipt(bin, a);
        }
    }
}

void tk_lag_set_drop(tk_lag *l, int out, int in) {
    if (!l) return;
    out = out ? 1 : 0;
    in = in ? 1 : 0;
    if (!l->installed) {
        l->drop_out = 0;
        l->drop_in = 0;
        return;
    }
    if (out != l->drop_out) {
        if (l->v4) set_drop_one(l->bin4, 0, out);
        if (l->v6) set_drop_one(l->bin6, 0, out);
        l->drop_out = out;
    }
    if (in != l->drop_in) {
        if (l->v4) set_drop_one(l->bin4, 1, in);
        if (l->v6) set_drop_one(l->bin6, 1, in);
        l->drop_in = in;
    }
}

void tk_lag_remove(tk_lag *l) {
    if (!l) return;
    if (l->installed) {
        tk_lag_set_drop(l, 0, 0);
        if (l->v4) remove_one(l->bin4, l->uid, l->ports, l->nports);
        if (l->v6) remove_one(l->bin6, l->uid, l->ports, l->nports);
    }
    l->installed = 0;
    l->uid = 0;
    l->nports = 0;
    l->drop_out = 0;
    l->drop_in = 0;
}
