package com.rinminh.backend_app.auth.repository;

import com.rinminh.backend_app.auth.entity.RefreshToken;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {
    interface Pointer { Long getId(); String getSessionId(); Long getUserId(); }

    @Query("select t.id as id, t.sessionId as sessionId, s.userId as userId from RefreshToken t join AuthSession s on s.id = t.sessionId where t.tokenHash = :hash")
    Optional<Pointer> pointer(@Param("hash") String hash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from RefreshToken t where t.id = :id")
    Optional<RefreshToken> lockById(@Param("id") Long id);
}
