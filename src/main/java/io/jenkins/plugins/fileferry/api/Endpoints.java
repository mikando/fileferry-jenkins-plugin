package io.jenkins.plugins.fileferry.api;

import java.net.URI;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class Endpoints {
    private static final String ROOT = "https://gateway.ephemeral-files.appcache.net/v1/files/";
    static final URI RESERVE = URI.create(ROOT + "reserve");
    static final URI QUOTA = URI.create(ROOT + "quota");
    private static final String HOST =
            "https://[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.ephemeral-files\\.appcache\\.net/v1/files/";
    private static final Pattern PART = Pattern.compile("(" + HOST + ")part");

    private Endpoints() {}

    public static String key(String value) throws Failure {
        if (value == null || !value.trim().matches("[A-Za-z0-9_.-]+")) {
            throw new Failure("Invalid FileFerry key format.");
        }
        return value.trim();
    }

    public static String logo(String value) throws Failure {
        if (value == null || value.isBlank()) return null;
        try {
            URI uri = URI.create(value.trim());
            if ("https".equalsIgnoreCase(uri.getScheme())
                    && uri.getHost() != null
                    && uri.getRawUserInfo() == null
                    && uri.getPort() <= 65535) return uri.toASCIIString();
        } catch (IllegalArgumentException ignored) {
            // URI parse messages can contain private input.
        }
        throw new Failure("Use an absolute HTTPS logo URL without embedded credentials.");
    }

    static Contracts.Ticket ticket(Contracts.Response r) throws Failure {
        Matcher match = PART.matcher(String.valueOf(r.satelliteUriToUploadParts()));
        if (!match.matches()
                || !(match.group(1) + "hash").equals(r.satelliteUriToCalculateHash())
                || !(match.group(1) + "finish").equals(r.satelliteUriToFinishUpload())
                || r.objectId() == null
                || !r.objectId().matches("[A-Za-z0-9_.-]+")) {
            throw new Failure("Invalid FileFerry upload destination.");
        }
        return new Contracts.Ticket(URI.create(match.group(1)), r.objectId(), key(r.satelliteToken()));
    }
}
