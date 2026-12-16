-- Run through seed-demo.ps1, which sets @demo_email for this connection.
SET time_zone = '+00:00';
START TRANSACTION;

SET @account_id = NULL;
SELECT id INTO @account_id FROM users
WHERE email = @demo_email COLLATE utf8mb4_0900_as_ci FOR UPDATE;

SET @seed_status = CASE
    WHEN @account_id IS NULL THEN 'NO_ACCOUNT'
    WHEN EXISTS (
        SELECT 1 FROM transactions t JOIN wallets w ON w.id = t.wallet_id WHERE w.user_id = @account_id
    ) OR EXISTS (
        SELECT 1 FROM transfers t JOIN wallets w ON w.id IN (t.source_wallet_id, t.destination_wallet_id)
        WHERE w.user_id = @account_id
    ) OR EXISTS (SELECT 1 FROM monthly_budgets WHERE user_id = @account_id)
      OR EXISTS (SELECT 1 FROM savings_goals WHERE user_id = @account_id)
      OR EXISTS (SELECT 1 FROM recurring_expenses WHERE user_id = @account_id) THEN 'HAS_DATA'
    WHEN EXISTS (
        SELECT 1 FROM wallets WHERE user_id = @account_id
        AND name IN ('BIDV', 'MBBank', 'Tiền mặt', 'Tiết kiệm')
        AND (closed_at IS NOT NULL OR kind <> IF(name = 'Tiết kiệm', 'SAVINGS', 'REGULAR'))
    ) THEN 'WALLET_CONFLICT'
    ELSE 'SEEDED'
END;
SET @owner = IF(@seed_status = 'SEEDED', @account_id, NULL);
SET @today = DATE(UTC_TIMESTAMP() + INTERVAL 7 HOUR);
SET @month = DATE_SUB(@today, INTERVAL (DAYOFMONTH(@today) - 1) DAY);

INSERT INTO wallets (user_id, name, kind, opening_balance)
SELECT @owner, seed.name, seed.kind, seed.balance
FROM (
    SELECT 'BIDV' AS name, 'REGULAR' AS kind, 2000000 AS balance
    UNION ALL SELECT 'MBBank', 'REGULAR', 1000000
    UNION ALL SELECT 'Tiền mặt', 'REGULAR', 2000000
    UNION ALL SELECT 'Tiết kiệm', 'SAVINGS', 3000000
) seed
WHERE @owner IS NOT NULL AND NOT EXISTS (
    SELECT 1 FROM wallets w WHERE w.user_id = @owner AND w.name = seed.name COLLATE utf8mb4_0900_as_ci
);

INSERT INTO transactions (wallet_id, category_code, type, amount, occurred_on, note, source)
WITH months AS (
    SELECT @month AS month_start, 0 AS offset_month
    UNION ALL SELECT @month - INTERVAL 1 MONTH, 1
    UNION ALL SELECT @month - INTERVAL 2 MONTH, 2
), samples AS (
    SELECT 'BIDV' AS wallet, 'SALARY' AS category, 1 AS day_offset, 10500000 AS amount, 'Lương tháng' AS note
    UNION ALL SELECT 'MBBank', 'OTHER_INCOME', 2, 1400000, 'Thu nhập dự án ngoài giờ'
    UNION ALL SELECT 'BIDV', 'BILLS', 3, 3200000, 'Tiền thuê nhà'
    UNION ALL SELECT 'Tiền mặt', 'FOOD', 4, 85000, 'Ăn sáng cuối tuần'
    UNION ALL SELECT 'MBBank', 'TRANSPORT', 5, 180000, 'Đổ xăng'
    UNION ALL SELECT 'BIDV', 'FOOD', 6, 385000, 'Đi siêu thị'
    UNION ALL SELECT 'MBBank', 'SHOPPING', 7, 690000, 'Mua đồ gia dụng'
    UNION ALL SELECT 'Tiền mặt', 'FOOD', 8, 95000, 'Ăn trưa'
    UNION ALL SELECT 'BIDV', 'BILLS', 9, 410000, 'Tiền điện, nước'
    UNION ALL SELECT 'MBBank', 'TRANSPORT', 10, 145000, 'Xe công nghệ'
    UNION ALL SELECT 'BIDV', 'EDUCATION', 11, 450000, 'Khóa học trực tuyến'
    UNION ALL SELECT 'MBBank', 'HEALTH', 12, 280000, 'Mua thuốc'
    UNION ALL SELECT 'Tiền mặt', 'OTHER_EXPENSE', 13, 180000, 'Xem phim'
    UNION ALL SELECT 'MBBank', 'FOOD', 14, 265000, 'Ăn tối với bạn'
    UNION ALL SELECT 'BIDV', 'REFUND', 15, 125000, 'Hoàn tiền mua hàng'
    UNION ALL SELECT 'MBBank', 'BILLS', 16, 95000, 'Cước điện thoại'
    UNION ALL SELECT 'BIDV', 'FOOD', 19, 345000, 'Mua thực phẩm'
    UNION ALL SELECT 'MBBank', 'SHOPPING', 23, 325000, 'Mua quần áo'
    UNION ALL SELECT 'Tiền mặt', 'TRANSPORT', 25, 80000, 'Gửi xe và đi xe buýt'
    UNION ALL SELECT 'BIDV', 'BONUS', 27, 550000, 'Thưởng hiệu suất'
)
SELECT w.id, c.code, c.type,
       s.amount + IF(s.category IN ('FOOD', 'SHOPPING'), m.offset_month * 25000, 0),
       DATE_ADD(m.month_start, INTERVAL (s.day_offset - 1) DAY), s.note, 'MANUAL'
FROM samples s
CROSS JOIN months m
JOIN wallets w ON w.user_id = @owner AND w.name = s.wallet COLLATE utf8mb4_0900_as_ci
JOIN categories c ON c.code = s.category AND c.active
WHERE DATE_ADD(m.month_start, INTERVAL (s.day_offset - 1) DAY) <= @today;

INSERT INTO transfers (source_wallet_id, destination_wallet_id, amount, occurred_on, note)
WITH months AS (
    SELECT @month AS month_start
    UNION ALL SELECT @month - INTERVAL 1 MONTH
    UNION ALL SELECT @month - INTERVAL 2 MONTH
), samples AS (
    SELECT 'MBBank' AS wallet, 5 AS day_offset, 750000 AS amount, 'Chuyển tiền chi tiêu' AS note
    UNION ALL SELECT 'Tiết kiệm', 13, 1300000, 'Gửi tiết kiệm'
    UNION ALL SELECT 'Tiền mặt', 2, 600000, 'Rút tiền mặt'
)
SELECT source.id, target.id, s.amount, DATE_ADD(m.month_start, INTERVAL (s.day_offset - 1) DAY), s.note
FROM samples s
CROSS JOIN months m
JOIN wallets source ON source.user_id = @owner AND source.name = 'BIDV'
JOIN wallets target ON target.user_id = @owner AND target.name = s.wallet COLLATE utf8mb4_0900_as_ci
WHERE DATE_ADD(m.month_start, INTERVAL (s.day_offset - 1) DAY) <= @today;

INSERT INTO monthly_budgets (user_id, budget_month, category_code, limit_amount)
WITH months AS (
    SELECT @month AS month_start
    UNION ALL SELECT @month - INTERVAL 1 MONTH
    UNION ALL SELECT @month - INTERVAL 2 MONTH
), samples AS (
    SELECT 'FOOD' AS category, 1800000 AS amount
    UNION ALL SELECT 'TRANSPORT', 490000
    UNION ALL SELECT 'SHOPPING', 600000
    UNION ALL SELECT 'BILLS', 3900000
)
SELECT @owner, m.month_start, c.code, s.amount
FROM samples s CROSS JOIN months m
JOIN categories c ON c.code = s.category AND c.type = 'EXPENSE' AND c.active
WHERE @owner IS NOT NULL;

INSERT INTO savings_goals (user_id, wallet_id, name, target_amount, deadline)
SELECT @owner, id, 'Quỹ dự phòng', 12000000, @today + INTERVAL 6 MONTH
FROM wallets WHERE user_id = @owner AND name = 'Tiết kiệm'
UNION ALL
SELECT @owner, id, 'Du lịch Đà Nẵng', 6500000, @today + INTERVAL 3 MONTH
FROM wallets WHERE user_id = @owner AND name = 'Tiết kiệm';

INSERT INTO goal_entries (goal_id, type, amount, note)
SELECT id, 'ALLOCATE', IF(name = 'Quỹ dự phòng', 900000, 500000), 'Phân bổ ban đầu'
FROM savings_goals WHERE user_id = @owner;

INSERT INTO recurring_expenses (user_id, wallet_id, category_code, name, amount, note, first_due_on, request_key, request_hash)
SELECT @owner, w.id, c.code, s.name, s.amount, 'Khoản chi hằng tháng', s.first_due_on, UUID(), SHA2(s.name, 256)
FROM (
    SELECT 'BIDV' AS wallet, 'Tiền thuê nhà' AS name, 3200000 AS amount, @month + INTERVAL 1 MONTH + INTERVAL 2 DAY AS first_due_on
    UNION ALL SELECT 'BIDV', 'Tiền internet', 220000, @today + INTERVAL 4 DAY
    UNION ALL SELECT 'MBBank', 'Cước điện thoại', 95000, @today + INTERVAL 2 DAY
) s
JOIN wallets w ON w.user_id = @owner AND w.name = s.wallet COLLATE utf8mb4_0900_as_ci
JOIN categories c ON c.code = 'BILLS' AND c.type = 'EXPENSE' AND c.active;

COMMIT;
SELECT @seed_status;
