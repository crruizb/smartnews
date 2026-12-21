package com.github.cristianrb.smartnews;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers(disabledWithoutDocker = true)
class DatabaseAccessTests {
    @Container
    static final PostgreSQLContainer<?> db = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg18").asCompatibleSubstituteFor("postgres"));

    @Test
    void upgradeRemovesApiGrantsAndKeepsOwnerAccess() {
        var admin = new JdbcTemplate(new DriverManagerDataSource(db.getJdbcUrl(), db.getUsername(), db.getPassword()));
        admin.execute("CREATE EXTENSION vector");
        admin.execute("CREATE EXTENSION pg_trgm");
        admin.execute("CREATE ROLE anon LOGIN PASSWORD 'test'");
        admin.execute("CREATE ROLE authenticated");
        admin.execute("CREATE ROLE app_owner LOGIN PASSWORD 'test'");
        admin.execute("ALTER ROLE app_owner SET lock_timeout = '5s'");
        admin.execute("GRANT CREATE ON SCHEMA public TO app_owner");

        var owner = new DriverManagerDataSource(db.getJdbcUrl(), "app_owner", "test");
        var jdbc = new JdbcTemplate(owner);
        Flyway.configure().dataSource(owner).target("11").load().migrate();
        jdbc.execute("INSERT INTO users (id) VALUES ('private')");
        jdbc.execute("GRANT ALL ON ALL TABLES IN SCHEMA public TO anon, authenticated");
        jdbc.execute("GRANT SELECT ON users TO PUBLIC");
        jdbc.execute("GRANT ALL ON ALL SEQUENCES IN SCHEMA public TO anon, authenticated");

        var flyway = Flyway.configure().dataSource(owner).load();
        flyway.migrate();
        flyway.validate();
        assertThat(jdbc.queryForObject("SELECT id FROM users", String.class)).isEqualTo("private");
        jdbc.execute("INSERT INTO contributions (title, country) VALUES ('Owner can still publish', 'ES')");

        assertThat(jdbc.queryForList("""
                SELECT tablename FROM pg_tables WHERE schemaname = 'public' AND NOT rowsecurity
                """, String.class)).isEmpty();
        for (String role : new String[]{"anon", "authenticated"}) {
            assertThat(jdbc.queryForList("""
                    SELECT relname FROM pg_class WHERE relnamespace = 'public'::regnamespace
                    AND relkind IN ('r', 'p') AND has_table_privilege(?, oid,
                        'SELECT,INSERT,UPDATE,DELETE,TRUNCATE,REFERENCES,TRIGGER')
                    """, String.class, role)).isEmpty();
            assertThat(jdbc.queryForObject("""
                    SELECT has_sequence_privilege(?, 'public.contributions_id_seq', 'SELECT,UPDATE,USAGE')
                    """, Boolean.class, role)).isFalse();
        }

        // Even if table grants return, RLS must still isolate the data.
        jdbc.execute("GRANT SELECT, INSERT ON users TO anon");
        var anonymous = new JdbcTemplate(new DriverManagerDataSource(db.getJdbcUrl(), "anon", "test"));
        assertThat(anonymous.queryForList("SELECT * FROM users")).isEmpty();
        assertThatThrownBy(() -> anonymous.execute("INSERT INTO users (id) VALUES ('blocked')"))
                .rootCause().hasMessageContaining("row-level security");
    }
}
