package com.rinminh.backend_app.recurring;

import java.time.LocalDate;
import java.time.YearMonth;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class RecurringExpenseServiceTest {
    @Test void shortMonthsClampTheDateWithoutChangingTheNextMonthsAnchor() {
        LocalDate first = LocalDate.of(2028, 1, 31);
        assertThat(RecurringExpenseService.dueOn(first, YearMonth.of(2028, 2))).isEqualTo(LocalDate.of(2028, 2, 29));
        assertThat(RecurringExpenseService.dueOn(first, YearMonth.of(2028, 3))).isEqualTo(LocalDate.of(2028, 3, 31));
        assertThat(RecurringExpenseService.dueOn(first, YearMonth.of(2029, 2))).isEqualTo(LocalDate.of(2029, 2, 28));
    }
}
