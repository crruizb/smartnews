package com.github.cristianrb.smartnews.repository;

import com.github.cristianrb.smartnews.entity.UserContributionDAO;
import com.github.cristianrb.smartnews.entity.UserContributionPK;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface UserContributionRepository extends JpaRepository<UserContributionDAO, UserContributionPK> {

    @Modifying
    @Query(value = """
            INSERT INTO user_contribution (user_id, contribution_id, vote, accesed_on)
            VALUES (:userId, :article, :vote, :time)
            ON CONFLICT (contribution_id, user_id) DO UPDATE
            SET vote = excluded.vote, accesed_on = excluded.accesed_on
            """, nativeQuery = true)
    void upsertVote(@Param("userId") String userId, @Param("article") int article,
                    @Param("vote") int vote, @Param("time") long time);

    interface ContributionVote {
        Integer getContributionId();
        Integer getVote();
    }

    @Query("SELECT uc.contribution.id AS contributionId, uc.vote AS vote FROM UserContributionDAO uc " +
            "WHERE uc.user.id = :userId AND uc.contribution.id IN :contributionIds")
    List<ContributionVote> findVotesByUser(@Param("userId") String userId,
                                           @Param("contributionIds") Collection<Integer> contributionIds);

    /** Titles of articles the user voted within [minVote, maxVote], most recent votes first. */
    @Query("SELECT uc.contribution.title FROM UserContributionDAO uc " +
            "WHERE uc.user.id = :userId AND uc.vote BETWEEN :minVote AND :maxVote ORDER BY uc.accesedOn DESC")
    List<String> findVotedTitles(@Param("userId") String userId,
                                 @Param("minVote") int minVote,
                                 @Param("maxVote") int maxVote,
                                 Pageable pageable);
}
