package io.github.ffvasconcelos.jwallet.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;

@TestConfiguration(proxyBeanMethods = false)
public class PostgresTestConfiguration {

    // Spring owns the lifecycle, including contexts cached across test classes.
    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres() {
        return new PostgreSQLContainer("postgres:17.11")
                .withDatabaseName("jwallet_test")
                .withUsername("jwallet_test")
                .withPassword("test-only-password");
    }
}
