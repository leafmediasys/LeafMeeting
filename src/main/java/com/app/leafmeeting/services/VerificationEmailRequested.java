package com.app.leafmeeting.services;

public record VerificationEmailRequested(String recipient, String name, String token) {
}
