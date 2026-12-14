CREATE TABLE transactions (
    id BIGINT NOT NULL AUTO_INCREMENT,
    wallet_id BIGINT NOT NULL,
    category_code VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    type VARCHAR(10) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    amount DECIMAL(19,0) NOT NULL,
    occurred_on DATE NOT NULL,
    note VARCHAR(255) NULL,
    source VARCHAR(10) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    deleted_at DATETIME(6) NULL,
    version BIGINT NOT NULL DEFAULT 0,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    CONSTRAINT fk_transactions_wallet FOREIGN KEY (wallet_id) REFERENCES wallets (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_transactions_category FOREIGN KEY (category_code) REFERENCES categories (code)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_transactions_type CHECK (type IN ('INCOME', 'EXPENSE')),
    CONSTRAINT chk_transactions_source CHECK (source IN ('MANUAL', 'VOICE')),
    CONSTRAINT chk_transactions_amount CHECK (amount > 0),
    CONSTRAINT chk_transactions_version CHECK (version >= 0),
    INDEX idx_transactions_wallet_deleted_date (wallet_id, deleted_at, occurred_on, id),
    INDEX idx_transactions_wallet_category_date (wallet_id, category_code, occurred_on)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE savings_goals (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    wallet_id BIGINT NOT NULL,
    name VARCHAR(100) NOT NULL,
    target_amount DECIMAL(19,0) NOT NULL,
    deadline DATE NOT NULL,
    archived_at DATETIME(6) NULL,
    version BIGINT NOT NULL DEFAULT 0,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    CONSTRAINT fk_savings_goals_user FOREIGN KEY (user_id) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_savings_goals_wallet FOREIGN KEY (wallet_id) REFERENCES wallets (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_savings_goals_target CHECK (target_amount > 0),
    CONSTRAINT chk_savings_goals_version CHECK (version >= 0),
    INDEX idx_savings_goals_user_archived_deadline (user_id, archived_at, deadline),
    INDEX idx_savings_goals_wallet_id (wallet_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE goal_entries (
    id BIGINT NOT NULL AUTO_INCREMENT,
    goal_id BIGINT NOT NULL,
    type VARCHAR(10) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    amount DECIMAL(19,0) NOT NULL,
    note VARCHAR(255) NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    CONSTRAINT fk_goal_entries_goal FOREIGN KEY (goal_id) REFERENCES savings_goals (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_goal_entries_type CHECK (type IN ('ALLOCATE', 'RELEASE')),
    CONSTRAINT chk_goal_entries_amount CHECK (amount > 0),
    INDEX idx_goal_entries_goal_id (goal_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE transfers (
    id BIGINT NOT NULL AUTO_INCREMENT,
    source_wallet_id BIGINT NOT NULL,
    destination_wallet_id BIGINT NOT NULL,
    amount DECIMAL(19,0) NOT NULL,
    occurred_on DATE NOT NULL,
    note VARCHAR(255) NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    CONSTRAINT fk_transfers_source_wallet FOREIGN KEY (source_wallet_id) REFERENCES wallets (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_transfers_destination_wallet FOREIGN KEY (destination_wallet_id) REFERENCES wallets (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_transfers_distinct_wallets CHECK (source_wallet_id <> destination_wallet_id),
    CONSTRAINT chk_transfers_amount CHECK (amount > 0),
    INDEX idx_transfers_source_date (source_wallet_id, occurred_on, id),
    INDEX idx_transfers_destination_date (destination_wallet_id, occurred_on, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE idempotency_requests (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    request_key CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    response_status INT NULL,
    response_body JSON NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    CONSTRAINT uk_idempotency_owner_key UNIQUE (user_id, request_key),
    CONSTRAINT fk_idempotency_requests_user FOREIGN KEY (user_id) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_idempotency_response CHECK (
        (response_status IS NULL AND response_body IS NULL)
        OR (response_status IS NOT NULL AND response_status BETWEEN 200 AND 299 AND response_body IS NOT NULL)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
