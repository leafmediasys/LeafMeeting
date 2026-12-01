package com.app.leafmeeting.bootstrap;

import com.app.leafmeeting.services.SuperAdminBootstrapService;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.security.SecureRandom;
import java.util.Base64;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
        name = "app.bootstrap.super-admin.enabled",
        havingValue = "true",
        matchIfMissing = true)
public class SuperAdminStartupRunner implements ApplicationRunner {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final SuperAdminBootstrapService bootstrapService;

    public SuperAdminStartupRunner(SuperAdminBootstrapService bootstrapService) {
        this.bootstrapService = bootstrapService;
    }

    @Override
    public void run(ApplicationArguments args) {
        BufferedReader input = new BufferedReader(new InputStreamReader(System.in));
        System.out.println("Checking whether a super admin already exists...");
        System.out.flush();
        if (bootstrapService.isBootstrapAvailable()) {
            bootstrapInitialSuperAdmin(input);
            return;
        }
        System.out.println("A super admin already exists. Continuing application startup.");
    }

    private void bootstrapInitialSuperAdmin(BufferedReader input) {
        try {
            System.out.println("No super admin found. Initial setup is required before the app can start.");
            String name = requiredLine(input, "Admin name: ", "Name is required");
            String email = requiredLine(input, "Admin email: ", "Email is required");

            System.out.printf(
                    "This will create a new verified SUPER_ADMIN account for %s (%s).%n",
                    name.trim(),
                    email.trim());
            System.out.print("Type CREATE to continue: ");
            System.out.flush();
            if (!"CREATE".equals(input.readLine())) {
                throw new IllegalStateException(
                        "Bootstrap cancelled. Leaf Meeting will not start without a super admin.");
            }

            String password = generatePassword();
            var admin = bootstrapService.bootstrap(name, email, password);

            System.out.println();
            System.out.println("Super admin created. Save these credentials now; the password is shown only once.");
            System.out.println("Username: " + admin.username());
            System.out.println("Email: " + admin.email());
            System.out.println("Password: " + password);
            System.out.println("Press Enter after securely saving the credentials to continue startup.");
            System.out.flush();
            input.readLine();
        } catch (IOException exception) {
            throw new IllegalStateException("Could not read interactive bootstrap input", exception);
        }
    }

    private static String requiredLine(BufferedReader input, String prompt, String errorMessage) throws IOException {
        System.out.print(prompt);
        System.out.flush();
        String value = input.readLine();
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(errorMessage);
        }
        return value;
    }

    private static String generatePassword() {
        byte[] randomBytes = new byte[32];
        SECURE_RANDOM.nextBytes(randomBytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
    }
}
