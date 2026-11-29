package ru.itmo.splitguard.store;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

@Configuration
class StoreApiSecurity {

    @Bean
    @Order(1)
    SecurityFilterChain storeAssignmentApi(HttpSecurity http, @Value("${STORE_API_KEY:}") String apiKey) throws Exception {
        byte[] expected = apiKey.getBytes(StandardCharsets.UTF_8);
        return http.securityMatcher(PathPatternRequestMatcher.withDefaults()
                        .matcher(HttpMethod.POST, AssignmentController.ROUTE))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .exceptionHandling(errors -> errors.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .authorizeHttpRequests(requests -> requests.anyRequest().access((authentication, context) -> {
                    String supplied = context.getRequest().getHeader("X-API-Key");
                    return new AuthorizationDecision(!apiKey.isBlank() && supplied != null
                            && MessageDigest.isEqual(expected, supplied.getBytes(StandardCharsets.UTF_8)));
                }))
                .build();
    }
}
