package com.opspulse.api.config;

import com.opspulse.api.model.AppUser;
import com.opspulse.api.model.UserRole;
import com.opspulse.api.repository.AppUserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
public class BootstrapAdminRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(BootstrapAdminRunner.class);

    private final AppUserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final String adminUsername;
    private final String adminEmail;
    private final String adminPassword;

    public BootstrapAdminRunner(
            AppUserRepository userRepository,
            PasswordEncoder passwordEncoder,
            @Value("${opspulse.bootstrap.admin-username:admin}") String adminUsername,
            @Value("${opspulse.bootstrap.admin-email:admin@opspulse.local}") String adminEmail,
            @Value("${opspulse.bootstrap.admin-password:}") String adminPassword
    ) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.adminUsername = adminUsername;
        this.adminEmail = adminEmail;
        this.adminPassword = adminPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (adminPassword == null || adminPassword.isBlank()) {
            log.info("Bootstrap admin omitido: BOOTSTRAP_ADMIN_PASSWORD no definido.");
            return;
        }
        if (userRepository.existsByUsername(adminUsername)) {
            log.info("Bootstrap admin ya existe: {}", adminUsername);
            return;
        }
        AppUser admin = new AppUser();
        admin.setUsername(adminUsername.trim());
        admin.setEmail(adminEmail.trim());
        admin.setPasswordHash(passwordEncoder.encode(adminPassword));
        admin.setRole(UserRole.ADMIN);
        admin.setActive(true);
        userRepository.save(admin);
        log.info("Usuario ADMIN inicial creado: {}", admin.getUsername());
    }
}
