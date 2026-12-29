package app.worldtv;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** A plain HTTP server on the loopback address for tests (the unit tests' and the device tests' alike): each request is answered by a handler, one at a time. */
final class TestServer {
    private TestServer() {}

    static final class Request {
        final String path;
        /** By lower-case name. */
        final Map<String, String> headers;

        /** What was sent with it, as text; empty for a request without a body. */
        final String body;

        Request(String path, Map<String, String> headers, String body) {
            this.path = path;
            this.headers = headers;
            this.body = body;
        }
    }

    interface Handler {
        /** The whole reply, see {@link #reply}. */
        byte[] answer(Request r) throws IOException;
    }

    /** A reply that closes the connection; {@code headers} are lines that each end in CRLF. */
    static byte[] reply(int code, String headers, String body) {
        return reply(code, headers, body.getBytes(StandardCharsets.UTF_8));
    }

    /** The same with a body that isn't text (a stream's segments). */
    static byte[] reply(int code, String headers, byte[] b) {
        String head = "HTTP/1.1 " + code + " " + (code == 200 ? "OK" : code == 304 ? "Not Modified" : "Status") + "\r\n"
                + headers + (code == 304 ? "" : "Content-Length: " + b.length + "\r\n") + "Connection: close\r\n\r\n";
        byte[] h = head.getBytes(StandardCharsets.UTF_8);
        byte[] all = java.util.Arrays.copyOf(h, h.length + (code == 304 ? 0 : b.length));
        if (code != 304) System.arraycopy(b, 0, all, h.length, b.length);
        return all;
    }

    /** Starts answering at once; close the socket to stop. */
    static ServerSocket start(Handler handler) throws IOException {
        return start(handler, Runnable::run);
    }

    static ServerSocket start(Handler handler, java.util.concurrent.Executor executor) throws IOException {
        return start(new ServerSocket(0, 8, InetAddress.getLoopbackAddress()), handler, executor);
    }

    /** A server whose replies go out 1000 bytes at a time, 50 ms apart (20 KB a second), as a live stream's or a slow connection's do. */
    static ServerSocket slow(Handler handler, java.util.concurrent.Executor executor) throws IOException {
        ServerSocket slow = new ServerSocket(0, 8, InetAddress.getLoopbackAddress()) {
            @Override
            public Socket accept() throws IOException {
                Socket s = new Socket() {
                    @Override
                    public java.io.OutputStream getOutputStream() throws IOException {
                        return new java.io.FilterOutputStream(super.getOutputStream()) {
                            @Override
                            public void write(byte[] b, int off, int len) throws IOException {
                                for (int at = 0; at < len; at += 1000) {
                                    out.write(b, off + at, Math.min(1000, len - at));
                                    pause(50);
                                }
                            }
                        };
                    }
                };
                implAccept(s);
                return s;
            }
        };
        return start(slow, handler, executor);
    }

    /** Answers on a socket of the caller's own making (one that speaks TLS, for one). */
    static ServerSocket start(ServerSocket server, Handler handler, java.util.concurrent.Executor executor) {
        Thread t = new Thread(() -> {
            while (!server.isClosed()) {
                try {
                    Socket socket = server.accept();
                    executor.execute(() -> respond(socket, handler));
                } catch (IOException ignored) {
                    // server closed
                }
            }
        });
        t.setDaemon(true);
        t.start();
        return server;
    }

    private static void respond(Socket socket, Handler handler) {
        try (Socket s = socket) {
            InputStream in = new BufferedInputStream(s.getInputStream());
            String first = BackupServer.readLine(in);
            if (first == null) return;
            String[] parts = first.split(" ");
            Map<String, String> headers = new HashMap<>();
            for (String line; (line = BackupServer.readLine(in)) != null && !line.isEmpty(); ) {
                int colon = line.indexOf(':');
                if (colon > 0) headers.put(line.substring(0, colon).trim().toLowerCase(Locale.ROOT), line.substring(colon + 1).trim());
            }
            byte[] answer;
            try {
                String declared = headers.get("content-length");
                int length = declared == null ? 0 : Integer.parseInt(declared);
                java.io.ByteArrayOutputStream body = new java.io.ByteArrayOutputStream();
                for (int i = 0, b; i < length && (b = in.read()) != -1; i++) body.write(b); // counted in bytes, as it is sent
                answer = handler.answer(new Request(parts.length > 1 ? parts[1] : "/", headers, body.toString("UTF-8")));
            } catch (RuntimeException e) { // a handler's mistake, or a bad length: the next request is still answered
                answer = reply(500, "", e.toString());
            }
            OutputStream out = s.getOutputStream();
            out.write(answer);
            out.flush();
        } catch (IOException ignored) {
            // closed, or the caller hung up
        }
    }

    /** Waits, as a slow server does before it answers or between the parts of its answer. */
    static void pause(long ms) throws IOException {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            throw new IOException(e);
        }
    }
}
