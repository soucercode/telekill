#include <jni.h>

#include <errno.h>
#include <signal.h>
#include <stdarg.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <time.h>
#include <unistd.h>

#include "kv.h"
#include "lag.h"
#include "proc.h"

#define TK_CLAMP(v, lo, hi) ((v) < (lo) ? (lo) : ((v) > (hi) ? (hi) : (v)))

static volatile sig_atomic_t g_stop = 0;

static void on_signal(int sig) {
    (void) sig;
    g_stop = 1;
}

static void logmsg(const char *fmt, ...) {
    va_list ap;
    va_start(ap, fmt);
    fprintf(stderr, "[telekill] ");
    vfprintf(stderr, fmt, ap);
    fprintf(stderr, "\n");
    fflush(stderr);
    va_end(ap);
}

static long long now_ms(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (long long) ts.tv_sec * 1000LL + (long long) (ts.tv_nsec / 1000000L);
}

static void write_status(const char *dir, int pid, int uid, int active, int dout, int din,
                         const tk_lag *lag, int on_f, int on_t, int on_z, const char *note) {
    char path[600], tmp[600];
    snprintf(path, sizeof(path), "%s/status.txt", dir);
    snprintf(tmp, sizeof(tmp), "%s/status.tmp", dir);
    FILE *f = fopen(tmp, "w");
    if (!f) return;
    fprintf(f,
            "attached=%d pid=%d uid=%d on=%d out=%d in=%d ports=%d | fakelag=%d telekill=%d freeze=%d | %s\n",
            (pid > 0 && uid >= 0) ? 1 : 0, pid, uid, active, dout, din,
            lag ? lag->nports : 0, on_f, on_t, on_z, note ? note : "-");
    fclose(f);
    chmod(tmp, 0666);
    rename(tmp, path);
}

typedef struct {
    int drop_ms;
    int pass_ms;
} tk_phase;

static tk_phase load_phase(const tk_kv *cfg, const char *prefix, int def_drop, int def_pass) {
    tk_phase ph;
    char k[64];
    snprintf(k, sizeof(k), "%s.drop_ms", prefix);
    ph.drop_ms = (int) TK_CLAMP(tk_kv_i64(cfg, k, def_drop), 10, 6000);
    snprintf(k, sizeof(k), "%s.pass_ms", prefix);
    ph.pass_ms = (int) TK_CLAMP(tk_kv_i64(cfg, k, def_pass), 10, 6000);
    return ph;
}

static int phase_drop(const tk_phase *ph, long long elapsed) {
    long long cyc = (long long) ph->drop_ms + (long long) ph->pass_ms;
    if (cyc <= 0) return 0;
    long long t = elapsed % cyc;
    if (t < 0) t = -t;
    return t < ph->drop_ms;
}

static int same_ports(const tk_lag *l, const int *ports, int nports) {
    if (l->nports != nports) return 0;
    for (int i = 0; i < nports; i++) {
        if (l->ports[i] != ports[i]) return 0;
    }
    return 1;
}

JNIEXPORT jint JNICALL Java_com_telekill_menu_RootDaemon_nativeRun(JNIEnv *env, jclass clazz,
                                                                   jstring jState, jstring jPkg) {
    (void) clazz;
    if (!jState || !jPkg) return -1;
    const char *sc = (*env)->GetStringUTFChars(env, jState, NULL);
    const char *pc = (*env)->GetStringUTFChars(env, jPkg, NULL);
    if (!sc || !pc) return -1;

    char dir[512], cfg_path[600], state_path[520], pkg[160];
    snprintf(dir, sizeof(dir), "%s", sc);
    char *slash = strrchr(dir, '/');
    if (slash && slash != dir) *slash = 0;
    else snprintf(dir, sizeof(dir), "./");
    snprintf(cfg_path, sizeof(cfg_path), "%s/lag.cfg", dir);
    snprintf(state_path, sizeof(state_path), "%s", sc);
    snprintf(pkg, sizeof(pkg), "%s", pc);
    (*env)->ReleaseStringUTFChars(env, jState, sc);
    (*env)->ReleaseStringUTFChars(env, jPkg, pc);

    signal(SIGTERM, on_signal);
    signal(SIGINT, on_signal);
    signal(SIGHUP, on_signal);

    static tk_kv state, cfg;
    memset(&state, 0, sizeof(state));
    memset(&cfg, 0, sizeof(cfg));
    struct stat sb;
    long cfg_mtime = -1;
    if (stat(cfg_path, &sb) == 0) {
        tk_kv_load(&cfg, cfg_path);
        cfg_mtime = (long) sb.st_mtime;
    }

    tk_lag lag;
    tk_lag_init(&lag);
    logmsg("started, iptables=%s ip6tables=%s target=%s", lag.v4 ? lag.bin4 : "none",
           lag.v6 ? lag.bin6 : "none", pkg);

    int pid = 0, uid = -1;
    int ports[TK_MAX_PORTS];
    int nports = 0;
    memset(ports, 0, sizeof(ports));
    long long next_scan = 0;
    long long last_status = 0;
    long long since_f = 0, since_t = 0, since_z = 0;
    int prev_f = 0, prev_t = 0, prev_z = 0;
    int seen_pid = -1;
    int was_active = 0;
    int prev_dout = 0, prev_din = 0;

    while (!g_stop) {
        long long now = now_ms();

        if (stat(cfg_path, &sb) == 0 && (long) sb.st_mtime != cfg_mtime) {
            tk_kv_load(&cfg, cfg_path);
            cfg_mtime = (long) sb.st_mtime;
        }
        tk_phase fl = load_phase(&cfg, "fakelag", 800, 250);
        tk_phase tk = load_phase(&cfg, "telekill", 950, 50);
        tk_phase fz = load_phase(&cfg, "freeze", 900, 150);

        tk_kv_load(&state, state_path);
        int on_f = tk_kv_i64(&state, "fakelag", 0) != 0;
        int on_t = tk_kv_i64(&state, "telekill", 0) != 0;
        int on_z = tk_kv_i64(&state, "freeze", 0) != 0;

        if (on_f && !prev_f) since_f = now;
        if (on_t && !prev_t) since_t = now;
        if (on_z && !prev_z) since_z = now;
        prev_f = on_f;
        prev_t = on_t;
        prev_z = on_z;
        int any = on_f || on_t || on_z;

        if (pid <= 0 || kill(pid, 0) != 0) {
            pid = tk_pid_of(pkg);
            uid = pid > 0 ? tk_uid_of(pid) : -1;
            next_scan = 0;
            if (pid != seen_pid) {
                seen_pid = pid;
                if (lag.installed) tk_lag_remove(&lag);
                if (pid > 0) logmsg("game pid=%d uid=%d", pid, uid);
                else logmsg("game chua chay (%s)", pkg);
            }
        }
        if (pid > 0 && uid < 0) uid = tk_uid_of(pid);

        if (pid > 0 && uid >= 0 && now >= next_scan) {
            int np[TK_MAX_PORTS];
            int nn = tk_game_udp_ports(pid, uid, np, TK_MAX_PORTS);
            for (int i = 1; i < nn; i++) {
                int v = np[i];
                int j = i - 1;
                while (j >= 0 && np[j] > v) {
                    np[j + 1] = np[j];
                    j--;
                }
                np[j + 1] = v;
            }
            if (lag.installed && (lag.uid != uid || !same_ports(&lag, np, nn))) {
                tk_lag_set_drop(&lag, 0, 0);
                tk_lag_remove(&lag);
                prev_dout = prev_din = 0;
            }
            memcpy(ports, np, sizeof(int) * (size_t) nn);
            nports = nn;
            next_scan = now + 1000;
        }

        int dout = 0, din = 0;
        if (on_f && phase_drop(&fl, now - since_f)) dout = 1;
        if (on_t && phase_drop(&tk, now - since_t)) dout = 1;
        if (on_z && phase_drop(&fz, now - since_z)) {
            dout = 1;
            din = 1;
        }

        if (any) {
            if (uid >= 0 && !lag.installed) {
                int rc = tk_lag_install(&lag, uid, ports, nports);
                if (rc == 0) logmsg("rules OK uid=%d ports=%d%s", uid, nports,
                                    lag.v4 ? "" : " (chi ip6tables)");
                else logmsg("rules FAILED: %s", lag.err[0] ? lag.err : "?");
                prev_dout = prev_din = 0;
            }
            if (lag.installed) {
                tk_lag_set_drop(&lag, dout, din);
                if (dout != prev_dout || din != prev_din) {
                    logmsg("drop out=%d in=%d", dout, din);
                    prev_dout = dout;
                    prev_din = din;
                }
            }
            was_active = 1;
        } else {
            if (lag.installed) {
                tk_lag_set_drop(&lag, 0, 0);
                tk_lag_remove(&lag);
                prev_dout = prev_din = 0;
                logmsg("mods off -> rules removed");
            }
            if (was_active) {
                logmsg("tat het mod");
                was_active = 0;
            }
        }

        if (now - last_status >= 250) {
            last_status = now;
            const char *note;
            if (pid <= 0 || uid < 0) note = "game chua chay";
            else if (lag.err[0]) note = lag.err;
            else if (any && !lag.installed) note = "chua cai duoc rule";
            else note = "ok";
            write_status(dir, pid, uid, (on_f ? 1 : 0) + (on_t ? 1 : 0) + (on_z ? 1 : 0),
                         lag.drop_out, lag.drop_in, &lag, on_f, on_t, on_z, note);
        }

        usleep(16000); /* ~60 Hz */
    }

    tk_lag_remove(&lag);
    logmsg("stopped");
    write_status(dir, 0, -1, 0, 0, 0, &lag, 0, 0, 0, "stopped");
    return 0;
}
