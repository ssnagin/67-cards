package com.cards;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import javax.sql.DataSource;
import org.springframework.boot.flyway.autoconfigure.FlywayConfigurationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class FlywayHistoryConfiguration {
    @Bean
    FlywayConfigurationCustomizer legacyMigrationLocation(DataSource dataSource) {
        return configuration -> {
            // Existing installations used the original V1; new databases use the squashed baseline.
            try (Connection connection = dataSource.getConnection();
                 Statement statement = connection.createStatement();
                 ResultSet table = statement.executeQuery("SELECT to_regclass('flyway_schema_history') IS NOT NULL")) {
                table.next();
                if (!table.getBoolean(1)) return;
                try (Statement historyStatement = connection.createStatement();
                     ResultSet history = historyStatement.executeQuery(
                         "SELECT script FROM flyway_schema_history WHERE version = '1' AND success ORDER BY installed_rank LIMIT 1")) {
                    if (history.next() && "V1__create_users.sql".equals(history.getString(1))) {
                        configuration.locations("classpath:db/legacy-migration");
                    }
                }
            } catch (SQLException ex) {
                throw new IllegalStateException("Cannot inspect Flyway migration history", ex);
            }
        };
    }
}
