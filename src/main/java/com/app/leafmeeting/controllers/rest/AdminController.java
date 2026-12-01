package com.app.leafmeeting.controllers.rest;

import com.app.leafmeeting.constants.enums.AuditAction;
import com.app.leafmeeting.constants.enums.AuditEntityType;
import com.app.leafmeeting.dtos.AuditTrailResponse;
import com.app.leafmeeting.dtos.BlockUserRequest;
import com.app.leafmeeting.dtos.ConfigurationResponse;
import com.app.leafmeeting.dtos.ConfigurationUpdateRequest;
import com.app.leafmeeting.dtos.PageResponse;
import com.app.leafmeeting.dtos.ParticipantResponse;
import com.app.leafmeeting.dtos.UserResponse;
import com.app.leafmeeting.dtos.UserRoleUpdateRequest;
import com.app.leafmeeting.dtos.MeetingResponse;
import com.app.leafmeeting.services.AdminService;
import com.app.leafmeeting.services.AuthException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {

    private final AdminService adminService;

    public AdminController(AdminService adminService) {
        this.adminService = adminService;
    }

    @GetMapping("/users")
    public PageResponse<UserResponse> searchUsers(
            @RequestParam(required = false) String query,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return adminService.searchUsers(query, page, size);
    }

    @GetMapping("/users/{id}")
    public UserResponse getUser(@PathVariable UUID id) {
        return adminService.getUser(id);
    }

    @PutMapping("/users/{id}/block")
    public UserResponse blockUser(
            @PathVariable UUID id,
            @Valid @RequestBody BlockUserRequest request,
            Principal principal) {
        return adminService.blockUser(id, userId(principal), request);
    }

    @PutMapping("/users/{id}/unblock")
    public UserResponse unblockUser(@PathVariable UUID id, Principal principal) {
        return adminService.unblockUser(id, userId(principal));
    }

    @PutMapping("/users/{id}/role")
    public UserResponse updateUserRole(
            @PathVariable UUID id,
            @Valid @RequestBody UserRoleUpdateRequest request,
            Principal principal) {
        return adminService.updateUserRole(id, userId(principal), request);
    }

    @GetMapping("/meetings")
    public PageResponse<MeetingResponse> searchMeetings(
            @RequestParam(required = false) String query,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return adminService.searchMeetings(query, page, size);
    }

    @GetMapping("/meetings/{id}")
    public MeetingResponse getMeeting(@PathVariable UUID id) {
        return adminService.getMeeting(id);
    }

    @GetMapping("/meetings/{id}/participants")
    public List<ParticipantResponse> getMeetingParticipants(@PathVariable UUID id) {
        return adminService.getMeetingParticipants(id);
    }

    @GetMapping("/audit")
    public PageResponse<AuditTrailResponse> searchAudit(
            @RequestParam(required = false) AuditEntityType entityType,
            @RequestParam(required = false) String entityId,
            @RequestParam(required = false) AuditAction action,
            @RequestParam(required = false) UUID performedBy,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "50") @Min(1) @Max(100) int size) {
        return adminService.searchAudit(entityType, entityId, action, performedBy, page, size);
    }

    @GetMapping("/configurations")
    public List<ConfigurationResponse> getConfigurations() {
        return adminService.getConfigurations();
    }

    @PutMapping("/configurations")
    public List<ConfigurationResponse> updateConfigurations(
            @Valid @RequestBody ConfigurationUpdateRequest request,
            Principal principal) {
        return adminService.updateConfigurations(request, userId(principal));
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
