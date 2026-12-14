package com.rinminh.backend_app.admin.dto.request;

import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.common.util.RequestValues;

public record AdminStatusRequest(String version, String reason) {
    public long parsedVersion() { return RequestValues.nonNegative(version); }
    public String normalizedReason() {
        if (reason == null) throw ApiException.invalidRequest();
        String result = reason.strip();
        if (result.isEmpty() || result.codePointCount(0, result.length()) > 500) throw ApiException.invalidRequest();
        return result;
    }
    @Override public String toString() { return "AdminStatusRequest[redacted]"; }
}
