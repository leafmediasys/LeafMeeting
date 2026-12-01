package com.app.leafmeeting.adapters.sfu;

import com.app.leafmeeting.configs.SfuProperties;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClientResponseException;

/**
 * HTTP adapter that communicates with the custom Java SFU service REST API.
 *
 * <p>All failures are caught and re-thrown as {@link SfuException} so callers
 * can decide whether to propagate or degrade gracefully.
 */
@Component
public class SfuRoomClient {

    private static final Logger log = LoggerFactory.getLogger(SfuRoomClient.class);

    private final RestClient restClient;

    public SfuRoomClient(SfuProperties properties,
            @org.springframework.beans.factory.annotation.Qualifier("sfuTrustAllRestClient") RestClient.Builder builder) {
        this.restClient = builder
                .baseUrl(properties.getServiceUrl())
                .build();
    }

    // -------------------------------------------------------------------------
    // Public API
    // -------------------------------------------------------------------------

    /**
     * Creates a new room in the SFU.
     *
     * @return {@link SfuRoomResponse} containing the assigned roomId and owner endpoint.
     * @throws SfuException on any HTTP or connectivity error.
     */
    public SfuRoomResponse createRoom() {
        log.debug("SFU createRoom: POST /api/v1/rooms");
        try {
            SfuRoomResponse resp = restClient.post()
                    .uri("/api/v1/rooms")
                    .contentType(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(SfuRoomResponse.class);
            log.info("SFU room created: roomId={}", resp != null ? resp.roomId() : "null");
            return resp;
        } catch (RestClientException ex) {
            throw new SfuException("Failed to create SFU room: " + ex.getMessage(), ex);
        }
    }

    /**
     * Registers a peer as a member of an existing SFU room.
     *
     * @param roomId UUID of the SFU room.
     * @param peerId Unique string identifier for the peer (typically the user's UUID as a string).
     * @throws SfuException on any HTTP or connectivity error.
     */
    public void joinPeer(UUID roomId, String peerId) {
        log.debug("SFU joinPeer: PUT /api/v1/rooms/{}/peers/{}", roomId, peerId);
        try {
            restClient.put()
                    .uri("/api/v1/rooms/{roomId}/peers/{peerId}", roomId, peerId)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException ex) {
            throw new SfuException(
                    "Failed to join SFU room " + roomId + " as peer " + peerId + ": " + ex.getMessage(), ex);
        }
    }

    /**
     * Removes a peer from an SFU room.
     *
     * @param roomId UUID of the SFU room.
     * @param peerId Peer to remove.
     * @throws SfuException on any HTTP or connectivity error.
     */
    public void leavePeer(UUID roomId, String peerId) {
        log.debug("SFU leavePeer: DELETE /api/v1/rooms/{}/peers/{}", roomId, peerId);
        try {
            restClient.delete()
                    .uri("/api/v1/rooms/{roomId}/peers/{peerId}", roomId, peerId)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException ex) {
            throw new SfuException(
                    "Failed to remove peer " + peerId + " from SFU room " + roomId + ": " + ex.getMessage(), ex);
        }
    }

    /**
     * Deletes an entire SFU room and all its resources.
     *
     * @param roomId UUID of the SFU room to delete.
     * @throws SfuException on any HTTP or connectivity error.
     */
    public void deleteRoom(UUID roomId) {
        log.debug("SFU deleteRoom: DELETE /api/v1/rooms/{}", roomId);
        try {
            restClient.delete()
                    .uri("/api/v1/rooms/{roomId}", roomId)
                    .retrieve()
                    .toBodilessEntity();
            log.info("SFU room deleted: roomId={}", roomId);
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode() == HttpStatus.NOT_FOUND) {
                log.debug("SFU room already absent: roomId={}", roomId);
                return;
            }
            throw new SfuException("Failed to delete SFU room " + roomId + ": " + ex.getMessage(), ex);
        } catch (RestClientException ex) {
            throw new SfuException("Failed to delete SFU room " + roomId + ": " + ex.getMessage(), ex);
        }
    }

    /**
     * Starts media recording for the specified SFU room.
     *
     * @param roomId UUID of the SFU room to record.
     * @throws SfuException on any HTTP or connectivity error.
     */
    public void startRecording(UUID roomId) {
        log.debug("SFU startRecording: POST /api/v1/rooms/{}/recordings/start", roomId);
        try {
            restClient.post()
                    .uri("/api/v1/rooms/{roomId}/recordings/start", roomId)
                    .retrieve()
                    .toBodilessEntity();
            log.info("SFU recording started for room {}", roomId);
        } catch (RestClientException ex) {
            throw new SfuException("Failed to start SFU recording for room " + roomId + ": " + ex.getMessage(), ex);
        }
    }

    /**
     * Stops media recording for the specified SFU room and retrieves metadata.
     *
     * @param roomId UUID of the SFU room.
     * @return {@link SfuRecordingSummary} containing recording file details.
     * @throws SfuException on any HTTP or connectivity error.
     */
    public SfuRecordingSummary stopRecording(UUID roomId) {
        log.debug("SFU stopRecording: POST /api/v1/rooms/{}/recordings/stop", roomId);
        try {
            SfuRecordingSummary summary = restClient.post()
                    .uri("/api/v1/rooms/{roomId}/recordings/stop", roomId)
                    .retrieve()
                    .body(SfuRecordingSummary.class);
            log.info("SFU recording stopped for room {}: {}", roomId, summary);
            return summary;
        } catch (RestClientException ex) {
            throw new SfuException("Failed to stop SFU recording for room " + roomId + ": " + ex.getMessage(), ex);
        }
    }

    /**
     * Downloads the finalized recording binary bytes for the specified SFU room.
     *
     * @param roomId UUID of the SFU room.
     * @return raw recording bytes.
     * @throws SfuException on any HTTP or connectivity error.
     */
    public byte[] downloadRecording(UUID roomId) {
        log.debug("SFU downloadRecording: GET /api/v1/rooms/{}/recordings/download", roomId);
        try {
            return restClient.get()
                    .uri("/api/v1/rooms/{roomId}/recordings/download", roomId)
                    .retrieve()
                    .body(byte[].class);
        } catch (RestClientException ex) {
            throw new SfuException("Failed to download recording for room " + roomId + ": " + ex.getMessage(), ex);
        }
    }

    // -------------------------------------------------------------------------
    // DTOs
    // -------------------------------------------------------------------------

    /** Response body returned by {@code POST /api/v1/rooms} and {@code PUT .../peers/{peerId}}. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SfuRoomResponse(
            UUID roomId,
            Instant createdAt,
            Set<String> peerIds,
            String ownerNodeId,
            String ownerEndpoint) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SfuRecordingSummary(
            UUID roomId,
            String fileName,
            String mimeType,
            long fileSize,
            int durationSeconds) {}

    /** Unchecked exception wrapping any SFU communication failure. */
    public static class SfuException extends RuntimeException {
        public SfuException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
