package com.trustplatform.config;

import com.trustplatform.auth.RefreshTokenService;
import com.trustplatform.user.AuthProvider;
import com.trustplatform.user.Role;
import com.trustplatform.user.User;
import com.trustplatform.user.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

/**
 * Production only. Earlier versions seeded demo accounts with well-known passwords (admin@trust.org / admin123 ...)
 * and reset them on every start, so those logins may exist in the production database.
 *
 * On every production start this guard:
 *  1. optionally creates / updates a real administrator from ADMIN_BOOTSTRAP_EMAIL + ADMIN_BOOTSTRAP_PASSWORD
 *     (password of 12+ characters), and
 *  2. retires the demo accounts: no admin role, unusable password, all sessions ended. Demo ADMIN accounts go
 *     whatever their password is, but only while another active administrator exists, so a deployment can never
 *     lock itself out. Other demo accounts go only if they still use the well-known password.
 */
@Slf4j
@Profile("prod")
@Component
@Order(1)
@RequiredArgsConstructor
public class ProdSeedAccountGuard implements CommandLineRunner {

    private static final Map<String, String> KNOWN_DEFAULTS = Map.of(
            "admin@trust.org", "admin123",
            "admin2@trust.org", "admin123",
            "donor@trust.org", "donor123",
            "volunteer@trust.org", "volunteer123",
            "user@trust.org", "user123",
            "applicant@trust.org", "applicant123"
    );

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final RefreshTokenService refreshTokenService;

    @Value("${ADMIN_BOOTSTRAP_EMAIL:}")
    private String bootstrapEmail;

    @Value("${ADMIN_BOOTSTRAP_PASSWORD:}")
    private String bootstrapPassword;

    @Override
    public void run(String... args) {
        if (bootstrapEmail != null && !bootstrapEmail.isBlank() && bootstrapPassword != null) {
            if (bootstrapPassword.length() < 12) {
                log.error("[ProdSeedAccountGuard] ADMIN_BOOTSTRAP_PASSWORD must be at least 12 characters: bootstrap admin NOT applied");
            } else {
                String email = bootstrapEmail.trim().toLowerCase();
                User admin = userRepository.findByEmail(email).orElseGet(() -> User.builder()
                        .fullName("Administrator")
                        .email(email)
                        .authProvider(AuthProvider.LOCAL)
                        .build());
                admin.setPassword(passwordEncoder.encode(bootstrapPassword));
                admin.setRole(Role.ADMIN);
                admin.setActive(true);
                userRepository.save(admin);
                log.warn("[ProdSeedAccountGuard] Bootstrap administrator {} is active", email);
            }
        }

        boolean realAdminExists = userRepository.findByRole(Role.ADMIN).stream()
                .anyMatch(a -> a.isActive() && !KNOWN_DEFAULTS.containsKey(a.getEmail().toLowerCase()));

        for (Map.Entry<String, String> e : KNOWN_DEFAULTS.entrySet()) {
            User u = userRepository.findByEmail(e.getKey()).orElse(null);
            if (u == null) continue;

            if (u.getRole() == Role.ADMIN) {
                if (!realAdminExists) {
                    log.error("[ProdSeedAccountGuard] SECURITY: default admin account {} was NOT removed because there is no other "
                            + "active administrator. Set ADMIN_BOOTSTRAP_EMAIL and ADMIN_BOOTSTRAP_PASSWORD (12+ chars) and redeploy.", e.getKey());
                    continue;
                }
                retire(u);
            } else if (u.isActive() && u.getPassword() != null && passwordEncoder.matches(e.getValue(), u.getPassword())) {
                retire(u);
            }
        }
    }

    /** Being inactive only blocks new logins, so the role, password and existing sessions have to go as well. */
    private void retire(User u) {
        u.setRole(Role.USER);
        u.setPassword(passwordEncoder.encode(UUID.randomUUID().toString()));
        u.setActive(false);
        userRepository.save(u);
        refreshTokenService.revokeAllForUser(u.getId());
        log.warn("[ProdSeedAccountGuard] Retired default account {}", u.getEmail());
    }
}
