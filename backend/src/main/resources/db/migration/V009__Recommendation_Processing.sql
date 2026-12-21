ALTER TABLE public.recommendations
    ADD COLUMN rerank_pending boolean NOT NULL DEFAULT false;

CREATE INDEX idx_user_contribution_recent_votes
    ON public.user_contribution (user_id, accesed_on DESC);
