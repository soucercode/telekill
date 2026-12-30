package com.telekill.menu;

/**
 * Entry point chạy bằng: CLASSPATH=<base.apk> app_process /system/bin com.telekill.menu.RootDaemon <lib> <state> <pkg>
 * Chạy với uid 0 (root) nên đọc/ghi được bộ nhớ tiến trình game qua process_vm_readv/writev.
 */
public final class RootDaemon {

    public static native int nativeRun(String statePath, String packageName);

    public static void main(String[] args) {
        try {
            if (args.length < 3) {
                System.err.println("[telekill] usage: RootDaemon <libtelekill.so> <state.cfg> <package>");
                return;
            }
            System.err.println("[telekill] loading " + args[0]);
            System.load(args[0]);
            System.err.println("[telekill] native started, target=" + args[2]);
            nativeRun(args[1], args[2]);
        } catch (Throwable t) {
            t.printStackTrace();
        }
    }
}
