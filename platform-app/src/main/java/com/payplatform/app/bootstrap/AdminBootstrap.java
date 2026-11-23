package com.payplatform.app.bootstrap;

import com.payplatform.core.security.PlatformUser;
import com.payplatform.core.security.PlatformUserRepository;
import com.payplatform.core.security.Role;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

/**
 * Creates the initial platform administrator from configuration if it does not exist yet.
 * Credentials come from environment variables; nothing is hard-coded.
 */
@Component
public class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);
    private static final int MIN_PASSWORD_LENGTH = 12;

    private final PlatformUserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;
    private final String username;
    private final String password;

    public AdminBootstrap(PlatformUserRepository users, PasswordEncoder passwordEncoder, Clock clock,
                          @Value("${platform.bootstrap.admin-username:}") String username,
                          @Value("${platform.bootstrap.admin-password:}") String password) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
        this.username = username;
        this.password = password;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (username.isBlank() || password.isBlank()) {
            log.info("No bootstrap admin configured (platform.bootstrap.admin-username/password)");
            return;
        }
        if (password.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalStateException("Bootstrap admin password must be at least " + MIN_PASSWORD_LENGTH + " characters");
        }
        if (users.existsByUsername(username)) {
            return;
        }
        users.save(new PlatformUser(username, passwordEncoder.encode(password), Role.ADMIN, null, clock.instant()));
        log.info("Created bootstrap admin user '{}'", username);
    }
}
