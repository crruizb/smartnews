package com.github.cristianrb.smartnews.service.ai;

import com.github.cristianrb.smartnews.repository.ContributionEmbeddingsRepository.Candidate;
import com.github.cristianrb.smartnews.repository.ContributionEmbeddingsRepository.VotedEmbedding;
import com.github.cristianrb.smartnews.service.ai.RecommendationRanker.Ranked;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

public class RecommendationRankerTests {

    private static final long NOW = 1_800_000_000_000L;
    private static final long DAY = 86_400_000L;

    private static final float[] SPORTS = {1, 0, 0};
    private static final float[] POLITICS = {0, 1, 0};
    private static final float[] TECH = {0, 0, 1};

    @Test
    public void profilePointsTowardsLikedTopics() {
        float[] profile = RecommendationRanker.buildProfile(List.of(
                new VotedEmbedding(1, 5, NOW, SPORTS),
                new VotedEmbedding(2, 0, NOW, POLITICS)), NOW);

        Assertions.assertNotNull(profile);
        Assertions.assertTrue(profile[0] > 0, "liked topic pulls the profile");
        Assertions.assertTrue(profile[1] < 0, "disliked topic pushes it away");
        Assertions.assertTrue(profile[0] > -profile[1], "dislikes weigh less than likes");
    }

    @Test
    public void profileIsNullWithoutAnyLike() {
        Assertions.assertNull(RecommendationRanker.buildProfile(List.of(
                new VotedEmbedding(1, 1, NOW, SPORTS),
                new VotedEmbedding(2, 2, NOW, POLITICS)), NOW));
        Assertions.assertNull(RecommendationRanker.buildProfile(List.of(), NOW));
    }

    @Test
    public void olderVotesWeighLess() {
        float[] profile = RecommendationRanker.buildProfile(List.of(
                new VotedEmbedding(1, 5, NOW, SPORTS),
                new VotedEmbedding(2, 5, NOW - 60 * DAY, TECH)), NOW);

        Assertions.assertTrue(profile[0] > 3 * profile[2], "a 60-day-old vote counts a quarter");
    }

    @Test
    public void diversifyAvoidsRepeatingTheSameStory() {
        // 1 and 2 are the same story from two newspapers; 3 is a different, slightly less relevant one.
        List<Candidate> candidates = List.of(
                new Candidate(1, "2026-09-27 10:00", SPORTS, 0.9),
                new Candidate(2, "2026-09-27 10:00", SPORTS, 0.89),
                new Candidate(3, "2026-09-27 10:00", TECH, 0.8));
        Map<Integer, Double> relevance = Map.of(1, 0.9, 2, 0.89, 3, 0.8);

        List<Integer> ranked = RecommendationRanker.diversify(candidates, relevance, 3);

        Assertions.assertEquals(List.of(1, 3, 2), ranked);
    }

    @Test
    public void diversifyKeepsInputOrderWithoutRelevanceOrEmbeddings() {
        List<Candidate> candidates = List.of(
                new Candidate(7, "2026-09-27 10:00", null, 0),
                new Candidate(8, "2026-09-27 10:00", null, 0),
                new Candidate(9, "2026-09-27 10:00", null, 0));

        Assertions.assertEquals(List.of(7, 8), RecommendationRanker.diversify(candidates, Map.of(), 2));
    }

    @Test
    public void mergeRerankIgnoresUnknownAndDuplicateIdsAndKeepsMissingOnes() {
        List<Ranked> llm = List.of(
                new Ranked(30, "Fútbol  \n europeo"),
                new Ranked(999, "invented"),
                new Ranked(30, "duplicate"),
                new Ranked(10, "  "));

        List<Ranked> merged = RecommendationRanker.mergeRerank(List.of(10, 20, 30), llm, 120);

        Assertions.assertEquals(List.of(
                new Ranked(30, "Fútbol europeo"),
                new Ranked(10, null),
                new Ranked(20, null)), merged);
    }

    @Test
    public void mergeRerankTruncatesLongReasons() {
        List<Ranked> merged = RecommendationRanker.mergeRerank(List.of(1),
                List.of(new Ranked(1, "a".repeat(200))), 20);

        Assertions.assertEquals(20, merged.get(0).reason().length());
    }
}
