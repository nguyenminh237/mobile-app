package com.rinminh.backend_app.user.service;

import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.user.dto.response.UserResponse;
import com.rinminh.backend_app.user.entity.User;
import com.rinminh.backend_app.user.repository.UserRepository;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserService {
    private final UserRepository users;
    public UserService(UserRepository users) { this.users = users; }

    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void lockForWalletCreation(Long userId) {
        users.lockById(userId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Resource not found."));
    }

    @Transactional
    public UserResponse create(String displayName, String email, String passwordHash) {
        User user = users.saveAndFlush(new User(email, passwordHash, displayName));
        return response(user, true);
    }

    @Transactional(readOnly = true)
    public Optional<UserCredentials> credentials(String email) {
        return users.findByEmail(email).map(user -> new UserCredentials(user.getId(), user.getPasswordHash()));
    }

    @Transactional(readOnly = true)
    public UserResponse profile(Long userId, boolean walletSetupRequired) {
        return response(users.findById(userId).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Resource not found.")), walletSetupRequired);
    }

    private UserResponse response(User user, boolean walletSetupRequired) {
        return new UserResponse(user.getId().toString(), user.getDisplayName(), user.getEmail(), walletSetupRequired);
    }
}
