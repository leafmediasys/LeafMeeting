package com.app.leafmeeting.services;

import com.app.leafmeeting.dtos.MessageRequest;
import com.app.leafmeeting.dtos.MessageResponse;
import com.app.leafmeeting.dtos.PageResponse;
import com.app.leafmeeting.models.MessageDocument;
import com.app.leafmeeting.repositories.documents.MessageRepository;
import com.app.leafmeeting.repositories.rdbms.MeetingParticipantRepository;
import com.app.leafmeeting.repositories.rdbms.MeetingConfigurationRepository;
import com.app.leafmeeting.repositories.rdbms.MeetingRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class MessageService {

    private final MessageRepository messageRepository;
    private final MeetingRepository meetingRepository;
    private final MeetingParticipantRepository participantRepository;
    private final MeetingConfigurationRepository configurationRepository;

    public MessageService(
            MessageRepository messageRepository,
            MeetingRepository meetingRepository,
            MeetingParticipantRepository participantRepository,
            MeetingConfigurationRepository configurationRepository) {
        this.messageRepository = messageRepository;
        this.meetingRepository = meetingRepository;
        this.participantRepository = participantRepository;
        this.configurationRepository = configurationRepository;
    }

    public PageResponse<MessageResponse> list(UUID meetingId, int page, int size) {
        ensureMeetingExists(meetingId);
        PageRequest pageable = PageRequest.of(
                page,
                size,
                Sort.by(Sort.Order.asc("createdAt"), Sort.Order.asc("id")));
        List<MessageDocument> messages = messageRepository
                .findAllByMeetingIdAndDeletedAtIsNullOrderByCreatedAtAsc(
                        meetingId.toString(), pageable);
        long totalElements = messageRepository.countByMeetingIdAndDeletedAtIsNull(meetingId.toString());
        int totalPages = (int) Math.ceil((double) totalElements / size);
        return new PageResponse<>(
                messages.stream().map(this::toResponse).toList(),
                page,
                size,
                totalElements,
                totalPages);
    }

    public MessageResponse send(UUID meetingId, UUID senderUserId, MessageRequest request) {
        ensureMeetingExists(meetingId);
        configurationRepository.findByMeeting_Id(meetingId)
                .map(configuration -> configuration.allowChat)
                .filter(Boolean.FALSE::equals)
                .ifPresent(disabled -> {
                    throw new AuthException(
                            HttpStatus.FORBIDDEN, "CHAT_DISABLED", "Chat is disabled for this meeting");
                });
        if (senderUserId == null) {
            throw new AuthException(
                    HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED", "Authentication is required");
        }
        if (request.messageType() == null || request.messageType().isBlank()
                || request.messageType().trim().length() > 30) {
            throw new AuthException(
                    HttpStatus.BAD_REQUEST, "INVALID_MESSAGE_TYPE", "Message type must be 1 to 30 characters");
        }

        MessageDocument message = new MessageDocument();
        message.meetingId = meetingId.toString();
        message.senderUserId = senderUserId.toString();
        participantRepository.findByMeeting_IdAndUser_Id(meetingId, senderUserId)
                .ifPresent(participant -> {
                    message.senderParticipantId = participant.id.toString();
                    message.senderName = ParticipantDisplayName.resolve(participant.user);
                });
        message.messageType = request.messageType().trim();
        message.content = request.content();
        message.attachments = request.attachments();
        message.createdAt = Instant.now();
        return toResponse(messageRepository.save(message));
    }

    private void ensureMeetingExists(UUID meetingId) {
        if (!meetingRepository.existsById(meetingId)) {
            throw new AuthException(HttpStatus.NOT_FOUND, "MEETING_NOT_FOUND", "Meeting was not found");
        }
    }

    private MessageResponse toResponse(MessageDocument message) {
        return new MessageResponse(
                message.id,
                message.meetingId,
                message.senderUserId,
                message.senderName,
                message.senderParticipantId,
                message.messageType,
                message.content,
                message.attachments,
                message.createdAt,
                message.editedAt);
    }
}
