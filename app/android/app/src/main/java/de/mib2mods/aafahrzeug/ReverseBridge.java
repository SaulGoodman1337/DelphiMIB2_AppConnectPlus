package de.mib2mods.aafahrzeug;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayDeque;

/**
 * Listener for the aa-proxy-rs "companion reverse bridge" (log line
 * "WS remote=&lt;phone&gt;:9998 local=127.0.0.1:80"): the dongle itself connects to
 * the phone on TCP 9998 and pipes that connection to its own web server
 * (port 80, WebSocket /ws). Needed because Android Auto joins the dongle WLAN
 * with a WifiNetworkSpecifier: that network belongs to Android Auto only,
 * other apps cannot open sockets into it (log 05.12.2026: "kein Dongle im WLAN
 * gefunden", dongle log without a single "[ws] incoming ws message"). An
 * incoming connection on a listening socket works for every app.
 *
 * The listener runs for the whole app process. Accepted connections wait in a
 * small queue until DongleLink takes one and speaks the WebSocket upgrade over it;
 * when that WebSocket closes, the dongle connects again.
 *
 * Conflict: the aa-proxy companion app listens on the same port; only one of
 * both can get it (status then says so). Pure Java, host-tested.
 */
public final class ReverseBridge {
    public static final int PORT = 9998;
    /** aa-proxy-rs "companion reverse bridge HTTP": dongle connects to phone:9999, pipes to its port 80. */
    public static final int HTTP_PORT = 9999;
    /** aa-proxy-rs "companion reverse bridge SWUPDATE": dongle connects to phone:9997, pipes to swupdate 127.0.0.1:8080. */
    public static final int SWU_PORT = 9997;
    private static ReverseBridge instance;
    private static ReverseBridge httpInstance;
    private static ReverseBridge swuInstance;

    /** Called (on the accept thread) for every new connection from the dongle; set by LinkManager (1.0.52). */
    public static volatile Runnable onAccept;
    /**
     * Called (on the accept thread) when the dongle opens the HTTP bridge (9999) again after more
     * than 60 s without a connection, i.e. once per Android Auto session (and after long idle).
     * Set by App (Dongle-Bootbericht abholen, ab 1.0.53).
     */
    public static volatile Runnable onHttpSession;

    private final int port;
    private final ArrayDeque<Socket> queue = new ArrayDeque<>();
    private volatile String status = "noch nicht gestartet";
    private volatile long lastAccept;
    private volatile int accepted;
    private volatile ServerSocket server;
    private volatile boolean stop;

    ReverseBridge(int port) {
        this.port = port;
    }

    /** Starts the listener once per process (idempotent). */
    public static synchronized ReverseBridge get() {
        if (instance == null) {
            instance = new ReverseBridge(PORT);
            instance.start();
        }
        return instance;
    }

    /** Listener for the HTTP bridge (port 9999, dongle settings/status API), once per process. */
    public static synchronized ReverseBridge http() {
        if (httpInstance == null) {
            httpInstance = new ReverseBridge(HTTP_PORT);
            httpInstance.start();
        }
        return httpInstance;
    }

    /** Listener for the swupdate bridge (port 9997, Dongle-Update ueber die App), once per process. */
    public static synchronized ReverseBridge swupdate() {
        if (swuInstance == null) {
            swuInstance = new ReverseBridge(SWU_PORT);
            swuInstance.start();
        }
        return swuInstance;
    }

    void start() {
        Thread t = new Thread(this::loop, "reverse-bridge-" + port);
        t.setDaemon(true);
        t.start();
    }

    void shutdown() {
        stop = true;
        try { if (server != null) server.close(); } catch (IOException ignored) { }
        synchronized (queue) {
            for (Socket s : queue) try { s.close(); } catch (IOException ignored) { }
            queue.clear();
        }
    }

    private void loop() {
        while (!stop) {
            try (ServerSocket ss = new ServerSocket()) {
                ss.setReuseAddress(true);
                ss.bind(new InetSocketAddress(port));   // all interfaces, incl. the dongle WLAN
                server = ss;
                status = "wartet auf den Dongle (Port " + port + ")";
                while (!stop) {
                    Socket s = ss.accept();
                    s.setTcpNoDelay(true);
                    s.setKeepAlive(true);
                    long prev = lastAccept;
                    lastAccept = System.currentTimeMillis();
                    boolean newSession = port == HTTP_PORT && lastAccept - prev > 60_000;
                    accepted++;
                    status = "Dongle " + s.getInetAddress().getHostAddress() + " verbunden (Port " + port + ", " + accepted + " Verbindungen)";
                    synchronized (queue) {
                        queue.addLast(s);
                        while (queue.size() > 2) {      // keep the newest; old ones may be stale
                            try { queue.removeFirst().close(); } catch (IOException ignored) { }
                        }
                        queue.notifyAll();
                    }
                    Runnable cb = onAccept;
                    if (cb != null) try { cb.run(); } catch (RuntimeException ignored) { }
                    Runnable hs = onHttpSession;
                    if (newSession && hs != null) try { hs.run(); } catch (RuntimeException ignored) { }
                }
            } catch (IOException e) {
                if (stop) return;
                String m = String.valueOf(e.getMessage());
                status = m.contains("in use") || m.contains("EADDRINUSE")
                    ? "Port " + port + " belegt (aa-proxy Companion-App laeuft? bitte beenden)"
                    : "Port " + port + ": " + m;
                try { Thread.sleep(10_000); } catch (InterruptedException ie) { return; }
            }
        }
    }

    /** Next open connection from the dongle, waiting up to timeoutMs; null if none came. */
    public Socket take(long timeoutMs) {
        long end = System.currentTimeMillis() + timeoutMs;
        synchronized (queue) {
            for (;;) {
                while (!queue.isEmpty()) {
                    Socket s = queue.removeLast();
                    if (!s.isClosed()) return s;
                }
                long left = end - System.currentTimeMillis();
                if (left <= 0) return null;
                try { queue.wait(left); } catch (InterruptedException e) { return null; }
            }
        }
    }

    public String status() {
        return status;
    }

    public long lastAccept() {
        return lastAccept;
    }

    public int accepted() {
        return accepted;
    }
}
