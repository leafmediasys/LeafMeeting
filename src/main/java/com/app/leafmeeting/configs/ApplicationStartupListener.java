package com.app.leafmeeting.configs;

import jakarta.annotation.PostConstruct;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
public class ApplicationStartupListener {

    @PostConstruct
    public void onApplicationStarting() {
        System.out.println("Leaf Meeting application is starting...");
    }

    @EventListener
    public void onApplicationReady(ApplicationReadyEvent event) {
        System.out.println("Leaf Meeting application started successfully.");
    }
}
