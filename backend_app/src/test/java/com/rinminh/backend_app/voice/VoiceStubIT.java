package com.rinminh.backend_app.voice;

import com.fasterxml.jackson.databind.*;
import com.rinminh.backend_app.voice.client.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.*;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Testcontainers
class VoiceStubIT {
    @Container static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0.36");
    @DynamicPropertySource static void database(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url",MYSQL::getJdbcUrl); r.add("spring.datasource.username",MYSQL::getUsername); r.add("spring.datasource.password",MYSQL::getPassword);
    }
    @Autowired TestRestTemplate http;
    @Autowired JdbcTemplate jdbc;
    @Autowired VoiceParserClient client;

    @Test void defaultProviderReallyReturns503ForValidWavAndDoesNotFakeDraftOrWriteLedger() throws Exception {
        assertThat(client).isInstanceOf(UnavailableVoiceParserClient.class);
        http.getRestTemplate().setRequestFactory(new org.springframework.http.client.JdkClientHttpRequestFactory());
        var headers=new HttpHeaders(); headers.setContentType(MediaType.APPLICATION_JSON);
        assertThat(http.postForEntity("/api/v1/auth/register",new HttpEntity<>(Map.of("displayName","Stub test","email","stub@example.test","password","TestOnly1234"),headers),JsonNode.class).getStatusCode().value()).isEqualTo(201);
        var login=http.postForEntity("/api/v1/auth/login",new HttpEntity<>(Map.of("email","stub@example.test","password","TestOnly1234"),headers),JsonNode.class);
        assertThat(login.getStatusCode().value()).isEqualTo(200); headers.setBearerAuth(login.getBody().get("accessToken").asText());
        String boundary="test-"+UUID.randomUUID(); headers.setContentType(MediaType.parseMediaType("multipart/form-data; boundary="+boundary));
        var out=new java.io.ByteArrayOutputStream();out.writeBytes(("--"+boundary+"\r\nContent-Disposition: form-data; name=\"audio\"; filename=\"fixture.wav\"\r\nContent-Type: audio/wav\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        out.writeBytes(WaveFixtures.wave(16000)); out.writeBytes(("\r\n--"+boundary+"--\r\n").getBytes(StandardCharsets.UTF_8));
        var r=http.postForEntity("/api/v1/voice/parse",new HttpEntity<>(out.toByteArray(),headers),JsonNode.class);
        assertThat(r.getStatusCode().value()).isEqualTo(503); assertThat(r.getBody().get("code").asText()).isEqualTo("VOICE_UNAVAILABLE");
        assertThat(r.getBody().has("draftId")).isFalse(); assertThat(r.getBody().get("traceId").asText()).isEqualTo(r.getHeaders().getFirst("X-Trace-Id"));
        for(String table:List.of("transactions","transfers","savings_goals","goal_entries","idempotency_requests","wallets")) assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM "+table,Long.class)).as(table).isZero();
        Files.write(Path.of("target/t10-silence.wav"),WaveFixtures.wave(16000));
        new ObjectMapper().writeValue(Path.of("target/t10-stub-http-examples.json").toFile(),Map.of("contractVersion","1.1.0","tokensRedacted",true,
                "source","VoiceStubIT default unavailable provider, real HTTP/MySQL", "samples",List.of(Map.of("method","post","path","/api/v1/voice/parse","status",503,"body",r.getBody()))));
    }
}
