package io.jenkins.plugins.fileferry;

import static org.junit.jupiter.api.Assertions.*;

import io.jenkins.plugins.fileferry.api.Failure;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WorkspaceTest {
    @TempDir
    Path dir;

    @Test
    void paths() throws Exception {
        assertEquals("dist/a.zip", Workspace.relative("dist\\a.zip", false));
        for (String bad : List.of(
                "../a",
                "out/../a",
                "/etc/passwd",
                "C:\\out",
                "\\\\host\\x",
                "a:stream",
                "file*",
                "a/./b",
                "folder//a",
                "trailing.",
                "a\nb",
                "NUL",
                "a/CON.txt",
                "a/.. /other")) {
            assertThrows(Failure.class, () -> Workspace.relative(bad, false));
        }
        assertTrue(Workspace.matches("reports/**/*.z?p", "reports/a.zip"));
        assertTrue(Workspace.matches("reports/**/*.z?p", "reports/part/a.zip"));
        assertFalse(Workspace.matches("reports/*.zip", "reports/part/a.zip"));
        assertThrows(Failure.class, () -> new Workspace.Scan("*.jar").invoke(dir.toFile(), null));
        Files.createFile(dir.resolve("empty"));
        assertThrows(Failure.class, () -> new Workspace.Scan("empty").invoke(dir.toFile(), null));
    }

    @Test
    void symbolicLink() throws Exception {
        Path root = Files.createDirectory(dir.resolve("workspace"));
        Files.writeString(dir.resolve("private"), "secret");
        try {
            Files.createSymbolicLink(root.resolve("escape"), dir);
        } catch (IOException | UnsupportedOperationException e) {
            org.junit.jupiter.api.Assumptions.abort("Agent cannot create symlinks");
        }
        assertThrows(Failure.class, () -> new Workspace.Scan("escape/private").invoke(root.toFile(), null));
        assertThrows(Failure.class, () -> new Workspace.Scan("**/*").invoke(root.toFile(), null));
    }

    @Test
    void scanSortsMatchesAndIgnoresUnrelatedFiles() throws Exception {
        Files.writeString(dir.resolve("z.zip"), "last");
        Files.createDirectories(dir.resolve("nested"));
        Files.writeString(dir.resolve("nested/a.zip"), "first");
        Files.writeString(dir.resolve("private.txt"), "excluded");
        var entries = new Workspace.Scan("**/*.zip").invoke(dir.toFile(), null);
        assertEquals(
                List.of("nested/a.zip", "z.zip"),
                entries.stream().map(Workspace.Entry::name).toList());
    }
}
