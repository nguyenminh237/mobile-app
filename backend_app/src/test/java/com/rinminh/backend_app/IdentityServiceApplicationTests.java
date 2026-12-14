package com.rinminh.backend_app;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@org.springframework.test.context.ActiveProfiles("test")
@Testcontainers
class IdentityServiceApplicationTests {
	@Container
	static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0.36");

	@DynamicPropertySource
	static void databaseProperties(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
		registry.add("spring.datasource.username", MYSQL::getUsername);
		registry.add("spring.datasource.password", MYSQL::getPassword);
	}

	@Autowired TestRestTemplate http;
	@Autowired JdbcTemplate jdbc;

	@Test
	void contextLoads() {
		assertThat(jdbc.queryForObject("SELECT 1", Integer.class)).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT @@session.time_zone", String.class)).isEqualTo("+00:00");
	}

	@Test
	void healthIsPublicAndExposesOnlyStatus() {
		var response = http.getForEntity("/actuator/health", String.class);
		assertThat(response.getStatusCode().value()).isEqualTo(200);
		assertThat(response.getBody()).isEqualTo("{\"status\":\"UP\"}");
		assertThat(response.getHeaders().getFirst("X-Trace-Id"))
				.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
	}

	@Test
	void otherPathsAreDenied() {
		for (String path : new String[]{"/actuator/env", "/actuator/health/db", "/api/v1/wallets", "/v3/api-docs"}) {
            assertThat(http.getForEntity(path, String.class).getStatusCode().value()).isEqualTo(401);
		}
	}

	@Test
	void swaggerLoadsFrozenContractAndAssetsWithoutAuthentication() throws Exception {
		var ui = http.getForEntity("/swagger-ui/index.html", String.class);
		assertThat(ui.getStatusCode().value()).isEqualTo(200);
		assertThat(ui.getBody()).contains("Swagger UI");
		assertThat(http.getForEntity("/swagger-ui/swagger-ui-bundle.js", String.class).getStatusCode().value()).isEqualTo(200);
		var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
		var config = mapper.readTree(http.getForObject("/v3/api-docs/swagger-config", String.class));
		assertThat(config.get("url").asText()).isEqualTo("/openapi.json");
		assertThat(config.path("persistAuthorization").asBoolean()).isFalse();
		var actual = http.getForEntity("/openapi.json", String.class);
		assertThat(actual.getStatusCode().value()).isEqualTo(200);
		var frozen = mapper.readTree(java.nio.file.Files.readString(java.nio.file.Path.of("../contracts/backend/openapi.json")));
		assertThat(mapper.readTree(actual.getBody())).isEqualTo(frozen);
		assertThat(frozen.at("/components/securitySchemes/bearerAuth/scheme").asText()).isEqualTo("bearer");
	}

}
