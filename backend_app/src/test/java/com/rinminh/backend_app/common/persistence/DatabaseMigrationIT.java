package com.rinminh.backend_app.common.persistence;

import com.rinminh.backend_app.auth.entity.AuthSession;
import com.rinminh.backend_app.auth.entity.RefreshToken;
import com.rinminh.backend_app.category.entity.Category;
import com.rinminh.backend_app.category.enums.CategoryType;
import com.rinminh.backend_app.common.idempotency.entity.IdempotencyRequest;
import com.rinminh.backend_app.saving.entity.GoalEntry;
import com.rinminh.backend_app.saving.entity.SavingsGoal;
import com.rinminh.backend_app.saving.enums.GoalEntryType;
import com.rinminh.backend_app.transaction.entity.FinancialTransaction;
import com.rinminh.backend_app.transaction.enums.TransactionSource;
import com.rinminh.backend_app.transaction.enums.TransactionType;
import com.rinminh.backend_app.transfer.entity.Transfer;
import com.rinminh.backend_app.user.entity.User;
import com.rinminh.backend_app.wallet.entity.Wallet;
import com.rinminh.backend_app.wallet.enums.WalletKind;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.PersistenceException;
import jakarta.validation.ConstraintViolationException;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.flywaydb.core.Flyway;
import org.hibernate.StaleObjectStateException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DataAccessException;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Runs only against a fresh, disposable MySQL schema; never the developer volume. */
@SpringBootTest
@org.springframework.test.context.ActiveProfiles("test")
@Testcontainers
class DatabaseMigrationIT {
    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0.36")
            .withCommand("--default-time-zone=+00:00", "--character-set-server=utf8mb4", "--collation-server=utf8mb4_unicode_ci");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired Flyway flyway;
    @Autowired EntityManagerFactory emf;
    @PersistenceContext EntityManager em;

    @Test
    void emptyDatabaseMigratesAndSecondRunDoesNotChangeHistoryOrSeed() {
        assertThat(flyway.info().applied()).hasSize(7);
        assertThat(flyway.info().pending()).isEmpty();
        assertThat(flyway.info().current().getVersion().toString()).isEqualTo("7");
        var history = jdbc.queryForList("SELECT version, checksum, success FROM flyway_schema_history ORDER BY installed_rank");
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        flyway.validate();
        assertThat(jdbc.queryForList("SELECT version, checksum, success FROM flyway_schema_history ORDER BY installed_rank")).isEqualTo(history);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM categories", Integer.class)).isEqualTo(11);
        assertThat(jdbc.queryForList("SELECT code FROM categories WHERE type='INCOME' ORDER BY code", String.class))
                .containsExactly("BONUS", "OTHER_INCOME", "REFUND", "SALARY");
        assertThat(jdbc.queryForList("SELECT code FROM categories WHERE type='EXPENSE' ORDER BY code", String.class))
                .containsExactly("BILLS", "EDUCATION", "FOOD", "HEALTH", "OTHER_EXPENSE", "SHOPPING", "TRANSPORT");
        assertThat(jdbc.queryForObject("SELECT label FROM categories WHERE code='FOOD'", String.class)).isEqualTo("Ăn uống");
        for (String table : List.of("users", "wallets", "transactions", "savings_goals", "transfers", "goal_entries", "auth_sessions", "refresh_tokens", "idempotency_requests", "admin_audit_logs",
                "monthly_budgets", "recurring_expenses", "recurring_expense_occurrences")) {
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class)).as(table + " has no demo seed").isZero();
        }
    }

    @Test
    void schemaHasExpectedTypesIndexesAndRestrictedForeignKeys() {
        assertThat(emf.getMetamodel().getEntities()).hasSize(11); // Context startup already ran Hibernate validate.
        assertThat(jdbc.queryForList("SELECT table_name FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name <> 'flyway_schema_history'", String.class))
                .containsExactlyInAnyOrder("users", "auth_sessions", "refresh_tokens", "wallets", "categories", "transactions", "savings_goals", "goal_entries", "transfers", "idempotency_requests", "admin_audit_logs",
                        "monthly_budgets", "recurring_expenses", "recurring_expense_occurrences");
        for (String table : List.of("wallets", "transactions", "savings_goals", "goal_entries", "transfers")) {
            String column = table.equals("wallets") ? "opening_balance" : table.equals("savings_goals") ? "target_amount" : "amount";
            var metadata = jdbc.queryForMap("SELECT data_type, numeric_precision, numeric_scale FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name=? AND column_name=?", table, column);
            assertThat(metadata.get("DATA_TYPE").toString()).isEqualTo("decimal");
            assertThat(((Number) metadata.get("NUMERIC_PRECISION")).intValue()).isEqualTo(19);
            assertThat(((Number) metadata.get("NUMERIC_SCALE")).intValue()).isZero();
        }
        assertThat(jdbc.queryForObject("SELECT data_type FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='idempotency_requests' AND column_name='response_body'", String.class)).isEqualTo("json");
        assertThat(jdbc.queryForList("SELECT column_name FROM information_schema.columns WHERE table_schema=DATABASE() AND data_type='enum'", String.class)).isEmpty();
        assertThat(jdbc.queryForList("SELECT column_name FROM information_schema.columns WHERE table_schema=DATABASE() AND column_name IN ('balance','allocated','available','current_amount')", String.class)).isEmpty();
        var rules = jdbc.queryForList("SELECT delete_rule, update_rule FROM information_schema.referential_constraints WHERE constraint_schema=DATABASE()");
        assertThat(rules).hasSize(20);
        assertThat(jdbc.queryForList("SELECT constraint_name FROM information_schema.referential_constraints WHERE constraint_schema=DATABASE()", String.class))
                .containsExactlyInAnyOrder("fk_auth_sessions_user", "fk_refresh_tokens_session", "fk_wallets_user",
                        "fk_admin_audit_actor", "fk_admin_audit_target", "fk_transactions_wallet", "fk_transactions_category", "fk_savings_goals_user", "fk_savings_goals_wallet",
                        "fk_goal_entries_goal", "fk_transfers_source_wallet", "fk_transfers_destination_wallet", "fk_idempotency_requests_user",
                        "fk_monthly_budgets_user", "fk_monthly_budgets_category", "fk_recurring_expenses_user", "fk_recurring_expenses_wallet",
                        "fk_recurring_expenses_category", "fk_recurring_occurrences_expense", "fk_recurring_occurrences_transaction");
        for (var rule : rules) {
            assertThat(rule.get("DELETE_RULE")).isEqualTo("RESTRICT");
            assertThat(rule.get("UPDATE_RULE")).isEqualTo("RESTRICT");
        }
        var monetaryColumns = jdbc.queryForList("SELECT numeric_precision, numeric_scale FROM information_schema.columns WHERE table_schema=DATABASE() AND column_name IN ('amount','opening_balance','target_amount','limit_amount')");
        assertThat(monetaryColumns).hasSize(7);
        for (var column : monetaryColumns) {
            assertThat(((Number) column.get("NUMERIC_PRECISION")).intValue()).isEqualTo(19);
            assertThat(((Number) column.get("NUMERIC_SCALE")).intValue()).isZero();
        }
        assertThat(jdbc.queryForObject("SELECT data_type FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='idempotency_requests' AND column_name='response_body'", String.class)).isEqualTo("json");
        assertThat(jdbc.queryForObject("SELECT data_type FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='transactions' AND column_name='occurred_on'", String.class)).isEqualTo("date");
        assertThat(jdbc.queryForObject("SELECT datetime_precision FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='transactions' AND column_name='created_at'", Integer.class)).isEqualTo(6);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name<>'flyway_schema_history' AND engine='InnoDB'", Integer.class)).isEqualTo(14);
        Map<String, String> expectedIndexes = Map.ofEntries(
                Map.entry("idx_transactions_wallet_deleted_date", "wallet_id,deleted_at,occurred_on,id"),
                Map.entry("idx_transactions_wallet_category_date", "wallet_id,category_code,occurred_on"),
                Map.entry("idx_savings_goals_user_archived_deadline", "user_id,archived_at,deadline"),
                Map.entry("idx_goal_entries_goal_id", "goal_id,id"),
                Map.entry("idx_transfers_source_date", "source_wallet_id,occurred_on,id"),
                Map.entry("idx_transfers_destination_date", "destination_wallet_id,occurred_on,id"),
                Map.entry("uk_idempotency_owner_key", "user_id,request_key"),
                Map.entry("uk_wallet_owner_name", "user_id,name"));
        for (var index : expectedIndexes.entrySet()) {
            assertThat(jdbc.queryForObject("SELECT GROUP_CONCAT(column_name ORDER BY seq_in_index) FROM information_schema.statistics WHERE table_schema=DATABASE() AND index_name=?", String.class, index.getKey())).isEqualTo(index.getValue());
        }
        assertThat(jdbc.queryForObject("SELECT @@session.time_zone", String.class)).isEqualTo("+00:00");
    }

    @Test
    @Transactional
    void allEntityMappingsRoundTripWithoutLosingMoneyDatesEnumsOrJson() {
        User user = new User("mapping@example.test", "test-hash-not-a-real-password", "Người dùng thử");
        em.persist(user);
        Wallet regular = new Wallet(user.getId(), "Tiền mặt", WalletKind.REGULAR, new BigDecimal("9999999999999999999"));
        Wallet saving = new Wallet(user.getId(), "Tiết kiệm", WalletKind.SAVINGS, BigDecimal.ZERO);
        em.persist(regular);
        em.persist(saving);
        Category category = new Category("TEST_EXPENSE", CategoryType.EXPENSE, "Danh mục thử", 99, true);
        em.persist(category);
        LocalDate date = LocalDate.of(2026, 11, 18);
        Instant expires = Instant.parse("2026-11-25T04:05:06.123456Z");
        String sessionId = UUID.randomUUID().toString();
        AuthSession session = new AuthSession(sessionId, user.getId(), expires, expires.minus(7, ChronoUnit.DAYS));
        em.persist(session);
        RefreshToken token = new RefreshToken(sessionId, "a".repeat(64), expires);
        em.persist(token);
        FinancialTransaction transaction = new FinancialTransaction(regular.getId(), category.getCode(), TransactionType.EXPENSE, new BigDecimal("9007199254740993"), date, "Ăn trưa", TransactionSource.MANUAL);
        em.persist(transaction);
        SavingsGoal goal = new SavingsGoal(user.getId(), saving.getId(), "Mua laptop", new BigDecimal("20000000"), LocalDate.of(2027, 1, 1));
        em.persist(goal);
        GoalEntry entry = new GoalEntry(goal.getId(), GoalEntryType.ALLOCATE, new BigDecimal("400000"), null);
        Transfer transfer = new Transfer(regular.getId(), saving.getId(), new BigDecimal("1000000"), date, null);
        em.persist(entry);
        em.persist(transfer);
        IdempotencyRequest replay = new IdempotencyRequest(user.getId(), UUID.randomUUID().toString(), "b".repeat(64), 201, Map.of("id", "55", "amount", "9007199254740993"));
        IdempotencyRequest pending = new IdempotencyRequest(user.getId(), UUID.randomUUID().toString(), "c".repeat(64), null, null);
        em.persist(replay);
        em.persist(pending);
        em.flush();
        em.clear();
        assertThat(em.find(User.class, user.getId()).getDisplayName()).isEqualTo("Người dùng thử");
        assertThat(em.find(Wallet.class, regular.getId()).getOpeningBalance()).isEqualByComparingTo("9999999999999999999");
        assertThat(em.find(Wallet.class, saving.getId()).getKind()).isEqualTo(WalletKind.SAVINGS);
        assertThat(em.find(Wallet.class, regular.getId()).getCurrency()).isEqualTo("VND");
        assertThat(em.find(Category.class, category.getCode()).getType()).isEqualTo(CategoryType.EXPENSE);
        assertThat(em.find(AuthSession.class, sessionId).getExpiresAt()).isEqualTo(expires);
        assertThat(em.find(RefreshToken.class, token.getId()).getTokenHash()).isEqualTo("a".repeat(64));
        var loaded = em.find(FinancialTransaction.class, transaction.getId());
        assertThat(loaded.getAmount()).isEqualByComparingTo("9007199254740993");
        assertThat(loaded.getOccurredOn()).isEqualTo(date);
        assertThat(loaded.getType()).isEqualTo(TransactionType.EXPENSE);
        assertThat(loaded.getSource()).isEqualTo(TransactionSource.MANUAL);
        assertThat(loaded.getNote()).isEqualTo("Ăn trưa");
        assertThat(loaded.getVersion()).isZero();
        assertThat(loaded.getDeletedAt()).isNull();
        assertThat(loaded.getUpdatedAt()).isNotNull();
        String storedTime = jdbc.queryForObject("SELECT DATE_FORMAT(created_at, '%Y-%m-%d %H:%i:%s.%f') FROM transactions WHERE id=?", String.class, transaction.getId());
        assertThat(loaded.getCreatedAt()).isEqualTo(LocalDateTime.parse(storedTime, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSSSSS")).toInstant(ZoneOffset.UTC));
        assertThat(em.find(SavingsGoal.class, goal.getId()).getWalletId()).isEqualTo(saving.getId());
        assertThat(em.find(GoalEntry.class, entry.getId()).getType()).isEqualTo(GoalEntryType.ALLOCATE);
        assertThat(em.find(Transfer.class, transfer.getId()).getDestinationWalletId()).isEqualTo(saving.getId());
        assertThat(em.find(IdempotencyRequest.class, replay.getId()).getResponseBody()).containsEntry("amount", "9007199254740993");
        assertThat(jdbc.queryForObject("SELECT JSON_TYPE(response_body) FROM idempotency_requests WHERE id=?", String.class, replay.getId())).isEqualTo("OBJECT");
        assertThat(em.find(IdempotencyRequest.class, pending.getId()).getResponseStatus()).isNull();
        assertThat(em.find(IdempotencyRequest.class, pending.getId()).getResponseBody()).isNull();
    }

    static Stream<Arguments> invalidValues() {
        return Stream.of(
                Arguments.of("users", "version", -1),
                Arguments.of("wallets", "kind", "UNKNOWN"), Arguments.of("wallets", "kind", "savings"),
                Arguments.of("wallets", "currency", "USD"), Arguments.of("wallets", "opening_balance", "-1"), Arguments.of("wallets", "version", -1),
                Arguments.of("transactions", "type", "UNKNOWN"), Arguments.of("transactions", "type", "TRANSFER"), Arguments.of("transactions", "type", "expense"),
                Arguments.of("transactions", "source", "AI"), Arguments.of("transactions", "amount", "0"), Arguments.of("transactions", "amount", "-1"), Arguments.of("transactions", "amount", null),
                Arguments.of("transactions", "version", -1), Arguments.of("transactions", "amount", "10000000000000000000"),
                Arguments.of("savings_goals", "target_amount", "0"), Arguments.of("savings_goals", "target_amount", "-1"), Arguments.of("savings_goals", "version", -1),
                Arguments.of("goal_entries", "type", "UNKNOWN"), Arguments.of("goal_entries", "amount", "0"), Arguments.of("goal_entries", "amount", "-1"),
                Arguments.of("transfers", "amount", "0"), Arguments.of("transfers", "amount", "-1"));
    }

    @ParameterizedTest(name = "{0}.{1} rejects {2}")
    @MethodSource("invalidValues")
    @Transactional
    void databaseRejectsInvalidRowValues(String table, String column, Object value) {
        Fixture f = fixture();
        long id = switch (table) {
            case "users" -> f.user;
            case "wallets" -> f.source;
            case "transactions" -> f.transaction;
            case "savings_goals" -> f.goal;
            case "goal_entries" -> f.entry;
            case "transfers" -> f.transfer;
            default -> throw new IllegalArgumentException(table);
        };
        int errorCode = value == null ? 1048 : "10000000000000000000".equals(value) ? 1264 : 3819;
        assertSqlError(() -> jdbc.update("UPDATE " + table + " SET " + column + "=? WHERE id=?", value, id), errorCode);
    }

    @Test
    @Transactional
    void foreignKeysPreventOrphansAndPhysicalDeletionOfHistoryParents() {
        Fixture f = fixture();
        assertThatThrownBy(() -> jdbc.update("UPDATE wallets SET user_id=? WHERE id=?", Long.MAX_VALUE, f.source)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE transactions SET category_code='NO_SUCH_CODE' WHERE id=?", f.transaction)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE goal_entries SET goal_id=? WHERE id=?", Long.MAX_VALUE, f.entry)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE transfers SET destination_wallet_id=? WHERE id=?", Long.MAX_VALUE, f.transfer)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("DELETE FROM users WHERE id=?", f.user)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("DELETE FROM wallets WHERE id=?", f.source)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("DELETE FROM savings_goals WHERE id=?", f.goal)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @Transactional
    void uniquenessIsScopedAndWalletNamesIgnoreCaseButPreserveVietnameseAccents() {
        Fixture f = fixture();
        assertThatThrownBy(() -> jdbc.update("INSERT INTO users(email,password_hash,display_name) SELECT UPPER(email),password_hash,display_name FROM users WHERE id=?", f.user)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO wallets(user_id,name,kind,opening_balance) VALUES (?, 'cash', 'REGULAR', 0)", f.user)).isInstanceOf(DataIntegrityViolationException.class);
        jdbc.update("INSERT INTO wallets(user_id,name,kind,opening_balance) VALUES (?, 'Ví', 'REGULAR', 0), (?, 'Vi', 'REGULAR', 0)", f.user, f.user);
        long otherUser = userRow();
        jdbc.update("INSERT INTO wallets(user_id,name,kind,opening_balance) VALUES (?, 'Cash', 'REGULAR', 0)", otherUser);
        String key = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO idempotency_requests(user_id,request_key,request_hash) VALUES (?,?,?)", f.user, key, "a".repeat(64));
        assertThatThrownBy(() -> jdbc.update("INSERT INTO idempotency_requests(user_id,request_key,request_hash) VALUES (?,?,?)", f.user, key, "b".repeat(64))).isInstanceOf(DataIntegrityViolationException.class);
        jdbc.update("INSERT INTO idempotency_requests(user_id,request_key,request_hash) VALUES (?,?,?)", otherUser, key, "c".repeat(64));
    }

    @Test
    @Transactional
    void transferAndReplayChecksRejectInvalidCombinations() {
        Fixture f = fixture();
        assertSqlError(() -> jdbc.update("UPDATE transfers SET destination_wallet_id=source_wallet_id WHERE id=?", f.transfer), 3819);
        String key = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO idempotency_requests(user_id,request_key,request_hash) VALUES (?,?,?)", f.user, key, "a".repeat(64));
        assertSqlError(() -> jdbc.update("UPDATE idempotency_requests SET response_status=201 WHERE request_key=?", key), 3819);
        assertSqlError(() -> jdbc.update("UPDATE idempotency_requests SET response_body=JSON_OBJECT('id','1') WHERE request_key=?", key), 3819);
        assertSqlError(() -> jdbc.update("UPDATE idempotency_requests SET response_status=500,response_body=JSON_OBJECT('code','ERROR') WHERE request_key=?", key), 3819);
        jdbc.update("UPDATE idempotency_requests SET response_status=201,response_body=JSON_OBJECT('id','1') WHERE request_key=?", key);
    }

    @Test
    @Transactional
    void categoriesRejectUnknownOrLowercaseTypesAndInvalidBoolean() {
        assertSqlError(() -> jdbc.update("UPDATE categories SET type='UNKNOWN' WHERE code='FOOD'"), 3819);
        assertSqlError(() -> jdbc.update("UPDATE categories SET type='expense' WHERE code='FOOD'"), 3819);
        assertSqlError(() -> jdbc.update("UPDATE categories SET active=2 WHERE code='FOOD'"), 3819);
    }

    @Test
    @Transactional
    void refreshTokenHashIsUniqueAndSessionForeignKeysAreRestricted() {
        long user = userRow();
        String session = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO auth_sessions(id,user_id,expires_at,last_used_at) VALUES (?,?,'2030-01-01',UTC_TIMESTAMP(6))", session, user);
        jdbc.update("INSERT INTO refresh_tokens(session_id,token_hash,expires_at) VALUES (?,?,'2030-01-01')", session, "d".repeat(64));
        assertSqlError(() -> jdbc.update("INSERT INTO refresh_tokens(session_id,token_hash,expires_at) VALUES (?,?,'2030-01-01')", session, "d".repeat(64)), 1062);
        assertSqlError(() -> jdbc.update("UPDATE refresh_tokens SET session_id=? WHERE session_id=?", UUID.randomUUID().toString(), session), 1452);
        assertSqlError(() -> jdbc.update("DELETE FROM auth_sessions WHERE id=?", session), 1451);
    }

    @Test
    @Transactional
    void fractionalVndIsRejectedByJpaValidationBeforeMysqlCanRoundIt() {
        User user = new User("fractional@example.test", "test-hash", "Test");
        em.persist(user);
        assertThatThrownBy(() -> {
            em.persist(new Wallet(user.getId(), "Cash", WalletKind.REGULAR, new BigDecimal("1.25")));
            em.flush();
        }).isInstanceOf(ConstraintViolationException.class);
    }

    @Test
    void optimisticVersionRejectsAStaleWriterUsingTwoPersistenceContexts() {
        Long userId;
        Long walletId;
        try (EntityManager setup = emf.createEntityManager()) {
            setup.getTransaction().begin();
            User user = new User("version@example.test", "test-hash", "Version test");
            setup.persist(user);
            Wallet wallet = new Wallet(user.getId(), "Version wallet", WalletKind.REGULAR, BigDecimal.ZERO);
            setup.persist(wallet);
            setup.getTransaction().commit();
            userId = user.getId();
            walletId = wallet.getId();
        }
        try (EntityManager first = emf.createEntityManager(); EntityManager second = emf.createEntityManager()) {
            first.getTransaction().begin();
            second.getTransaction().begin();
            Wallet one = first.find(Wallet.class, walletId);
            Wallet two = second.find(Wallet.class, walletId);
            first.lock(one, LockModeType.OPTIMISTIC_FORCE_INCREMENT);
            first.getTransaction().commit();
            second.lock(two, LockModeType.OPTIMISTIC_FORCE_INCREMENT);
            assertThatThrownBy(() -> second.getTransaction().commit())
                    .isInstanceOf(PersistenceException.class).hasRootCauseInstanceOf(StaleObjectStateException.class);
            if (second.getTransaction().isActive()) second.getTransaction().rollback();
            assertThat(jdbc.queryForObject("SELECT version FROM wallets WHERE id=?", Long.class, walletId)).isEqualTo(1L);
        } finally {
            jdbc.update("DELETE FROM wallets WHERE id=?", walletId);
            jdbc.update("DELETE FROM users WHERE id=?", userId);
        }
    }

    private static void assertSqlError(Runnable action, int expectedCode) {
        assertThatThrownBy(action::run).isInstanceOf(DataAccessException.class).satisfies(error -> {
            Throwable cause = NestedExceptionUtils.getMostSpecificCause(error);
            assertThat(cause).isInstanceOf(SQLException.class);
            assertThat(((SQLException) cause).getErrorCode()).isEqualTo(expectedCode);
        });
    }

    private long userRow() {
        jdbc.update("INSERT INTO users(email,password_hash,display_name) VALUES (?, 'test-hash', 'Test')", UUID.randomUUID() + "@example.test");
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private Fixture fixture() {
        long user = userRow();
        jdbc.update("INSERT INTO wallets(user_id,name,kind,opening_balance) VALUES (?, 'Cash', 'REGULAR', 1000000)", user);
        long source = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbc.update("INSERT INTO wallets(user_id,name,kind,opening_balance) VALUES (?, 'Savings', 'SAVINGS', 0)", user);
        long destination = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbc.update("INSERT INTO transactions(wallet_id,category_code,type,amount,occurred_on,source) VALUES (?, 'FOOD', 'EXPENSE', 50000, '2026-11-18', 'MANUAL')", source);
        long transaction = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbc.update("INSERT INTO savings_goals(user_id,wallet_id,name,target_amount,deadline) VALUES (?, ?, 'Laptop', 20000000, '2027-01-01')", user, destination);
        long goal = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbc.update("INSERT INTO goal_entries(goal_id,type,amount) VALUES (?, 'ALLOCATE', 100)", goal);
        long entry = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbc.update("INSERT INTO transfers(source_wallet_id,destination_wallet_id,amount,occurred_on) VALUES (?, ?, 1000, '2026-11-18')", source, destination);
        return new Fixture(user, source, transaction, goal, entry, jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class));
    }

    private record Fixture(long user, long source, long transaction, long goal, long entry, long transfer) { }
}
