package com.github.cristianrb.smartnews;

import com.github.cristianrb.smartnews.auth.JwtTokenProvider;
import com.github.cristianrb.smartnews.rss.RSSDownloader;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "spring.ai.openai.api-key=test",
        "spring.security.oauth2.client.registration.google.client-id=test",
        "spring.security.oauth2.client.registration.google.client-secret=test",
        "jwt.secret=test-only-placeholder-for-authentication-in-the-web-test",
        "app.analytics.admins=admin@example.org",
        "app.frontendURL=http://localhost:5173/"
})
@AutoConfigureMockMvc
class AnalyticsWebTests {
    @Container
    static final PostgreSQLContainer<?> db = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg18").asCompatibleSubstituteFor("postgres"));

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", db::getJdbcUrl);
        registry.add("spring.datasource.username", db::getUsername);
        registry.add("spring.datasource.password", db::getPassword);
    }

    @MockitoBean RSSDownloader rss;
    @Autowired MockMvc mvc;
    @Autowired JwtTokenProvider tokens;

    @Test
    void checksCallerAndOriginAndAcceptsRefreshedSession() throws Exception {
        String url = "/api/admin/analytics?from=2026-01-01T00:00:00Z&to=2026-01-02T00:00:00Z";
        var reader = new UsernamePasswordAuthenticationToken("reader@example.org", null, List.of());
        var admin = new UsernamePasswordAuthenticationToken("admin@example.org", null, List.of());
        Cookie access = new Cookie("accessToken", tokens.generateAccessToken(reader));
        Cookie refresh = new Cookie("refreshToken", tokens.generateRefreshToken(admin));
        mvc.perform(get(url)).andExpect(status().isUnauthorized());
        mvc.perform(get(url).cookie(access)).andExpect(status().isForbidden());
        mvc.perform(get(url).cookie(refresh).header("Origin", "https://other.example.org"))
                .andExpect(status().isForbidden());
        mvc.perform(get(url).cookie(refresh).header("Origin", "http://localhost:5173"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.runs.visits").value(0))
                .andExpect(jsonPath("$.series.length()").value(24));
        mvc.perform(get("/api/recommendations").cookie(access)).andExpect(status().isOk())
                .andExpect(jsonPath("$.visit").isString()).andExpect(jsonPath("$.generatedAt").isString());
    }
}
