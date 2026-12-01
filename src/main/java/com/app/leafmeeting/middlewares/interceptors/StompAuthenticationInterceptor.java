package com.app.leafmeeting.middlewares.interceptors;

import java.security.Principal;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

@Component
public class StompAuthenticationInterceptor implements ChannelInterceptor {

    private static final Pattern MEETING_DESTINATION =
            Pattern.compile("^/(?:app|topic)/meetings/([0-9a-fA-F-]{36})(?:/.*)?$");
    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor =
                MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null) {
            throw new AccessDeniedException("STOMP headers are required");
        }

        StompCommand command = accessor.getCommand();
        if (command == StompCommand.CONNECT) {
            Principal user = accessor.getUser();
            if (user == null || user.getName() == null) {
                throw new AccessDeniedException("Authenticated WebSocket handshake required");
            }
        } else if (command == StompCommand.SEND || command == StompCommand.SUBSCRIBE) {
            Principal user = accessor.getUser();
            if (user == null || user.getName() == null) {
                throw new AccessDeniedException("Authentication is required");
            }
            String destination = accessor.getDestination();
            validateDestination(command, destination, user);
        }
        return message;
    }

    private void validateDestination(StompCommand command, String destination, Principal user) {
        if (destination == null) {
            throw new AccessDeniedException("A destination is required");
        }

        if (command == StompCommand.SEND) {
            if (destination.equals("/app/presence/heartbeat")) {
                return;
            }
            if (destination.startsWith("/app/invitations/")
                    || destination.startsWith("/app/notifications/")) {
                return;
            }
            if (!destination.startsWith("/app/meetings/")) {
                throw new AccessDeniedException("Clients may only send to application destinations");
            }
        } else {
            if (destination.startsWith("/user/queue/")) {
                return;
            }
            if (!destination.startsWith("/topic/meetings/")) {
                throw new AccessDeniedException("Subscription destination is not allowed");
            }
        }

        Matcher matcher = MEETING_DESTINATION.matcher(destination);
        if (!matcher.matches()) {
            throw new AccessDeniedException("Invalid meeting destination");
        }
        try {
            UUID.fromString(matcher.group(1));
        } catch (IllegalArgumentException exception) {
            throw new AccessDeniedException("Invalid meeting identity");
        }
    }
}
