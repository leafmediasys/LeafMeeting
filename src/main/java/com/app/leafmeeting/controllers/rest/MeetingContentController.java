package com.app.leafmeeting.controllers.rest;

import com.app.leafmeeting.dtos.MessageRequest;
import com.app.leafmeeting.dtos.MessageResponse;
import com.app.leafmeeting.dtos.PageResponse;
import com.app.leafmeeting.dtos.RecordingResponse;
import com.app.leafmeeting.services.AuthException;
import com.app.leafmeeting.services.MessageService;
import com.app.leafmeeting.services.RecordingService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.security.Principal;
import java.util.List;
import java.util.UUID;
import java.io.InputStream;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;

@Validated
@RestController
@RequestMapping("/api/v1/meetings/{id}")
public class MeetingContentController {

    private final MessageService messageService;
    private final RecordingService recordingService;

    public MeetingContentController(
            MessageService messageService,
            RecordingService recordingService) {
        this.messageService = messageService;
        this.recordingService = recordingService;
    }

    @GetMapping("/messages")
    public PageResponse<MessageResponse> listMessages(
            @PathVariable UUID id,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "50") @Min(1) @Max(100) int size) {
        return messageService.list(id, page, size);
    }

    @PostMapping("/messages")
    @ResponseStatus(HttpStatus.CREATED)
    public MessageResponse sendMessage(
            @PathVariable UUID id,
            @Valid @RequestBody MessageRequest request,
            Principal principal) {
        return messageService.send(id, userId(principal), request);
    }

    @GetMapping("/recordings")
    public List<RecordingResponse> listRecordings(@PathVariable UUID id) {
        return recordingService.list(id);
    }

    @PostMapping("/recordings/start")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public RecordingResponse startRecording(@PathVariable UUID id) {
        return recordingService.start(id);
    }

    @PostMapping("/recordings/{recordingId}/stop")
    public RecordingResponse stopRecording(
            @PathVariable UUID id,
            @PathVariable UUID recordingId,
            @RequestPart("file") MultipartFile file) throws IOException {
        try (InputStream content = file.getInputStream()) {
            return recordingService.stop(id, recordingId, content, file.getSize(), file.getContentType());
        }
    }

    private UUID userId(Principal principal) {
        if (principal == null || principal.getName() == null) {
            throw new AuthException(
                    HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED", "Authentication is required");
        }
        try {
            return UUID.fromString(principal.getName());
        } catch (IllegalArgumentException exception) {
            throw new AuthException(
                    HttpStatus.UNAUTHORIZED,
                    "INVALID_AUTHENTICATED_USER",
                    "Authenticated user identity is invalid");
        }
    }
}
