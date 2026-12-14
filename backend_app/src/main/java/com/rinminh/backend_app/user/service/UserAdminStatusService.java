package com.rinminh.backend_app.user.service;

import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.user.entity.User;
import com.rinminh.backend_app.user.enums.*;
import com.rinminh.backend_app.user.repository.UserRepository;
import java.util.HashMap;
import java.util.stream.Stream;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserAdminStatusService {
    private final UserRepository users;
    public UserAdminStatusService(UserRepository users) { this.users = users; }
    public record StatusChange(UserStatus previousStatus, UserStatus newStatus) { }

    /** Caller owns transaction; lock ALL users before touching any session row. */
    @Transactional(propagation = Propagation.MANDATORY)
    public StatusChange change(Long actorId, Long targetId, long version, UserStatus desired) {
        var locked = new HashMap<Long, User>();
        Stream.of(actorId, targetId).distinct().sorted().forEach(id -> users.lockById(id).ifPresent(u -> locked.put(id, u)));
        User actor = locked.get(actorId);
        if (actor == null || actor.getRole() != UserRole.ADMIN || actor.getStatus() != UserStatus.ACTIVE) throw denied();
        User target = locked.get(targetId);
        if (target == null) throw new ApiException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Resource not found.");
        if (actorId.equals(targetId) || target.getRole() != UserRole.USER) throw denied();
        if (target.getVersion() != version || target.getStatus() == desired)
            throw new ApiException(HttpStatus.CONFLICT, "CONCURRENT_MODIFICATION", "Account changed. Reload before trying again.");
        UserStatus previous = target.getStatus();
        target.changeStatus(desired);
        return new StatusChange(previous, desired);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public UserAdminSnapshot flushSnapshot(Long targetId) {
        users.flush();
        return UserAdminSnapshot.of(users.findById(targetId).orElseThrow());
    }

    private ApiException denied() { return new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Access denied."); }
}
