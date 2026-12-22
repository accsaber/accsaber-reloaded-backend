package com.accsaber.backend.schema;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.accsaber.backend.websocket.IngestionLeaderLock;

@Tag("integration")
@Testcontainers
@ActiveProfiles("prod")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "accsaber.jwt.secret=aW50ZWdyYXRpb24tdGVzdC1zaWduaW5nLXNlY3JldC10aGF0LWlzLWxvbmctZW5vdWdoLWZvci1obWFjLXNoYTI1Ng==",
        "accsaber.platforms.beatleader.websocket-url=",
        "accsaber.platforms.scoresaber.websocket-url=",
        "accsaber.backfill.on-startup=false"
})
class ApplicationContextTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired
    private ApplicationContext context;

    @Autowired
    private IngestionLeaderLock leaderLock;

    @LocalServerPort
    private int port;

    @Test
    @DisplayName("the production profile wires a complete application context")
    void contextLoads() {
        assertThat(context.getBeanDefinitionCount()).isPositive();
    }

    @Test
    @DisplayName("score ingestion leadership can be taken against a real database")
    void leadershipIsObtainable() {
        assertThat(leaderLock.acquire())
                .as("a lone instance must win the advisory lock, or it would ingest nothing")
                .isTrue();
    }

    @Test
    @DisplayName("a JSON body over 10 MB is refused before it is read whole")
    void hugeJsonBodyIsRefused() throws Exception {
        assertThat(loginStatus(9)).isEqualTo(401);
        assertThat(loginStatus(11)).isEqualTo(400);
    }

    private int loginStatus(int paddingMegabytes) throws Exception {
        String body = "{\"identifier\":\"nobody\",\"password\":\"wrong\",\"padding\":\""
                + "a".repeat(paddingMegabytes * 1024 * 1024) + "\"}";
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/v1/staff/auth/login"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build(), BodyHandlers.discarding()).statusCode();
        }
    }
}
