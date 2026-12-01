package com.app.leafmeeting.controllers.rest;

import com.app.leafmeeting.dtos.MeetingConfigurationRequest;
import com.app.leafmeeting.dtos.MeetingConfigurationResponse;
import com.app.leafmeeting.services.MeetingConfigurationService;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/meetings/{meetingId}/configuration")
public class MeetingConfigurationController {

    private final MeetingConfigurationService configurationService;

    public MeetingConfigurationController(MeetingConfigurationService configurationService) {
        this.configurationService = configurationService;
    }

    @GetMapping
    public MeetingConfigurationResponse get(@PathVariable UUID meetingId) {
        return configurationService.get(meetingId);
    }

    @PutMapping
    public MeetingConfigurationResponse update(
            @PathVariable UUID meetingId,
            @Valid @RequestBody MeetingConfigurationRequest request) {
        return configurationService.update(meetingId, request);
    }
}
