package com.rinminh.backend_app.admin;

import java.sql.DriverManager;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.assertj.core.api.Assertions.*;

@Testcontainers
class AdminMigrationUpgradeIT {
    @Container static final MySQLContainer<?> MYSQL=new MySQLContainer<>("mysql:8.0.36");
    @Test void upgradingV4PreservesExistingUserAsActiveUserAndAddsNoAdminSeed() throws Exception {
        var old=Flyway.configure().dataSource(MYSQL.getJdbcUrl(),MYSQL.getUsername(),MYSQL.getPassword()).target("4").load();
        old.migrate();
        try(var db=DriverManager.getConnection(MYSQL.getJdbcUrl(),MYSQL.getUsername(),MYSQL.getPassword()); var sql=db.createStatement()) {
            sql.executeUpdate("INSERT INTO users(email,password_hash,display_name) VALUES ('old@example.test','test-only-hash','Existing')");
            Flyway.configure().dataSource(MYSQL.getJdbcUrl(),MYSQL.getUsername(),MYSQL.getPassword()).load().migrate();
            try(var rows=sql.executeQuery("SELECT email,role,status,version FROM users")) {
                assertThat(rows.next()).isTrue(); assertThat(rows.getString("email")).isEqualTo("old@example.test");
                assertThat(rows.getString("role")).isEqualTo("USER"); assertThat(rows.getString("status")).isEqualTo("ACTIVE");
                assertThat(rows.getLong("version")).isZero(); assertThat(rows.next()).isFalse();
            }
            assertThatThrownBy(() -> sql.executeUpdate("UPDATE users SET role='SUPERADMIN'")).isInstanceOf(java.sql.SQLException.class);
            assertThatThrownBy(() -> sql.executeUpdate("UPDATE users SET status='INVALID'")).isInstanceOf(java.sql.SQLException.class);
            assertThatThrownBy(() -> sql.executeUpdate("UPDATE users SET role='admin'")).isInstanceOf(java.sql.SQLException.class);
            assertThatThrownBy(() -> sql.executeUpdate("UPDATE users SET status='active'")).isInstanceOf(java.sql.SQLException.class);
        }
    }
}
