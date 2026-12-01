package com.app.leafmeeting.services;

import com.app.leafmeeting.constants.enums.AuditAction;
import com.app.leafmeeting.constants.enums.AuditActorRole;
import com.app.leafmeeting.constants.enums.AuditEntityType;
import com.app.leafmeeting.constants.enums.UserRoleType;
import com.app.leafmeeting.models.User;
import com.app.leafmeeting.models.UserRole;
import com.app.leafmeeting.repositories.rdbms.UserRepository;
import com.app.leafmeeting.repositories.rdbms.UserRoleRepository;
import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SuperAdminBootstrapService {

    private static final int USERNAME_SUFFIX_LENGTH = 8;
    private static final int USERNAME_GENERATION_ATTEMPTS = 10;

    private final UserRepository userRepository;
    private final UserRoleRepository userRoleRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;

    public SuperAdminBootstrapService(
            UserRepository userRepository,
            UserRoleRepository userRoleRepository,
            PasswordEncoder passwordEncoder,
            AuditService auditService) {
        this.userRepository = userRepository;
        this.userRoleRepository = userRoleRepository;
        this.passwordEncoder = passwordEncoder;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public boolean isBootstrapAvailable() {
        return userRoleRepository.countByRole(UserRoleType.SUPER_ADMIN) == 0;
    }

    @Transactional(isolation = Isolation.SERIALIZABLE)
    public BootstrappedAdmin bootstrap(String name, String email, String password) {
        if (name == null || name.isBlank() || name.trim().length() > 150) {
            throw new IllegalArgumentException("A name of 1 to 150 characters is required");
        }
        if (email == null || email.isBlank() || email.trim().length() > 255 || !email.contains("@")) {
            throw new IllegalArgumentException("A valid email address of at most 255 characters is required");
        }
        if (password == null || password.length() < 12 || password.length() > 128) {
            throw new IllegalArgumentException("The generated password must be 12 to 128 characters");
        }

        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        if (!isBootstrapAvailable()) {
            throw new IllegalStateException(
                    "A super administrator already exists; initial bootstrap is disabled");
        }
        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new IllegalStateException("An account already exists for " + normalizedEmail);
        }

        User user = new User();
        user.name = name.trim();
        user.username = createUniqueUsername(user.name);
        user.email = normalizedEmail;
        user.passwordHash = passwordEncoder.encode(password);
        user.emailVerified = true;
        user = userRepository.saveAndFlush(user);

        UserRole superAdminRole = new UserRole();
        superAdminRole.user = user;
        superAdminRole.role = UserRoleType.SUPER_ADMIN;
        userRoleRepository.save(superAdminRole);

        auditService.record(
                AuditEntityType.USER,
                user.id.toString(),
                AuditAction.CREATED,
                null,
                AuditActorRole.SYSTEM,
                null,
                null,
                null,
                null,
                null,
                Map.of(
                        "roles", List.of(UserRoleType.SUPER_ADMIN.name()),
                        "emailVerified", true),
                Map.of("changeType", "INITIAL_SUPER_ADMIN_BOOTSTRAP"),
                null);

        return new BootstrappedAdmin(user.id, user.username, user.email);
    }

    private String createUniqueUsername(String name) {
        String normalized = Normalizer.normalize(name, Normalizer.Form.NFKD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "");
        String base = normalized.isBlank() ? "admin" : normalized;
        for (int attempt = 0; attempt < USERNAME_GENERATION_ATTEMPTS; attempt++) {
            String username = base + UUID.randomUUID().toString().replace("-", "")
                    .substring(0, USERNAME_SUFFIX_LENGTH);
            if (!userRepository.existsByUsername(username)) {
                return username;
            }
        }
        throw new IllegalStateException("Could not generate a unique username");
    }

    public record BootstrappedAdmin(UUID id, String username, String email) {}
}
