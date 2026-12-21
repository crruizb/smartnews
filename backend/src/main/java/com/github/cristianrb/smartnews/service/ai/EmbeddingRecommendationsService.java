package com.github.cristianrb.smartnews.service.ai;

import com.github.cristianrb.smartnews.entity.Contribution;
import com.github.cristianrb.smartnews.entity.Recommendation;
import com.github.cristianrb.smartnews.entity.User;
import com.github.cristianrb.smartnews.repository.ContributionEmbeddingsRepository.Candidate;
import com.github.cristianrb.smartnews.repository.ContributionEmbeddingsRepository;
import com.github.cristianrb.smartnews.repository.RecommendationsRepository;
import com.github.cristianrb.smartnews.repository.UsersRepository;
import com.github.cristianrb.smartnews.service.contributions.ContributionsMapper;
import com.github.cristianrb.smartnews.service.contributions.UsersService;
import com.github.cristianrb.smartnews.util.PubDates;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Content-based recommendations: the user's taste is the time-decayed, vote-weighted
 * average of the embeddings of what they rated; candidates are recent articles
 * nearest to it, diversified with MMR. Lists are stored as expiring snapshots and
 * optionally re-ranked by an LLM in the background.
 */
@Service
public class EmbeddingRecommendationsService implements RecommendationsService {

    public record RerankRequested(String userId, Instant generatedAt) {}

    /** How many recent votes shape the profile. */
    private static final int PROFILE_VOTES = 200;
    /** Nearest neighbours considered before diversification. */
    private static final int CANDIDATE_POOL = 150;

    private final RecommendationsRepository recommendationsRepository;
    private final ContributionEmbeddingsRepository embeddingsRepository;
    private final UsersRepository users;
    private final ApplicationEventPublisher events;
    private final UsersService usersService;
    private final TransactionTemplate transactionTemplate;
    private final int size;
    private final Duration window;
    private final Duration ttl;
    private final boolean llmRerank;
    private final long futureToleranceMinutes;

    public EmbeddingRecommendationsService(RecommendationsRepository recommendationsRepository,
                                           ContributionEmbeddingsRepository embeddingsRepository,
                                           UsersRepository users,
                                           ApplicationEventPublisher events,
                                           UsersService usersService,
                                           TransactionTemplate transactionTemplate,
                                           @Value("${app.recommendations.size:30}") int size,
                                           @Value("${app.recommendations.windowHours:72}") long windowHours,
                                           @Value("${app.recommendations.ttlMinutes:360}") long ttlMinutes,
                                           @Value("${app.recommendations.llmRerank:true}") boolean llmRerank,
                                           @Value("${app.news.futureToleranceMinutes:0}") long futureToleranceMinutes) {
        this.recommendationsRepository = recommendationsRepository;
        this.embeddingsRepository = embeddingsRepository;
        this.users = users;
        this.events = events;
        this.usersService = usersService;
        this.transactionTemplate = transactionTemplate;
        this.size = size;
        this.window = Duration.ofHours(windowHours);
        this.ttl = Duration.ofMinutes(ttlMinutes);
        this.llmRerank = llmRerank;
        this.futureToleranceMinutes = futureToleranceMinutes;
    }

    @Override
    public Snapshot recommendations(User user) {
        String userId = user.getId();
        return transactionTemplate.execute(status -> {
            users.ensureAndLock(userId);
            List<Recommendation> stored = recommendationsRepository.findRankedByUserId(userId);
            if (!stored.isEmpty()) {
                Instant generatedAt = stored.getFirst().getGeneratedAt();
                if (generatedAt.isAfter(Instant.now().minus(ttl))
                        && !embeddingsRepository.hasNewVoteEmbedding(userId, generatedAt)) {
                    return new Snapshot(toContributions(stored, userId), generatedAt, pending(stored.getFirst().isRerankPending(), generatedAt), true, false);
                }
            }

            // Timestamp before ranking so embeddings arriving during ranking invalidate this snapshot.
            Instant generatedAt = embeddingsRepository.snapshotTime();
            Ranking ranking = rank(userId);
            List<Integer> ranked = ranking.ids();
            boolean pending = llmRerank && ranked.size() > 1 && embeddingsRepository.hasLikes(userId);
            recommendationsRepository.deleteByUserId(userId);
            for (int position = 0; position < ranked.size(); position++) {
                recommendationsRepository.insert(userId, ranked.get(position), position, generatedAt, pending);
            }
            if (pending) events.publishEvent(new RerankRequested(userId, generatedAt));
            return new Snapshot(toContributions(recommendationsRepository.findRankedByUserId(userId), userId),
                    generatedAt, pending, false, ranking.fallback());
        });
    }

    private boolean pending(boolean processing, Instant generatedAt) {
        // Bound polling even if an executor was saturated or the process restarted.
        return processing && generatedAt.isAfter(Instant.now().minusSeconds(90));
    }

    @Override
    public Reasons reasons(String userId, Instant generatedAt) {
        var rows = recommendationsRepository.findAnnotations(userId, generatedAt);
        if (rows.isEmpty()) {
            return new Reasons(false, Map.of());
        }
        Map<Integer, String> reasons = new HashMap<>();
        for (var row : rows) {
            if (row.getReason() != null) reasons.put(row.getContributionId(), row.getReason());
        }
        return new Reasons(pending(rows.getFirst().getRerankPending(), generatedAt), reasons);
    }

    private record Ranking(List<Integer> ids, boolean fallback) {}

    private Ranking rank(String userId) {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        String since = PubDates.nowPlusMinutes(-window.toMinutes());
        String until = PubDates.nowPlusMinutes(futureToleranceMinutes);

        float[] profile = RecommendationRanker.buildProfile(
                embeddingsRepository.findVotedEmbeddings(userId, PROFILE_VOTES), System.currentTimeMillis());
        if (profile != null) {
            List<Candidate> candidates = embeddingsRepository.findNearest(profile, userId, since, until, CANDIDATE_POOL);
            if (!candidates.isEmpty()) {
                Map<Integer, Double> relevance = new HashMap<>();
                candidates.forEach(c -> relevance.put(c.id(), RecommendationRanker.relevance(c, now, window)));
                return new Ranking(RecommendationRanker.diversify(candidates, relevance, size), false);
            }
        }
        // No liked articles (or none embedded yet): recent articles others liked, still diversified.
        List<Candidate> popular = embeddingsRepository.findPopular(userId, since, until, CANDIDATE_POOL);
        return new Ranking(RecommendationRanker.diversify(popular, Map.of(), size), true);
    }

    private List<Contribution> toContributions(List<Recommendation> stored, String userId) {
        Map<Integer, Integer> votes = usersService.getVotesByUser(userId,
                stored.stream().map(Recommendation::getContributionId).toList());
        return stored.stream().map(r -> {
            Contribution contribution = ContributionsMapper.mapContributionDAOToContribution(r.getContribution());
            contribution.setVote(votes.get(r.getContributionId()));
            contribution.setReason(r.getReason());
            return contribution;
        }).toList();
    }
}
