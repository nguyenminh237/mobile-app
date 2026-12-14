package com.rinminh.backend_app.common.exception;

import java.util.List;
import java.util.UUID;
import org.slf4j.MDC;

public final class ApiErrors {
    private ApiErrors() { }

    public static ApiError of(String code, String message) { return of(code, message, List.of()); }

    public static ApiError of(String code, String message, List<ApiError.FieldError> fields) {
        String trace = MDC.get("traceId");
        return new ApiError(code, message, fields, trace == null ? UUID.randomUUID().toString() : trace);
    }
}
