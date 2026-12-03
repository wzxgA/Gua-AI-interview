package com.aims.infra.persistence.mapper;

import static org.junit.jupiter.api.Assertions.*;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import java.sql.Connection;
import java.sql.DriverManager;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** Optional PostgreSQL checks. Only connection-local temporary tables are written. */
@EnabledIfEnvironmentVariable(named = "RESUME_TEST_JDBC_URL", matches = ".+")
class ResumeContactMapperTest {
    private Connection connection;
    private SqlSession session;
    private ResumeMapper mapper;

    @BeforeEach
    void setup() throws Exception {
        String url = System.getenv("RESUME_TEST_JDBC_URL");
        String user = System.getenv("RESUME_TEST_DB_USER");
        String password = System.getenv("RESUME_TEST_DB_PASSWORD");
        connection = DriverManager.getConnection(url, user, password);
        try (var sql = connection.createStatement()) {
            sql.execute(
                    "CREATE TEMP TABLE resume (id bigint PRIMARY KEY, candidate_name varchar(100)"
                            + " NOT NULL DEFAULT '', phone varchar(20), email varchar(100),"
                            + " candidate_id bigint, updated_at timestamptz)");
        }
        var config = new MybatisConfiguration();
        config.setEnvironment(
                new Environment(
                        "contact-test",
                        new JdbcTransactionFactory(),
                        new DriverManagerDataSource(url, user, password)));
        config.addMapper(ResumeMapper.class);
        session = new SqlSessionFactoryBuilder().build(config).openSession(connection);
        mapper = session.getMapper(ResumeMapper.class);
    }

    @AfterEach
    void close() throws Exception {
        if (session != null) session.close();
        if (connection != null && !connection.isClosed()) connection.close();
    }

    private void execute(String sql) throws Exception {
        try (var statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private String value(String column) throws Exception {
        try (var statement = connection.createStatement();
                var rows =
                        statement.executeQuery("SELECT " + column + " FROM resume WHERE id = 1")) {
            assertTrue(rows.next());
            return rows.getString(1);
        }
    }

    @Test
    void fillsEmptyAndWhitespaceFieldsAndCanBindCandidate() throws Exception {
        execute("INSERT INTO resume(id, candidate_name, phone, email) VALUES(1, '  ', '', NULL)");
        assertEquals(
                1, mapper.fillMissingContact(1L, "Parsed name", "12345", "parsed@example.test"));
        assertEquals("Parsed name", value("candidate_name"));
        assertEquals("12345", value("phone"));
        assertEquals("parsed@example.test", value("email"));
        assertEquals(1, mapper.bindCandidateIfMissing(1L, 9L));
        assertEquals("9", value("candidate_id"));
    }

    @Test
    void manualValuesAndExistingBindingWinEvenWhenUpdatedBeforeAutofill() throws Exception {
        execute("INSERT INTO resume(id) VALUES(1)");
        // A manual save while the model is parsing must win over model output.
        execute(
                "UPDATE resume SET candidate_name=' Manual name ', phone='98765',"
                        + " email='manual@example.test', candidate_id=7 WHERE id=1");
        mapper.fillMissingContact(1L, "Parsed name", "12345", "parsed@example.test");
        assertEquals(" Manual name ", value("candidate_name"));
        assertEquals("98765", value("phone"));
        assertEquals("manual@example.test", value("email"));
        assertEquals(0, mapper.bindCandidateIfMissing(1L, 9L));
        assertEquals("7", value("candidate_id"));
    }

    @Test
    void onlyMissingFieldsAreFilledAndRepeatedCallsPreserveValues() throws Exception {
        execute(
                "INSERT INTO resume(id, candidate_name, email) VALUES(1, 'Manual name',"
                        + " 'manual@example.test')");
        mapper.fillMissingContact(1L, "Parsed name", "12345", "parsed@example.test");
        mapper.fillMissingContact(1L, "Other name", "54321", "other@example.test");
        assertEquals("Manual name", value("candidate_name"));
        assertEquals("12345", value("phone"));
        assertEquals("manual@example.test", value("email"));
    }

    @Test
    void absentModelContactKeepsRequiredNameNonNullAndDoesNotTouchOtherRows() throws Exception {
        execute("INSERT INTO resume(id) VALUES(1)");
        mapper.fillMissingContact(1L, null, null, null);
        assertEquals("", value("candidate_name"));
        assertNull(value("phone"));
        assertNull(value("email"));
        assertEquals(0, mapper.fillMissingContact(2L, "Other", "12345", "other@example.test"));
    }
}
