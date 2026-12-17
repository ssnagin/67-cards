package com.cards;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

class FlywayHistoryConfigurationTest {
    @Test
    void selectsLocationFromMigrationHistory() throws Exception {
        assertEquals("db/legacy-migration", selectedLocation(true, "V1__create_users.sql"));
        assertEquals("db/migration", selectedLocation(true, "V1__baseline.sql"));
        assertEquals("db/migration", selectedLocation(false, null));
    }

    private String selectedLocation(boolean hasHistory, String script) throws Exception {
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        Statement exists = mock(Statement.class);
        Statement query = mock(Statement.class);
        ResultSet table = mock(ResultSet.class);
        ResultSet history = mock(ResultSet.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.createStatement()).thenReturn(exists, query);
        when(exists.executeQuery("SELECT to_regclass('flyway_schema_history') IS NOT NULL")).thenReturn(table);
        when(table.getBoolean(1)).thenReturn(hasHistory);
        if (hasHistory) {
            when(query.executeQuery("SELECT script FROM flyway_schema_history WHERE version = '1' AND success ORDER BY installed_rank LIMIT 1"))
                .thenReturn(history);
            when(history.next()).thenReturn(true);
            when(history.getString(1)).thenReturn(script);
        }
        var config = Flyway.configure();
        new FlywayHistoryConfiguration().legacyMigrationLocation(dataSource).customize(config);
        return config.getLocations()[0].getPath();
    }
}
