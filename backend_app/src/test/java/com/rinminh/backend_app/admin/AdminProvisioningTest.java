package com.rinminh.backend_app.admin;

import com.rinminh.backend_app.admin.repository.AdminAuditRepository;
import com.rinminh.backend_app.admin.service.AdminBootstrapService;
import com.rinminh.backend_app.auth.service.AuthSessionService;
import com.rinminh.backend_app.user.entity.User;
import com.rinminh.backend_app.user.enums.UserRole;
import com.rinminh.backend_app.user.repository.UserRepository;
import com.rinminh.backend_app.user.service.UserAdminProvisioningService;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class AdminProvisioningTest {
    @Test void normalUsersDefaultToActiveUser() {
        var user=new User("test@example.test","testhash","Test");
        assertThat(user.getRole()).isEqualTo(UserRole.USER);
        assertThat(user.getStatus().name()).isEqualTo("ACTIVE");
    }
    @Test void promotionRequiresExistingAccountAndDemoDoesNotTakeOverOrdinaryAccount() {
        var repo=mock(UserRepository.class); var service=new UserAdminProvisioningService(repo,mock(PasswordEncoder.class));
        when(repo.lockByEmail("missing@example.test")).thenReturn(Optional.empty());
        assertThatIllegalStateException().isThrownBy(() -> service.grant("missing@example.test",null));
        when(repo.lockByEmail("used@example.test")).thenReturn(Optional.of(new User("used@example.test","hash","Test")));
        assertThatIllegalStateException().isThrownBy(() -> service.grant("used@example.test","demo-hash"));
        verify(repo,never()).saveAndFlush(any());
    }
    @Test void alreadyAdminDoesNotRevokeOrDuplicateAudit() {
        var users=mock(UserAdminProvisioningService.class); var sessions=mock(AuthSessionService.class);
        var audit=mock(AdminAuditRepository.class); var encoder=mock(PasswordEncoder.class);
        when(users.grant("admin@example.test",null)).thenReturn(new UserAdminProvisioningService.Grant(1L,false));
        assertThat(new AdminBootstrapService(users,sessions,audit).provision("admin@example.test",null)).isFalse();
        verifyNoInteractions(sessions,audit,encoder);
    }
    @Test void promotionRevokesBeforeWritingAuditAndDoesNotSwallowAuditFailure() {
        var users=mock(UserAdminProvisioningService.class); var sessions=mock(AuthSessionService.class);
        var audit=mock(AdminAuditRepository.class); var encoder=mock(PasswordEncoder.class);
        when(users.grant("admin@example.test",null)).thenReturn(new UserAdminProvisioningService.Grant(1L,true));
        when(audit.save(any())).thenThrow(new IllegalStateException("simulated audit failure"));
        assertThatIllegalStateException().isThrownBy(() -> new AdminBootstrapService(users,sessions,audit).provision("admin@example.test",null));
        var order=inOrder(users,sessions,audit); order.verify(users).grant("admin@example.test",null);
        order.verify(sessions).revokeAllForUser(1L); order.verify(audit).save(any());
        // Actual transaction rollback is covered by AdminAccessIT, not this mock test.
    }
}
