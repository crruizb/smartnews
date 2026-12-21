-- Recommendations are now computed from article embeddings (pgvector) instead
-- of an LLM agent issuing SQL.
CREATE EXTENSION IF NOT EXISTS vector;

-- One embedding (OpenAI text-embedding-3-small, 1536 dims) per article.
-- No ANN (HNSW) index on purpose: candidates are always restricted to a short
-- recency window (a few thousand rows), where an exact scan is fast and, unlike
-- HNSW with a WHERE filter, never silently drops results.
CREATE TABLE public.contribution_embeddings (
    contribution_id int4 NOT NULL,
    embedding vector(1536) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT contribution_embeddings_pkey PRIMARY KEY (contribution_id),
    CONSTRAINT fk_contribution_embeddings_contribution FOREIGN KEY (contribution_id)
        REFERENCES public.contributions(id) ON DELETE CASCADE
);

-- Recency-window lookups (recommendation candidates, embedding backfill).
CREATE INDEX idx_contributions_pubdate
    ON public.contributions (pub_date DESC);

-- Stored recommendations become a ranked, expiring snapshot. Rows produced by
-- the old agent have no rank or timestamp, so they are dropped and recomputed.
DELETE FROM public.recommendations;

ALTER TABLE public.recommendations
    ADD COLUMN position int4 NOT NULL DEFAULT 0,
    ADD COLUMN reason text NULL,
    ADD COLUMN generated_at timestamptz NOT NULL DEFAULT now();
