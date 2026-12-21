package com.github.cristianrb.smartnews.service.ai;

import com.github.cristianrb.smartnews.config.AsyncConfig;
import com.github.cristianrb.smartnews.service.analytics.AiMeter;
import com.github.cristianrb.smartnews.repository.ContributionEmbeddingsRepository.PendingContribution;
import com.github.cristianrb.smartnews.repository.ContributionEmbeddingsRepository;
import com.github.cristianrb.smartnews.service.contributions.UserContributionImpl.VoteSaved;
import com.github.cristianrb.smartnews.util.PubDates;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

@Service
public class ContributionEmbeddingServiceImpl implements ContributionEmbeddingService {

    private final AiMeter meter;
    private final String model;

    private static final Logger log = LoggerFactory.getLogger(ContributionEmbeddingServiceImpl.class);

    /** Articles per embeddings API call. */
    private static final int BATCH_SIZE = 100;
    /** Upper bound per scheduled run, so a large backlog is spread over several runs. */
    private static final int MAX_BATCHES_PER_RUN = 10;
    /** Enough of the description to capture the topic; keeps token usage low. */
    private static final int MAX_TEXT_LENGTH = 1500;
    private static final Pattern HTML_TAG = Pattern.compile("<[^>]*>");

    private final EmbeddingModel embeddingModel;
    private final ContributionEmbeddingsRepository embeddingsRepository;
    private final long indexWindowMinutes;
    private final long retentionMinutes;

    public ContributionEmbeddingServiceImpl(EmbeddingModel embeddingModel,
                                            ContributionEmbeddingsRepository embeddingsRepository,
                                            @Value("${app.recommendations.windowHours:72}") long windowHours,
                                            @Value("${app.recommendations.retentionDays:30}") long retentionDays,
                                            AiMeter meter,
                                            @Value("${spring.ai.openai.embedding.options.model}") String model) {
        this.meter = meter;
        this.model = model;
        this.embeddingModel = embeddingModel;
        this.embeddingsRepository = embeddingsRepository;
        // Index a bit beyond the recommendation window so nothing inside it is missed.
        this.indexWindowMinutes = (windowHours + 24) * 60;
        this.retentionMinutes = Math.max(indexWindowMinutes, retentionDays * 1440);
    }

    /** Runs shortly after startup and then every 5 minutes, picking up what the RSS download added. */
    @Scheduled(initialDelay = 60_000, fixedDelay = 300_000)
    public void scheduledIndex() {
        try {
            List<PendingContribution> missing = embeddingsRepository.findMissingVotes(BATCH_SIZE);
            if (!missing.isEmpty()) embed(missing);
            int count = indexRecent();
            if (count > 0) log.info("Embedded {} new articles", count);
        } catch (RuntimeException e) {
            log.warn("Embedding indexing failed; will retry on the next run", e);
        }
    }

    @Scheduled(cron = "0 15 3 * * *", zone = "UTC")
    public void cleanup() {
        int count = embeddingsRepository.deleteUnvotedBefore(PubDates.nowPlusMinutes(-retentionMinutes));
        if (count > 0) log.info("Removed {} old unvoted embeddings", count);
    }

    @Async(AsyncConfig.RECOMMENDATIONS_EXECUTOR)
    @TransactionalEventListener
    public void onVote(VoteSaved vote) {
        try {
            indexVotedBy(vote.userId());
        } catch (RuntimeException e) {
            log.warn("Vote embedding failed, scheduled indexing will retry", e);
        }
    }

    @Override
    public int indexRecent() {
        String since = PubDates.nowPlusMinutes(-indexWindowMinutes);
        int total = 0;
        for (int i = 0; i < MAX_BATCHES_PER_RUN; i++) {
            List<PendingContribution> pending = embeddingsRepository.findRecentWithoutEmbedding(since, BATCH_SIZE);
            if (pending.isEmpty()) break;
            embed(pending);
            total += pending.size();
            if (pending.size() < BATCH_SIZE) break;
        }
        return total;
    }

    @Override
    public void indexVotedBy(String userId) {
        List<PendingContribution> pending = embeddingsRepository.findVotedWithoutEmbedding(userId, BATCH_SIZE);
        if (!pending.isEmpty()) embed(pending);
    }

    private void embed(List<PendingContribution> pending) {
        var texts = pending.stream().map(ContributionEmbeddingServiceImpl::toText).toList();
        var response = meter.measure("embedding", model,
                () -> embeddingModel.call(new EmbeddingRequest(texts, null)), r -> r.getMetadata().getUsage());
        Map<Integer, float[]> byId = new HashMap<>();
        for (var result : response.getResults()) {
            byId.put(pending.get(result.getIndex()).id(), result.getOutput());
        }
        if (byId.size() != pending.size()) throw new IllegalStateException("Incomplete embedding batch");
        embeddingsRepository.saveAll(byId);
    }

    /** Title plus the description without HTML, which is what the article is about. */
    static String toText(PendingContribution c) {
        String title = c.title() == null ? "" : c.title().trim();
        String description = c.description() == null ? "" :
                HTML_TAG.matcher(c.description()).replaceAll(" ").replaceAll("\\s+", " ").trim();
        String text = description.isEmpty() ? title : title + "\n\n" + description;
        if (text.isBlank()) text = "(untitled)"; // the embeddings API rejects empty input
        return text.length() <= MAX_TEXT_LENGTH ? text : text.substring(0, MAX_TEXT_LENGTH);
    }
}
