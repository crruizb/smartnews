-- Flyway and the backend share the table owner. Do not expose telemetry via
-- PostgREST roles with inherited grants on tables in the public schema.
ALTER TABLE public.recommendation_runs ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.recommendation_events ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.ai_model_pricing ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.ai_usage ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.rss_fetch_runs ENABLE ROW LEVEL SECURITY;
