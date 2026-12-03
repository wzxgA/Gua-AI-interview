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
class ResumeManualContactMapperTest {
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
                            + " candidate_id bigint, parsed_json jsonb, updated_at timestamptz)");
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
    void manualSaveUpdatesJsonAndContactsTogether() throws Exception {
        execute(
                "INSERT INTO resume(id,candidate_name,phone,email)"
                        + " VALUES(1,'Old','111','old@example.test')");
        String json =
                "{\"candidateName\":\" New name \",\"phone\":\" 222 \",\"email\":\""
                        + " new@example.test \",\"education\":[]}";
        assertEquals(1, mapper.updateParsedJson(1L, json));
        assertEquals("New name", value("candidate_name"));
        assertEquals("222", value("phone"));
        assertEquals("new@example.test", value("email"));
        assertEquals(" New name ", value("parsed_json->>'candidateName'"));
    }

    @Test
    void clearingContactsKeepsRequiredNameNonNull() throws Exception {
        execute(
                "INSERT INTO resume(id,candidate_name,phone,email)"
                        + " VALUES(1,'Old','111','old@example.test')");
        mapper.updateParsedJson(1L, "{\"candidateName\":null,\"phone\":\" \",\"email\":null}");
        assertEquals("", value("candidate_name"));
        assertNull(value("phone"));
        assertNull(value("email"));
        assertEquals(0, mapper.updateParsedJson(2L, "{}"));
    }

    @Test
    void oversizedContactRollsBackTheSingleUpdate() throws Exception {
        execute("INSERT INTO resume(id,candidate_name) VALUES(1,'Old')");
        connection.setAutoCommit(false);
        var savepoint = connection.setSavepoint();
        assertThrows(
                Exception.class,
                () ->
                        mapper.updateParsedJson(
                                1L, "{\"candidateName\":\"" + "N".repeat(101) + "\"}"));
        connection.rollback(savepoint);
        assertEquals("Old", value("candidate_name"));
        assertNull(value("parsed_json"));
    }
}
