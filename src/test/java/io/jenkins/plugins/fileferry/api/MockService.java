package io.jenkins.plugins.fileferry.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public final class MockService implements AutoCloseable {
    public static final String BASE = "https://0123456789abcdef0123456789abcdef.ephemeral-files.appcache.net/v1/files/";
    public static final String URL = BASE + "download?id=private-object-1";
    public static final String KEY = "mock-account-key";
    public static final String PASSWORD = "mock-download-password";
    private static final ObjectMapper JSON = new ObjectMapper();
    private final HttpServer server;
    private final AtomicInteger counter = new AtomicInteger();
    public final List<String> paths = new java.util.concurrent.CopyOnWriteArrayList<>();
    public final List<Integer> sizes = new ArrayList<>();
    public volatile String failPath = "";
    public volatile int status = 401;
    public volatile int failCount = 1;
    public volatile String retryAfter = "0";
    public volatile String base = BASE;
    public volatile boolean corrupt;
    public volatile boolean block;
    public volatile String publishedUrl;
    public volatile JsonNode reservation;
    public final CountDownLatch entered = new CountDownLatch(1);
    public final CountDownLatch release = new CountDownLatch(1);
    private MessageDigest digest;
    private long offset;

    public MockService() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/files/", this::handle);
        server.start();
    }

    public FileFerryClient client() {
        return new LocalClient(server.getAddress().getPort());
    }

    private static final class LocalClient extends FileFerryClient {
        private static final long serialVersionUID = 1L;
        private final int port;

        LocalClient(int port) {
            this.port = port;
        }

        @Override
        URI address(URI target) {
            return URI.create("http://127.0.0.1:" + port + target.getRawPath()
                    + (target.getRawQuery() == null ? "" : "?" + target.getRawQuery()));
        }
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            String action = exchange.getRequestURI().getPath().substring("/v1/files/".length());
            paths.add(action);
            String key = exchange.getRequestHeaders().getFirst("X-Api-Key");
            String expected = switch (action) {
                case "reserve", "quota" -> KEY;
                default -> "mock-upload-key";
            };
            var request = exchange.getRequestBody().readAllBytes();
            if (!java.util.Objects.equals(expected, key)) {
                respond(exchange, 403, Map.of("error", "wrong key"));
                return;
            }
            if (block) {
                entered.countDown();
                release.await(20, TimeUnit.SECONDS);
            }
            if (action.equals(failPath) && failCount-- > 0) {
                exchange.getResponseHeaders().set("Retry-After", retryAfter);
                respond(exchange, status, Map.of("error", KEY + PASSWORD + URL));
                return;
            }
            if (action.equals("quota")) {
                respond(
                        exchange,
                        200,
                        Map.of(
                                "success",
                                true,
                                "remainingStorageByteDays",
                                12000000000L,
                                "remainingBandwidthBytes",
                                4000000000L));
                return;
            }
            var body = JSON.readTree(request);
            if (action.equals("reserve")) {
                reservation = body;
                offset = 0;
                digest = MessageDigest.getInstance("SHA-256");
                respond(
                        exchange,
                        200,
                        Map.of(
                                "success",
                                true,
                                "objectId",
                                "private-object-" + counter.incrementAndGet(),
                                "satelliteToken",
                                "mock-upload-key",
                                "satelliteUriToUploadParts",
                                base + "part",
                                "satelliteUriToCalculateHash",
                                base + "hash",
                                "satelliteUriToFinishUpload",
                                base + "finish"));
                return;
            }
            if (!body.path("objectId").asText().startsWith("private-object-")) {
                respond(exchange, 400, Map.of());
                return;
            }
            switch (action) {
                case "part" -> {
                    byte[] data = body.get("data").binaryValue();
                    if (body.get("offset").longValue() != offset) throw new IOException("Incorrect offset");
                    sizes.add(data.length);
                    digest.update(data);
                    offset += data.length;
                    respond(exchange, 200, Map.of("success", true));
                }
                case "hash" ->
                    respond(
                            exchange,
                            200,
                            Map.of(
                                    "success",
                                    true,
                                    "hash",
                                    corrupt ? "invalid" : HexFormat.of().formatHex(digest.digest())));
                case "finish" ->
                    respond(
                            exchange,
                            200,
                            Map.of(
                                    "success",
                                    true,
                                    "downloadUri",
                                    publishedUrl != null
                                            ? publishedUrl
                                            : BASE + "download?id="
                                                    + body.get("objectId").asText()));
                default -> respond(exchange, 404, Map.of());
            }
        } catch (Exception e) {
            throw new IOException("Mock HTTP exchange failed", e);
        }
    }

    private static void respond(HttpExchange exchange, int status, Object body) throws IOException {
        var data = JSON.writeValueAsBytes(body);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, data.length);
        exchange.getResponseBody().write(data);
    }

    @Override
    public void close() {
        release.countDown();
        server.stop(0);
    }
}
