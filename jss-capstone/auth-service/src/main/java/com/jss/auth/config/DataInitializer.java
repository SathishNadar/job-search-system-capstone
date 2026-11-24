package com.jss.auth.config;

import com.jss.auth.entity.User;
import com.jss.auth.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Seeds sample Employer and Job Seeker accounts with BCrypt-hashed passwords
 * if MySQL 'auth_db.users' is empty on startup.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class DataInitializer implements CommandLineRunner {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    @Override
    public void run(String... args) {
        if (userRepository.count() == 0) {
            log.info("Seeding initial authenticated User accounts into MySQL ('auth_db')...");

            User employer = User.builder()
                    .username("capgemini_hr")
                    .email("careers@capgemini.com")
                    .password(passwordEncoder.encode("Pass@123"))
                    .role("EMPLOYER")
                    .build();

            User seeker = User.builder()
                    .username("sathish_nadar")
                    .email("sathish.nadar@example.com")
                    .password(passwordEncoder.encode("Pass@123"))
                    .role("JOB_SEEKER")
                    .build();

            userRepository.save(employer);
            userRepository.save(seeker);

            log.info("Successfully seeded 2 User accounts (passwords hashed with BCrypt).");
        } else {
            log.info("Users table already contains data. Skipping seeding.");
        }
    }
}
