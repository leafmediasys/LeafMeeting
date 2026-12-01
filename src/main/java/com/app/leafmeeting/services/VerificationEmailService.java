package com.app.leafmeeting.services;

import com.app.leafmeeting.configs.AuthProperties;
import java.net.URI;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

@Service
public class VerificationEmailService {

    private final JavaMailSender mailSender;
    private final AuthProperties properties;

    public VerificationEmailService(JavaMailSender mailSender, AuthProperties properties) {
        this.mailSender = mailSender;
        this.properties = properties;
    }

    public void sendVerificationEmail(String recipient, String name, String token) {
        URI verificationUri = UriComponentsBuilder.fromUriString(properties.verificationUrl())
                .queryParam("token", token)
                .build()
                .encode()
                .toUri();

        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(properties.mailFrom());
        message.setTo(recipient);
        message.setSubject("Verify your Leaf Meeting account");
        message.setText("Hello " + name + ",\n\n"
                + "Verify your email address using this link:\n"
                + verificationUri + "\n\n"
                + "This link expires soon. If you did not create an account, ignore this email.");
        mailSender.send(message);
    }
}
