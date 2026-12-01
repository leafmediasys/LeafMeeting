package com.app.leafmeeting.services;

import com.app.leafmeeting.models.User;

final class ParticipantDisplayName {

    private ParticipantDisplayName() {
    }

    static String resolve(User user) {
        if (user == null) {
            return null;
        }

        String name = user.name == null ? null : user.name.trim();
        if (name != null && !name.isBlank() && !name.equalsIgnoreCase("participant")) {
            return name;
        }

        return user.username == null || user.username.isBlank() ? null : user.username.trim();
    }
}
