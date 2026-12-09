package muntreasury.logic;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import muntreasury.data.DatabaseManager;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Runs every LedgerTest test again on a real PostgreSQL server (started just for the tests),
 * to make sure the SQL works on the online database too.
 */
class PostgresLedgerTest extends LedgerTest {
    private static EmbeddedPostgres postgres;
    private static int counter;
    private String databaseName;

    @BeforeAll
    static void startPostgres() throws Exception {
        postgres = EmbeddedPostgres.start();
    }

    @AfterAll
    static void stopPostgres() throws Exception {
        postgres.close();
    }

    @Override
    protected DatabaseManager openDatabase() {
        if (databaseName == null) {
            // A fresh, empty database for each test
            databaseName = "test_" + (++counter);
            try (Connection c = postgres.getPostgresDatabase().getConnection(); Statement st = c.createStatement()) {
                st.execute("CREATE DATABASE " + databaseName);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
        return DatabaseManager.postgres(postgres.getJdbcUrl("postgres", databaseName));
    }

    @Test
    void connectsWithTheKindOfAddressHostingSitesGive() throws Exception {
        // Neon gives addresses like postgresql://user:password@host/dbname?sslmode=require&channel_binding=require
        String url = "postgresql://postgres:unused%40pw@localhost:" + postgres.getPort()
                + "/postgres?sslmode=disable&channel_binding=require";
        try (DatabaseManager db = DatabaseManager.postgres(url)) {
            Ledger ledger = new Ledger(db);
            assertEquals(0, ledger.getClubTotal());
        }
    }

    @AfterEach
    void forgetDatabase() {
        databaseName = null;
    }
}
