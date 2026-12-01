package com.app.leafmeeting.controllers.rest;

import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import com.app.leafmeeting.dtos.RecordingResponse;
import com.app.leafmeeting.services.AuthException;
import com.app.leafmeeting.services.RecordingService;
import com.app.leafmeeting.models.MeetingRecording;
import java.security.Principal;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/recordings")
public class RecordingController {

    private final RecordingService recordingService;

    public RecordingController(RecordingService recordingService) {
        this.recordingService = recordingService;
    }

    @GetMapping("/{id}")
    public RecordingResponse getRecording(@PathVariable UUID id) {
        return recordingService.get(id);
    }

    @GetMapping("/{id}/download")
    public ResponseEntity<Resource> downloadRecording(@PathVariable UUID id, Principal principal) {
        Resource resource = recordingService.download(id, userId(principal));
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "no-store, max-age=0")
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + resource.getFilename() + "\"")
                .contentType(MediaType.parseMediaType("video/webm"))
                .body(resource);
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
