CREATE TABLE recurring_expenses (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    wallet_id BIGINT NOT NULL,
    category_code VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    name VARCHAR(80) NOT NULL,
    amount DECIMAL(19,0) NOT NULL,
    note VARCHAR(255),
    first_due_on DATE NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    request_key CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_recurring_expenses_owner_key (user_id, request_key),
    INDEX idx_recurring_expenses_owner_active (user_id, active),
    CONSTRAINT fk_recurring_expenses_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_recurring_expenses_wallet FOREIGN KEY (wallet_id) REFERENCES wallets (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_recurring_expenses_category FOREIGN KEY (category_code) REFERENCES categories (code) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_recurring_expenses_amount CHECK (amount BETWEEN 1 AND 999999999999999)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE recurring_expense_occurrences (
    recurring_expense_id BIGINT NOT NULL,
    due_on DATE NOT NULL,
    transaction_id BIGINT,
    PRIMARY KEY (recurring_expense_id, due_on),
    UNIQUE KEY uk_recurring_occurrences_transaction (transaction_id),
    CONSTRAINT fk_recurring_occurrences_expense FOREIGN KEY (recurring_expense_id) REFERENCES recurring_expenses (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_recurring_occurrences_transaction FOREIGN KEY (transaction_id) REFERENCES transactions (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
