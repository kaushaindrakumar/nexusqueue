package com.kaushaindra.nexusqueue.api;

import com.kaushaindra.nexusqueue.shared.TaskHandlers;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.time.Instant;
import java.util.*;

@RestController
@RequestMapping("/api/v1/auth")
class AuthController {
    private static final RedisScript<Long> LIMIT = RedisScript.of("""
        local count = redis.call('INCR', KEYS[1])
        if count == 1 then redis.call('EXPIRE', KEYS[1], 60) end
        return count
        """, Long.class);

    record Registration(@NotBlank @Size(max = 100) String name,
                        @NotBlank @Email @Size(max = 254) String email,
                        @NotBlank @Size(min = 12, max = 72) String password) {}
    record Login(@NotBlank @Email @Size(max = 254) String email, @NotBlank @Size(max = 72) String password) {}
    record Account(UUID id, String name, String email, String role) {}
    record Credentials(UUID id, String hash) {}
    record Session(String accessToken, long expiresIn, Account user) {}

    private final AccountRepository accounts;
    private final JdbcClient db;
    private final StringRedisTemplate redis;
    private final PasswordEncoder passwords;
    private final JwtEncoder jwt;
    private final String dummyHash;

    AuthController(AccountRepository accounts, JdbcClient db, StringRedisTemplate redis, PasswordEncoder passwords, JwtEncoder jwt) {
        this.accounts = accounts;
        this.db = db;
        this.redis = redis;
        this.passwords = passwords;
        this.jwt = jwt;
        this.dummyHash = passwords.encode(UUID.randomUUID().toString());
    }

    @io.swagger.v3.oas.annotations.security.SecurityRequirements
    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    Session register(@Valid @RequestBody Registration body, HttpServletRequest request) {
        limit(request, "register", 10);
        checkPasswordBytes(body.password());
        UUID id = UUID.randomUUID();
        try {
            db.sql("INSERT INTO users (id, name, email, password_hash) VALUES (?, ?, ?, ?)")
                    .params(id, body.name().strip(), body.email().toLowerCase(Locale.ROOT), passwords.encode(body.password())).update();
        } catch (DuplicateKeyException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Email is already registered");
        }
        return token(id);
    }

    @io.swagger.v3.oas.annotations.security.SecurityRequirements
    @PostMapping("/login")
    Session login(@Valid @RequestBody Login body, HttpServletRequest request) {
        limit(request, "login", 20);
        checkPasswordBytes(body.password());
        var credentials = db.sql("SELECT id, password_hash AS hash FROM users WHERE email = ? AND enabled")
                .param(body.email().toLowerCase(Locale.ROOT)).query(Credentials.class).optional();
        if (!passwords.matches(body.password(), credentials.map(Credentials::hash).orElse(dummyHash)) || credentials.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password");
        }
        return token(credentials.get().id());
    }

    @GetMapping("/me")
    Account me(Principal principal) {
        return account(UUID.fromString(principal.getName()));
    }

    private Account account(UUID id) {
        return accounts.findById(id).map(user -> new Account(user.id(), user.name(), user.email(), user.role()))
                .orElseThrow(TaskController::missing);
    }

    private Session token(UUID id) {
        var now = Instant.now();
        var claims = JwtClaimsSet.builder().issuer(SecurityConfiguration.ISSUER).subject(id.toString())
                .issuedAt(now).expiresAt(now.plusSeconds(3600)).build();
        var value = jwt.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
        return new Session(value, 3600, account(id));
    }

    private static void checkPasswordBytes(String value) {
        if (value.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException("Password exceeds 72 UTF-8 bytes");
        }
    }

    private void limit(HttpServletRequest request, String operation, int capacity) {
        Long count;
        try {
            count = redis.execute(LIMIT, List.of("nexusqueue:auth:" + operation + ":" + TaskHandlers.digest(request.getRemoteAddr())));
        } catch (DataAccessException exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Authentication temporarily unavailable");
        }
        if (count == null || count > capacity) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Try again in one minute");
        }
    }



}
