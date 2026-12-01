package com.app.leafmeeting.dtos;

import java.util.UUID;

/**
 * SFU media-layer credentials returned to a client when a meeting is started or joined.
 *
 * <p>The client uses these values to connect directly to the SFU and establish
 * WebRTC transports.
 *
 * @param sfuRoomId     UUID of the SFU room allocated for this meeting session.
 * @param sfuEndpoint   Base HTTP URL of the SFU node that owns this room
 *                      (e.g. {@code http://sfu-node1:8080}). The client appends
 *                      {@code /api/v1/rooms/{sfuRoomId}} to reach the room.
 * @param peerId        Peer identifier the client must use when registering with
 *                      the SFU (the participant's user UUID as a string). {@code null}
 *                      when the info is generated at session-start before a specific
 *                      participant is known.
 */
public record SfuSessionInfo(
        UUID sfuRoomId,
        String sfuEndpoint,
        String peerId) {
}
