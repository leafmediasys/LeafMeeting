package com.app.leafmeeting.controllers.rest;

import com.app.leafmeeting.dtos.AuthTokenResponse;
import com.app.leafmeeting.dtos.EmailVerificationRequest;
import com.app.leafmeeting.dtos.LoginRequest;
import com.app.leafmeeting.dtos.LogoutResponse;
import com.app.leafmeeting.dtos.RefreshTokenRequest;
import com.app.leafmeeting.dtos.RegisterRequest;
import com.app.leafmeeting.dtos.UserResponse;
import com.app.leafmeeting.services.AuthService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponse register(@Valid @RequestBody RegisterRequest request) {
        return authService.register(request);
    }

    @PostMapping("/login")
    public AuthTokenResponse login(@Valid @RequestBody LoginRequest request) {
        return authService.login(request);
    }

    @PostMapping("/verify-email")
    public UserResponse verifyEmail(@Valid @RequestBody EmailVerificationRequest request) {
        return authService.verifyEmail(request);
    }

    @PostMapping("/refresh")
    public AuthTokenResponse refresh(@Valid @RequestBody RefreshTokenRequest request) {
        return authService.refresh(request);
    }

    @PostMapping("/logout")
    public LogoutResponse logout(@Valid @RequestBody RefreshTokenRequest request) {
        return authService.logout(request);
    }
}
