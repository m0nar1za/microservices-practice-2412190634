package com.zjgsu.ghy.controller;

import com.zjgsu.ghy.model.User;
import com.zjgsu.ghy.repository.UserRepository;
import com.zjgsu.ghy.security.JwtService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final UserRepository repository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthController(UserRepository repository,
                          PasswordEncoder passwordEncoder,
                          JwtService jwtService) {
        this.repository = repository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody LoginRequest request) {
        User user = repository.findByUsername(request.username()).orElse(null);
        if (user == null || user.getPasswordHash() == null
                || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("code", 401, "message", "Invalid username or password"));
        }

        String token = jwtService.generate(user);
        return ResponseEntity.ok(new LoginResponse(
                token, "Bearer", user.getRole(), jwtService.getExpirationSeconds()));
    }

    public record LoginRequest(String username, String password) {
    }

    public record LoginResponse(String token, String tokenType, String role, long expiresIn) {
    }
}
