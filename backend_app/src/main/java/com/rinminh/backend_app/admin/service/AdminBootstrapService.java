package com.rinminh.backend_app.admin.service;

import com.rinminh.backend_app.admin.entity.AdminAuditLog;
import com.rinminh.backend_app.admin.repository.AdminAuditRepository;
import com.rinminh.backend_app.auth.service.AuthSessionService;
import com.rinminh.backend_app.user.service.UserAdminProvisioningService;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("admin-bootstrap")
public class AdminBootstrapService {
    private final UserAdminProvisioningService users;
    private final AuthSessionService sessions;
    private final AdminAuditRepository audit;
    public AdminBootstrapService(UserAdminProvisioningService users, AuthSessionService sessions,
            AdminAuditRepository audit) {
        this.users = users; this.sessions = sessions; this.audit = audit;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean provision(String email, String demoPassword) {
        var grant = users.grant(email, demoPassword);
        if (!grant.changed()) return false; // Never reset an existing admin's password/sessions.
        sessions.revokeAllForUser(grant.userId());
        audit.save(AdminAuditLog.bootstrapGrant(grant.userId()));
        return true;
    }
}
