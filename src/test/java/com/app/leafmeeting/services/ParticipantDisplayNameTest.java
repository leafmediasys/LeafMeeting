package com.app.leafmeeting.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.app.leafmeeting.models.User;
import org.junit.jupiter.api.Test;

class ParticipantDisplayNameTest {

    @Test
    void keepsTheRegisteredName() {
        User user = new User();
        user.name = "  Alex Example  ";
        user.username = "alex-example";

        assertEquals("Alex Example", ParticipantDisplayName.resolve(user));
    }

    @Test
    void fallsBackToUsernameWhenNameIsPlaceholder() {
        User user = new User();
        user.name = "Participant";
        user.username = "alex-example";

        assertEquals("alex-example", ParticipantDisplayName.resolve(user));
    }

    @Test
    void returnsNullWhenNoNameIsAvailable() {
        User user = new User();

        assertNull(ParticipantDisplayName.resolve(user));
    }
}
