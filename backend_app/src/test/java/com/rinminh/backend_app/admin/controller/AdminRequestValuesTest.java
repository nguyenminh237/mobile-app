package com.rinminh.backend_app.admin.controller;

import com.rinminh.backend_app.admin.dto.request.AdminStatusRequest;
import com.rinminh.backend_app.common.exception.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import static org.assertj.core.api.Assertions.*;

class AdminRequestValuesTest {
    @Test void defaultsAndLiteralUnicodeSearchArePreserved() {
        var r=new MockHttpServletRequest(); r.addParameter("q","  50%_!  ");
        var q=AdminRequestValues.users(r);
        assertThat(q.q()).isEqualTo("50%_!"); assertThat(q.page()).isZero(); assertThat(q.size()).isEqualTo(20);
    }
    @Test void queryRejectsDuplicatesUnknownOverflowAndInvalidEnum() {
        for(String[] entry:new String[][]{{"q"," "},{"page","2147483648"},{"size","0"},{"size","101"},{"status","active"},{"sort","email"}}) {
            var r=new MockHttpServletRequest(); r.addParameter(entry[0],entry[1]);
            assertThatThrownBy(()->AdminRequestValues.users(r)).isInstanceOf(ApiException.class);
        }
        var duplicate=new MockHttpServletRequest(); duplicate.addParameter("page","0","1");
        assertThatThrownBy(()->AdminRequestValues.users(duplicate)).isInstanceOf(ApiException.class);
    }
    @Test void auditUtcMicrosecondsAndHalfOpenRange() {
        var r=new MockHttpServletRequest(); r.addParameter("from","2026-12-12T00:00:00.123456Z"); r.addParameter("to","2026-12-12T00:00:01Z");
        assertThat(AdminRequestValues.audit(r).from().toString()).endsWith(".123456Z");
        for(String value:new String[]{"2026-12-12","2026-12-12T00:00:00+07:00","2026-12-12T00:00:00.1234567Z","2026-02-30T00:00:00Z","0000-01-01T00:00:00Z","9999-12-31T24:00:00Z","2026-12-12T23:59:60Z"}) {
            var bad=new MockHttpServletRequest(); bad.addParameter("from",value);
            assertThatThrownBy(()->AdminRequestValues.audit(bad)).isInstanceOf(ApiException.class);
        }
        r.setParameter("to","2026-12-12T00:00:00.123456Z");
        assertThatThrownBy(()->AdminRequestValues.audit(r)).isInstanceOf(ApiException.class);
    }
    @Test void reasonCountsCodePointsAndVersionIsCanonicalSignedBigint() {
        assertThat(new AdminStatusRequest("9223372036854775807","  review  ").parsedVersion()).isEqualTo(Long.MAX_VALUE);
        assertThat(new AdminStatusRequest("0","  review  ").normalizedReason()).isEqualTo("review");
        assertThat(new AdminStatusRequest("0","\uD83D\uDC4D".repeat(500)).normalizedReason().codePointCount(0,1000)).isEqualTo(500);
        for(String version:new String[]{null,"-1","01","9223372036854775808"})
            assertThatThrownBy(()->new AdminStatusRequest(version,"review").parsedVersion()).isInstanceOf(ApiException.class);
        for(String reason:new String[]{null," ","a".repeat(501)})
            assertThatThrownBy(()->new AdminStatusRequest("0",reason).normalizedReason()).isInstanceOf(ApiException.class);
    }
}
