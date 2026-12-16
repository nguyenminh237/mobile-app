CREATE TABLE monthly_budgets (
    user_id BIGINT NOT NULL,
    budget_month DATE NOT NULL,
    category_code VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    limit_amount DECIMAL(19,0) NOT NULL,
    PRIMARY KEY (user_id, budget_month, category_code),
    CONSTRAINT fk_monthly_budgets_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_monthly_budgets_category FOREIGN KEY (category_code) REFERENCES categories (code) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_monthly_budgets_first_day CHECK (DAYOFMONTH(budget_month) = 1),
    CONSTRAINT chk_monthly_budgets_limit CHECK (limit_amount BETWEEN 1 AND 999999999999999)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
