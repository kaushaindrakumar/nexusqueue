package com.kaushaindra.nexusqueue.api;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.core.Ordered;

import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.*;
import org.springframework.web.filter.OncePerRequestFilter;

import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

@Configuration
class SecurityConfiguration {
    static final String ISSUER = "nexusqueue";

    @Bean
    SecretKeySpec jwtKey(@Value("${nexus.jwt-secret}") String secret) {
        var bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) throw new IllegalStateException("NEXUS_JWT_SECRET must contain at least 32 bytes");
        return new SecretKeySpec(bytes, "HmacSHA256");
    }

    @Bean JwtEncoder encoder(SecretKeySpec key) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(key));
    }

    @Bean JwtDecoder decoder(SecretKeySpec key) {
        var decoder = NimbusJwtDecoder.withSecretKey(key).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(ISSUER));
        return decoder;
    }

    @Bean PasswordEncoder passwords() {
        return new BCryptPasswordEncoder(12);
    }

    @Bean CorsConfigurationSource cors(@Value("${nexus.cors-origins:http://localhost:5173}") List<String> origins) {
        var cors = new CorsConfiguration();
        cors.setAllowedOrigins(origins);
        cors.setAllowedMethods(List.of("GET", "POST", "PATCH", "OPTIONS"));
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key", "X-Correlation-ID"));
        cors.setExposedHeaders(List.of("Location", "X-Correlation-ID"));
        var source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", cors);
        return source;
    }

    @Bean SecurityFilterChain security(HttpSecurity http, AccountRepository accounts, @Value("${management.server.port}") int managementPort) throws Exception {
        return http.csrf(csrf -> csrf.disable()).cors(cors -> {})
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(routes -> routes
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/register", "/api/v1/auth/login").permitAll()
                        .requestMatchers(request -> request.getLocalPort() == managementPort && request.getRequestURI().equals("/actuator/prometheus")).permitAll()
                        .requestMatchers("/actuator/health", "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        .requestMatchers("/api/v1/admin/**", "/api/v1/workers/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/v1/tasks/**", "/api/v1/dead-letter/**").hasAnyRole("ADMIN", "DEVELOPER")
                        .requestMatchers("/api/v1/**").authenticated()
                        .anyRequest().denyAll())
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, exception) -> problem(response, 401, "Authentication required"))
                        .accessDeniedHandler((request, response, exception) -> problem(response, 403, "Access denied")))
                .oauth2ResourceServer(oauth -> oauth
                        .authenticationEntryPoint((request, response, exception) -> problem(response, 401, "Authentication required"))
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(token -> actor(accounts, token))))
                .build();
    }

    private AbstractAuthenticationToken actor(AccountRepository accounts, Jwt token) {
        UUID id;
        try {
            id = UUID.fromString(token.getSubject());
        } catch (IllegalArgumentException exception) {
            throw new BadCredentialsException("Invalid subject");
        }
        String role = accounts.findByIdAndEnabledTrue(id).map(AccountEntity::role).orElseThrow(() -> new BadCredentialsException("Account unavailable"));
        return new JwtAuthenticationToken(token, List.of(new SimpleGrantedAuthority("ROLE_" + role)), id.toString());
    }

    private static void problem(HttpServletResponse response, int status, String title) throws IOException {
        response.setStatus(status);
        response.setContentType("application/problem+json");
        response.getWriter().write("{\"status\":" + status + ",\"title\":\"" + title + "\"}");
    }

    @Bean FilterRegistrationBean<OncePerRequestFilter> correlation() {
        OncePerRequestFilter filter = new OncePerRequestFilter() {
            @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                                    FilterChain chain) throws ServletException, IOException {
                UUID id;
                try {
                    id = UUID.fromString(request.getHeader("X-Correlation-ID"));
                } catch (IllegalArgumentException | NullPointerException exception) {
                    id = UUID.randomUUID();
                }
                response.setHeader("X-Correlation-ID", id.toString());
                request.setAttribute("correlationId", id);
                try (var ignored = MDC.putCloseable("correlationId", id.toString())) {
                    chain.doFilter(request, response);
                }
            }
        };
        var registration = new FilterRegistrationBean<>(filter);
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        return registration;
    }
}
