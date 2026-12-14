package com.rinminh.backend_app.user.service;

import com.rinminh.backend_app.user.entity.User;
import com.rinminh.backend_app.user.enums.UserRole;
import com.rinminh.backend_app.user.enums.UserStatus;
import com.rinminh.backend_app.user.repository.UserRepository;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.crypto.password.PasswordEncoder;

/** Operational tool only; never exposed through public registration or HTTP. */
@Service
@Profile("admin-bootstrap")
public class UserAdminProvisioningService {
    private final UserRepository users;
    private final PasswordEncoder passwords;
    public UserAdminProvisioningService(UserRepository users, PasswordEncoder passwords) { this.users = users; this.passwords = passwords; }
    public record Grant(Long userId, boolean changed) { }

    @Transactional(propagation = Propagation.MANDATORY)
    public Grant grant(String email, String demoPassword) {
        User user = users.lockByEmail(email).orElse(null);
        if (user == null) {
            if (demoPassword == null) throw new IllegalStateException("Register the selected account before promotion.");
            user = users.saveAndFlush(new User(email, passwords.encode(demoPassword), "Admin demo"));
        } else if (demoPassword != null && user.getRole() != UserRole.ADMIN) {
            // Never take over an existing ordinary account using a default demo identity.
            throw new IllegalStateException("Demo identity already belongs to an account. Use explicit promotion instead.");
        } else if (demoPassword != null && !passwords.matches(demoPassword, user.getPasswordHash())) {
            throw new IllegalStateException("Local demo credentials do not match the existing account. No password was reset.");
        }
        if (user.getStatus() != UserStatus.ACTIVE) throw new IllegalStateException("Cannot provision a locked account.");
        boolean changed = user.getRole() != UserRole.ADMIN;
        if (changed) user.grantAdmin();
        return new Grant(user.getId(), changed);
    }
}
