-- JDBC analytics tables. Keep the order delivered to each visit even after a vote or re-rank.
CREATE TABLE recommendation_runs (
    id uuid PRIMARY KEY,
    started_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    user_id varchar(255) NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    generated_at timestamptz NOT NULL,
    algorithm text NOT NULL,
    cache_hit boolean NOT NULL,
    fallback boolean NOT NULL,
    elapsed_ms integer NOT NULL,
    articles integer[] NOT NULL
);
CREATE INDEX recommendation_runs_time ON recommendation_runs(started_at);
CREATE TABLE recommendation_events (
    run_id uuid NOT NULL REFERENCES recommendation_runs(id) ON DELETE CASCADE,
    article_id integer NOT NULL,
    kind text NOT NULL CHECK (kind IN ('impression','click','vote')),
    event_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    rating integer CHECK (rating BETWEEN 0 AND 5),
    PRIMARY KEY (run_id, article_id, kind)
);
CREATE INDEX recommendation_events_time ON recommendation_events(event_at);

CREATE TABLE ai_model_pricing (
    model text NOT NULL,
    effective_from timestamptz NOT NULL DEFAULT now(),
    input_usd numeric NOT NULL CHECK (input_usd >= 0),
    output_usd numeric NOT NULL CHECK (output_usd >= 0),
    PRIMARY KEY (model, effective_from)
);
-- Standard USD per million tokens, excluding discounts.
INSERT INTO ai_model_pricing(model, input_usd, output_usd)
VALUES ('text-embedding-3-small', 0.02, 0), ('gpt-6-luna', 0.10, 0.50);
CREATE TABLE ai_usage (
    recorded_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    operation text NOT NULL,
    model text NOT NULL,
    input_tokens integer,
    output_tokens integer,
    retries integer NOT NULL,
    elapsed_ms integer NOT NULL,
    failed boolean NOT NULL
);
CREATE INDEX ai_usage_time ON ai_usage(recorded_at);
CREATE TABLE rss_fetch_runs (
    recorded_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    feed text NOT NULL,
    articles integer,
    elapsed_ms integer NOT NULL
);
CREATE INDEX rss_fetch_time ON rss_fetch_runs(recorded_at);
