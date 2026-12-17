package io.jenkins.plugins.fileferry;

import hudson.model.TaskListener;
import hudson.remoting.VirtualChannel;
import io.jenkins.plugins.fileferry.api.Contracts.Ticket;
import io.jenkins.plugins.fileferry.api.Failure;
import io.jenkins.plugins.fileferry.api.FileFerryClient;
import java.io.File;
import java.io.IOException;
import java.io.Serializable;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import jenkins.MasterToSlaveFileCallable;

final class Workspace {
    private Workspace() {}

    static String relative(String path, boolean patterns) throws Failure {
        if (path == null || path.isBlank() || path.length() > 1024 || path.matches("(?s).*[:\\p{Cntrl}].*")) {
            throw invalid();
        }
        String normalized = path.replace('\\', '/');
        for (String segment : normalized.split("/", -1)) {
            if (segment.isBlank()
                    || segment.endsWith(".")
                    || segment.endsWith(" ")
                    || segment.matches("(?i)(con|prn|aux|nul|com[1-9]|lpt[1-9])(?:\\..*)?")
                    || (!patterns && glob(segment))
                    || (segment.contains("**") && !segment.equals("**"))) {
                throw invalid();
            }
        }
        return normalized;
    }

    private static boolean glob(String path) {
        return path.contains("*") || path.contains("?");
    }

    private static Failure invalid() {
        return new Failure("Use a workspace-relative path without traversal, links or reserved file names.");
    }

    private static Path checked(Path root, String name) throws IOException {
        Path path = root.resolve(relative(name, false));
        Path cursor = root;
        for (Path component : root.relativize(path)) {
            cursor = cursor.resolve(component);
            if (Files.isSymbolicLink(cursor) || !cursor.toRealPath().equals(cursor)) throw invalid();
        }
        return path;
    }

    record Entry(String name, long size, long modified) implements Serializable {
        String fileName() {
            return name.substring(name.lastIndexOf('/') + 1);
        }
    }

    // Match segment by segment. ** includes zero directories and never follows symbolic links.
    static boolean matches(String pattern, String name) {
        String[] parts = name.split("/");
        boolean[] reachable = new boolean[parts.length + 1];
        reachable[0] = true;
        for (String segment : pattern.split("/")) {
            if (segment.equals("**")) {
                for (int i = 1; i <= parts.length; i++) reachable[i] |= reachable[i - 1];
            } else {
                for (int i = parts.length; i > 0; i--) {
                    reachable[i] = reachable[i - 1] && wildcard(segment, parts[i - 1]);
                }
                reachable[0] = false;
            }
        }
        return reachable[parts.length];
    }

    private static boolean wildcard(String pattern, String value) {
        int i = 0, j = 0, star = -1, restart = 0;
        while (j < value.length()) {
            if (i < pattern.length() && pattern.charAt(i) == '*') {
                star = i++;
                restart = j;
            } else if (i < pattern.length() && (pattern.charAt(i) == '?' || pattern.charAt(i) == value.charAt(j))) {
                i++;
                j++;
            } else if (star >= 0) {
                i = star + 1;
                j = ++restart;
            } else return false;
        }
        while (i < pattern.length() && pattern.charAt(i) == '*') i++;
        return i == pattern.length();
    }

    static final class Scan extends MasterToSlaveFileCallable<ArrayList<Entry>> {
        private static final long serialVersionUID = 1L;
        private final String pattern;

        Scan(String pattern) {
            this.pattern = pattern;
        }

        @Override
        public ArrayList<Entry> invoke(File dir, VirtualChannel channel) throws IOException, InterruptedException {
            Path root = dir.toPath().toRealPath();
            var results = new ArrayList<Entry>();
            String mask = relative(pattern, true);
            if (!glob(mask)) {
                add(results, mask, checked(root, mask));
            } else {
                int slash = mask.substring(0, firstWildcard(mask)).lastIndexOf('/');
                Path start = slash < 0 ? root : checked(root, mask.substring(0, slash));
                Files.walkFileTree(start, new SimpleFileVisitor<>() {
                    @Override
                    public FileVisitResult preVisitDirectory(Path path, BasicFileAttributes attrs) throws IOException {
                        if (Thread.currentThread().isInterrupted()) return FileVisitResult.TERMINATE;
                        return path.toRealPath().equals(path) ? FileVisitResult.CONTINUE : FileVisitResult.SKIP_SUBTREE;
                    }

                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                        if (Thread.currentThread().isInterrupted()) return FileVisitResult.TERMINATE;
                        String name = root.relativize(file).toString().replace(File.separatorChar, '/');
                        if (attrs.isRegularFile() && matches(mask, name)) {
                            if (name.indexOf('\\') >= 0) throw invalid();
                            add(results, name, checked(root, name));
                        }
                        return FileVisitResult.CONTINUE;
                    }
                });
            }
            if (Thread.interrupted()) throw new InterruptedException();
            if (results.isEmpty()) throw new Failure("No regular files matched filePath.");
            results.sort(Comparator.comparing(Entry::name));
            return results;
        }

        private static int firstWildcard(String s) {
            int a = s.indexOf('*'), b = s.indexOf('?');
            return a < 0 ? b : b < 0 ? a : Math.min(a, b);
        }

        private static void add(List<Entry> entries, String name, Path file) throws IOException {
            if (entries.size() >= 1000)
                throw new Failure("Too many files. Narrow the pattern to 1,000 files or fewer.");
            var attrs = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (!attrs.isRegularFile() || !Files.isReadable(file) || attrs.size() <= 0) {
                throw new Failure("Select readable, non-empty regular files.");
            }
            entries.add(new Entry(name, attrs.size(), attrs.lastModifiedTime().toMillis()));
        }
    }

    static final class Upload extends MasterToSlaveFileCallable<String> {
        private static final long serialVersionUID = 1L;
        private final Entry entry;
        private final Ticket ticket;
        private final FileFerryClient client;
        private final TaskListener log;

        Upload(Entry entry, Ticket ticket, FileFerryClient client, TaskListener log) {
            this.entry = entry;
            this.ticket = ticket;
            this.client = client;
            this.log = log;
        }

        @Override
        public String invoke(File dir, VirtualChannel channel) throws IOException, InterruptedException {
            Path path = checked(dir.toPath().toRealPath(), entry.name());
            return client.upload(
                    path,
                    entry.size(),
                    entry.modified(),
                    ticket,
                    percent -> log.getLogger().println("FileFerry upload " + percent + "%"));
        }
    }
}
