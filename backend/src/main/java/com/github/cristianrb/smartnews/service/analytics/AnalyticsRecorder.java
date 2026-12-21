package com.github.cristianrb.smartnews.service.analytics;

import com.github.cristianrb.smartnews.entity.Contribution;
import com.github.cristianrb.smartnews.service.ai.RecommendationsService.Snapshot;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Service
public class AnalyticsRecorder {
    private static final Logger log = LoggerFactory.getLogger(AnalyticsRecorder.class);
    private final JdbcTemplate db;
    private final int retention;
    private final MeterRegistry meters;

    public AnalyticsRecorder(JdbcTemplate db, MeterRegistry meters, @Value("${app.analytics.retentionDays:90}") int retention) {
        this.db = db;
        this.meters = meters;
        this.retention = Math.max(1, retention);
    }

    public static int elapsed(long start) {
        return (int) TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    }

    public UUID visit(String user, Snapshot snapshot, List<Contribution> articles, long start) {
        int duration = elapsed(start);
        meters.timer("smartnews.recommendations", "cache", Boolean.toString(snapshot.cached()))
                .record(duration, TimeUnit.MILLISECONDS);
        UUID id = UUID.randomUUID();
        Integer[] order = articles.stream().map(Contribution::getId).toArray(Integer[]::new);
        record(() -> db.update("""
                INSERT INTO recommendation_runs(id,user_id,generated_at,algorithm,cache_hit,fallback,elapsed_ms,articles)
                VALUES (?,?,?,?,?,?,?,?)
                """, id, user, Timestamp.from(snapshot.generatedAt()), snapshot.algorithm(),
                snapshot.cached(), snapshot.fallback(), duration, order));
        return id;
    }

    public record Event(UUID visit, int article, String kind) {}

    public void interactions(String user, List<Event> events) {
        db.batchUpdate("""
                INSERT INTO recommendation_events(run_id, article_id, kind)
                SELECT id, ?, ? FROM recommendation_runs
                WHERE id=? AND user_id=? AND ?=ANY(articles)
                ON CONFLICT DO NOTHING
                """, events.stream().map(e -> new Object[]{e.article(), e.kind(), e.visit(), user, e.article()}).toList());
    }

    public void vote(String user, UUID visit, int article, int rating) {
        if (visit == null) return;
        record(() -> db.update("""
                INSERT INTO recommendation_events(run_id, article_id, kind, rating)
                SELECT id, ?, 'vote', ? FROM recommendation_runs
                WHERE id=? AND user_id=? AND ?=ANY(articles)
                ON CONFLICT (run_id,article_id,kind) DO UPDATE SET rating=excluded.rating,event_at=excluded.event_at
                """, article, Math.clamp(rating, 0, 5), visit, user, article));
    }

    public void rss(String feed, Integer articles, long start) {
        meters.timer("smartnews.rss", "feed", feed, "failed", Boolean.toString(articles == null))
                .record(elapsed(start), TimeUnit.MILLISECONDS);
        record(() -> db.update("INSERT INTO rss_fetch_runs(feed,articles,elapsed_ms) VALUES (?,?,?)",
                feed, articles, elapsed(start)));
    }

    public void usage(String operation, String model, Integer input, Integer output, int retries, long start, boolean failed) {
        meters.timer("smartnews.ai", "operation", operation, "failed", Boolean.toString(failed))
                .record(elapsed(start), TimeUnit.MILLISECONDS);
        record(() -> db.update("""
                INSERT INTO ai_usage(operation,model,input_tokens,output_tokens,retries,elapsed_ms,failed)
                VALUES (?,?,?,?,?,?,?)
                """, operation, model, input, output, retries, elapsed(start), failed));
    }

    private void record(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException e) {
            log.warn("Failed to persist analytics ({})", e.getClass().getSimpleName());
        }
    }

    @Scheduled(cron = "0 30 3 * * *", zone = "UTC")
    public void cleanup() {
        db.update("DELETE FROM recommendation_runs WHERE started_at < now() - ? * interval '1 day'", retention);
        db.update("DELETE FROM ai_usage WHERE recorded_at < now() - ? * interval '1 day'", retention);
        db.update("DELETE FROM rss_fetch_runs WHERE recorded_at < now() - ? * interval '1 day'", retention);
    }
}
