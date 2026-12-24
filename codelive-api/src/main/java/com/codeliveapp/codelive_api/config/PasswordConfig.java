package com.codeliveapp.codelive_api.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

@Configuration
public class PasswordConfig {

    @Bean
    PasswordEncoder passwordEncoder() {
        // OWASP minimum: salt 16, hash 32, parallelism 1, memory 19456 KiB (19 MiB), iterations 2
        return new Argon2PasswordEncoder(16, 32, 1, 19456, 2);
    }
}
