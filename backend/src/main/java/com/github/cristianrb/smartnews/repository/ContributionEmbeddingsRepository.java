package com.github.cristianrb.smartnews.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;

/**
 * Access to contribution_embeddings. It is pgvector-specific (vector type and
 * the {@code <=>} cosine-distance operator), so it goes through JDBC instead of
 * a JPA entity; vectors travel as pgvector text literals ("[0.1,0.2,...]").
 */
@Repository
public class ContributionEmbeddingsRepository {

    public record PendingContribution(int id, String title, String description) {}

    public record VotedEmbedding(int contributionId, int vote, long votedAt, float[] embedding) {}

    public record Candidate(int id, String pubDate, float[] embedding, double similarity) {}

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;

    public ContributionEmbeddingsRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.named = new NamedParameterJdbcTemplate(jdbc);
    }

    /** Recent articles (newest first) that still need an embedding. */
    public List<PendingContribution> findRecentWithoutEmbedding(String since, int limit) {
        return jdbc.query("""
                SELECT c.id, c.title, c.description FROM contributions c
                WHERE c.pub_date >= ?
                  AND NOT EXISTS (SELECT 1 FROM contribution_embeddings e WHERE e.contribution_id = c.id)
                ORDER BY c.pub_date DESC, c.id DESC
                LIMIT ?""",
                (rs, i) -> new PendingContribution(rs.getInt("id"), rs.getString("title"), rs.getString("description")),
                since, limit);
    }

    /** Articles the user voted on (most recent votes first) that still need an embedding. */
    public List<PendingContribution> findVotedWithoutEmbedding(String userId, int limit) {
        return jdbc.query("""
                SELECT c.id, c.title, c.description FROM user_contribution uc
                JOIN contributions c ON c.id = uc.contribution_id
                WHERE uc.user_id = ?
                  AND NOT EXISTS (SELECT 1 FROM contribution_embeddings e WHERE e.contribution_id = c.id)
                ORDER BY uc.accesed_on DESC
                LIMIT ?""",
                (rs, i) -> new PendingContribution(rs.getInt("id"), rs.getString("title"), rs.getString("description")),
                userId, limit);
    }

    public boolean hasLikes(String userId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM user_contribution WHERE user_id = ? AND vote >= 4)",
                Boolean.class, userId));
    }

    /** Use the same clock and precision as contribution_embeddings.created_at. */
    public java.time.Instant snapshotTime() {
        return jdbc.queryForObject("SELECT clock_timestamp()", java.sql.Timestamp.class).toInstant();
    }

    public boolean hasNewVoteEmbedding(String userId, java.time.Instant generatedAt) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM user_contribution uc
                    JOIN contribution_embeddings e ON e.contribution_id = uc.contribution_id
                    WHERE uc.user_id = ? AND e.created_at > ?)
                """, Boolean.class, userId, java.sql.Timestamp.from(generatedAt)));
    }

    public int deleteUnvotedBefore(String cutoff) {
        return jdbc.update("""
                DELETE FROM contribution_embeddings e USING contributions c
                WHERE e.contribution_id = c.id AND c.pub_date < ?
                AND NOT EXISTS (SELECT 1 FROM user_contribution uc WHERE uc.contribution_id = c.id)
                """, cutoff);
    }

    public List<PendingContribution> findMissingVotes(int limit) {
        return jdbc.query("""
                SELECT c.id, c.title, c.description FROM contributions c
                WHERE EXISTS (SELECT 1 FROM user_contribution uc WHERE uc.contribution_id = c.id)
                  AND NOT EXISTS (SELECT 1 FROM contribution_embeddings e WHERE e.contribution_id = c.id)
                ORDER BY c.id DESC LIMIT ?""",
                (rs, i) -> new PendingContribution(rs.getInt("id"), rs.getString("title"), rs.getString("description")),
                limit);
    }

    public void saveAll(Map<Integer, float[]> embeddings) {
        List<Object[]> rows = embeddings.entrySet().stream()
                .map(e -> new Object[]{e.getKey(), toLiteral(e.getValue())})
                .toList();
        jdbc.batchUpdate("""
                INSERT INTO contribution_embeddings (contribution_id, embedding)
                VALUES (?, CAST(? AS vector))
                ON CONFLICT (contribution_id) DO NOTHING""", rows);
    }

    /** The user's most recent votes on embedded articles. */
    public List<VotedEmbedding> findVotedEmbeddings(String userId, int limit) {
        return jdbc.query("""
                SELECT uc.contribution_id, uc.vote, uc.accesed_on, e.embedding::text AS embedding
                FROM user_contribution uc
                JOIN contribution_embeddings e ON e.contribution_id = uc.contribution_id
                WHERE uc.user_id = ?
                ORDER BY uc.accesed_on DESC
                LIMIT ?""",
                (rs, i) -> new VotedEmbedding(rs.getInt("contribution_id"), rs.getInt("vote"),
                        rs.getLong("accesed_on"), parseLiteral(rs.getString("embedding"))),
                userId, limit);
    }

    /**
     * Embedded articles published in [since, until] that the user has not voted
     * on, closest to {@code profile} first (exact cosine search).
     */
    public List<Candidate> findNearest(float[] profile, String userId, String since, String until, int limit) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("profile", toLiteral(profile))
                .addValue("userId", userId)
                .addValue("since", since)
                .addValue("until", until)
                .addValue("limit", limit);
        return named.query("""
                SELECT c.id, c.pub_date, e.embedding::text AS embedding,
                       1 - (e.embedding <=> CAST(:profile AS vector)) AS similarity
                FROM contributions c
                JOIN contribution_embeddings e ON e.contribution_id = c.id
                WHERE c.pub_date >= :since AND c.pub_date <= :until
                  AND NOT EXISTS (SELECT 1 FROM user_contribution uc
                                  WHERE uc.contribution_id = c.id AND uc.user_id = :userId)
                ORDER BY e.embedding <=> CAST(:profile AS vector)
                LIMIT :limit""",
                params,
                (rs, i) -> new Candidate(rs.getInt("id"), rs.getString("pub_date"),
                        parseLiteral(rs.getString("embedding")), rs.getDouble("similarity")));
    }

    /**
     * Fallback when there is no usable taste profile: recent articles the user has
     * not voted on, most liked (vote >= 4) by everyone first, newest next.
     */
    public List<Candidate> findPopular(String userId, String since, String until, int limit) {
        return jdbc.query("""
                SELECT c.id, c.pub_date, e.embedding::text AS embedding
                FROM contributions c
                LEFT JOIN contribution_embeddings e ON e.contribution_id = c.id
                LEFT JOIN user_contribution liked ON liked.contribution_id = c.id AND liked.vote >= 4
                WHERE c.pub_date >= ? AND c.pub_date <= ?
                  AND NOT EXISTS (SELECT 1 FROM user_contribution uc
                                  WHERE uc.contribution_id = c.id AND uc.user_id = ?)
                GROUP BY c.id, c.pub_date, e.embedding
                ORDER BY count(liked.user_id) DESC, c.pub_date DESC, c.id DESC
                LIMIT ?""",
                (rs, i) -> {
                    String embedding = rs.getString("embedding");
                    return new Candidate(rs.getInt("id"), rs.getString("pub_date"),
                            embedding == null ? null : parseLiteral(embedding), 0);
                },
                since, until, userId, limit);
    }

    static String toLiteral(float[] vector) {
        StringBuilder sb = new StringBuilder(vector.length * 12).append('[');
        for (int i = 0; i < vector.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(vector[i]);
        }
        return sb.append(']').toString();
    }

    static float[] parseLiteral(String literal) {
        String body = literal.substring(1, literal.length() - 1);
        if (body.isEmpty()) return new float[0];
        String[] parts = body.split(",");
        float[] vector = new float[parts.length];
        for (int i = 0; i < parts.length; i++) {
            vector[i] = Float.parseFloat(parts[i]);
        }
        return vector;
    }
}
