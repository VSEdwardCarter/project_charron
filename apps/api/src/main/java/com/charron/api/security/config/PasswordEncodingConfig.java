package com.charron.api.security.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Map;

@Configuration
public class PasswordEncodingConfig {

    private static final String ALGORITHM_ID =
            "argon2id";

    private static final int SALT_LENGTH =
            16;

    private static final int HASH_LENGTH =
            32;

    private static final int PARALLELISM =
            1;

    private static final int MEMORY_KIB =
            19 * 1024;

    private static final int ITERATIONS =
            2;

    @Bean
    public PasswordEncoder passwordEncoder() {

        PasswordEncoder argon2Encoder =
                new Argon2PasswordEncoder(
                        SALT_LENGTH,
                        HASH_LENGTH,
                        PARALLELISM,
                        MEMORY_KIB,
                        ITERATIONS
                );

        return new DelegatingPasswordEncoder(
                ALGORITHM_ID,
                Map.of(
                        ALGORITHM_ID,
                        argon2Encoder
                )
        );
    }

}