package com.accsaber.backend.schema;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import jakarta.persistence.EntityManager;

import com.accsaber.backend.PostgresQueryTest;

class SchemaMigrationTest extends PostgresQueryTest {

    @Autowired
    private EntityManager entityManager;

    @Test
    @DisplayName("every migration on disk applies cleanly")
    void everyMigrationApplies() throws Exception {
        Resource[] files = new PathMatchingResourcePatternResolver()
                .getResources("classpath*:db/migration/V*.sql");

        Number applied = (Number) entityManager
                .createNativeQuery("SELECT COUNT(*) FROM flyway_schema_history WHERE type = 'SQL'")
                .getSingleResult();

        assertThat(files).isNotEmpty();
        assertThat(applied.intValue()).isEqualTo(files.length);
    }
}
