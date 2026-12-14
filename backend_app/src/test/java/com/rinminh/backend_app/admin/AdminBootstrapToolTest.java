package com.rinminh.backend_app.admin;

import com.rinminh.backend_app.admin.tool.AdminBootstrapTool;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class AdminBootstrapToolTest {
    private Map<String,String> valid() {
        return new HashMap<>(Map.of("ADMIN_BOOTSTRAP_CONFIRM","LOCAL_ONLY", "ADMIN_BOOTSTRAP_MODE","promote",
                "ADMIN_BOOTSTRAP_EMAIL","operator@example.test", "DB_URL","jdbc:mysql://127.0.0.1:3306/finance"));
    }
    @Test void localPromotionRequiresNoNewPassword() { assertThatCode(() -> AdminBootstrapTool.validate(valid())).doesNotThrowAnyException(); }
    @Test void missingConfirmationFailsBeforeContextStartup() {
        var env=valid(); env.remove("ADMIN_BOOTSTRAP_CONFIRM");
        assertThatIllegalArgumentException().isThrownBy(() -> AdminBootstrapTool.validate(env));
    }
    @Test void remoteAndRedirectedJdbcTargetsAreRejected() {
        for(String url: new String[]{"jdbc:mysql://remote.example/finance", "jdbc:mysql://localhost,remote/finance",
                "jdbc:mysql://localhost@remote/finance", "jdbc:mysql://localhost/finance?socksProxyHost=remote",
                "jdbc:mysql://localhost/finance?socketFactory=some.Class"}) {
            var env=valid(); env.put("DB_URL",url);
            assertThatIllegalArgumentException().isThrownBy(() -> AdminBootstrapTool.validate(env));
        }
    }
    @Test void demoRequiresDedicatedIdentityAndValidCredential() {
        var env=valid(); env.put("ADMIN_BOOTSTRAP_MODE","demo");
        assertThatIllegalArgumentException().isThrownBy(() -> AdminBootstrapTool.validate(env));
        env.put("ADMIN_BOOTSTRAP_EMAIL","admin.demo@dacn2.local");
        assertThatIllegalArgumentException().isThrownBy(() -> AdminBootstrapTool.validate(env));
        env.put("ADMIN_BOOTSTRAP_PASSWORD","test-only-credential");
        assertThatCode(() -> AdminBootstrapTool.validate(env)).doesNotThrowAnyException();
    }
    @Test void explicitModeAndNormalizedEmailAreMandatory() {
        var env=valid(); env.put("ADMIN_BOOTSTRAP_MODE","auto");
        assertThatIllegalArgumentException().isThrownBy(() -> AdminBootstrapTool.validate(env));
        var bad=valid(); bad.put("ADMIN_BOOTSTRAP_EMAIL","Operator@Example.Test");
        assertThatIllegalArgumentException().isThrownBy(() -> AdminBootstrapTool.validate(bad));
    }
}
