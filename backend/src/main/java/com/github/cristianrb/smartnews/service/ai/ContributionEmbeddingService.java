package com.github.cristianrb.smartnews.service.ai;

public interface ContributionEmbeddingService {

    /** Embeds recently published articles that have no embedding yet. Returns how many were embedded. */
    int indexRecent();

    /** Embeds the articles a user voted on that have no embedding yet, so they count towards their profile. */
    void indexVotedBy(String userId);
}
