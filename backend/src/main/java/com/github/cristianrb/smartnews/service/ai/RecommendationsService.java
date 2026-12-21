package com.github.cristianrb.smartnews.service.ai;

import com.github.cristianrb.smartnews.entity.Contribution;
import com.github.cristianrb.smartnews.entity.User;
import java.time.Instant;
import java.util.List;
import java.util.Map;

public interface RecommendationsService {
    record Snapshot(List<Contribution> articles, Instant generatedAt, boolean pending, boolean cached, boolean fallback) {
        public String algorithm() {
            return articles.stream().anyMatch(a -> a.getReason() != null) ? "mmr-v1+llm" : "mmr-v1";
        }
    }
    record Reasons(boolean pending, Map<Integer, String> reasons) {}

    Snapshot recommendations(User user);
    Reasons reasons(String userId, Instant generatedAt);
}
