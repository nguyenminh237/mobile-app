package com.rinminh.backend_app.common.entity;

import java.time.Instant;
import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.Version;
import org.hibernate.annotations.SourceType;
import org.hibernate.annotations.UpdateTimestamp;

@MappedSuperclass
public abstract class VersionedEntity extends GeneratedIdEntity {
    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @UpdateTimestamp(source = SourceType.DB)
    @Column(name = "updated_at", nullable = false, columnDefinition = "datetime(6)")
    private Instant updatedAt;

    public long getVersion() { return version; }
    public Instant getUpdatedAt() { return updatedAt; }
}
