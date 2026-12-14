package com.rinminh.backend_app.admin;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.assertj.core.api.Assertions.*;

/** Exercise the actual non-web tool in a child JVM against a disposable database. */
@Testcontainers
class AdminBootstrapCliIT {
    @Container static final MySQLContainer<?> MYSQL=new MySQLContainer<>("mysql:8.0.36");
    private String run() throws Exception {
        String java=Path.of(System.getProperty("java.home"),"bin",System.getProperty("os.name").startsWith("Windows")?"java.exe":"java").toString();
        var command=new ProcessBuilder(java,"-cp",System.getProperty("java.class.path"),
                "com.rinminh.backend_app.admin.tool.AdminBootstrapTool").redirectErrorStream(true);
        var env=command.environment();
        env.put("DB_URL",MYSQL.getJdbcUrl()); env.put("DB_USERNAME",MYSQL.getUsername()); env.put("DB_PASSWORD",MYSQL.getPassword());
        env.put("JWT_SECRET_BASE64","dGVzdC1vbmx5LWRhY24yLWtleS0zMi1ieXRlcy0wMDE="); env.put("BCRYPT_COST","4");
        env.put("ADMIN_BOOTSTRAP_CONFIRM","LOCAL_ONLY"); env.put("ADMIN_BOOTSTRAP_MODE","demo");
        env.put("ADMIN_BOOTSTRAP_EMAIL","admin.demo@dacn2.local"); env.put("ADMIN_BOOTSTRAP_PASSWORD","test-only-cli-password");
        var child=command.start();
        try {
            assertThat(child.waitFor(90,TimeUnit.SECONDS)).isTrue();
            String output=new String(child.getInputStream().readAllBytes(),StandardCharsets.UTF_8);
            assertThat(output).doesNotContain("test-only-cli-password",MYSQL.getPassword());
            assertThat(child.exitValue()).as("CLI must finish successfully without a web server").isZero();
            return output;
        } finally { if(child.isAlive()) child.destroyForcibly(); }
    }
    @Test void actualToolCreatesDemoOnceAndSecondRunKeepsPasswordAndAudit() throws Exception {
        assertThat(run()).contains("Admin provisioned");
        assertThat(run()).contains("Admin already exists");
        try(var db=DriverManager.getConnection(MYSQL.getJdbcUrl(),MYSQL.getUsername(),MYSQL.getPassword()); var sql=db.createStatement()) {
            try(var rows=sql.executeQuery("SELECT role,status,password_hash FROM users")) {
                assertThat(rows.next()).isTrue(); assertThat(rows.getString("role")).isEqualTo("ADMIN");
                assertThat(rows.getString("status")).isEqualTo("ACTIVE");
                assertThat(new BCryptPasswordEncoder(4).matches("test-only-cli-password",rows.getString("password_hash"))).isTrue();
                assertThat(rows.next()).isFalse();
            }
            try(var rows=sql.executeQuery("SELECT COUNT(*) FROM admin_audit_logs")) { rows.next(); assertThat(rows.getInt(1)).isEqualTo(1); }
        }
    }
}
