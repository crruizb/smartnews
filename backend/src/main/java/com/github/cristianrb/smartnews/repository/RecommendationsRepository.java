package com.github.cristianrb.smartnews.repository;

import com.github.cristianrb.smartnews.entity.Recommendation;
import com.github.cristianrb.smartnews.entity.RecommendationPK;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Repository
public interface RecommendationsRepository extends JpaRepository<Recommendation, RecommendationPK> {

    interface AnnotationRow {
        int getContributionId();
        String getReason();
        boolean getRerankPending();
    }

    @Query("""
            SELECT r.contributionId AS contributionId, r.reason AS reason, r.rerankPending AS rerankPending
            FROM Recommendation r WHERE r.userId = :userId AND r.generatedAt = :generatedAt
            """)
    List<AnnotationRow> findAnnotations(@Param("userId") String userId,
                                        @Param("generatedAt") Instant generatedAt);

    /** The user's stored list, best first, with the articles fetched in the same query. */
    @Query("SELECT r FROM Recommendation r JOIN FETCH r.contribution WHERE r.userId = :userId ORDER BY r.position")
    List<Recommendation> findRankedByUserId(@Param("userId") String userId);

    /**
     * Bulk statements bypass the persistence context; clearing it keeps a later
     * read in the same request from returning stale cached rows.
     */
    @Modifying(clearAutomatically = true)
    @Transactional
    @Query("DELETE FROM Recommendation r WHERE r.userId = :userId")
    void deleteByUserId(@Param("userId") String userId);

    @Modifying(clearAutomatically = true)
    @Query(value = "INSERT INTO recommendations (user_id, contribution_id, position, generated_at, rerank_pending) " +
            "VALUES (:userId, :contributionId, :position, :generatedAt, :pending)",
            nativeQuery = true)
    void insert(@Param("userId") String userId,
                @Param("contributionId") int contributionId,
                @Param("position") int position,
                @Param("generatedAt") Instant generatedAt,
                @Param("pending") boolean pending);

    @Modifying
    @Transactional
    @Query("UPDATE Recommendation r SET r.rerankPending = false " +
            "WHERE r.userId = :userId AND r.generatedAt = :generatedAt AND r.rerankPending = true")
    void finishRerank(@Param("userId") String userId, @Param("generatedAt") Instant generatedAt);

    /** Only touches rows of the given snapshot, so a late re-rank never rewrites a newer list. */
    @Modifying(clearAutomatically = true)
    @Query("UPDATE Recommendation r SET r.position = :position, r.reason = :reason, r.rerankPending = false " +
            "WHERE r.userId = :userId AND r.contributionId = :contributionId AND r.generatedAt = :generatedAt")
    int updateRank(@Param("userId") String userId,
                   @Param("contributionId") int contributionId,
                   @Param("position") int position,
                   @Param("reason") String reason,
                   @Param("generatedAt") Instant generatedAt);
}
