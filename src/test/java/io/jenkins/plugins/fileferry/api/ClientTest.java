package io.jenkins.plugins.fileferry.api;

import static io.jenkins.plugins.fileferry.api.MockService.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ClientTest {
    @TempDir
    Path dir;

    private final MockService mock = new MockService();
    private final FileFerryClient client = mock.client();

    ClientTest() throws IOException {}

    @AfterEach
    void stop() {
        mock.close();
    }

    private String send(int length) throws Exception {
        Path file = Files.write(dir.resolve("report"), new byte[length]);
        var ticket = client.reserve(KEY, "report", length, 7, true, null, "https://example.com/logo.svg");
        var percentages = new ArrayList<Integer>();
        String url = client.upload(file, length, Files.getLastModifiedTime(file).toMillis(), ticket, percentages::add);
        assertEquals(100, percentages.getLast());
        return url;
    }

    @Test
    void largeFile() throws Exception {
        int part = 4 * 1024 * 1024;
        assertEquals(URL, send(3 * part + 9));
        assertEquals(List.of(part, part, part, 9), mock.sizes);
        assertEquals(List.of("reserve", "part", "part", "part", "part", "hash", "finish"), mock.paths);
        assertEquals(
                "https://example.com/logo.svg", mock.reservation.path("logoUri").textValue());
        assertFalse(mock.reservation.has("password"));
        assertFalse(mock.reservation.has("whiteLabelId"));
    }

    @Test
    void invalidInput() {
        for (int days : new int[] {0, -1, 366}) {
            assertThrows(Failure.class, () -> client.reserve(KEY, "a", 1, days, true, null, null));
        }
        for (String invalid : List.of("http://example.org/a", "https://a@example.com", "https://a\nb", "/logo.png")) {
            assertThrows(Failure.class, () -> Endpoints.logo(invalid));
        }
        assertThrows(Failure.class, () -> client.credits("not a key"));
        assertThrows(Failure.class, () -> client.reserve(KEY, "a", 0, 1, true, null, null));
        assertThrows(Failure.class, () -> client.reserve(KEY, "a", 1, 1, true, " ", null));
        assertEquals(List.of(), mock.paths);
    }

    @Test
    void untrustedEndpoints() {
        mock.base = "https://evil.invalid/v1/files/";
        assertThrows(Failure.class, () -> send(1));
        assertEquals(List.of("reserve"), mock.paths);
    }

    @Test
    void rejectsMismatchedPublishedLinks() {
        for (String bad : List.of(
                URL + "&token=secret",
                URL + "#foo",
                URL.replace("https:", "http:"),
                URL.replace(".net/", ".net.evil.example/"),
                URL.replace("https://", "https://u@"),
                URL.replace(".net/", ".net:1234/"),
                URL.replace("download?", "foo/../download?"))) {
            mock.publishedUrl = bad;
            assertThrows(Failure.class, () -> send(1));
            assertEquals("finish", mock.paths.getLast());
        }
    }

    @Test
    void verifyBeforePublishing() {
        mock.corrupt = true;
        assertThrows(Failure.class, () -> send(3));
        assertEquals(List.of("reserve", "part", "hash"), mock.paths);
    }

    @Test
    void changeDetected() throws Exception {
        var ticket = client.reserve(KEY, "a", 5, 1, true, null, null);
        Path file = Files.writeString(dir.resolve("a"), "tiny");
        assertThrows(Failure.class, () -> client.upload(file, 5, 1, ticket, p -> {}));
        assertEquals(List.of("reserve"), mock.paths);
    }

    @Test
    void noReplayOnWrite() {
        for (String path : List.of("reserve", "part", "finish")) {
            mock.paths.clear();
            mock.status = 429;
            mock.failCount = 1;
            mock.failPath = path;
            var error = assertThrows(Failure.class, () -> send(2));
            assertTrue(error.getMessage().contains("rate limit"));
            assertEquals(1, mock.paths.stream().filter(path::equals).count());
        }
    }

    @Test
    void retryReads() throws Exception {
        mock.status = 429;
        mock.failPath = "quota";
        assertEquals(12000000000L, client.credits(KEY).remainingStorageByteDays());
        assertEquals(List.of("quota", "quota"), mock.paths);
        assertEquals(500, FileFerryClient.retryDelay("", 0));
        assertEquals(1000, FileFerryClient.retryDelay("", 1));
        assertEquals(2000, FileFerryClient.retryDelay("2", 0));
        assertTrue(FileFerryClient.retryDelay("Thu, 01 Jan 2099 00:00:00 GMT", 0) > 30000);
        mock.retryAfter = "120";
        mock.failCount = 1;
        assertThrows(Failure.class, () -> client.credits(KEY));
        assertEquals(3, mock.paths.size());
    }

    @Test
    void errorsDoNotLeak() {
        mock.failPath = "reserve";
        for (int status : new int[] {401, 402, 403, 503}) {
            mock.failCount = 1;
            mock.status = status;
            var error = assertThrows(Failure.class, () -> send(1));
            assertFalse(error.getMessage().contains(KEY));
            assertFalse(error.getMessage().contains(URL));
            assertNull(error.getCause());
        }
    }

    @Test
    void unavailableNetwork() {
        mock.close();
        assertThrows(Failure.class, () -> client.reserve(KEY, "report", 10, 1, true, null, null));
    }

    @Test
    void cancelDuringRequest() throws Exception {
        mock.block = true;
        var cause = new AtomicReference<Exception>();
        Thread thread = Thread.ofPlatform().start(() -> {
            try {
                client.credits(KEY);
            } catch (Exception e) {
                cause.set(e);
            }
        });
        assertTrue(mock.entered.await(5, TimeUnit.SECONDS));
        thread.interrupt();
        thread.join(5000);
        assertFalse(thread.isAlive());
        assertInstanceOf(InterruptedException.class, cause.get());
        assertEquals(1, mock.paths.size());
    }
}
