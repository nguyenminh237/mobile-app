package com.rinminh.backend_app.common.util;

import com.rinminh.backend_app.common.exception.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Set;

public final class RequestValues {
    private RequestValues() { }

    public static long nonNegative(String value) {
        if (value == null || !value.matches("0|[1-9][0-9]{0,18}")) throw ApiException.invalidRequest();
        try { return Long.parseLong(value); }
        catch (NumberFormatException ex) { throw ApiException.invalidRequest(); }
    }

    public static Long id(String value) {
        if (!value.matches("[1-9][0-9]{0,18}")) throw ApiException.invalidRequest();
        try { return Long.valueOf(value); }
        catch (NumberFormatException ex) { throw ApiException.invalidRequest(); }
    }

    public static void query(HttpServletRequest request, String... allowed) {
        var names = Set.of(allowed);
        request.getParameterMap().forEach((name, values) -> {
            if (!names.contains(name) || values.length != 1) throw ApiException.invalidRequest();
        });
    }
}
