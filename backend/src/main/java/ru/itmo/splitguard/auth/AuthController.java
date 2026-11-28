package ru.itmo.splitguard.auth;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    @GetMapping("/csrf")
    public CsrfToken csrf(CsrfToken token) {
        return token;
    }

    @GetMapping("/me")
    public CurrentEmployee me(@AuthenticationPrincipal UserDetails employee) {
        String role = employee.getAuthorities().iterator().next().getAuthority();
        return new CurrentEmployee(employee.getUsername(), role);
    }

    public record CurrentEmployee(String login, String role) {}
}
