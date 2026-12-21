-- Spring and Flyway connect as the owner. Other roles get no rows by default.
ALTER TABLE public.users ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.user_contribution ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.contributions ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.recommendations ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.contribution_embeddings ENABLE ROW LEVEL SECURITY;

-- RLS alone does not restrict TRUNCATE or sequence access. Limit revocations
-- to SmartNews objects, including the analytics tables protected in V011.
DO $$
DECLARE
    grantees text;
BEGIN
    SELECT 'PUBLIC' || coalesce(string_agg(', ' || quote_ident(rolname), ''), '')
    INTO grantees
    FROM pg_roles WHERE rolname IN ('anon', 'authenticated');

    EXECUTE 'REVOKE ALL PRIVILEGES ON TABLE
        public.users, public.user_contribution, public.contributions,
        public.recommendations, public.contribution_embeddings,
        public.recommendation_runs, public.recommendation_events,
        public.ai_model_pricing, public.ai_usage, public.rss_fetch_runs,
        public.flyway_schema_history FROM ' || grantees;

    EXECUTE 'REVOKE ALL PRIVILEGES ON SEQUENCE public.contributions_id_seq FROM ' || grantees;
END $$;
