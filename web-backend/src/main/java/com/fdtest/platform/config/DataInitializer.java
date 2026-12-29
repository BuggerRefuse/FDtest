package com.fdtest.platform.config;

import com.fdtest.platform.user.User;
import com.fdtest.platform.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.password.PasswordEncoder;

@Configuration
public class DataInitializer {

    private static final Logger log = LoggerFactory.getLogger(DataInitializer.class);

    @Bean
    public CommandLineRunner initAdmin(UserRepository userRepository, PasswordEncoder passwordEncoder,
                                       @Value("${app.admin.username:admin}") String adminUsername,
                                       @Value("${app.admin.password:admin123}") String adminPassword) {
        return args -> {
            if (!userRepository.existsByUsername(adminUsername)) {
                User admin = new User();
                admin.setUsername(adminUsername);
                admin.setPassword(passwordEncoder.encode(adminPassword));
                admin.setNickname("Administrator");
                admin.setRole("ADMIN");
                userRepository.save(admin);
                log.info("initial admin account created: {}", adminUsername);
            }
        };
    }
}
