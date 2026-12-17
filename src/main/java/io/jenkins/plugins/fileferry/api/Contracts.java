package io.jenkins.plugins.fileferry.api;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.io.Serializable;
import java.net.URI;

public final class Contracts {
    private Contracts() {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Reserve(
            String fileName,
            long length,
            int daysToExpire,
            // Outbound HTTP body only. Job configuration stores the Secret Text credential ID.
            // lgtm[jenkins/plaintext-storage]
            String password,
            String logoUri,
            String whiteLabelId) {
        @Override
        public String toString() {
            return "FileFerry reservation";
        }
    }

    record Part(String objectId, long offset, byte[] data) {}

    record ObjectRequest(String objectId) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Response(
            Boolean success,
            String objectId,
            // Transient API response, never attached to a Run or saved as Jenkins configuration.
            // lgtm[jenkins/plaintext-storage]
            String satelliteToken,
            String satelliteUriToUploadParts,
            String satelliteUriToCalculateHash,
            String satelliteUriToFinishUpload,
            String hash,
            String downloadUri,
            Long remainingStorageByteDays,
            Long remainingBandwidthBytes) {
        @Override
        public String toString() {
            return "FileFerry response";
        }
    }

    public record Balance(long remainingStorageByteDays, long remainingBandwidthBytes) {}

    public record Ticket(
            URI base,
            String objectId,
            // Per-upload token sent to the agent via FilePath.act, never stored in Pipeline or job state.
            // lgtm[jenkins/plaintext-storage]
            String key)
            implements Serializable {
        @Override
        public String toString() {
            return "FileFerry upload ticket";
        }
    }
}
