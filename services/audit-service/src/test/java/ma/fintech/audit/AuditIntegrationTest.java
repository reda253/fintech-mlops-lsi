package ma.fintech.audit;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import org.testcontainers.utility.MountableFile;

/**
 * One Spring context for every integration test of this service (cached between classes), against a
 * PostgreSQL bootstrapped by the <b>production</b> script {@code deploy/sql/00_schemas_users.sql} (D66):
 * {@code audit_migrator} owns the schema and runs Flyway, the application runs as {@code audit_user}
 * (INSERT + SELECT only). Never {@code @ServiceConnection} here: it would connect as the superuser and
 * hide exactly what these tests must prove.
 * <p>
 * Skipped without Docker, and when the bootstrap script is not reachable (Docker image build, whose
 * context is {@code services/} only).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
@EnabledIf("ma.fintech.audit.AuditIntegrationTest#bootstrapScriptPresent")
public abstract class AuditIntegrationTest {

    /** Maven runs tests from the module directory. */
    static final Path BOOTSTRAP_SQL = Path.of("../../deploy/sql/00_schemas_users.sql");

    protected static final String AUDIT_USER = "audit_user";
    protected static final String AUDIT_PASSWORD = "audit-test-pwd";
    protected static final String MIGRATOR_USER = "audit_migrator";
    private static final String MIGRATOR_PASSWORD = "migrator-test-pwd";

    /** Runs the bootstrap exactly as its header documents: psql, passwords as variables. */
    private static final String INIT_SCRIPT = """
            #!/bin/sh
            set -e
            psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" \\
              -v auth_pwd=x -v customer_pwd=x -v transaction_pwd=x -v risk_pwd=x -v notification_pwd=x \\
              -v mlflow_pwd=x -v audit_pwd=%s -v audit_migrator_pwd=%s \\
              -f /bootstrap/00_schemas_users.sql
            """.formatted(AUDIT_PASSWORD, MIGRATOR_PASSWORD);

    protected static PostgreSQLContainer postgres;
    private static RabbitMQContainer rabbit;

    @MockitoBean
    protected JwtDecoder jwtDecoder;

    static boolean bootstrapScriptPresent() {
        return Files.isRegularFile(BOOTSTRAP_SQL);
    }

    /** Started once for the whole run and left to Ryuk, so the cached context keeps valid ports. */
    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        startContainers();
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", () -> AUDIT_USER);
        registry.add("spring.datasource.password", () -> AUDIT_PASSWORD);
        registry.add("spring.flyway.user", () -> MIGRATOR_USER);
        registry.add("spring.flyway.password", () -> MIGRATOR_PASSWORD);
        registry.add("spring.rabbitmq.host", rabbit::getHost);
        registry.add("spring.rabbitmq.port", rabbit::getAmqpPort);
        registry.add("spring.rabbitmq.username", rabbit::getAdminUsername);
        registry.add("spring.rabbitmq.password", rabbit::getAdminPassword);
    }

    private static synchronized void startContainers() {
        if (postgres == null) {
            postgres = new PostgreSQLContainer("postgres:16-alpine")
                    .withCopyFileToContainer(MountableFile.forHostPath(BOOTSTRAP_SQL), "/bootstrap/00_schemas_users.sql")
                    .withCopyToContainer(Transferable.of(INIT_SCRIPT, 0755), "/docker-entrypoint-initdb.d/00-bootstrap.sh");
            rabbit = new RabbitMQContainer("rabbitmq:4-management-alpine");
            postgres.start();
            rabbit.start();
        }
    }

    /**
     * Empties the log between tests. Only the container superuser can: the application user cannot
     * DELETE or TRUNCATE (that is the point of this service).
     */
    protected static void truncateAsSuperuser() throws SQLException {
        try (Connection connection = DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
             Statement statement = connection.createStatement()) {
            statement.execute("TRUNCATE audit.audit_events");
        }
    }

    protected static Jwt jwt(String role) {
        return Jwt.withTokenValue(role).header("alg", "RS256").subject("user-" + role)
                .claim("preferred_username", role.toLowerCase()).claim("roles", List.of(role))
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(900)).build();
    }
}
