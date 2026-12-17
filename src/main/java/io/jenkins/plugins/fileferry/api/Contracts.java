package io.jenkins.plugins.fileferry.api;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.io.Serializable;
import java.net.URI;

public final class Contracts {
    private Contracts() {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Reserve(
            String fileName, long length, int daysToExpire, String password, String logoUri, String whiteLabelId) {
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

    public record Ticket(URI base, String objectId, String key) implements Serializable {
        @Override
        public String toString() {
            return "FileFerry upload ticket";
        }
    }
}
