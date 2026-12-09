package com.herbarium.home;

import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.VpnService;
import android.os.ParcelFileDescriptor;
import android.util.Log;

import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A VPN that only carries address lookups. Apps ask 10.111.0.2 for a site's address; blocked
 * sites get "no such site", everything else is passed on to the network's real DNS server.
 * No other traffic goes through it.
 */
public class DnsVpn extends VpnService {
    static final String STOP = "com.herbarium.home.STOP_VPN";
    static volatile boolean running;
    private static final String FAKE_DNS = "10.111.0.2";
    private ParcelFileDescriptor tun;
    private Thread reader;
    private final ExecutorService pool = Executors.newFixedThreadPool(24);

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && STOP.equals(intent.getAction())) {
            if (!State.locked(this)) { shutdown(); stopSelf(); }
            return START_NOT_STICKY;
        }
        if (tun == null) {
            try {
                tun = new Builder().setSession("Herbarium")
                        .addAddress("10.111.0.1", 32).addDnsServer(FAKE_DNS).addRoute(FAKE_DNS, 32)
                        // without this Android blocks every IPv6 connection, and on mobile data that is
                        // all of them (Google Fi gives the phone no IPv4 at all)
                        .allowFamily(android.system.OsConstants.AF_INET6)
                        .setBlocking(true).establish();
            } catch (Exception e) { Log.w(ClaususService.TAG, "vpn", e); }
            if (tun == null) return START_STICKY;
            running = true;
            reader = new Thread(this::readLoop, "clausus-dns");
            reader.start();
        }
        return START_STICKY;
    }

    @Override public void onRevoke() {
        // another VPN took over, or it was switched off; the service puts it back within 20 s while locked
        shutdown();
        super.onRevoke();
    }

    @Override public void onDestroy() { shutdown(); super.onDestroy(); }

    private synchronized void shutdown() {
        running = false;
        try { if (tun != null) tun.close(); } catch (Exception ignored) { /* closing anyway */ }
        tun = null;
        if (reader != null) reader.interrupt();
    }

    private void readLoop() {
        byte[] buf = new byte[32767];
        try (FileInputStream in = new FileInputStream(tun.getFileDescriptor());
             FileOutputStream out = new FileOutputStream(tun.getFileDescriptor())) {
            while (running) {
                int n = in.read(buf);
                if (n <= 0) continue;
                final byte[] pkt = java.util.Arrays.copyOf(buf, n);
                pool.execute(() -> handle(pkt, out));
            }
        } catch (Exception e) {
            if (running) Log.w(ClaususService.TAG, "dns loop", e);
        }
    }

    // ---------------------------------------------------------------- one lookup
    private void handle(byte[] p, FileOutputStream out) {
        try {
            if ((p[0] >> 4) != 4 || p[9] != 17) return;                  // IPv4 UDP only
            int ihl = (p[0] & 0x0f) * 4;
            int dport = ((p[ihl + 2] & 0xff) << 8) | (p[ihl + 3] & 0xff);
            if (dport != 53) return;
            int udpLen = ((p[ihl + 4] & 0xff) << 8) | (p[ihl + 5] & 0xff);
            int dnsOff = ihl + 8, dnsLen = Math.min(udpLen - 8, p.length - dnsOff);
            byte[] q = java.util.Arrays.copyOfRange(p, dnsOff, dnsOff + dnsLen);
            String name = qname(q);
            byte[] answer;
            boolean locked = State.locked(this);
            String safeTarget = locked && name != null ? Lists.get(this).safe.get(name.toLowerCase()) : null;
            if (name != null && locked && (State.blockedDomain(this, name) || name.equalsIgnoreCase("use-application-dns.net"))) {
                answer = nxdomain(q);       // "use-application-dns.net" tells Firefox to stop using its own DNS-over-HTTPS
            } else if (safeTarget != null) {
                answer = safeSearch(q, safeTarget);   // e.g. google.com → forcesafesearch.google.com
                if (answer == null) return;
            } else {
                answer = forward(q);
                if (answer == null) return;
            }
            byte[] reply = udpReply(p, ihl, answer);
            synchronized (out) { out.write(reply); }
        } catch (Exception e) {
            Log.d(ClaususService.TAG, "lookup", e);
        }
    }

    private final java.util.Map<String, byte[]> safeIps = new java.util.concurrent.ConcurrentHashMap<>();

    /** Answer an A lookup with the safe-search server's address; other record types get an empty answer. */
    private byte[] safeSearch(byte[] q, String target) {
        int end = 12; while (end < q.length && q[end] != 0) end += (q[end] & 0xff) + 1;
        int qtype = end + 2 < q.length ? ((q[end + 1] & 0xff) << 8) | (q[end + 2] & 0xff) : 0;
        int qEnd = end + 5;                       // name + 0 + type(2) + class(2)
        if (qEnd > q.length) return null;
        boolean a = qtype == 1 || qtype == 28;          // A, or AAAA (on mobile data only IPv6 works)
        int len = qtype == 28 ? 16 : 4;
        String key = target + "/" + qtype;
        byte[] ip = null;
        if (a) {
            ip = safeIps.get(key);
            if (ip == null) {
                ip = safeAddress(target, qtype == 28);
                if (ip != null) safeIps.put(key, ip);
                else if (qtype == 1) return null;          // try again next time
                else a = false;                            // no IPv6 for it: an empty answer
            }
        }
        byte[] r = new byte[qEnd + (a ? 12 + len : 0)];
        System.arraycopy(q, 0, r, 0, qEnd);
        r[2] = (byte) (0x80 | (q[2] & 0x79)); r[3] = (byte) 0x80;   // a normal answer
        r[6] = 0; r[7] = (byte) (a ? 1 : 0); r[8] = r[9] = r[10] = r[11] = 0;
        if (a) {
            int i = qEnd;
            r[i++] = (byte) 0xc0; r[i++] = 0x0c;        // the name from the question
            r[i++] = 0; r[i++] = (byte) qtype; r[i++] = 0; r[i++] = 1; // type A or AAAA, class IN
            r[i++] = 0; r[i++] = 0; r[i++] = 0x01; r[i++] = 0x2c;   // TTL 300 s
            r[i++] = 0; r[i++] = (byte) len; System.arraycopy(ip, 0, r, i, len);
        }
        return r;
    }

    private static String qname(byte[] q) {
        if (q.length < 13) return null;
        StringBuilder sb = new StringBuilder(); int i = 12;
        while (i < q.length) {
            int len = q[i] & 0xff;
            if (len == 0) break;
            if ((len & 0xc0) != 0 || i + 1 + len > q.length) return null;
            if (sb.length() > 0) sb.append('.');
            sb.append(new String(q, i + 1, len, java.nio.charset.StandardCharsets.US_ASCII));
            i += 1 + len;
        }
        return sb.toString();
    }

    private static byte[] nxdomain(byte[] q) {
        byte[] r = q.clone();
        r[2] = (byte) (0x80 | (q[2] & 0x79));   // QR=1, keep opcode + RD
        r[3] = (byte) 0x83;                      // RA=1, RCODE=3 (no such name)
        r[6] = r[7] = r[8] = r[9] = r[10] = r[11] = 0;
        return r;
    }

    /** The safe-search server's address, looked up on the real network (not through this VPN). */
    private byte[] safeAddress(String target, boolean v6) {
        for (Network n : realNetworks()) {
            try {
                for (InetAddress x : n.getAllByName(target))
                    if (v6 ? x instanceof java.net.Inet6Address : x instanceof Inet4Address) return x.getAddress();
            } catch (Exception x) { Problems.note("DnsVpn.safeAddress", x); }
        }
        return null;
    }

    private byte[] forward(byte[] q) {
        for (Upstream u : upstream()) {
            try (DatagramSocket s = new DatagramSocket()) {
                protect(s);                                  // keep this socket outside our own VPN
                if (u.net != null) try { u.net.bindSocket(s); } catch (Exception x) { Problems.note("DnsVpn.forward", x); }   // and on the network that owns this server
                s.setSoTimeout(1500);
                s.send(new DatagramPacket(q, q.length, u.dns, 53));
                byte[] buf = new byte[4096];
                DatagramPacket r = new DatagramPacket(buf, buf.length);
                for (int tries = 0; tries < 3; tries++) {
                    s.receive(r);
                    if (r.getLength() >= 2 && buf[0] == q[0] && buf[1] == q[1]) return java.util.Arrays.copyOf(buf, r.getLength());
                }
            } catch (java.net.SocketTimeoutException x) {
                noteTimeout(x);                              // a slow server on a weak connection: normal, the phone asks again
            } catch (Exception x) { Problems.note("DnsVpn.forward", x); }
        }
        return null;
    }

    /** At most one timeout line per 10 minutes, so a flaky connection can't fill the problem record and push real problems out. */
    private static volatile long lastTimeoutNote;
    private static void noteTimeout(Exception x) {
        long now = System.currentTimeMillis();
        if (now - lastTimeoutNote < 10 * 60_000L) return;
        lastTimeoutNote = now;
        Problems.note("DnsVpn.forward", x);
    }

    private static final class Upstream {
        final Network net; final InetAddress dns;
        Upstream(Network n, InetAddress d) { net = n; dns = d; }
    }

    /** Networks that reach the internet, working ones first, Wi-Fi before mobile data. */
    private java.util.List<Network> realNetworks() {
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        java.util.List<Network> good = new java.util.ArrayList<>(), rest = new java.util.ArrayList<>();
        for (Network n : cm.getAllNetworks()) {
            android.net.NetworkCapabilities nc = cm.getNetworkCapabilities(n);
            if (nc == null || nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN)) continue;
            if (!nc.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue;
            boolean ok = nc.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED);
            boolean wifi = nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI);
            java.util.List<Network> to = ok ? good : rest;
            if (wifi) to.add(0, n); else to.add(n);
        }
        good.addAll(rest);
        return good;
    }

    /** Each network's own DNS servers, bound to that network, then public ones as a last resort. */
    private java.util.List<Upstream> upstream() {
        java.util.List<Upstream> out = new java.util.ArrayList<>();
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        java.util.List<Network> nets = realNetworks();
        for (Network n : nets) {
            LinkProperties lp = cm.getLinkProperties(n);
            if (lp == null) continue;
            for (InetAddress a : lp.getDnsServers()) out.add(new Upstream(n, a));
        }
        Network first = nets.isEmpty() ? null : nets.get(0);
        try {
            out.add(new Upstream(first, InetAddress.getByName("1.1.1.1")));
            out.add(new Upstream(first, InetAddress.getByName("2606:4700:4700::1111")));
        } catch (Exception x) { Problems.note("DnsVpn.upstream", x); }
        return out;
    }

    /** Wrap a DNS answer in an IPv4/UDP packet going back to whoever asked. */
    private static byte[] udpReply(byte[] req, int ihl, byte[] dns) {
        int total = 20 + 8 + dns.length;
        byte[] r = new byte[total];
        r[0] = 0x45; r[2] = (byte) (total >> 8); r[3] = (byte) total; r[6] = 0x40; r[8] = 64; r[9] = 17;
        System.arraycopy(req, 16, r, 12, 4);   // src = their destination
        System.arraycopy(req, 12, r, 16, 4);   // dst = their source
        int sum = 0;
        for (int i = 0; i < 20; i += 2) sum += ((r[i] & 0xff) << 8) | (r[i + 1] & 0xff);
        while ((sum >> 16) != 0) sum = (sum & 0xffff) + (sum >> 16);
        sum = ~sum; r[10] = (byte) (sum >> 8); r[11] = (byte) sum;
        r[20] = req[ihl + 2]; r[21] = req[ihl + 3];   // src port = 53
        r[22] = req[ihl];     r[23] = req[ihl + 1];   // dst port = theirs
        int ulen = 8 + dns.length; r[24] = (byte) (ulen >> 8); r[25] = (byte) ulen;   // checksum 0 = none (allowed on IPv4)
        System.arraycopy(dns, 0, r, 28, dns.length);
        return r;
    }
}
