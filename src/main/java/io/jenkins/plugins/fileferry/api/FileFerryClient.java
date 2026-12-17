package io.jenkins.plugins.fileferry.api;

import static io.jenkins.plugins.fileferry.api.Contracts.*;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import hudson.ProxyConfiguration;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.Serializable;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodySubscribers;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.IntConsumer;
import jenkins.util.JenkinsJVM;

/** Stateless across remoting. Only an upload ticket travels with the agent upload task. */
public final class FileFerryClient implements Serializable {
    private static final long serialVersionUID = 1L;
    private static final int PART = 4 * 1024 * 1024;
    private static final ObjectMapper JSON = JsonMapper.builder()
            .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();

    private static HttpClient http() {
        // Remote agents use their own JVM proxy settings. Controller credentials stay on the controller.
        var builder = JenkinsJVM.isJenkinsJVM() ? ProxyConfiguration.newHttpClientBuilder() : HttpClient.newBuilder();
        return builder
                .connectTimeout(Duration.ofSeconds(20))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    public Balance credits(String token) throws Failure, InterruptedException {
        try (var client = http()) {
            Response r = call(client, Endpoints.QUOTA, Endpoints.key(token), null, "Quota check", true);
            if (r.remainingBandwidthBytes() == null
                    || r.remainingStorageByteDays() == null
                    || r.remainingBandwidthBytes() < 0
                    || r.remainingStorageByteDays() < 0) {
                throw new Failure("Invalid FileFerry credit balance.");
            }
            return new Balance(r.remainingStorageByteDays(), r.remainingBandwidthBytes());
        }
    }

    public Ticket reserve(String token, String name, long size, int days, boolean direct, String password, String logo)
            throws Failure, InterruptedException {
        if (size <= 0 || days < 1 || days > 365) throw new Failure("Use a non-empty file and 1 to 365 days.");
        if (password != null && password.isBlank()) throw new Failure("The download password credential is empty.");
        Reserve payload = new Reserve(name, size, days, password, Endpoints.logo(logo), direct ? null : "FileFerry");
        try (var client = http()) {
            return Endpoints.ticket(
                    call(client, Endpoints.RESERVE, Endpoints.key(token), payload, "File reservation", false));
        }
    }

    public String upload(Path file, long length, long modified, Ticket ticket, IntConsumer progress)
            throws IOException, InterruptedException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new Failure("SHA-256 is unavailable.");
        }
        URI base = ticket.base();
        String key = ticket.key();
        String id = ticket.objectId();
        try (var client = http();
                var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            byte[] buffer = new byte[(int) Math.min(length, PART)];
            long offset = 0;
            int last = 0;
            while (offset < length) {
                interrupted();
                int count = (int) Math.min(buffer.length, length - offset);
                if (input.readNBytes(buffer, 0, count) != count) throw changed();
                digest.update(buffer, 0, count);
                Part part = new Part(id, offset, count == buffer.length ? buffer : Arrays.copyOf(buffer, count));
                call(client, base.resolve("part"), key, part, "Part upload", false);
                offset += count;
                int percent = (int) (100.0 * offset / length);
                if (percent >= last + 10 || offset == length) {
                    progress.accept(percent);
                    last = percent;
                }
            }
            var attr = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (!attr.isRegularFile()
                    || attr.size() != length
                    || attr.lastModifiedTime().toMillis() != modified
                    || input.read() != -1) throw changed();
            ObjectRequest ref = new ObjectRequest(id);
            String hash = call(client, base.resolve("hash"), key, ref, "Hash verification", true)
                    .hash();
            if (!HexFormat.of().formatHex(digest.digest()).equalsIgnoreCase(hash)) {
                throw new Failure("SHA-256 verification failed. The file was not published.");
            }
            String link = call(client, base.resolve("finish"), key, ref, "File publication", false)
                    .downloadUri();
            if (!(base + "download?id=" + id).equals(link)) throw new Failure("Unexpected FileFerry download URL.");
            return link;
        }
    }

    private static Failure changed() {
        return new Failure("The file changed during upload. Finish building it before sharing.");
    }

    private Response call(HttpClient client, URI endpoint, String key, Object body, String operation, boolean safe)
            throws Failure, InterruptedException {
        interrupted();
        try {
            var builder = HttpRequest.newBuilder(endpoint)
                    .timeout(Duration.ofSeconds(120))
                    .header("X-Api-Key", key)
                    .header("Accept", "application/json");
            if (body != null)
                builder.header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofByteArray(JSON.writeValueAsBytes(body)));
            var result = send(client, builder.build(), info -> limitedJson(), operation, safe);
            Response response = JSON.readValue(result.body(), Response.class);
            if (response != null && Boolean.TRUE.equals(response.success())) return response;
        } catch (Failure e) {
            throw e;
        } catch (IOException | RuntimeException ignored) {
            // Never propagate raw HTTP errors, JSON fragments, URLs or headers to Jenkins.
        }
        throw new Failure("FileFerry did not confirm " + operation + ".");
    }

    private static HttpResponse.BodySubscriber<byte[]> limitedJson() {
        var bytes = new ByteArrayOutputStream();
        return BodySubscribers.mapping(
                BodySubscribers.ofByteArrayConsumer(chunk -> chunk.ifPresent(data -> {
                    if (bytes.size() + data.length > 65536)
                        throw new UncheckedIOException(new IOException("Response too large."));
                    bytes.writeBytes(data);
                })),
                unused -> bytes.toByteArray());
    }

    private static void interrupted() throws InterruptedException {
        if (Thread.interrupted()) throw new InterruptedException("FileFerry operation cancelled.");
    }

    private static <T> HttpResponse<T> send(
            HttpClient client, HttpRequest request, HttpResponse.BodyHandler<T> handler, String operation, boolean safe)
            throws Failure, InterruptedException {
        for (int attempt = 0; ; attempt++) {
            interrupted();
            var pending = client.sendAsync(request, handler);
            HttpResponse<T> result;
            try {
                result = pending.get(request.timeout().orElseThrow().toSeconds(), TimeUnit.SECONDS);
            } catch (ExecutionException | TimeoutException e) {
                pending.cancel(true);
                if (safe && attempt < 2) {
                    Thread.sleep(500L << attempt);
                    continue;
                }
                throw new Failure(operation + " failed. Check the network and FileFerry availability.");
            } catch (InterruptedException e) {
                pending.cancel(true);
                throw e;
            }
            int code = result.statusCode();
            if (code == 200) return result;
            if (safe && attempt < 2 && (code == 429 || code == 502 || code == 503 || code == 504)) {
                long delay =
                        retryDelay(result.headers().firstValue("Retry-After").orElse(""), attempt);
                if (delay <= 30000) {
                    Thread.sleep(delay);
                    continue;
                }
            }
            throw new Failure(
                    switch (code) {
                        case 401, 403 -> operation + " denied. Check access, expiry and available bandwidth.";
                        case 402 -> "Insufficient FileFerry credits.";
                        case 404, 410 -> "FileFerry file unavailable or expired.";
                        case 429 -> "FileFerry rate limit reached. Retry later.";
                        case 301, 302, 303, 307, 308 -> "FileFerry refused an unexpected API redirect.";
                        default -> operation + " failed (HTTP " + code + ").";
                    });
        }
    }

    static long retryDelay(String header, int attempt) {
        long backoff = 500L << attempt;
        try {
            if (header.matches("[0-9]+")) return Math.max(backoff, Math.min(31, Long.parseLong(header)) * 1000);
            return Math.max(
                    backoff,
                    Duration.between(
                                    Instant.now(),
                                    ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME)
                                            .toInstant())
                            .toMillis());
        } catch (NumberFormatException | ArithmeticException e) {
            return Long.MAX_VALUE;
        } catch (DateTimeParseException e) {
            return backoff;
        }
    }
}
