package com.app.leafmeeting.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.app.leafmeeting.dtos.MessageRequest;
import com.app.leafmeeting.models.MessageDocument;
import com.app.leafmeeting.models.MeetingParticipant;
import com.app.leafmeeting.models.MeetingConfiguration;
import com.app.leafmeeting.models.User;
import com.app.leafmeeting.repositories.documents.MessageRepository;
import com.app.leafmeeting.repositories.rdbms.MeetingParticipantRepository;
import com.app.leafmeeting.repositories.rdbms.MeetingConfigurationRepository;
import com.app.leafmeeting.repositories.rdbms.MeetingRepository;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MessageServiceTest {

    @Test
    void sendPersistsMessageWithAuthenticatedSender() {
        MessageRepository messageRepository = mock(MessageRepository.class);
        MeetingRepository meetingRepository = mock(MeetingRepository.class);
        MeetingParticipantRepository participantRepository = mock(MeetingParticipantRepository.class);
        UUID meetingId = UUID.randomUUID();
        UUID senderId = UUID.randomUUID();
        MessageRequest request = new MessageRequest("TEXT", Map.of("text", "Hello"), null);
        MeetingParticipant participant = new MeetingParticipant();
        participant.id = UUID.randomUUID();
        participant.user = new User();
        participant.user.id = senderId;
        participant.user.name = "Alex Example";
        participant.user.username = "alex-example";
        when(meetingRepository.existsById(meetingId)).thenReturn(true);
        when(participantRepository.findByMeeting_IdAndUser_Id(meetingId, senderId))
                .thenReturn(Optional.of(participant));
        when(messageRepository.save(org.mockito.ArgumentMatchers.any(MessageDocument.class)))
                .thenAnswer(invocation -> {
                    MessageDocument message = invocation.getArgument(0);
                    message.id = "message-1";
                    return message;
                });

        MessageService service = new MessageService(
                messageRepository, meetingRepository, participantRepository,
                mock(MeetingConfigurationRepository.class));

        var response = service.send(meetingId, senderId, request);

        assertEquals("message-1", response.id());
        assertEquals(meetingId.toString(), response.meetingId());
        assertEquals(senderId.toString(), response.senderUserId());
        assertEquals("Alex Example", response.senderName());
        assertEquals("Hello", response.content().get("text"));
        verify(messageRepository).save(org.mockito.ArgumentMatchers.any(MessageDocument.class));
    }

    @Test
    void sendRejectsMessagesWhenMeetingChatIsDisabled() {
        MessageRepository messageRepository = mock(MessageRepository.class);
        MeetingRepository meetingRepository = mock(MeetingRepository.class);
        MeetingParticipantRepository participantRepository = mock(MeetingParticipantRepository.class);
        MeetingConfigurationRepository configurationRepository = mock(MeetingConfigurationRepository.class);
        UUID meetingId = UUID.randomUUID();
        UUID senderId = UUID.randomUUID();
        MeetingConfiguration configuration = new MeetingConfiguration();
        configuration.allowChat = false;
        when(meetingRepository.existsById(meetingId)).thenReturn(true);
        when(configurationRepository.findByMeeting_Id(meetingId)).thenReturn(Optional.of(configuration));

        MessageService service = new MessageService(
                messageRepository, meetingRepository, participantRepository, configurationRepository);

        assertThrows(AuthException.class, () -> service.send(
                meetingId, senderId, new MessageRequest("TEXT", Map.of("text", "Hello"), null)));
    }
}
