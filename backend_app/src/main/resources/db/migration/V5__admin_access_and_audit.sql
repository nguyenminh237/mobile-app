ALTER TABLE users
    ADD COLUMN role VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'USER',
    ADD COLUMN status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'ACTIVE',
    ADD CONSTRAINT chk_users_role CHECK (role IN ('USER', 'ADMIN')),
    ADD CONSTRAINT chk_users_status CHECK (status IN ('ACTIVE', 'LOCKED')),
    ADD INDEX idx_users_role_status_created (role, status, created_at, id);

CREATE TABLE admin_audit_logs (
    id BIGINT NOT NULL AUTO_INCREMENT,
    actor_user_id BIGINT NOT NULL,
    target_user_id BIGINT NULL,
    action VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    reason VARCHAR(500) NULL,
    previous_status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NULL,
    new_status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NULL,
    trace_id VARCHAR(128) NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    CONSTRAINT fk_admin_audit_actor FOREIGN KEY (actor_user_id) REFERENCES users(id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_admin_audit_target FOREIGN KEY (target_user_id) REFERENCES users(id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_admin_audit_action CHECK (action IN ('ADMIN_GRANTED','USER_LOCKED','USER_UNLOCKED')),
    CONSTRAINT chk_admin_audit_previous CHECK (previous_status IS NULL OR previous_status IN ('ACTIVE','LOCKED')),
    CONSTRAINT chk_admin_audit_new CHECK (new_status IS NULL OR new_status IN ('ACTIVE','LOCKED')),
    INDEX idx_admin_audit_created (created_at, id),
    INDEX idx_admin_audit_actor_created (actor_user_id, created_at, id),
    INDEX idx_admin_audit_target_created (target_user_id, created_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
