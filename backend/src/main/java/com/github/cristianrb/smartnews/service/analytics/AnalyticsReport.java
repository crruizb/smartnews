package com.github.cristianrb.smartnews.service.analytics;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.beans.factory.annotation.Qualifier;
import com.github.cristianrb.smartnews.config.AsyncConfig;
import org.springframework.beans.factory.annotation.Value;
import java.time.ZoneOffset;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class AnalyticsReport {
    private final NamedParameterJdbcTemplate db;

    private final long windowHours;
    private final ThreadPoolTaskExecutor executor;

    public AnalyticsReport(NamedParameterJdbcTemplate db,
                           @Qualifier(AsyncConfig.RECOMMENDATIONS_EXECUTOR) ThreadPoolTaskExecutor executor,
                           @Value("${app.recommendations.windowHours:72}") long windowHours) {
        this.windowHours = windowHours;
        this.executor = executor;
        this.db = db;
    }

    // Cohorts follow delivery time. A click before one second is a click but does not inflate CTR.
    private static final String ITEMS = """
            WITH items AS (
              SELECT r.id, r.started_at, r.algorithm, a.article, a.pos, c.source, c.title, c.categories,
                     CASE WHEN c.pub_date ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2} [0-9]{2}:[0-9]{2}$'
                         AND pg_input_is_valid(c.pub_date,'timestamp')
                         THEN extract(epoch FROM ((r.started_at AT TIME ZONE 'UTC') - cast(c.pub_date AS timestamp)))/3600
                     END AS age_hours,
                     i.event_at IS NOT NULL AS seen, k.event_at IS NOT NULL AS clicked, v.rating
              FROM recommendation_runs r CROSS JOIN LATERAL unnest(r.articles) WITH ORDINALITY a(article,pos)
              LEFT JOIN contributions c ON c.id=a.article
              LEFT JOIN recommendation_events i ON i.run_id=r.id AND i.article_id=a.article AND i.kind='impression'
              LEFT JOIN recommendation_events k ON k.run_id=r.id AND k.article_id=a.article AND k.kind='click'
              LEFT JOIN recommendation_events v ON v.run_id=r.id AND v.article_id=a.article AND v.kind='vote'
              WHERE r.started_at>=:since AND r.started_at<:until
            )
            """;
    private static final String ENGAGEMENT = """
            count(*) AS delivered, count(*) FILTER(WHERE seen) AS impressions,
            count(*) FILTER(WHERE clicked) AS clicks, count(*) FILTER(WHERE clicked AND seen) AS matched,
            count(rating) AS votes, avg(rating) AS rating, count(*) FILTER(WHERE rating>=4) AS positive,
            count(*) FILTER(WHERE rating<=2) AS negative
            """;
    private static final String USAGE = """
            usage_cost AS (
              SELECT u.*, (u.input_tokens*p.input_usd + u.output_tokens*p.output_usd)/1000000 AS usd
              FROM ai_usage u LEFT JOIN LATERAL (
                SELECT input_usd, output_usd FROM ai_model_pricing
                WHERE model=u.model AND effective_from<=u.recorded_at ORDER BY effective_from DESC LIMIT 1
              ) p ON true WHERE u.recorded_at>=:since AND u.recorded_at<:until
            )
            """;
    private static final String COST = """
            count(*) AS calls, sum(input_tokens) AS input, sum(output_tokens) AS output,
            count(*) FILTER(WHERE failed) AS errors, sum(retries) AS retries,
            count(*) FILTER(WHERE usd IS NULL AND NOT failed) AS unpriced, sum(usd) AS cost,
            avg(elapsed_ms) AS avg_ms, percentile_disc(0.95) WITHIN GROUP (ORDER BY elapsed_ms) AS p95
            """;

    public Map<String,Object> load(Instant from, Instant to) {
        var params = Map.of("window", windowHours + 24, "since", Timestamp.from(from), "until", Timestamp.from(to),
                "step", Duration.between(from, to).compareTo(Duration.ofHours(24)) <= 0 ? "hour" : "day");
        var result = new LinkedHashMap<String,Object>();
        result.put("runs", db.queryForMap("""
                SELECT count(*) AS visits, count(DISTINCT user_id) AS readers,
                  count(*) FILTER(WHERE NOT cache_hit) AS generated,
                  count(*) FILTER(WHERE fallback) AS fallback, avg(elapsed_ms) AS avg_ms,
                  percentile_disc(0.5) WITHIN GROUP(ORDER BY elapsed_ms) AS p50,
                  percentile_disc(0.95) WITHIN GROUP(ORDER BY elapsed_ms) AS p95,
                  percentile_disc(0.99) WITHIN GROUP(ORDER BY elapsed_ms) AS p99
                FROM recommendation_runs WHERE started_at>=:since AND started_at<:until
                """, params));
        result.put("engagement", db.queryForMap(ITEMS + "SELECT " + ENGAGEMENT +
                ", count(DISTINCT source) AS sources, avg(age_hours) AS age FROM items", params));
        result.put("breakdown", db.queryForList(ITEMS + "SELECT source, pos, algorithm, " + ENGAGEMENT + """
                FROM items GROUP BY GROUPING SETS ((source),(pos),(algorithm))
                ORDER BY pos, count(*) DESC
                """, params));
        result.put("articles", db.queryForList(ITEMS + "SELECT article,title,source," + ENGAGEMENT + """
                FROM items GROUP BY article,title,source ORDER BY delivered DESC, impressions DESC, article LIMIT 20
                """, params));
        result.put("ignored", db.queryForList(ITEMS + """
                SELECT title,source,count(*) AS missed FROM items WHERE seen AND NOT clicked AND rating IS NULL
                GROUP BY article,title,source ORDER BY missed DESC,article LIMIT 10
                """, params));
        result.put("categories", db.queryForList(ITEMS + """
                SELECT trim(category) AS label,count(*) AS total FROM items,
                    unnest(string_to_array(categories,',')) category WHERE trim(category)<>''
                GROUP BY trim(category) ORDER BY total DESC LIMIT 10
                """, params));
        result.put("ai", db.queryForMap("WITH " + USAGE + "SELECT " + COST + " FROM usage_cost", params));
        var today = Instant.now().atZone(ZoneOffset.UTC);
        var monthStart = today.toLocalDate().withDayOfMonth(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        result.put("month", db.queryForMap("WITH " + USAGE + "SELECT " + COST + " FROM usage_cost",
                Map.of("since", Timestamp.from(monthStart), "until", Timestamp.from(today.toInstant()))));
        var previous = Map.of("since", Timestamp.from(from.minus(Duration.between(from, to))), "until", Timestamp.from(from));
        result.put("previous", db.queryForMap(ITEMS + "SELECT " + ENGAGEMENT + " FROM items", previous));
        result.put("models", db.queryForList("WITH " + USAGE + "SELECT operation,model," + COST +
                " FROM usage_cost GROUP BY operation,model ORDER BY calls DESC", params));
        result.put("series", db.queryForList(ITEMS + ", " + USAGE + """
                , activity AS (
                  SELECT date_trunc(:step,started_at AT TIME ZONE 'UTC') AS bucket,
                  """ + ENGAGEMENT + """
                  FROM items GROUP BY 1
                ), spending AS (
                  SELECT date_trunc(:step,recorded_at AT TIME ZONE 'UTC') AS bucket, sum(usd) AS cost,
                    count(*) AS calls, count(*) FILTER(WHERE failed) AS errors FROM usage_cost GROUP BY 1
                )
                SELECT to_char(b.bucket,'YYYY-MM-DD HH24:MI') AS label,
                  coalesce(impressions,0) AS impressions, coalesce(clicks,0) AS clicks,
                  coalesce(votes,0) AS votes, coalesce(cost,0) AS cost,
                  coalesce(calls,0) AS calls, coalesce(errors,0) AS errors
                FROM generate_series(date_trunc(:step,cast(:since AS timestamptz) AT TIME ZONE 'UTC'),
                  (cast(:until AS timestamptz) AT TIME ZONE 'UTC') - interval '1 microsecond',
                  cast('1 ' || :step AS interval)) b(bucket)
                LEFT JOIN activity USING(bucket) LEFT JOIN spending USING(bucket) ORDER BY b.bucket
                """, params));
        result.put("feeds", db.queryForList("""
                SELECT feed, count(*) AS runs, sum(articles) AS articles, count(*) FILTER(WHERE articles IS NULL) AS errors,
                       max(recorded_at) FILTER(WHERE articles IS NOT NULL) AS last_success, avg(elapsed_ms) AS avg_ms
                FROM rss_fetch_runs WHERE recorded_at>=:since AND recorded_at<:until GROUP BY feed ORDER BY feed
                """, params));
        result.put("storage", db.queryForMap("""
                SELECT pg_total_relation_size('contribution_embeddings') AS bytes,
                (SELECT count(*) FROM contribution_embeddings) AS indexed,
                (SELECT count(*) FROM contributions c WHERE
                  (c.pub_date >= to_char(now() AT TIME ZONE 'UTC' - :window * interval '1 hour','YYYY-MM-DD HH24:MI')
                   OR EXISTS (SELECT 1 FROM user_contribution u WHERE u.contribution_id=c.id))
                  AND NOT EXISTS (SELECT 1 FROM contribution_embeddings e WHERE e.contribution_id=c.id)) AS pending
                """, params));
        result.put("workers", Map.of("active", executor.getActiveCount(), "max", executor.getMaxPoolSize(),
                "queued", executor.getQueueSize(), "capacity", executor.getQueueCapacity()));
        return result;
    }
}
