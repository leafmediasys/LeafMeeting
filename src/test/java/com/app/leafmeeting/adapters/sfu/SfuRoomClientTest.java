package com.app.leafmeeting.adapters.sfu;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import com.app.leafmeeting.configs.SfuProperties;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class SfuRoomClientTest {

    @Test
    void deleteRoomTreatsNotFoundAsAlreadyDeleted() {
        UUID roomId = UUID.randomUUID();
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://sfu.test/api/v1/rooms/" + roomId))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertDoesNotThrow(() -> client(builder).deleteRoom(roomId));
        server.verify();
    }

    @Test
    void deleteRoomStillReportsOtherHttpFailures() {
        UUID roomId = UUID.randomUUID();
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://sfu.test/api/v1/rooms/" + roomId))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThrows(SfuRoomClient.SfuException.class, () -> client(builder).deleteRoom(roomId));
        server.verify();
    }

    private SfuRoomClient client(RestClient.Builder builder) {
        SfuProperties properties = new SfuProperties();
        properties.setServiceUrl("http://sfu.test");
        return new SfuRoomClient(properties, builder);
    }
}
