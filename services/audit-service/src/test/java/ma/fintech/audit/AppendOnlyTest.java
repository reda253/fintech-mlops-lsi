package ma.fintech.audit;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The audit log is append-only, enforced by PostgreSQL and not by the code (§3.4, D35): through the
 * application's own connection pool, {@code audit_user} can INSERT and SELECT, and every statement that
 * would change or erase a trace is refused with SQLState 42501 (insufficient_privilege).
 */
class AppendOnlyTest extends AuditIntegrationTest {

    /** PostgreSQL "insufficient_privilege": "permission denied for table …" / "must be owner of table …". */
    private static final String INSUFFICIENT_PRIVILEGE = "42501";

    @Autowired
    DataSource dataSource;

    private UUID eventId;

    @BeforeEach
    void insertOneTrace() throws SQLException {
        truncateAsSuperuser();
        eventId = UUID.randomUUID();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement insert = connection.prepareStatement("""
                     INSERT INTO audit_events (event_id, type, producer, actor, payload, occurred_at)
                     VALUES (?, 'transaction.decided.blocked', 'transaction-service', 'system',
                             '{"amount": 842.17}'::jsonb, now())""")) {
            insert.setObject(1, eventId);
            assertThat(insert.executeUpdate()).as("audit_user can INSERT").isEqualTo(1);
        }
    }

    @Test
    void theApplicationConnectsAsTheAppendOnlyUser() throws SQLException {
        assertThat(query("SELECT current_user")).isEqualTo(AUDIT_USER);
    }

    @Test
    void auditUserCanReadTheTrace() throws SQLException {
        assertThat(query("SELECT actor FROM audit_events WHERE event_id = '" + eventId + "'")).isEqualTo("system");
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "UPDATE audit_events SET actor = 'attacker'",
            "DELETE FROM audit_events",
            "TRUNCATE audit_events",
            "DROP TABLE audit_events",
            "ALTER TABLE audit_events DROP COLUMN actor",
            "ALTER TABLE audit_events DISABLE TRIGGER ALL",
            "CREATE TABLE audit_shadow (id int)"})
    void auditUserCannotChangeOrEraseATrace(String sql) throws SQLException {
        assertThatThrownBy(() -> execute(sql))
                .isInstanceOf(SQLException.class)
                .extracting(e -> ((SQLException) e).getSQLState())
                .isEqualTo(INSUFFICIENT_PRIVILEGE);

        assertThat(query("SELECT count(*) || ':' || min(actor) FROM audit_events"))
                .as("the trace is untouched").isEqualTo("1:system");
    }

    @Test
    void schemaAndTableBelongToTheMigratorThatRanFlyway() throws SQLException {
        assertThat(query("SELECT pg_get_userbyid(nspowner) FROM pg_namespace WHERE nspname = 'audit'"))
                .isEqualTo(MIGRATOR_USER);
        assertThat(query("SELECT tableowner FROM pg_tables WHERE schemaname = 'audit' AND tablename = 'audit_events'"))
                .isEqualTo(MIGRATOR_USER);
        assertThat(query("SELECT string_agg(DISTINCT installed_by, ',') FROM flyway_schema_history"))
                .isEqualTo(MIGRATOR_USER);
        assertThat(query("""
                SELECT has_table_privilege('audit_user', 'audit.audit_events', 'UPDATE')
                    OR has_table_privilege('audit_user', 'audit.audit_events', 'DELETE')
                    OR has_table_privilege('audit_user', 'audit.audit_events', 'TRUNCATE')"""))
                .isEqualTo("f");
    }

    private void execute(String sql) throws SQLException {
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private String query(String sql) throws SQLException {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }
}
