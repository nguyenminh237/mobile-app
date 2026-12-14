package com.rinminh.backend_app.common.entity;

import java.time.Instant;
import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.SourceType;

/** Technical persistence metadata; business dates still come from the service Clock. */
@MappedSuperclass
public abstract class CreationTimestampedEntity {
    @CreationTimestamp(source = SourceType.DB)
    @Column(name = "created_at", nullable = false, updatable = false, columnDefinition = "datetime(6)")
    private Instant createdAt;

    public Instant getCreatedAt() { return createdAt; }
}
