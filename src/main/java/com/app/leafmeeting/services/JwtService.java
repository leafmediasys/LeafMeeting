package com.app.leafmeeting.services;

import com.app.leafmeeting.configs.JwtProperties;
import com.app.leafmeeting.constants.enums.UserRoleType;
import com.app.leafmeeting.models.User;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.stereotype.Service;

@Service
public class JwtService {

    private final JwtEncoder jwtEncoder;
    private final JwtProperties properties;

    public JwtService(JwtEncoder jwtEncoder, JwtProperties properties) {
        this.jwtEncoder = jwtEncoder;
        this.properties = properties;
    }

    public IssuedAccessToken createAccessToken(User user, Set<UserRoleType> roles) {
        Instant issuedAt = Instant.now();
        Instant expiresAt = issuedAt.plus(accessTokenTtl());
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(properties.issuer())
                .subject(user.id.toString())
                .issuedAt(issuedAt)
                .expiresAt(expiresAt)
                .id(UUID.randomUUID().toString())
                .claim("token_use", "access")
                .claim("email", user.email)
                .claim("username", user.username)
                .claim("roles", roles.stream().map(Enum::name).sorted().toList())
                .build();
        String token = jwtEncoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
        return new IssuedAccessToken(token, expiresAt);
    }

    public java.time.Duration accessTokenTtl() {
        return properties.accessTokenTtl() == null
                ? java.time.Duration.ofMinutes(15)
                : properties.accessTokenTtl();
    }

    public java.time.Duration refreshTokenTtl() {
        return properties.refreshTokenTtl() == null
                ? java.time.Duration.ofDays(30)
                : properties.refreshTokenTtl();
    }

    public java.time.Duration emailVerificationTtl() {
        return properties.emailVerificationTtl() == null
                ? java.time.Duration.ofHours(24)
                : properties.emailVerificationTtl();
    }
}
