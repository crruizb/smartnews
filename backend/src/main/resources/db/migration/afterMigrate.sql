-- During a versioned migration Flyway holds a read lock on its history
-- table from another connection. Only acquire the DDL lock after migration.
DO $$
BEGIN
    IF EXISTS (SELECT FROM pg_tables WHERE schemaname = 'public'
               AND tablename = 'flyway_schema_history' AND NOT rowsecurity) THEN
        ALTER TABLE public.flyway_schema_history ENABLE ROW LEVEL SECURITY;
    END IF;
END $$;
