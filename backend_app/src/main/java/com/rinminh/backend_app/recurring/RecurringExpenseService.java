package com.rinminh.backend_app.recurring;

import com.rinminh.backend_app.category.enums.CategoryType;
import com.rinminh.backend_app.category.service.CategoryService;
import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.common.idempotency.service.IdempotencyService;
import com.rinminh.backend_app.common.util.DateValues;
import com.rinminh.backend_app.common.util.RequestValues;
import com.rinminh.backend_app.transaction.dto.request.CreateTransactionRequest;
import com.rinminh.backend_app.transaction.enums.TransactionSource;
import com.rinminh.backend_app.transaction.enums.TransactionType;
import com.rinminh.backend_app.transaction.service.TransactionWriteService;
import com.rinminh.backend_app.wallet.service.WalletAccessService;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;
import org.hibernate.validator.constraints.CodePointLength;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RecurringExpenseService {
    private static final String COLUMNS = "id, wallet_id, category_code, name, amount, note, first_due_on, active, request_hash";
    private final NamedParameterJdbcTemplate jdbc;
    private final WalletAccessService wallets;
    private final CategoryService categories;
    private final TransactionWriteService transactions;
    private final IdempotencyService idempotency;
    private final Clock clock;

    public RecurringExpenseService(NamedParameterJdbcTemplate jdbc, WalletAccessService wallets, CategoryService categories,
            TransactionWriteService transactions, IdempotencyService idempotency, Clock clock) {
        this.jdbc = jdbc;
        this.wallets = wallets;
        this.categories = categories;
        this.transactions = transactions;
        this.idempotency = idempotency;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Schedule list(Long owner) {
        var rules = rules("user_id = :owner AND active = TRUE ORDER BY first_due_on, id", Map.of("owner", owner));
        var handled = new HashSet<>(jdbc.query("""
                SELECT o.recurring_expense_id, o.due_on FROM recurring_expense_occurrences o
                JOIN recurring_expenses r ON r.id = o.recurring_expense_id WHERE r.user_id = :owner AND r.active = TRUE
                """, Map.of("owner", owner), (row, number) -> new Period(row.getString(1), YearMonth.from(row.getDate(2).toLocalDate()))));
        var today = today();
        var periods = new ArrayList<Occurrence>();
        for (var rule : rules) {
            var first = rule.expense().firstDueOn();
            var month = YearMonth.from(first);
            for (int upcoming = 0; upcoming < 3 && month.getYear() <= 9999; month = month.plusMonths(1)) {
                if (handled.contains(new Period(rule.expense().id(), month))) continue;
                var due = dueOn(first, month);
                boolean actionable = !due.isAfter(today);
                if (!actionable) upcoming++;
                periods.add(new Occurrence(rule.expense().id(), due, actionable));
            }
        }
        periods.sort(Comparator.comparing(Occurrence::dueOn).thenComparing(Occurrence::ruleId));
        return new Schedule(rules.stream().map(Rule::expense).toList(), periods);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Receipt create(Long owner, String rawKey, RuleInput input) {
        var key = idempotency.key(rawKey);
        var hash = idempotency.fingerprint("POST", "/api/v1/recurring-expenses", input);
        var keys = Map.<String, Object>of("owner", owner, "key", key);
        var existing = rules("user_id = :owner AND request_key = :key", keys);
        if (!existing.isEmpty()) return creationReceipt(existing.getFirst(), hash);
        var first = DateValues.date(input.firstDueOn());
        if (first.isBefore(today())) throw invalid("Choose today or a future date for the first occurrence.");
        jdbc.update("""
                INSERT INTO recurring_expenses (user_id, wallet_id, category_code, name, amount, note, first_due_on, request_key, request_hash)
                VALUES (:owner, :wallet, :category, :name, :amount, :note, :first, :key, :hash)
                ON DUPLICATE KEY UPDATE id = id
                """, parameters(owner, input).addValue("first", first).addValue("key", key).addValue("hash", hash));
        return creationReceipt(rules("user_id = :owner AND request_key = :key", keys).getFirst(), hash);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void update(Long owner, Long id, RuleInput input) {
        var rule = locked(owner, id);
        if (!rule.active()) throw notFound();
        var first = DateValues.date(input.firstDueOn());
        if (!first.equals(rule.expense().firstDueOn()) && first.isBefore(today())) {
            throw invalid("Choose today or a future date for the first occurrence.");
        }
        jdbc.update("""
                UPDATE recurring_expenses SET wallet_id = :wallet, category_code = :category,
                    name = :name, amount = :amount, note = :note, first_due_on = :first WHERE user_id = :owner AND id = :id
                """, parameters(owner, input).addValue("first", first).addValue("id", id));
    }

    @Transactional
    public void stop(Long owner, Long id) {
        locked(owner, id);
        jdbc.update("UPDATE recurring_expenses SET active = FALSE WHERE user_id = :owner AND id = :id", Map.of("owner", owner, "id", id));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Confirmation confirm(Long owner, Long id, LocalDate due, CreateTransactionRequest input) {
        var rule = locked(owner, id);
        var key = new MapSqlParameterSource("id", id).addValue("due", due);
        var previous = settled(key);
        if (previous.isPresent()) {
            if (previous.get().transactionId() == null) throw conflict("This occurrence was skipped.");
            return previous.get();
        }
        requireDue(rule, id, due);
        if (input.type() != TransactionType.EXPENSE || input.source() != TransactionSource.MANUAL) throw ApiException.invalidRequest();
        var record = transactions.record(owner, new TransactionWriteService.CreateTransaction(input,
                RequestValues.id(input.walletId()), DateValues.date(input.occurredOn())));
        settle(key, RequestValues.id(record.id()));
        return new Confirmation(record.id(), record.walletId(), record.occurredOn());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void skip(Long owner, Long id, LocalDate due) {
        var rule = locked(owner, id);
        var key = new MapSqlParameterSource("id", id).addValue("due", due);
        var previous = settled(key);
        if (previous.isPresent()) {
            if (previous.get().transactionId() != null) throw conflict("This occurrence has already been recorded.");
            return;
        }
        requireDue(rule, id, due);
        settle(key, null);
    }

    private List<Rule> rules(String condition, Map<String, ?> params) {
        return jdbc.query("SELECT " + COLUMNS + " FROM recurring_expenses WHERE " + condition, params, (row, number) ->
                new Rule(new Expense(row.getString("id"), row.getString("name"), row.getString("wallet_id"),
                        row.getString("category_code"), row.getBigDecimal("amount").toPlainString(), row.getString("note"),
                        row.getDate("first_due_on").toLocalDate()), row.getBoolean("active"), row.getString("request_hash")));
    }

    private Rule locked(Long owner, Long id) {
        return rules("user_id = :owner AND id = :id FOR UPDATE", Map.of("owner", owner, "id", id)).stream()
                .findFirst().orElseThrow(RecurringExpenseService::notFound);
    }

    private Optional<Confirmation> settled(MapSqlParameterSource key) {
        return jdbc.query("""
                SELECT o.transaction_id, t.wallet_id, t.occurred_on FROM recurring_expense_occurrences o
                LEFT JOIN transactions t ON t.id = o.transaction_id WHERE o.recurring_expense_id = :id AND o.due_on = :due
                """, key, (row, number) -> {
            var date = row.getDate("occurred_on");
            return new Confirmation(row.getString("transaction_id"), row.getString("wallet_id"), date == null ? null : date.toLocalDate());
        }).stream().findFirst();
    }

    private void settle(MapSqlParameterSource key, Long transaction) {
        jdbc.update("INSERT INTO recurring_expense_occurrences (recurring_expense_id, due_on, transaction_id) VALUES (:id, :due, :transaction)",
                key.addValue("transaction", transaction));
    }

    private MapSqlParameterSource parameters(Long owner, RuleInput input) {
        var wallet = RequestValues.id(input.walletId());
        if (wallets.owned(owner, wallet).getClosedAt() != null) throw conflict("Choose an active wallet.");
        categories.requireActive(input.categoryCode(), CategoryType.EXPENSE);
        return new MapSqlParameterSource("owner", owner).addValue("wallet", wallet).addValue("category", input.categoryCode())
                .addValue("name", input.name().strip()).addValue("amount", new BigDecimal(input.amount())).addValue("note", input.note());
    }

    private LocalDate today() { return LocalDate.now(clock.withZone(ZoneId.of("Asia/Ho_Chi_Minh"))); }

    static LocalDate dueOn(LocalDate first, YearMonth month) {
        return month.atDay(Math.min(first.getDayOfMonth(), month.lengthOfMonth()));
    }

    private void requireDue(Rule rule, Long id, LocalDate due) {
        if (!rule.active()) throw notFound();
        var first = rule.expense().firstDueOn();
        var month = YearMonth.from(due);
        if (due.isBefore(first) || due.isAfter(today()) || !due.equals(dueOn(first, month))) {
            throw invalid("Choose a scheduled occurrence that is due.");
        }
        var handled = jdbc.queryForObject("""
                SELECT COUNT(*) FROM recurring_expense_occurrences
                WHERE recurring_expense_id = :id AND due_on BETWEEN :start AND :end
                """, Map.of("id", id, "start", month.atDay(1), "end", month.atEndOfMonth()), Integer.class);
        if (handled > 0) throw conflict("This month has already been handled.");
    }

    private static Receipt creationReceipt(Rule rule, String hash) {
        if (!rule.hash().equals(hash)) throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "Key was used for a different request.");
        return new Receipt(rule.expense().id());
    }

    private static ApiException notFound() { return new ApiException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Schedule was not found."); }
    private static ApiException conflict(String message) { return new ApiException(HttpStatus.CONFLICT, "CONCURRENT_MODIFICATION", message); }
    private static ApiException invalid(String message) { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_INPUT", message); }

    private record Period(String ruleId, YearMonth month) { }
    private record Rule(Expense expense, boolean active, String hash) { }
    public record RuleInput(@NotBlank @CodePointLength(max = 80) String name,
            @NotNull @Pattern(regexp = "[1-9][0-9]{0,18}") String walletId,
            @NotNull @Pattern(regexp = "[A-Z][A-Z0-9_]{0,31}") String categoryCode,
            @NotNull @Pattern(regexp = "[1-9][0-9]{0,14}") String amount,
            @CodePointLength(max = 255) String note, @NotNull String firstDueOn) { }
    public record Expense(String id, String name, String walletId, String categoryCode, String amount, String note, LocalDate firstDueOn) { }
    public record Occurrence(String ruleId, LocalDate dueOn, boolean due) { }
    public record Schedule(List<Expense> items, List<Occurrence> occurrences) { }
    public record Receipt(String id) { }
    public record Confirmation(String transactionId, String walletId, LocalDate occurredOn) { }
}
