package com.github.cristianrb.smartnews.service.ai;

import com.github.cristianrb.smartnews.repository.ContributionEmbeddingsRepository.Candidate;
import com.github.cristianrb.smartnews.repository.ContributionEmbeddingsRepository.VotedEmbedding;
import com.github.cristianrb.smartnews.util.PubDates;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Pure ranking math for recommendations: taste profile, scoring and diversification. */
final class RecommendationRanker {

    /** Votes are 0..5; 2.5 is neutral. Above it pulls the profile closer, below pushes it away. */
    static final double NEUTRAL_VOTE = 2.5;
    /** Dislikes count half as much as likes (Rocchio-style), so a few bad votes don't flip the profile. */
    static final double DISLIKE_WEIGHT = 0.5;
    /** Older votes fade: a vote from this many days ago counts half. */
    static final double VOTE_HALF_LIFE_DAYS = 30;
    /** Small tie-breaker favouring fresher articles among similarly relevant ones. */
    static final double FRESHNESS_WEIGHT = 0.05;
    /** MMR trade-off: 1 = relevance only, 0 = diversity only. */
    static final double MMR_LAMBDA = 0.7;

    private RecommendationRanker() {}

    /**
     * Weighted, time-decayed average of the embeddings the user voted on.
     * Returns null when there is no positive signal to build a profile from.
     */
    static float[] buildProfile(List<VotedEmbedding> votes, long nowMillis) {
        if (votes.isEmpty()) return null;
        int dims = votes.get(0).embedding().length;
        double[] sum = new double[dims];
        boolean hasLike = false;
        for (VotedEmbedding v : votes) {
            double delta = v.vote() - NEUTRAL_VOTE;
            if (delta > 0) hasLike = true;
            double ageDays = Math.max(0, nowMillis - v.votedAt()) / 86_400_000d;
            double weight = (delta > 0 ? delta : delta * DISLIKE_WEIGHT)
                    * Math.pow(0.5, ageDays / VOTE_HALF_LIFE_DAYS);
            float[] e = normalize(v.embedding());
            for (int i = 0; i < dims; i++) sum[i] += weight * e[i];
        }
        if (!hasLike) return null;
        float[] profile = new float[dims];
        for (int i = 0; i < dims; i++) profile[i] = (float) sum[i];
        return norm(profile) < 1e-9 ? null : normalize(profile);
    }

    /** Relevance = similarity to the profile plus a small freshness bonus within the window. */
    static double relevance(Candidate c, LocalDateTime now, Duration window) {
        double freshness = 0;
        try {
            double ageHours = Duration.between(PubDates.parse(c.pubDate()), now).toMinutes() / 60d;
            freshness = 1 - Math.min(1, Math.max(0, ageHours / window.toHours()));
        } catch (RuntimeException ignored) {
            // Unparseable pub_date: no freshness bonus.
        }
        return c.similarity() + FRESHNESS_WEIGHT * freshness;
    }

    /**
     * Maximal Marginal Relevance: repeatedly picks the candidate that is relevant
     * but least similar to what is already picked, so the same story covered by
     * several newspapers does not fill the list. Candidates without an embedding
     * are only ranked by relevance. Input order is used as relevance when
     * {@code relevance} has no entry for a candidate.
     */
    static List<Integer> diversify(List<Candidate> candidates, Map<Integer, Double> relevance, int size) {
        List<Candidate> pool = new ArrayList<>(candidates);
        List<float[]> picked = new ArrayList<>();
        List<Integer> result = new ArrayList<>();
        Map<Integer, float[]> normalized = new LinkedHashMap<>();
        for (Candidate c : pool) {
            if (c.embedding() != null) normalized.put(c.id(), normalize(c.embedding()));
        }
        while (!pool.isEmpty() && result.size() < size) {
            Candidate best = null;
            double bestScore = Double.NEGATIVE_INFINITY;
            for (int i = 0; i < pool.size(); i++) {
                Candidate c = pool.get(i);
                double rel = relevance.getOrDefault(c.id(), -i / (double) pool.size());
                double redundancy = 0;
                float[] e = normalized.get(c.id());
                if (e != null) {
                    for (float[] p : picked) redundancy = Math.max(redundancy, dot(e, p));
                }
                double score = MMR_LAMBDA * rel - (1 - MMR_LAMBDA) * redundancy;
                if (score > bestScore) {
                    bestScore = score;
                    best = c;
                }
            }
            pool.remove(best);
            result.add(best.id());
            float[] e = normalized.get(best.id());
            if (e != null) picked.add(e);
        }
        return result;
    }

    /** A reranked entry from the LLM. */
    record Ranked(int id, String reason) {}

    /**
     * Applies an LLM ordering on top of the current one without trusting it:
     * unknown and duplicate ids are dropped, missing ones keep their relative
     * order after the ranked ones, and reasons are sanitized.
     */
    static List<Ranked> mergeRerank(List<Integer> current, List<Ranked> llm, int maxReasonLength) {
        Map<Integer, String> merged = new LinkedHashMap<>();
        if (llm != null) {
            for (Ranked r : llm) {
                if (r != null && current.contains(r.id()) && !merged.containsKey(r.id())) {
                    merged.put(r.id(), sanitizeReason(r.reason(), maxReasonLength));
                }
            }
        }
        for (Integer id : current) merged.putIfAbsent(id, null);
        List<Ranked> result = new ArrayList<>();
        merged.forEach((id, reason) -> result.add(new Ranked(id, reason)));
        return result;
    }

    static String sanitizeReason(String reason, int maxLength) {
        if (reason == null) return null;
        String clean = reason.replaceAll("\\s+", " ").trim();
        if (clean.isEmpty()) return null;
        return clean.length() <= maxLength ? clean : clean.substring(0, maxLength - 1).trim() + "…";
    }

    static float[] normalize(float[] v) {
        double n = norm(v);
        if (n == 0) return v;
        float[] out = new float[v.length];
        for (int i = 0; i < v.length; i++) out[i] = (float) (v[i] / n);
        return out;
    }

    private static double norm(float[] v) {
        return Math.sqrt(dot(v, v));
    }

    private static double dot(float[] a, float[] b) {
        double s = 0;
        for (int i = 0; i < a.length; i++) s += a[i] * b[i];
        return s;
    }
}
