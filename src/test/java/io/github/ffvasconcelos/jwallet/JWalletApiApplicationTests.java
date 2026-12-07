package io.github.ffvasconcelos.jwallet;

import io.github.ffvasconcelos.jwallet.support.PostgresIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

@PostgresIntegrationTest
class JWalletApiApplicationTests {

    @Autowired private DataSource dataSource;
    @Autowired private PostgreSQLContainer postgres;
    @Autowired private JdbcTemplate jdbc;

    @Test
    void contextLoadsWithMigratedTestcontainerDatabase() throws Exception {
        try (var connection = dataSource.getConnection()) {
            assertEquals(postgres.getJdbcUrl(), connection.getMetaData().getURL());
            assertEquals("jwallet_test", connection.getCatalog());
        }
        assertEquals(8, jdbc.queryForObject(
                "SELECT count(*) FROM databasechangelog", Integer.class));
    }
}
