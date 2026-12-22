package com.trustplatform.config;

import com.trustplatform.auth.RefreshTokenService;
import com.trustplatform.user.Role;
import com.trustplatform.user.User;
import com.trustplatform.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ProdSeedAccountGuardTest {

    private final UserRepository users = mock(UserRepository.class);
    private final RefreshTokenService sessions = mock(RefreshTokenService.class);
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);

    private User admin(long id, String email, String password, boolean active) {
        User u = User.builder().id(id).fullName("A").email(email).password(encoder.encode(password))
                .role(Role.ADMIN).isActive(active).build();
        when(users.findByEmail(email)).thenReturn(Optional.of(u));
        return u;
    }

    private void run(User... admins) {
        when(users.findByRole(Role.ADMIN)).thenReturn(List.of(admins));
        new ProdSeedAccountGuard(users, encoder, sessions).run();
    }

    @Test
    void defaultAdminsAreRetiredWhenARealAdminExists() {
        User first = admin(1, "admin@trust.org", "admin123", true);
        User second = admin(2, "admin2@trust.org", "changed-by-someone", true);
        User real = admin(3, "real@example.com", "a-real-password", true);
        run(first, second, real);
        for (User u : List.of(first, second)) {
            assertEquals(Role.USER, u.getRole());
            assertFalse(u.isActive());
            assertFalse(encoder.matches("admin123", u.getPassword()));
            verify(sessions).revokeAllForUser(u.getId());
        }
        assertEquals(Role.ADMIN, real.getRole());
        assertTrue(real.isActive());
        verify(sessions, never()).revokeAllForUser(3L);
    }

    @Test
    void theOnlyAdminsAreNeverLockedOut() {
        User first = admin(1, "admin@trust.org", "admin123", true);
        User inactive = admin(3, "real@example.com", "a-real-password", false);
        run(first, inactive);
        assertEquals(Role.ADMIN, first.getRole());
        assertTrue(first.isActive());
        verify(users, never()).save(any());
    }
}
