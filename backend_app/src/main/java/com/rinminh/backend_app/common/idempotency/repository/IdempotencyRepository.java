package com.rinminh.backend_app.common.idempotency.repository;

import com.rinminh.backend_app.common.idempotency.entity.IdempotencyRequest;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface IdempotencyRepository extends JpaRepository<IdempotencyRequest, Long> {
    Optional<IdempotencyRequest> findByUserIdAndRequestKey(Long userId, String requestKey);
}
