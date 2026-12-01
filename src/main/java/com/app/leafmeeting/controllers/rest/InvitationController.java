package com.app.leafmeeting.controllers.rest;

import com.app.leafmeeting.dtos.InvitationResponse;
import com.app.leafmeeting.dtos.InvitationResponseRequest;
import com.app.leafmeeting.services.InvitationService;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/invitations")
public class InvitationController {

    private final InvitationService invitationService;

    public InvitationController(InvitationService invitationService) {
        this.invitationService = invitationService;
    }

    @PutMapping("/{id}/response")
    public InvitationResponse respond(
            @PathVariable UUID id,
            @Valid @RequestBody InvitationResponseRequest request) {
        return invitationService.respond(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancel(@PathVariable UUID id) {
        invitationService.cancel(id);
    }
}
