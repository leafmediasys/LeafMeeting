package com.app.leafmeeting.controllers.rest;

import com.app.leafmeeting.dtos.MeetingDefaultsResponse;
import com.app.leafmeeting.services.ApplicationMeetingDefaultsService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/meeting-defaults")
public class MeetingDefaultsController {
    private final ApplicationMeetingDefaultsService defaultsService;

    public MeetingDefaultsController(ApplicationMeetingDefaultsService defaultsService) {
        this.defaultsService = defaultsService;
    }

    @GetMapping
    public MeetingDefaultsResponse getDefaults() {
        return defaultsService.getDefaults();
    }
}
