package com.sky75.sonocast.core;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

/**
 * Tiny HTTP server that serves the live PCM as an endless WAV file.
 * Every connected speaker gets its own queue; slow clients drop old audio instead of lagging.
 */
public final class WavStreamServer {

    public interface Listener { void onClientsChanged(int count); }

    public static final String PATH = "/stream.wav";

    private final int port;
    private final int sampleRate;
    private final int channels;
    private final long dataLen;
    private volatile Listener listener;
    private volatile int bufferMs = 800;
    public volatile int underruns;

    private ServerSocket serverSocket;
    private Thread acceptThread;
    private volatile boolean running;
    private final CopyOnWriteArrayList<Client> clients = new CopyOnWriteArrayList<>();

    public WavStreamServer(int port, int sampleRate, int channels) {
        this.port = port;
        this.sampleRate = sampleRate;
        this.channels = channels;
        int blockAlign = channels * 2;
        // Max size a WAV header can describe (~6.7 h at 44.1 kHz stereo).
        this.dataLen = ((0xFFFFFFFFL - 36L) / blockAlign) * blockAlign;
    }

    public void setListener(Listener l) { listener = l; }

    /** Audio held back before sending, so Wi-Fi hiccups don't reach the speaker. */
    public void setBufferMs(int ms) { bufferMs = Math.max(100, Math.min(5000, ms)); }

    public int getPort() { return serverSocket != null ? serverSocket.getLocalPort() : port; }

    public int clientCount() { return clients.size(); }

    public synchronized void start() throws IOException {
        if (running) return;
        serverSocket = new ServerSocket();
        serverSocket.setReuseAddress(true);
        serverSocket.bind(new InetSocketAddress(port));
        running = true;
        acceptThread = new Thread(new Runnable() { @Override public void run() { acceptLoop(); } }, "SonoCast-http");
        acceptThread.start();
    }

    public synchronized void stop() {
        running = false;
        try { if (serverSocket != null) serverSocket.close(); } catch (IOException ignored) { }
        for (Client c : clients) c.close();
        clients.clear();
        notifyClients();
    }

    /** Push captured audio (interleaved 16-bit). Never blocks. */
    public void write(short[] pcm, int len) {
        if (clients.isEmpty()) return;
        byte[] bytes = new byte[len * 2];
        for (int i = 0, j = 0; i < len; i++) {
            short s = pcm[i];
            bytes[j++] = (byte) s;
            bytes[j++] = (byte) (s >> 8);
        }
        final int maxBytes = (bufferMs + 1500) * (sampleRate * channels * 2 / 1000);
        for (Client c : clients) c.offer(bytes, maxBytes);
    }

    private void acceptLoop() {
        while (running) {
            try {
                Socket s = serverSocket.accept();
                Thread t = new Thread(new Runnable() { @Override public void run() { handle(s); } }, "SonoCast-client");
                t.start();
            } catch (IOException e) {
                if (!running) return;
            }
        }
    }

    private void handle(Socket socket) {
        Client client = null;
        long opened = System.currentTimeMillis();
        long sentTotal = 0;
        String who = String.valueOf(socket.getInetAddress() == null ? "?" : socket.getInetAddress().getHostAddress());
        String why = "closed";
        try {
            socket.setSoTimeout(8000);
            socket.setTcpNoDelay(true);
            InputStream in = new BufferedInputStream(socket.getInputStream());
            String requestLine = readLine(in);
            if (requestLine == null) { socket.close(); return; }
            String range = null, ua = null;
            String line;
            while ((line = readLine(in)) != null && !line.isEmpty()) {
                int c = line.indexOf(':');
                if (c <= 0) continue;
                String k = line.substring(0, c).trim().toLowerCase(java.util.Locale.ROOT);
                String v = line.substring(c + 1).trim();
                if (k.equals("range")) range = v;
                else if (k.equals("user-agent")) ua = v;
            }
            String[] parts = requestLine.split(" ");
            String method = parts.length > 0 ? parts[0] : "";
            String path = parts.length > 1 ? parts[1] : "";
            OutputStream out = socket.getOutputStream();
            log(method + " " + path + (range != null ? "  range=" + range : "") + (ua != null ? "  ua=" + ua : ""));

            if (!path.startsWith(PATH)) {
                out.write(("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                        .getBytes(StandardCharsets.US_ASCII));
                out.flush();
                socket.close();
                return;
            }

            long total = dataLen + 44;
            long startByte = 0;
            if (range != null && range.toLowerCase(java.util.Locale.ROOT).startsWith("bytes=")) {
                try {
                    String r = range.substring(6).split("-")[0].trim();
                    if (!r.isEmpty()) startByte = Long.parseLong(r);
                } catch (NumberFormatException ignored) { }
            }
            if (startByte >= total) {
                out.write(("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */" + total
                        + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                out.flush();
                socket.close();
                return;
            }
            boolean partial = startByte > 0;
            StringBuilder h = new StringBuilder();
            h.append(partial ? "HTTP/1.1 206 Partial Content\r\n" : "HTTP/1.1 200 OK\r\n");
            h.append("Content-Type: audio/wav\r\n");
            h.append("Content-Length: ").append(total - startByte).append("\r\n");
            if (partial) h.append("Content-Range: bytes ").append(startByte).append('-').append(total - 1).append('/').append(total).append("\r\n");
            h.append("Accept-Ranges: bytes\r\n");
            h.append("Cache-Control: no-cache, no-store\r\n");
            h.append("transferMode.dlna.org: Streaming\r\n");
            h.append("contentFeatures.dlna.org: DLNA.ORG_OP=00;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000\r\n");
            h.append("icy-name: SonoCast\r\n");
            h.append("Server: SonoCast/1.0\r\n");
            h.append("Connection: close\r\n\r\n");
            out.write(h.toString().getBytes(StandardCharsets.US_ASCII));
            if (method.equalsIgnoreCase("HEAD")) {
                out.flush();
                socket.close();
                return;
            }
            if (startByte < 44) {
                byte[] hdr = wavHeader(sampleRate, channels, dataLen);
                out.write(hdr, (int) startByte, 44 - (int) startByte);
            }
            out.flush();
            socket.setSoTimeout(0);

            client = new Client(socket);
            clients.add(client);
            notifyClients();

            final int bytesPerMs = sampleRate * channels * 2 / 1000;
            final int prefill = bufferMs * bytesPerMs;
            final byte[] silence = new byte[20 * bytesPerMs];
            long remaining = total - Math.max(startByte, 44);
            long sent = 0;
            boolean buffering = true;
            boolean first = true;
            long waitStart = System.currentTimeMillis();
            while (running && !client.closed && sent < remaining) {
                if (buffering) {
                    // 1.3.12: first fill waits for the full cushion; after a gap resume at ~1.5 s so the next 1 s capture stall is hidden
                    if (client.queued.get() >= (first ? prefill : Math.min(prefill, 200 * bytesPerMs))) {
                        buffering = false;
                        first = false;
                    } else if (first && System.currentTimeMillis() - waitStart < bufferMs + 1500L) {
                        Thread.sleep(10);       // initial fill: wait quietly for the cushion
                        continue;
                    } else {
                        // refilling after a stall: keep the speaker fed with short paced silence
                        int n = (int) Math.min(silence.length, remaining - sent);
                        out.write(silence, 0, n);
                        sent += n;
                        totalSent += n;
                        Thread.sleep(20);
                        first = false;
                        continue;
                    }
                }
                byte[] chunk = client.take(100);
                if (chunk == null) {            // ran dry -> refill the cushion
                    buffering = true;
                    underruns++;
                    continue;
                }
                int n = (int) Math.min(chunk.length, remaining - sent);
                out.write(chunk, 0, n);
                sent += n;
                totalSent += n;
            }
            sentTotal = sent;
            out.flush();
        } catch (IOException e) {
            why = "speaker closed (" + e.getClass().getSimpleName() + ")";
        } catch (InterruptedException e) {
            why = "interrupted";
        } finally {
            if (client != null) {
                client.close();
                clients.remove(client);
                log("stream from " + who + " ended after " + ((System.currentTimeMillis() - opened) / 100) / 10.0 + " s: " + why);
                notifyClients();
            } else {
                try { socket.close(); } catch (IOException ignored) { }
            }
        }
    }

    // ---------- diagnostics ----------

    private final java.util.LinkedList<String> events = new java.util.LinkedList<>();
    public volatile long totalSent;

    private void log(String s) {
        synchronized (events) {
            events.add(s);
            while (events.size() > 6) events.removeFirst();
        }
    }

    public void note(String s) { log(s); }

    public String recentLog() {
        StringBuilder sb = new StringBuilder();
        synchronized (events) {
            for (String e : events) sb.append("• ").append(e).append('\n');
        }
        return sb.toString();
    }

    private void notifyClients() {
        Listener l = listener;
        if (l != null) l.onClientsChanged(clients.size());
    }

    private static String readLine(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') break;
            if (c != '\r') sb.append((char) c);
            if (sb.length() > 8192) throw new IOException("header too long");
        }
        if (c == -1 && sb.length() == 0) return null;
        return sb.toString();
    }

    public static byte[] wavHeader(int sampleRate, int channels, long dataLen) {
        int byteRate = sampleRate * channels * 2;
        byte[] h = new byte[44];
        putAscii(h, 0, "RIFF");
        putLe32(h, 4, dataLen + 36);
        putAscii(h, 8, "WAVE");
        putAscii(h, 12, "fmt ");
        putLe32(h, 16, 16);
        h[20] = 1; h[21] = 0;                       // PCM
        h[22] = (byte) channels; h[23] = 0;
        putLe32(h, 24, sampleRate);
        putLe32(h, 28, byteRate);
        h[32] = (byte) (channels * 2); h[33] = 0;   // block align
        h[34] = 16; h[35] = 0;                      // bits per sample
        putAscii(h, 36, "data");
        putLe32(h, 40, dataLen);
        return h;
    }

    private static void putAscii(byte[] b, int off, String s) {
        for (int i = 0; i < 4; i++) b[off + i] = (byte) s.charAt(i);
    }

    private static void putLe32(byte[] b, int off, long v) {
        b[off] = (byte) v;
        b[off + 1] = (byte) (v >> 8);
        b[off + 2] = (byte) (v >> 16);
        b[off + 3] = (byte) (v >> 24);
    }

    private static final class Client {
        final Socket socket;
        final java.util.concurrent.LinkedBlockingQueue<byte[]> queue = new java.util.concurrent.LinkedBlockingQueue<>();
        final java.util.concurrent.atomic.AtomicInteger queued = new java.util.concurrent.atomic.AtomicInteger();
        volatile boolean closed;

        Client(Socket socket) { this.socket = socket; }

        /** Never blocks. If the speaker falls too far behind, the oldest audio is dropped. */
        void offer(byte[] b, int maxBytes) {
            queue.add(b);
            queued.addAndGet(b.length);
            while (queued.get() > maxBytes) {
                byte[] old = queue.poll();
                if (old == null) break;
                queued.addAndGet(-old.length);
            }
        }

        byte[] take(long timeoutMs) throws InterruptedException {
            byte[] b = queue.poll(timeoutMs, TimeUnit.MILLISECONDS);
            if (b != null) queued.addAndGet(-b.length);
            return b;
        }

        void close() {
            closed = true;
            try { socket.close(); } catch (IOException ignored) { }
        }
    }
}
