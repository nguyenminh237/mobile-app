package com.rinminh.backend_app.common.util;

import com.rinminh.backend_app.common.exception.ApiException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import org.springframework.http.HttpStatus;

public final class DateValues {
    private DateValues() { }

    public static YearMonth month(String value) {
        if (value == null) throw ApiException.invalidRequest();
        if (!value.matches("[0-9]{4}-(0[1-9]|1[0-2])") || value.startsWith("0000")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_DATE_FORMAT", "Month must be a valid YYYY-MM calendar month.");
        }
        return YearMonth.parse(value);
    }

    public static LocalDate date(String value) {
        try {
            if (value == null || !value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) throw new DateTimeParseException("Invalid date", "", 0);
            LocalDate date = LocalDate.parse(value);
            if (date.getYear() < 1) throw new DateTimeParseException("Invalid year", "", 0);
            return date;
        } catch (DateTimeParseException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_DATE_FORMAT", "Date must be a valid YYYY-MM-DD calendar date.");
        }
    }

}
