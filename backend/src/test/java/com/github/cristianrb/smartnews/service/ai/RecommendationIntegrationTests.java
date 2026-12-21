package com.github.cristianrb.smartnews.service.ai;

import com.github.cristianrb.smartnews.config.AsyncConfig;
import com.github.cristianrb.smartnews.entity.Contribution;
import com.github.cristianrb.smartnews.entity.User;
import com.github.cristianrb.smartnews.repository.*;
import com.github.cristianrb.smartnews.service.contributions.UserContributionImpl;
import com.github.cristianrb.smartnews.service.contributions.UsersServiceImpl;
import com.github.cristianrb.smartnews.util.PubDates;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.embedding.*;
import com.github.cristianrb.smartnews.service.analytics.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DataJpaTest(showSql = false)
@ContextConfiguration(classes = RecommendationIntegrationTests.Config.class)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Testcontainers(disabledWithoutDocker = true)
class RecommendationIntegrationTests {
    @Configuration
    @EntityScan("com.github.cristianrb.smartnews.entity")
    @EnableJpaRepositories("com.github.cristianrb.smartnews.repository")
    @Import({AnalyticsRecorder.class, AiMeter.class, AnalyticsReport.class, ContributionEmbeddingsRepository.class, EmbeddingRecommendationsService.class,
            UsersServiceImpl.class, UserContributionImpl.class, AsyncConfig.class,
            ContributionEmbeddingServiceImpl.class, LlmRecommendationReranker.class})
    static class Config {
        @Bean
        io.micrometer.core.instrument.MeterRegistry meters() {
            return new io.micrometer.core.instrument.simple.SimpleMeterRegistry();
        }

        @Bean
        ChatClient.Builder chatClient() {
            return ChatClient.builder(prompt -> new ChatResponse(List.of(new Generation(new AssistantMessage(
                    """
                    {"items":[{"id":2,"reason":"Science"}]}
                    """)))));
        }

        @Bean
        EmbeddingModel embeddingModel() {
            EmbeddingModel model = mock(EmbeddingModel.class);
            when(model.call(any(EmbeddingRequest.class))).thenAnswer(call -> {
                EmbeddingRequest request = call.getArgument(0);
                return new EmbeddingResponse(java.util.stream.IntStream.range(0, request.getInstructions().size())
                        .mapToObj(i -> new Embedding(vector(2), i)).toList());
            });
            return model;
        }
    }

    @Container
    static final PostgreSQLContainer<?> db = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg18").asCompatibleSubstituteFor("postgres"));

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", db::getJdbcUrl);
        registry.add("spring.datasource.username", db::getUsername);
        registry.add("spring.datasource.password", db::getPassword);
    }

    @Autowired AnalyticsRecorder recorder;
    @Autowired AnalyticsReport report;
    @Autowired JdbcTemplate jdbc;
    @Autowired RecommendationsService service;
    @Autowired UserContributionImpl votes;
    @Autowired ContributionEmbeddingsRepository embeddings;
    @Autowired RecommendationsRepository recommendations;
    @Autowired TransactionTemplate transactions;
    private final User reader = new User("reader");

    @BeforeEach
    void seed() {
        jdbc.execute("TRUNCATE users, contributions CASCADE");
        for (int id = 1; id <= 5; id++) {
            jdbc.update("INSERT INTO contributions (id,title,pub_date,country) VALUES (?,?,?,?)",
                    id, "Story " + id, PubDates.nowPlusMinutes(id > 3 ? -60000 : -id), "ES");
        }
    }

    private static float[] vector(int axis) {
        float[] v = new float[1536];
        v[axis] = 1;
        return v;
    }

    @Test
    void coldStartThenVoteAndLateEmbedding() {
        jdbc.update("INSERT INTO users VALUES ('another')");
        jdbc.update("INSERT INTO user_contribution VALUES (3, 5, 1, 'another')");
        var cold = service.recommendations(reader);
        assertThat(cold.pending()).isFalse();
        assertThat(cold.articles()).extracting(Contribution::getId).containsExactly(3, 1, 2);
        jdbc.update("INSERT INTO user_contribution VALUES (3, 5, ?, 'reader')", System.currentTimeMillis());
        recommendations.deleteByUserId("reader");
        var before = service.recommendations(reader);
        assertThat(before.articles()).extracting(Contribution::getId).containsExactly(1, 2);
        embeddings.saveAll(Map.of(1, vector(1), 2, vector(2), 3, vector(2)));
        var after = service.recommendations(reader);
        assertThat(after.articles()).extracting(Contribution::getId).containsExactly(2, 1);
        assertThat(after.pending()).isTrue();
        assertThat(service.reasons(reader.getId(), before.generatedAt()).pending()).isFalse();
        transactions.executeWithoutResult(status ->
                assertThat(recommendations.updateRank("reader", 2, 0, "old", before.generatedAt())).isZero());
        await().atMost(5, TimeUnit.SECONDS).untilAsserted(() ->
                assertThat(service.reasons("reader", after.generatedAt()))
                        .isEqualTo(new RecommendationsService.Reasons(false, Map.of(2, "Science"))));
        votes.voteContribution(1, 3, reader::getId);
        assertThat(service.recommendations(reader).pending()).isFalse();
    }

    @Test
    void analyticsDeduplicatesAndValidatesVisitsAndPricesUsage() {
        var snapshot = service.recommendations(reader);
        var visit = recorder.visit("reader", snapshot, snapshot.articles(), System.nanoTime());
        var seen = new AnalyticsRecorder.Event(visit, 1, "impression");
        recorder.interactions("reader", List.of(seen, seen, new AnalyticsRecorder.Event(visit, 1, "click"),
                new AnalyticsRecorder.Event(visit, 5, "impression")));
        recorder.interactions("other", List.of(new AnalyticsRecorder.Event(visit, 2, "impression")));
        recorder.vote("reader", visit, 1, 5);
        recorder.usage("embedding", "text-embedding-3-small", 1000000, 0, 1, System.nanoTime(), false);
        recorder.rss("ABC", 3, System.nanoTime());
        var now = java.time.Instant.now();
        var data = report.load(now.minusSeconds(86400), now.plusSeconds(5));
        assertThat(((Map<?,?>) data.get("engagement")).get("impressions")).isEqualTo(1L);
        assertThat(((Map<?,?>) data.get("engagement")).get("positive")).isEqualTo(1L);
        assertThat(((Map<?,?>) data.get("engagement")).get("matched")).isEqualTo(1L);
        assertThat(((java.math.BigDecimal)((Map<?,?>) data.get("ai")).get("cost"))).isEqualByComparingTo("0.02");
    }

    @Test
    void cleanupRetainsVotedAndRecentArticles() {
        embeddings.saveAll(Map.of(1, vector(1), 4, vector(2), 5, vector(3)));
        votes.voteContribution(1, 4, reader::getId);
        assertThat(embeddings.deleteUnvotedBefore(PubDates.nowPlusMinutes(-43200))).isOne();
        assertThat(jdbc.queryForList("SELECT contribution_id FROM contribution_embeddings", Integer.class))
                .containsExactlyInAnyOrder(1, 4);
    }

    @Test
    void voteOnOldArticleIsEmbeddedAfterCommit() {
        transactions.executeWithoutResult(status -> {
            votes.voteContribution(5, 4, reader::getId);
            assertThat(embeddings.findVotedEmbeddings("reader", 1)).isEmpty();
        });
        await().atMost(5, TimeUnit.SECONDS).untilAsserted(() ->
                assertThat(embeddings.findVotedEmbeddings("reader", 1)).hasSize(1));
    }

    @Test
    void simultaneousColdRequestsShareOneSnapshotAndVoteInvalidatesIt() throws Exception {
        embeddings.saveAll(Map.of(1, vector(1)));
        try (var pool = Executors.newFixedThreadPool(3)) {
            var start = new CountDownLatch(1);
            var first = pool.submit(() -> { start.await(); return service.recommendations(reader); });
            var second = pool.submit(() -> { start.await(); return service.recommendations(reader); });
            start.countDown();
            assertThat(first.get(15, TimeUnit.SECONDS).generatedAt())
                    .isEqualTo(second.get(15, TimeUnit.SECONDS).generatedAt());
            recommendations.deleteByUserId("reader");
            var refresh = pool.submit(() -> service.recommendations(reader));
            var vote = pool.submit(() -> votes.voteContribution(2, 1, reader::getId));
            refresh.get(15, TimeUnit.SECONDS);
            vote.get(15, TimeUnit.SECONDS);
            assertThat(service.recommendations(reader).articles()).extracting(Contribution::getId)
                    .containsExactlyInAnyOrder(2, 3);
        }
    }
}
