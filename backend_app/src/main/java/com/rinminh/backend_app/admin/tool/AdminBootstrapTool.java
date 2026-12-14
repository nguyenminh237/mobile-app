package com.rinminh.backend_app.admin.tool;

import com.rinminh.backend_app.BackendAppApplication;
import com.rinminh.backend_app.admin.service.AdminBootstrapService;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;

/** Explicit CLI entry point; not invoked by normal Spring Boot startup. */
public final class AdminBootstrapTool {
    private AdminBootstrapTool() { }
    public static void main(String[] args) {
        try {
            Map<String, String> env = System.getenv();
            validate(env);
            var app = new SpringApplication(BackendAppApplication.class);
            app.setWebApplicationType(WebApplicationType.NONE);
            app.setAdditionalProfiles("admin-bootstrap");
            try (var context = app.run("--spring.main.web-application-type=none", "--app.voice.provider=stub",
                    "--spring.main.banner-mode=off", "--logging.level.root=OFF")) {
                boolean changed = context.getBean(AdminBootstrapService.class).provision(env.get("ADMIN_BOOTSTRAP_EMAIL"),
                        "demo".equals(env.get("ADMIN_BOOTSTRAP_MODE")) ? env.get("ADMIN_BOOTSTRAP_PASSWORD") : null);
                System.out.println(changed ? "Admin provisioned; previous sessions revoked; audit committed."
                        : "Admin already exists; password and sessions unchanged.");
            }
        } catch (Exception exception) {
            // Never print environment values, JDBC URL, credentials or provider exceptions.
            System.err.println("Admin bootstrap failed. Check local configuration and A02_SETUP.md; no credentials printed.");
            System.exit(1);
        }
    }

    public static void validate(Map<String, String> env) {
        if (!"LOCAL_ONLY".equals(env.get("ADMIN_BOOTSTRAP_CONFIRM"))) throw new IllegalArgumentException("Local confirmation required.");
        String url = env.getOrDefault("DB_URL", "");
        // Validate the complete authority before context/Flyway can connect. No multi-host/JDBC overrides.
        if (!url.matches("jdbc:mysql://(?:localhost|127\\.0\\.0\\.1|\\[::1\\])(?::[0-9]{1,5})?/[A-Za-z0-9_]+(?:\\?[^#@]*)?"))
            throw new IllegalArgumentException("Loopback MySQL required.");
        // Allowlist local connection settings; no driver extensions, proxy or host redirects.
        if (url.contains("?")) {
            for (String property : url.substring(url.indexOf('?') + 1).split("&", -1)) {
                if (!property.matches("(?i)(?:useSSL|allowPublicKeyRetrieval|serverTimezone|characterEncoding|connectionTimeZone|forceConnectionTimeZoneToSession|useUnicode)=[A-Za-z0-9_+:/.-]+"))
                    throw new IllegalArgumentException("Unsupported JDBC override.");
            }
        }
        String email = env.getOrDefault("ADMIN_BOOTSTRAP_EMAIL", "");
        if (email.length() > 254 || !email.matches("[a-z0-9.!#$%&'*+/=?^_`{|}~-]+@[a-z0-9.-]+\\.[a-z]{2,}"))
            throw new IllegalArgumentException("Normalized email required.");
        String mode = env.get("ADMIN_BOOTSTRAP_MODE");
        if (!"demo".equals(mode) && !"promote".equals(mode)) throw new IllegalArgumentException("Explicit mode required.");
        if ("demo".equals(mode)) {
            if (!"admin.demo@dacn2.local".equals(email)) throw new IllegalArgumentException("Demo identity must be dedicated.");
            String password = env.getOrDefault("ADMIN_BOOTSTRAP_PASSWORD", "");
            if (password.length() < 12 || password.getBytes(StandardCharsets.UTF_8).length > 72)
                throw new IllegalArgumentException("Invalid demo credential length.");
        }
    }
}
