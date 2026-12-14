package com.rinminh.backend_app.user.service;

import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.user.entity.User;
import com.rinminh.backend_app.user.enums.UserRole;
import com.rinminh.backend_app.user.enums.UserStatus;
import com.rinminh.backend_app.user.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserAccessService {
    private final UserRepository users;
    public UserAccessService(UserRepository users) { this.users = users; }

    @Transactional(readOnly = true)
    public UserRole requireActive(Long userId) {
        return active(users.findById(userId).orElseThrow(() -> ApiException.unauthorized("INVALID_TOKEN"))).getRole();
    }

    /** All auth mutations lock user before session, then refresh token. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockActive(Long userId) {
        active(users.lockById(userId).orElseThrow(() -> ApiException.unauthorized("INVALID_CREDENTIALS")));
    }

    private User active(User user) {
        if (user.getStatus() != UserStatus.ACTIVE) throw ApiException.unauthorized("INVALID_CREDENTIALS");
        return user;
    }
}
