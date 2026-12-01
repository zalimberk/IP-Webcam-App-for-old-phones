package com.zalimberk.ipwebcam;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Tiny HTTP/1.1 server (GET only) with support for infinite streaming responses.
 * Pure Java so it can be exercised on a host JVM. One thread per connection;
 * every response ends with Connection: close.
 */
public final class MiniHttpServer {

    public interface Handler {
        void handle(Request req, Response res) throws Exception;
    }

    public static final class Request {
        public final String method;
        public final String path;
        public final Map<String, String> headers = new HashMap<String, String>();
        public final Map<String, String> query = new HashMap<String, String>();

        Request(String method, String rawPath) {
            this.method = method;
            String p = rawPath;
            int q = rawPath.indexOf('?');
            if (q >= 0) {
                String qs = rawPath.substring(q + 1);
                p = rawPath.substring(0, q);
                for (String pair : qs.split("&")) {
                    int eq = pair.indexOf('=');
                    if (eq > 0) {
                        query.put(urlDecode(pair.substring(0, eq)), urlDecode(pair.substring(eq + 1)));
                    } else if (pair.length() > 0) {
                        query.put(urlDecode(pair), "");
                    }
                }
            }
            this.path = p;
        }

        public String header(String name) {
            return headers.get(name.toLowerCase(Locale.US));
        }

        public String query(String name) {
            return query.get(name);
        }

        private static String urlDecode(String s) {
            StringBuilder sb = new StringBuilder(s.length());
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c == '%' && i + 2 < s.length()) {
                    sb.append((char) Integer.parseInt(s.substring(i + 1, i + 3), 16));
                    i += 2;
                } else if (c == '+') {
                    sb.append(' ');
                } else {
                    sb.append(c);
                }
            }
            return sb.toString();
        }
    }

    public static final class Response {
        private final OutputStream out;
        private boolean committed;

        Response(OutputStream out) {
            this.out = out;
        }

        public boolean isCommitted() {
            return committed;
        }

        /** Sends a complete response with Content-Length and closes the connection afterwards. */
        public void send(int code, String contentType, byte[] body) throws IOException {
            send(code, contentType, body, null);
        }

        public void send(int code, String contentType, byte[] body, Map<String, String> extra) throws IOException {
            Map<String, String> h = new HashMap<String, String>();
            h.put("Content-Length", String.valueOf(body.length));
            h.put("Cache-Control", "no-store");
            writeHead(code, contentType, h, extra);
            out.write(body);
            out.flush();
            committed = true;
        }

        public void sendText(int code, String text) throws IOException {
            send(code, "text/plain; charset=utf-8", text.getBytes("UTF-8"));
        }

        /**
         * Starts an infinite streaming response (no Content-Length; body ends when the
         * connection closes). The caller writes to the returned stream and must close it.
         */
        public OutputStream stream(int code, String contentType, Map<String, String> extra) throws IOException {
            Map<String, String> h = new HashMap<String, String>();
            h.put("Cache-Control", "no-store, no-cache");
            h.put("Pragma", "no-cache");
            writeHead(code, contentType, h, extra);
            committed = true;
            return out;
        }

        private void writeHead(int code, String contentType, Map<String, String> headers, Map<String, String> extra) throws IOException {
            StringBuilder sb = new StringBuilder(256);
            sb.append("HTTP/1.1 ").append(code).append(' ').append(reason(code)).append("\r\n");
            sb.append("Content-Type: ").append(contentType).append("\r\n");
            sb.append("Connection: close\r\n");
            sb.append("Access-Control-Allow-Origin: *\r\n");
            for (Map.Entry<String, String> e : headers.entrySet()) {
                sb.append(e.getKey()).append(": ").append(e.getValue()).append("\r\n");
            }
            if (extra != null) {
                for (Map.Entry<String, String> e : extra.entrySet()) {
                    sb.append(e.getKey()).append(": ").append(e.getValue()).append("\r\n");
                }
            }
            sb.append("\r\n");
            out.write(sb.toString().getBytes("ISO-8859-1"));
            out.flush();
        }

        private static String reason(int code) {
            switch (code) {
                case 200: return "OK";
                case 204: return "No Content";
                case 400: return "Bad Request";
                case 404: return "Not Found";
                case 405: return "Method Not Allowed";
                case 409: return "Conflict";
                case 500: return "Internal Server Error";
                default: return "Status";
            }
        }
    }

    private final int port;
    private final String bindAddr;
    private final Handler handler;
    private final AtomicInteger activeClients = new AtomicInteger();
    private volatile boolean running;
    private ServerSocket serverSocket;
    private Thread acceptThread;
    private ExecutorService pool;

    public MiniHttpServer(int port, Handler handler) {
        this(port, null, handler);
    }

    /** bindAddr == null binds all interfaces (phone use); pass "127.0.0.1" for loopback-only tests. */
    public MiniHttpServer(int port, String bindAddr, Handler handler) {
        this.port = port;
        this.bindAddr = bindAddr;
        this.handler = handler;
    }

    public synchronized void start() throws IOException {
        if (running) return;
        if (bindAddr != null) {
            serverSocket = new ServerSocket(port, 50, java.net.InetAddress.getByName(bindAddr));
        } else {
            serverSocket = new ServerSocket(port);
        }
        running = true;
        pool = Executors.newCachedThreadPool();
        acceptThread = new Thread(new Runnable() {
            public void run() {
                acceptLoop();
            }
        }, "http-accept");
        acceptThread.setDaemon(true);
        acceptThread.start();
    }

    private void acceptLoop() {
        while (running) {
            try {
                final Socket s = serverSocket.accept();
                activeClients.incrementAndGet();
                pool.execute(new Runnable() {
                    public void run() {
                        serve(s);
                    }
                });
            } catch (IOException e) {
                if (running) {
                    try {
                        Thread.sleep(200);
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                    }
                }
            }
        }
    }

    private void serve(Socket s) {
        try {
            s.setSoTimeout(15000);
            s.setTcpNoDelay(true);
            InputStream in = new BufferedInputStream(s.getInputStream());
            OutputStream out = s.getOutputStream();
            String line = readLine(in, 8192);
            if (line == null || line.length() == 0) {
                closeQuietly(s);
                return;
            }
            String[] parts = line.split(" ");
            if (parts.length < 2) {
                closeQuietly(s);
                return;
            }
            Request req = new Request(parts[0].toUpperCase(Locale.US), parts[1]);
            String h;
            while ((h = readLine(in, 8192)) != null && h.length() > 0) {
                int c = h.indexOf(':');
                if (c > 0) {
                    req.headers.put(h.substring(0, c).trim().toLowerCase(Locale.US), h.substring(c + 1).trim());
                }
            }
            Response res = new Response(out);
            try {
                handler.handle(req, res);
            } catch (Exception e) {
                if (!res.isCommitted()) {
                    try {
                        res.sendText(500, "error: " + e);
                    } catch (IOException ignored) {
                    }
                }
            }
            out.flush();
        } catch (IOException ignored) {
        } finally {
            activeClients.decrementAndGet();
            closeQuietly(s);
        }
    }

    private static String readLine(InputStream in, int max) throws IOException {
        StringBuilder sb = new StringBuilder(64);
        int c;
        boolean any = false;
        while ((c = in.read()) != -1) {
            any = true;
            if (c == '\n') break;
            if (c != '\r') sb.append((char) c);
            if (sb.length() > max) break;
        }
        if (!any && c == -1) return null;
        return sb.toString();
    }

    private static void closeQuietly(Socket s) {
        try {
            s.close();
        } catch (IOException ignored) {
        }
    }

    public synchronized void stop() {
        running = false;
        try {
            if (serverSocket != null) serverSocket.close();
        } catch (IOException ignored) {
        }
        if (pool != null) pool.shutdownNow();
    }

    public int getPort() {
        return serverSocket != null ? serverSocket.getLocalPort() : port;
    }

    public int getActiveClients() {
        return activeClients.get();
    }
}
