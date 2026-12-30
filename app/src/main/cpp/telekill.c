#include <jni.h>

#include <errno.h>
#include <signal.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>

#include "kv.h"
#include "mem.h"
#include "mods.h"
#include "profile.h"

static void write_status(const char *dir, int attached, int pid, uint64_t base, const tk_profile *p,
                         const tk_stats *st) {
    char path[600], tmp[600];
    snprintf(path, sizeof(path), "%s/status.txt", dir);
    snprintf(tmp, sizeof(tmp), "%s/status.tmp", dir);
    FILE *f = fopen(tmp, "w");
    if (!f) return;
    fprintf(f, "attached=%d pid=%d base=0x%llx ready=%d acts=%d active=%d enemies=%d | %s | %s\n",
            attached, pid, (unsigned long long) base,
            st ? st->ready : p->ready_count, p->action_count, st ? st->active : 0,
            st ? st->enemy_count : 0,
            (st && st->note[0]) ? st->note : "-",
            p->summary);
    fclose(f);
    chmod(tmp, 0666);
    rename(tmp, path);
}

JNIEXPORT jint JNICALL Java_com_telekill_menu_RootDaemon_nativeRun(JNIEnv *env, jclass clazz,
                                                                   jstring jState, jstring jPkg) {
    (void) clazz;
    if (!jState || !jPkg) return -1;
    const char *sc = (*env)->GetStringUTFChars(env, jState, NULL);
    const char *pc = (*env)->GetStringUTFChars(env, jPkg, NULL);
    if (!sc || !pc) return -1;

    char dir[512], cfg_path[600];
    snprintf(dir, sizeof(dir), "%s", sc);
    char *slash = strrchr(dir, '/');
    if (slash && slash != dir) {
        *slash = 0;
    } else {
        snprintf(dir, sizeof(dir), "./");
    }
    snprintf(cfg_path, sizeof(cfg_path), "%s/offsets.cfg", dir);

    char state_path[520];
    snprintf(state_path, sizeof(state_path), "%s", sc);
    char pkg[160];
    snprintf(pkg, sizeof(pkg), "%s", pc);
    (*env)->ReleaseStringUTFChars(env, jState, sc);
    (*env)->ReleaseStringUTFChars(env, jPkg, pc);

    static tk_profile prof;
    static tk_kv state;
    memset(&prof, 0, sizeof(prof));
    memset(&state, 0, sizeof(state));

    tk_profile_load(&prof, cfg_path);
    struct stat sb;
    long cfg_mtime = -1;
    if (stat(cfg_path, &sb) == 0) cfg_mtime = (long) sb.st_mtime;

    int pid = 0;
    uint64_t base = 0, size = 0;
    int tick = 0;

    for (;;) {
        /* reload offsets.cfg khi file thay đổi */
        if (stat(cfg_path, &sb) == 0 && (long) sb.st_mtime != cfg_mtime) {
            tk_profile_load(&prof, cfg_path);
            cfg_mtime = (long) sb.st_mtime;
        }

        if (pid <= 0 || kill(pid, 0) != 0) {
            pid = tk_pid_of(pkg);
            base = 0;
            if (pid > 0) tk_mods_reset();
        }

        if (pid > 0 && (base == 0 || (tick % 120) == 0)) {
            if (tk_module_base(pid, "libil2cpp.so", &base, &size) != 0) base = 0;
        }

        tk_kv_load(&state, state_path);

        tk_stats st;
        memset(&st, 0, sizeof(st));
        if (pid > 0 && base > 0) {
            tk_apply_mods(pid, base, &prof, &state, &st);
            write_status(dir, 1, pid, base, &prof, &st);
        } else if ((tick % 20) == 0) {
            write_status(dir, 0, pid, base, &prof, NULL);
        }

        usleep(16000); /* ~60 Hz */
        tick++;
    }
    return 0;
}
