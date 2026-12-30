package com.telekill.menu;

import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.VpnService;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Engine lag KHÔNG CẦN ROOT: dùng VpnService (tun cục bộ, không server ngoài).
 *
 * - Chỉ bắt lưu lượng của đúng app game (addAllowedApplication com.garena.ffvn).
 * - Hỗ trợ cả IPv4 và IPv6.
 * - Tự relay UDP (gameplay/KCP/DNS) và TCP (đăng nhập, lobby) trong userspace bằng socket được protect().
 * - Áp lịch lag giống engine root: Fake Lag / TeleKill drop chiều OUT, Freeze drop cả OUT + IN.
 * - Ghi thống kê vào vpn.log + status.txt để chẩn đoán.
 */
public final class LagVpnService extends VpnService {

    private static final String ACTION_STOP = "com.telekill.menu.VPN_STOP";

    private volatile boolean running = false;
    private ParcelFileDescriptor tun;
    private Thread tunThread;
    private final Object tunWriteLock = new Object();
    private FileInputStream tunIn;
    private FileOutputStream tunOut;

    private final Object stateLock = new Object();
    private boolean onF, onT, onZ;
    private long sinceF, sinceT, sinceZ;
    private long lastStateCheck = 0;
    private long flDrop = 800, flPass = 250;
    private long tkDrop = 950, tkPass = 50;
    private long fzDrop = 900, fzPass = 150;
    private long cfgMtime = -1;
    private long lastCfgCheck = 0;
    private File cfgFile, stateFile;

    private final ConcurrentHashMap<String, UdpFlow> udpFlows = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, TcpFlow> tcpFlows = new ConcurrentHashMap<>();
    private final AtomicInteger ipId = new AtomicInteger(1);
    private final AtomicLong nTun = new AtomicLong();
    private final AtomicLong nUdpOut = new AtomicLong();
    private final AtomicLong nUdpDrop = new AtomicLong();
    private final AtomicLong nInFw = new AtomicLong();
    private final AtomicLong nInDrop = new AtomicLong();
    private final AtomicLong nTcp = new AtomicLong();
    private volatile String statusNote = "starting";
    private long lastStatLog = 0;

    @Override
    public void onCreate() {
        super.onCreate();
        stateFile = new File(getFilesDir(), StateStore.STATE_FILE);
        cfgFile = new File(getFilesDir(), StateStore.LAG_FILE);
        //noinspection ResultOfMethodCallIgnored
        new File(getFilesDir(), "vpn.log").delete();
        log("onCreate");
        loadCfg();
    }

    private void log(String s) {
        try {
            File f = new File(getFilesDir(), "vpn.log");
            if (f.length() > 24000) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
            try (FileOutputStream fo = new FileOutputStream(f, true)) {
                fo.write(("[" + (System.currentTimeMillis() / 1000 % 100000) + "] " + s + "\n")
                        .getBytes(StandardCharsets.UTF_8));
            }
            //noinspection ResultOfMethodCallIgnored
            f.setReadable(true, false);
        } catch (Exception ignored) {
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        log("onStartCommand action=" + (intent != null ? intent.getAction() : "null"));
        try {
            if (intent != null && ACTION_STOP.equals(intent.getAction())) {
                stopTunnel();
                stopSelf();
                return START_NOT_STICKY;
            }
            if (!running) {
                running = true;
                tunThread = new Thread(this::runTunnel, "telekill-vpn");
                tunThread.start();
                Thread st = new Thread(() -> {
                    while (running) {
                        refreshStateSafe();
                        writeStatus();
                        try {
                            Thread.sleep(400);
                        } catch (InterruptedException e) {
                            break;
                        }
                    }
                    writeStatus();
                }, "vpn-status");
                st.setDaemon(true);
                st.start();
            }
        } catch (Throwable t) {
            statusNote = "start err: " + t;
            log("onStartCommand err: " + t);
        }
        return START_STICKY;
    }

    @Override
    public void onRevoke() {
        stopTunnel();
        stopSelf();
    }

    @Override
    public void onDestroy() {
        log("onDestroy");
        stopTunnel();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void stopTunnel() {
        running = false;
        try {
            if (tun != null) tun.close();
        } catch (Exception ignored) {
        }
        tun = null;
        for (UdpFlow f : udpFlows.values()) f.close();
        udpFlows.clear();
        for (TcpFlow f : tcpFlows.values()) f.close();
        tcpFlows.clear();
        if (tunThread != null) {
            try {
                tunThread.interrupt();
            } catch (Exception ignored) {
            }
            tunThread = null;
        }
    }

    // =====================================================================================
    //  Tunnel
    // =====================================================================================

    private void runTunnel() {
        try {
            log("tunnel: build vpn");
            Builder b = new Builder();
            b.setSession("Telekill Lag");
            b.addAddress("10.66.0.1", 32);
            b.addRoute("0.0.0.0", 0);
            b.addAddress("fd00:66::1", 128);
            b.addRoute("::", 0);
            b.setMtu(1500);
            b.addAllowedApplication(RootShell.TARGET_PKG);
            ParcelFileDescriptor p = b.establish();
            if (p == null) {
                statusNote = "VPN establish null";
                log("tunnel: establish tra ve null");
                return;
            }
            log("tunnel: established fd=" + p.getFd());
            tun = p;
            tunIn = new FileInputStream(p.getFileDescriptor());
            tunOut = new FileOutputStream(p.getFileDescriptor());
            statusNote = "ok";
            byte[] buf = new byte[32767];
            while (running) {
                int n;
                try {
                    n = tunIn.read(buf);
                } catch (Exception e) {
                    break;
                }
                if (n <= 0) break;
                nTun.incrementAndGet();
                try {
                    handlePacket(buf, n);
                } catch (Throwable ignored) {
                }
            }
        } catch (PackageManager.NameNotFoundException e) {
            statusNote = "chua cai Free Fire VN";
            log("tunnel: NameNotFoundException (chua cai game)");
        } catch (SecurityException e) {
            statusNote = "chua duoc cap quyen VPN";
            log("tunnel: SecurityException " + e);
        } catch (Throwable t) {
            statusNote = "vpn err: " + t;
            log("tunnel: Throwable " + t);
        } finally {
            log("tunnel: end note=" + statusNote);
            try {
                if (tun != null) tun.close();
            } catch (Exception ignored) {
            }
            tun = null;
            for (UdpFlow f : udpFlows.values()) f.close();
            udpFlows.clear();
            for (TcpFlow f : tcpFlows.values()) f.close();
            tcpFlows.clear();
        }
    }

    private void handlePacket(byte[] b, int n) {
        int ver = (b[0] >> 4) & 0xf;
        if (ver == 4) {
            if (n < 20) return;
            int ihl = (b[0] & 0xf) * 4;
            if (ihl < 20 || n < ihl) return;
            int total = u16(b, 2);
            if (total < ihl || total > n) total = n;
            int proto = b[9] & 0xff;
            byte[] src = Arrays.copyOfRange(b, 12, 16);
            byte[] dst = Arrays.copyOfRange(b, 16, 20);
            l4(b, proto, ihl, total, src, dst);
        } else if (ver == 6) {
            if (n < 40) return;
            int plen = u16(b, 4);
            int next = b[6] & 0xff;
            int total = 40 + plen;
            if (total > n) total = n;
            byte[] src = Arrays.copyOfRange(b, 8, 24);
            byte[] dst = Arrays.copyOfRange(b, 24, 40);
            int off = 40;
            int guard = 0;
            while ((next == 0 || next == 43 || next == 60) && total >= off + 8 && guard++ < 4) {
                int hlen = (b[off + 1] & 0xff) * 8 + 8;
                next = b[off] & 0xff;
                off += hlen;
            }
            if (next == 44 || off >= total) return; // fragment / khong ho tro
            l4(b, next, off, total, src, dst);
        }
    }

    private void l4(byte[] b, int proto, int off, int total, byte[] src, byte[] dst) {
        if (proto == 17) {
            if (total < off + 8) return;
            int sp = u16(b, off);
            int dp = u16(b, off + 2);
            int ul = u16(b, off + 4);
            int p = off + 8;
            int len = ul >= 8 ? ul - 8 : 0;
            if (p + len > total) len = total - p;
            if (len < 0) len = 0;
            handleUdp(src, dst, sp, dp, b, p, len);
        } else if (proto == 6) {
            if (total < off + 20) return;
            nTcp.incrementAndGet();
            handleTcp(src, dst, b, off, total);
        }
    }

    // =====================================================================================
    //  Trạng thái mod / lịch lag (đọc state.cfg + lag.cfg như engine root)
    // =====================================================================================

    private long kvLong(String cfg, String key, long def) {
        if (cfg == null) return def;
        String[] lines = cfg.split("\n");
        for (String ln : lines) {
            int h = ln.indexOf('#');
            if (h >= 0) ln = ln.substring(0, h);
            int eq = ln.indexOf('=');
            if (eq <= 0) continue;
            if (ln.substring(0, eq).trim().equals(key)) {
                String v = ln.substring(eq + 1).trim();
                try {
                    return Long.parseLong(v);
                } catch (Exception e) {
                    return def;
                }
            }
        }
        return def;
    }

    private static long clamp(long v, long lo, long hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    private void loadCfg() {
        try {
            if (cfgFile == null || !cfgFile.exists()) return;
            long m = cfgFile.lastModified();
            if (m == cfgMtime) return;
            cfgMtime = m;
            String c = readSmall(cfgFile, 4096);
            flDrop = clamp(kvLong(c, "fakelag.drop_ms", 800), 10, 6000);
            flPass = clamp(kvLong(c, "fakelag.pass_ms", 250), 10, 6000);
            tkDrop = clamp(kvLong(c, "telekill.drop_ms", 950), 10, 6000);
            tkPass = clamp(kvLong(c, "telekill.pass_ms", 50), 10, 6000);
            fzDrop = clamp(kvLong(c, "freeze.drop_ms", 900), 10, 6000);
            fzPass = clamp(kvLong(c, "freeze.pass_ms", 150), 10, 6000);
        } catch (Exception ignored) {
        }
    }

    private static String readSmall(File f, int max) {
        if (f == null || !f.exists()) return "";
        try (InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[max];
            int n = in.read(buf);
            return n > 0 ? new String(buf, 0, n, StandardCharsets.UTF_8) : "";
        } catch (Exception e) {
            return "";
        }
    }

    private void refreshStateSafe() {
        synchronized (stateLock) {
            refreshStateLocked();
        }
    }

    private void refreshStateLocked() {
        long now = SystemClock.elapsedRealtime();
        if (now - lastStateCheck < 40) return;
        lastStateCheck = now;
        if (now - lastCfgCheck >= 1000) {
            lastCfgCheck = now;
            loadCfg();
        }
        String s = readSmall(stateFile, 2048);
        boolean f = kvLong(s, "fakelag", 0) != 0;
        boolean t = kvLong(s, "telekill", 0) != 0;
        boolean z = kvLong(s, "freeze", 0) != 0;
        if (f && !onF) sinceF = now;
        if (t && !onT) sinceT = now;
        if (z && !onZ) sinceZ = now;
        onF = f;
        onT = t;
        onZ = z;
    }

    private static boolean phase(long elapsed, long drop, long pass) {
        long cyc = drop + pass;
        if (cyc <= 0) return false;
        long t = elapsed % cyc;
        if (t < 0) t = -t;
        return t < drop;
    }

    private boolean dropOutbound() {
        synchronized (stateLock) {
            refreshStateLocked();
            long now = SystemClock.elapsedRealtime();
            if (onF && phase(now - sinceF, flDrop, flPass)) return true;
            return (onT && phase(now - sinceT, tkDrop, tkPass)) || (onZ && phase(now - sinceZ, fzDrop, fzPass));
        }
    }

    private boolean dropInbound() {
        synchronized (stateLock) {
            refreshStateLocked();
            long now = SystemClock.elapsedRealtime();
            return onZ && phase(now - sinceZ, fzDrop, fzPass);
        }
    }

    private void writeStatus() {
        try {
            File f = new File(getFilesDir(), "status.txt");
            File tmp = new File(getFilesDir(), "status.tmp");
            int fOn, tOn, zOn;
            synchronized (stateLock) {
                fOn = onF ? 1 : 0;
                tOn = onT ? 1 : 0;
                zOn = onZ ? 1 : 0;
            }
            String line = "attached=" + (running && tun != null ? 1 : 0) + " mode=vpn on=" + (fOn + tOn + zOn)
                    + " | F=" + fOn + " T=" + tOn + " Z=" + zOn
                    + " pkts=" + nTun.get() + " dO=" + nUdpDrop.get() + " dI=" + nInDrop.get()
                    + " | " + statusNote + "\n";
            try (FileOutputStream fo = new FileOutputStream(tmp)) {
                fo.write(line.getBytes(StandardCharsets.UTF_8));
            }
            //noinspection ResultOfMethodCallIgnored
            tmp.setReadable(true, false);
            //noinspection ResultOfMethodCallIgnored
            tmp.renameTo(f);

            long now = SystemClock.elapsedRealtime();
            if (now - lastStatLog >= 1500 && running && tun != null) {
                lastStatLog = now;
                log("stats tun=" + nTun.get() + " udpOut=" + nUdpOut.get() + " dropO=" + nUdpDrop.get()
                        + " inFw=" + nInFw.get() + " dropI=" + nInDrop.get() + " tcp=" + nTcp.get()
                        + " flowsU=" + udpFlows.size() + " flowsT=" + tcpFlows.size()
                        + " mods=" + fOn + tOn + zOn);
            }
        } catch (Exception ignored) {
        }
    }

    // =====================================================================================
    //  UDP relay (IPv4 + IPv6)
    // =====================================================================================

    private void handleUdp(byte[] src, byte[] dst, int sp, int dp, byte[] b, int off, int len) {
        if (dropOutbound()) {
            nUdpDrop.incrementAndGet();
            return;
        }
        nUdpOut.incrementAndGet();
        String key = ipKey(src) + ":" + sp + ">" + ipKey(dst) + ":" + dp;
        UdpFlow f = udpFlows.get(key);
        if (f == null) {
            f = new UdpFlow(key, src, sp, dst, dp);
            if (!f.open()) return;
            UdpFlow prev = udpFlows.putIfAbsent(key, f);
            if (prev != null) {
                f.close();
                f = prev;
            } else {
                f.start();
            }
        }
        f.send(b, off, len);
    }

    private final class UdpFlow {
        final String key;
        final byte[] clientIp;
        final int clientPort;
        final byte[] serverIp;
        final int serverPort;
        DatagramSocket sock;
        volatile boolean alive = true;

        UdpFlow(String key, byte[] cip, int cp, byte[] sip, int sp) {
            this.key = key;
            this.clientIp = cip;
            this.clientPort = cp;
            this.serverIp = sip;
            this.serverPort = sp;
        }

        boolean open() {
            try {
                sock = new DatagramSocket();
                if (!protect(sock)) {
                    sock.close();
                    sock = null;
                    return false;
                }
                sock.connect(InetAddress.getByAddress(serverIp), serverPort);
                return true;
            } catch (Exception e) {
                if (sock != null) sock.close();
                sock = null;
                return false;
            }
        }

        void start() {
            Thread rx = new Thread(() -> {
                byte[] rb = new byte[65535];
                DatagramPacket p = new DatagramPacket(rb, rb.length);
                while (alive && running) {
                    try {
                        sock.receive(p);
                    } catch (Exception e) {
                        break;
                    }
                    if (dropInbound()) {
                        nInDrop.incrementAndGet();
                        continue;
                    }
                    nInFw.incrementAndGet();
                    writeUdpPacket(serverIp, serverPort, clientIp, clientPort, rb, p.getLength());
                }
                close();
            }, "udp-rx");
            rx.setDaemon(true);
            rx.start();
        }

        void send(byte[] b, int off, int len) {
            try {
                DatagramSocket s = sock;
                if (s != null) s.send(new DatagramPacket(b, off, len));
            } catch (Exception ignored) {
            }
        }

        void close() {
            alive = false;
            try {
                if (sock != null) sock.close();
            } catch (Exception ignored) {
            }
            sock = null;
            udpFlows.remove(key, this);
        }
    }

    private void writeUdpPacket(byte[] srcIp, int srcPort, byte[] dstIp, int dstPort, byte[] payload, int len) {
        if (srcIp.length == 4) {
            int total = 28 + len;
            byte[] p = new byte[total];
            p[0] = 0x45;
            p[2] = (byte) (total >> 8);
            p[3] = (byte) total;
            int id = ipId.getAndIncrement() & 0xffff;
            p[4] = (byte) (id >> 8);
            p[5] = (byte) id;
            p[8] = 64;
            p[9] = 17;
            System.arraycopy(srcIp, 0, p, 12, 4);
            System.arraycopy(dstIp, 0, p, 16, 4);
            int ipck = (~fold(sumBytes(0, p, 0, 20))) & 0xffff;
            p[10] = (byte) (ipck >> 8);
            p[11] = (byte) ipck;
            p[20] = (byte) (srcPort >> 8);
            p[21] = (byte) srcPort;
            p[22] = (byte) (dstPort >> 8);
            p[23] = (byte) dstPort;
            int ulen = 8 + len;
            p[24] = (byte) (ulen >> 8);
            p[25] = (byte) ulen;
            p[26] = 0;
            p[27] = 0; // IPv4: checksum 0 = khong tinh
            if (len > 0) System.arraycopy(payload, 0, p, 28, len);
            writeTun(p, total);
        } else {
            int total = 48 + len;
            byte[] p = new byte[total];
            p[0] = 0x60;
            int plen = 8 + len;
            p[4] = (byte) (plen >> 8);
            p[5] = (byte) plen;
            p[6] = 17;
            p[7] = 64;
            System.arraycopy(srcIp, 0, p, 8, 16);
            System.arraycopy(dstIp, 0, p, 24, 16);
            p[40] = (byte) (srcPort >> 8);
            p[41] = (byte) srcPort;
            p[42] = (byte) (dstPort >> 8);
            p[43] = (byte) dstPort;
            p[44] = (byte) (plen >> 8);
            p[45] = (byte) plen;
            p[46] = 0;
            p[47] = 0;
            if (len > 0) System.arraycopy(payload, 0, p, 48, len);
            int sum = sumBytes(0, srcIp, 0, 16);
            sum = sumBytes(sum, dstIp, 0, 16);
            sum += plen;
            sum += 17;
            sum = sumBytes(sum, p, 40, plen);
            int ck = (~fold(sum)) & 0xffff;
            if (ck == 0) ck = 0xffff;
            p[46] = (byte) (ck >> 8);
            p[47] = (byte) ck;
            writeTun(p, total);
        }
    }

    // =====================================================================================
    //  TCP relay (userspace, gọn: đủ cho HTTP/API + lobby của game; IPv4 + IPv6)
    // =====================================================================================

    private void handleTcp(byte[] src, byte[] dst, byte[] b, int ihl, int total) {
        int sp = u16(b, ihl);
        int dp = u16(b, ihl + 2);
        int seq = s32(b, ihl + 4);
        int ack = s32(b, ihl + 8);
        int doff = ((b[ihl + 12] >> 4) & 0xf) * 4;
        int flags = b[ihl + 13] & 0x3f;
        int win = u16(b, ihl + 14);
        int dlen = total - (ihl + doff);
        if (dlen < 0) dlen = 0;

        String key = ipKey(src) + ":" + sp + ">" + ipKey(dst) + ":" + dp;
        TcpFlow f = tcpFlows.get(key);
        if (f == null) {
            if ((flags & 0x02) != 0 && (flags & 0x10) == 0) {
                f = new TcpFlow(key, src, sp, dst, dp);
                tcpFlows.put(key, f);
                f.onSyn(seq);
            } else {
                int rstSeq = ack;
                int rstAck = seq + dlen + (((flags & 0x02) != 0) ? 1 : 0) + (((flags & 0x01) != 0) ? 1 : 0);
                writeTcpPacket(dst, dp, src, sp, rstSeq, rstAck, 0x14, null, 0, 0);
            }
            return;
        }
        f.onClientPacket(seq, ack, flags, win, b, ihl + doff, dlen);
    }

    private final class TcpFlow {
        final String key;
        final byte[] clientIp;
        final int clientPort;
        final byte[] serverIp;
        final int serverPort;
        volatile boolean alive = true;
        int isn;
        int clientNextSeq;
        int serverSeq;
        int ackedSeq;
        int lastClientWin = 65535;
        boolean synAcked = false;
        boolean clientFin = false;
        boolean serverFin = false;
        Socket real;
        OutputStream realOut;
        InputStream realIn;

        TcpFlow(String key, byte[] cip, int cp, byte[] sip, int sp) {
            this.key = key;
            this.clientIp = cip;
            this.clientPort = cp;
            this.serverIp = sip;
            this.serverPort = sp;
        }

        void onSyn(int clientSeq) {
            clientNextSeq = clientSeq + 1;
            isn = 0x12340000 ^ (int) System.nanoTime();
            serverSeq = isn + 1;
            ackedSeq = isn;
            writeTcpPacket(serverIp, serverPort, clientIp, clientPort, isn, clientNextSeq, 0x12, null, 0, 0);
            startConnect();
        }

        void startConnect() {
            Thread t = new Thread(() -> {
                Socket s = new Socket();
                try {
                    if (!protect(s)) {
                        finishRst();
                        return;
                    }
                    s.connect(new InetSocketAddress(InetAddress.getByAddress(serverIp), serverPort), 8000);
                    s.setTcpNoDelay(true);
                    real = s;
                    realOut = s.getOutputStream();
                    realIn = s.getInputStream();
                    readServer();
                } catch (Exception e) {
                    try {
                        s.close();
                    } catch (Exception ignored) {
                    }
                    finishRst();
                }
            }, "tcp-conn");
            t.setDaemon(true);
            t.start();
        }

        void finishRst() {
            if (!alive) return;
            send(0x14, serverSeq, clientNextSeq, null, 0, 0);
            close();
        }

        synchronized void onClientPacket(int seq, int ack, int flags, int win, byte[] b, int off, int len) {
            if (!alive) return;
            if ((flags & 0x04) != 0) {
                close();
                return;
            }
            ackedSeq = ack;
            lastClientWin = win;
            if ((flags & 0x02) != 0 && len == 0) {
                if (!synAcked) {
                    writeTcpPacket(serverIp, serverPort, clientIp, clientPort, isn, clientNextSeq, 0x12, null, 0, 0);
                }
                return;
            }
            if ((flags & 0x10) != 0) synAcked = true;
            if (len > 0) {
                if (seq == clientNextSeq) {
                    if (realOut != null) {
                        try {
                            realOut.write(b, off, len);
                            realOut.flush();
                        } catch (Exception ignored) {
                        }
                    }
                    clientNextSeq += len;
                }
                send(0x10, serverSeq, clientNextSeq, null, 0, 0);
            }
            if ((flags & 0x01) != 0 && seq + len == clientNextSeq) {
                clientNextSeq += 1;
                send(0x11, serverSeq, clientNextSeq, null, 0, 0);
                clientFin = true;
                try {
                    if (real != null) real.shutdownOutput();
                } catch (Exception ignored) {
                }
                if (serverFin) close();
            }
            notifyAll();
        }

        void send(int flags, int seq, int ack, byte[] data, int off, int len) {
            writeTcpPacket(serverIp, serverPort, clientIp, clientPort, seq, ack, flags, data, off, len);
        }

        void readServer() {
            byte[] rb = new byte[8192];
            try {
                while (alive) {
                    int n = realIn.read(rb);
                    if (n < 0) break;
                    int sent = 0;
                    while (sent < n && alive) {
                        int chunk = Math.min(n - sent, 1460);
                        synchronized (this) {
                            long t0 = System.currentTimeMillis();
                            while (alive && (serverSeq - ackedSeq) > Math.max(4096, lastClientWin / 2)
                                    && System.currentTimeMillis() - t0 < 5000) {
                                wait(25);
                            }
                        }
                        if (!alive) break;
                        int s = serverSeq;
                        serverSeq += chunk;
                        send(0x18, s, clientNextSeq, rb, sent, chunk);
                        sent += chunk;
                    }
                }
            } catch (Exception ignored) {
            }
            if (alive) {
                serverFin = true;
                int s = serverSeq;
                serverSeq += 1;
                send(0x11, s, clientNextSeq, null, 0, 0);
                try {
                    Thread.sleep(1500);
                } catch (InterruptedException ignored) {
                }
                if (clientFin || alive) close();
            }
        }

        void close() {
            if (!alive) return;
            alive = false;
            try {
                if (real != null) real.close();
            } catch (Exception ignored) {
            }
            tcpFlows.remove(key, this);
            synchronized (this) {
                notifyAll();
            }
        }
    }

    private void writeTcpPacket(byte[] srcIp, int srcPort, byte[] dstIp, int dstPort,
                                int seq, int ack, int flags, byte[] payload, int off, int len) {
        boolean v6 = srcIp.length == 16;
        int ipH = v6 ? 40 : 20;
        int total = ipH + 20 + len;
        byte[] p = new byte[total];
        int ulen = 20 + len;
        if (!v6) {
            p[0] = 0x45;
            p[2] = (byte) (total >> 8);
            p[3] = (byte) total;
            int id = ipId.getAndIncrement() & 0xffff;
            p[4] = (byte) (id >> 8);
            p[5] = (byte) id;
            p[8] = 64;
            p[9] = 6;
            System.arraycopy(srcIp, 0, p, 12, 4);
            System.arraycopy(dstIp, 0, p, 16, 4);
            int ipck = (~fold(sumBytes(0, p, 0, 20))) & 0xffff;
            p[10] = (byte) (ipck >> 8);
            p[11] = (byte) ipck;
        } else {
            p[0] = 0x60;
            p[4] = (byte) (ulen >> 8);
            p[5] = (byte) ulen;
            p[6] = 6;
            p[7] = 64;
            System.arraycopy(srcIp, 0, p, 8, 16);
            System.arraycopy(dstIp, 0, p, 24, 16);
        }

        int t = ipH;
        p[t] = (byte) (srcPort >> 8);
        p[t + 1] = (byte) srcPort;
        p[t + 2] = (byte) (dstPort >> 8);
        p[t + 3] = (byte) dstPort;
        p[t + 4] = (byte) (seq >>> 24);
        p[t + 5] = (byte) (seq >>> 16);
        p[t + 6] = (byte) (seq >>> 8);
        p[t + 7] = (byte) seq;
        p[t + 8] = (byte) (ack >>> 24);
        p[t + 9] = (byte) (ack >>> 16);
        p[t + 10] = (byte) (ack >>> 8);
        p[t + 11] = (byte) ack;
        p[t + 12] = 0x50;
        p[t + 13] = (byte) flags;
        p[t + 14] = (byte) 0xff;
        p[t + 15] = (byte) 0xff;
        p[t + 16] = 0;
        p[t + 17] = 0;
        if (len > 0 && payload != null) System.arraycopy(payload, off, p, t + 20, len);

        int sum = sumBytes(0, srcIp, 0, srcIp.length);
        sum = sumBytes(sum, dstIp, 0, dstIp.length);
        sum += 6;
        sum += ulen;
        sum = sumBytes(sum, p, t, ulen);
        int tck = (~fold(sum)) & 0xffff;
        p[t + 16] = (byte) (tck >> 8);
        p[t + 17] = (byte) tck;
        writeTun(p, total);
    }

    // =====================================================================================
    //  Helpers
    // =====================================================================================

    private void writeTun(byte[] data, int len) {
        FileOutputStream out = tunOut;
        if (out == null) return;
        synchronized (tunWriteLock) {
            try {
                out.write(data, 0, len);
            } catch (Exception ignored) {
            }
        }
    }

    private static int u16(byte[] b, int off) {
        return ((b[off] & 0xff) << 8) | (b[off + 1] & 0xff);
    }

    private static int s32(byte[] b, int off) {
        return ((b[off] & 0xff) << 24) | ((b[off + 1] & 0xff) << 16)
                | ((b[off + 2] & 0xff) << 8) | (b[off + 3] & 0xff);
    }

    private static int sumBytes(int sum, byte[] b, int off, int len) {
        int i = off;
        int end = off + len;
        while (i + 1 < end) {
            sum += ((b[i] & 0xff) << 8) | (b[i + 1] & 0xff);
            i += 2;
        }
        if (i < end) sum += (b[i] & 0xff) << 8;
        return sum;
    }

    private static int fold(int sum) {
        while ((sum >> 16) != 0) sum = (sum & 0xffff) + (sum >> 16);
        return sum;
    }

    private static String ipKey(byte[] ip) {
        final char[] hex = "0123456789abcdef".toCharArray();
        char[] c = new char[ip.length * 2];
        for (int i = 0; i < ip.length; i++) {
            int v = ip[i] & 0xff;
            c[i * 2] = hex[v >> 4];
            c[i * 2 + 1] = hex[v & 15];
        }
        return new String(c);
    }
}
