package ru.itmo.splitguard.auth;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;

@Configuration
public class SecurityConfig {

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    UserDetailsService employeeAccounts(JdbcTemplate jdbc) {
        return login -> jdbc.query("""
                        SELECT login, password_hash, role FROM users WHERE login = ?
                        """, (row, index) -> User.withUsername(row.getString("login"))
                                .password(row.getString("password_hash"))
                                .authorities(row.getString("role"))
                                .build(), login)
                .stream().findFirst()
                .orElseThrow(() -> new UsernameNotFoundException("Employee not found"));
    }

    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    SecurityFilterChain employeeSecurity(HttpSecurity http) throws Exception {
        return http
                .authorizeHttpRequests(access -> access
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/auth/csrf").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/auth/me", "/api/experiments")
                            .hasAnyAuthority("PM", "ANALYST")
                        .requestMatchers(HttpMethod.POST, "/api/experiments").hasAuthority("PM")
                        .requestMatchers(HttpMethod.PATCH, "/api/experiments/{id}").hasAuthority("PM")
                        .requestMatchers(HttpMethod.GET, "/api/experiments/{id}").hasAnyAuthority("PM", "ANALYST")
                        .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/experiments/*/submit").hasAuthority("PM")
                        .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/experiments/*/return", "/api/experiments/*/approve").hasAuthority("ANALYST")
                        .anyRequest().denyAll())
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .requestCache(cache -> cache.disable())
                .formLogin(login -> login
                        .loginPage("/api/auth/login")
                        .successHandler((request, response, auth) -> response.setStatus(HttpServletResponse.SC_NO_CONTENT))
                        .failureHandler((request, response, error) -> response.setStatus(HttpServletResponse.SC_UNAUTHORIZED))
                        .permitAll())
                .logout(logout -> logout
                        .logoutUrl("/api/auth/logout")
                        .deleteCookies("JSESSIONID")
                        .logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)))
                .build();
    }
}
