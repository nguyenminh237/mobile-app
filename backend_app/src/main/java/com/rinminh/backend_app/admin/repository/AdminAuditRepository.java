package com.rinminh.backend_app.admin.repository;

import com.rinminh.backend_app.admin.entity.AdminAuditLog;
import org.springframework.data.repository.Repository;

/** Append-only application interface; no delete/update endpoint or repository method. */
public interface AdminAuditRepository extends Repository<AdminAuditLog, Long> {
    AdminAuditLog save(AdminAuditLog log);
}
