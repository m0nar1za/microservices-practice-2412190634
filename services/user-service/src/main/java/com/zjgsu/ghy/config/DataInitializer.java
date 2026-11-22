package com.zjgsu.ghy.config;

import com.zjgsu.ghy.model.User;
import com.zjgsu.ghy.repository.UserRepository;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

@Component
public class DataInitializer implements CommandLineRunner {

    // BCrypt hash of "password"; never store the plaintext password in the database.
    private static final String TEST_PASSWORD_HASH =
            "$2a$10$dXJ3SW6G7P50lGmMkkmwe.20cQQubK3.HZWzG3YB1tlRy.fqvM/BG";

    private final UserRepository repository;

    public DataInitializer(UserRepository repository) {
        this.repository = repository;
    }

    @Override
    public void run(String... args) {
        seed("resident", "RESIDENT");
        seed("admin", "ADMIN");
    }

    private void seed(String username, String role) {
        if (repository.existsByUsername(username)) {
            return;
        }
        User user = new User();
        user.setUsername(username);
        user.setPasswordHash(TEST_PASSWORD_HASH);
        user.setRole(role);
        repository.save(user);
    }
}
