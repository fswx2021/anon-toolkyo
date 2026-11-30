package com.shengjian.player;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

final class ReaderHttpFixture implements AutoCloseable {
    record Response(String body, String type) {}

    record Request(String method, Map<String, String> headers, String body) {
        String header(String name) {
            return headers.get(name.toLowerCase(Locale.ROOT));
        }
    }

    interface Handler {
        Response serve(Request request) throws IOException;
    }

    private final ServerSocket listener = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"));
    private final Map<String, Handler> routes = new HashMap<>();
    private final Thread worker = new Thread(this::serve, "reader-test-http");
    private volatile Throwable failure;

    ReaderHttpFixture() throws IOException {
        worker.setDaemon(true);
    }

    void on(String path, Handler handler) {
        routes.put(path, handler);
    }

    void start() {
        worker.start();
    }

    String base() {
        return "http://127.0.0.1:" + listener.getLocalPort();
    }

    private void serve() {
        while (!listener.isClosed()) {
            try (Socket peer = listener.accept()) {
                peer.setSoTimeout(5_000);
                var input = new BufferedInputStream(peer.getInputStream());
                String requestLine = line(input);
                if (requestLine.isEmpty()) continue;
                String[] request = requestLine.split(" ", 3);
                Map<String, String> headers = new HashMap<>();
                for (String field; !(field = line(input)).isEmpty(); ) {
                    int colon = field.indexOf(':');
                    if (colon > 0) {
                        headers.put(field.substring(0, colon).toLowerCase(Locale.ROOT), field.substring(colon + 1).trim());
                    }
                }
                int length = Integer.parseInt(headers.getOrDefault("content-length", "0"));
                if (length < 0 || length > 64 * 1024) throw new IOException("Unexpected test request size");
                byte[] body = input.readNBytes(length);
                Handler handler = routes.get(URI.create(request[1]).getPath());
                Response response = handler == null ? new Response("", "text/plain")
                        : handler.serve(new Request(request[0], headers, new String(body, StandardCharsets.UTF_8)));
                byte[] content = response.body.getBytes(StandardCharsets.UTF_8);
                String head = (handler == null ? "HTTP/1.1 404 Not Found\r\n" : "HTTP/1.1 200 OK\r\n")
                        + "Content-Type: " + response.type + "; charset=UTF-8\r\nContent-Length: " + content.length
                        + "\r\nConnection: close\r\n\r\n";
                var output = peer.getOutputStream();
                output.write(head.getBytes(StandardCharsets.US_ASCII));
                output.write(content);
            } catch (IOException | RuntimeException | AssertionError unexpected) {
                if (!listener.isClosed()) failure = unexpected;
                return;
            }
        }
    }

    private static String line(BufferedInputStream input) throws IOException {
        var bytes = new ByteArrayOutputStream();
        for (int value; (value = input.read()) != -1 && value != '\n'; ) {
            if (bytes.size() > 8192) throw new IOException("Unexpected test header size");
            if (value != '\r') bytes.write(value);
        }
        return bytes.toString(StandardCharsets.US_ASCII);
    }

    @Override public void close() throws IOException {
        listener.close();
        if (failure != null) throw new AssertionError("Local reader fixture failed", failure);
    }
}
