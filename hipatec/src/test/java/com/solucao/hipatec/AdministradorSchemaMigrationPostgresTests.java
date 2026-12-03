package com.solucao.hipatec;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/**
 * Contract test for the additive administrator migration. It accepts only an
 * explicitly supplied disposable PostgreSQL endpoint and isolates every case
 * in an owned schema.
 */
@EnabledIfEnvironmentVariable(named = "HIPATEC_ADMIN_MIGRATION_TEST_JDBC",
        matches = "jdbc:postgresql://127\\.0\\.0\\.1:[0-9]{1,5}/hipatec_admin_migration_test")
class AdministradorSchemaMigrationPostgresTests {
    private static final Path MIGRATION = Path.of("../database/migrations/20261203_administrador_schema.sql");
    private final String schema = "admin_migration_" + UUID.randomUUID().toString().replace("-", "");
    private boolean created;

    private String jdbc() { return System.getenv("HIPATEC_ADMIN_MIGRATION_TEST_JDBC"); }

    @BeforeEach
    void setup() throws Exception {
        try (var c = DriverManager.getConnection(jdbc(), "postgres", ""); var s = c.createStatement()) {
            try (var r = s.executeQuery("select current_database(), current_setting('server_version')")) {
                assertTrue(r.next());
                assertEquals("hipatec_admin_migration_test", r.getString(1));
                assertTrue(r.getString(2).startsWith("18."));
            }
            s.execute("create schema " + schema);
            created = true;
        }
    }

    @AfterEach
    void teardown() throws Exception {
        if (created) try (var c = DriverManager.getConnection(jdbc(), "postgres", ""); var s = c.createStatement()) {
            s.execute("drop schema " + schema + " cascade");
        }
    }

    private Connection connect() throws SQLException {
        return DriverManager.getConnection(jdbc() + "?currentSchema=" + schema, "postgres", "");
    }

    private void migrate(Statement statement) throws Exception {
        // Isolated clean-install tests provide the sole precondition this additive
        // reconciliation needs: the observed production baseline's denuncia table.
        statement.execute("create table if not exists estudante(id integer primary key, email varchar(254))");
        statement.execute("create table if not exists mentora(id integer primary key, email varchar(254))");
        statement.execute("create table if not exists perfil(id integer primary key, usuario varchar(100), id_estudante integer, id_mentora integer)");
        statement.execute("create table if not exists denuncia(id bigint primary key, evidencia varchar(5000))");
        statement.execute("create table if not exists recuperacao_senha(id varchar(40) primary key, perfil varchar(10) not null, conta_id integer not null, token_hash varchar(64) not null, criado_em timestamp not null, expira_em timestamp not null, versao bigint)");
        statement.execute(Files.readString(MIGRATION));
    }

    private void installObservedProductionCatalogue(Statement statement) throws Exception {
        for (String name : new String[]{"01-sequences.sql", "02-tables.sql", "03-constraints.sql", "04-indexes.sql"}) {
            String ddl = Files.readString(Path.of("src/test/resources/neon-catalogue-20261202", name), StandardCharsets.UTF_8)
                    .replace("public.", schema + ".");
            statement.execute(ddl);
        }
    }

    private int active(Statement statement) throws SQLException {
        try (var r = statement.executeQuery("select count(*) from administrador where ativo")) {
            assertTrue(r.next());
            return r.getInt(1);
        }
    }


    private int insertActive(Statement statement, String email) throws SQLException {
        try (var r = statement.executeQuery("insert into administrador(email, senha) values ('" + email
                + "', '$2a$10$abcdefghijklmnopqrstuu012345678901234567890123456789012345') returning id")) {
            assertTrue(r.next());
            return r.getInt(1);
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource(delimiter = '|', value = {
        "uq_administrador_email_normalizado | create unique index uq_administrador_email_normalizado on administrador(email)",
        "uq_administrador_email_normalizado | create index uq_administrador_email_normalizado on administrador(lower(email))",
        "uq_administrador_email_normalizado | create unique index uq_administrador_email_normalizado on administrador(lower(email)) where ativo",
        "uq_perfil_email_identidade | create unique index uq_perfil_email_identidade on administrador(email)",
        "uq_perfil_email_identidade | create index uq_perfil_email_identidade on perfil(email_identidade)",
        "uq_perfil_usuario_identidade | create unique index uq_perfil_usuario_identidade on perfil(email_identidade)",
        "ix_decisao_mentora_mentora_id | create index ix_decisao_mentora_mentora_id on decisao_mentora(id, mentora_id)",
        "ix_decisao_mentora_mentora_id | create index ix_decisao_mentora_mentora_id on decisao_mentora(mentora_id, id) include (acao)",
        "ix_denuncia_remocao_moderacao_id | create index ix_denuncia_remocao_moderacao_id on denuncia(id)",
        "ix_denuncia_remocao_moderacao_id | create index ix_denuncia_remocao_moderacao_id on denuncia(remocao_moderacao_id) where remocao_moderacao_id is not null"
    })
    void malformedSameNameIndexAborts(String name, String replacement) throws Exception {
        try (var c = connect(); var s = c.createStatement()) {
            migrate(s);
            s.execute("drop index " + name);
            s.execute(replacement);
            var failure = assertThrows(SQLException.class, () -> migrate(s));
            assertEquals("P0001", failure.getSQLState());
            assertTrue(failure.getMessage().contains("Cutover A index contract drift detected"));
            s.execute("rollback");
            assertEquals(0, active(s));
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"indisvalid", "indisready"})
    void unusableSameNameIndexAborts(String flag) throws Exception {
        try (var c = connect(); var s = c.createStatement()) {
            migrate(s);
            // Only the disposable test catalogue is altered to model interrupted index builds.
            s.execute("update pg_index set " + flag + "=false where indexrelid='uq_perfil_usuario_identidade'::regclass");
            var failure = assertThrows(SQLException.class, () -> migrate(s));
            assertEquals("P0001", failure.getSQLState());
            assertTrue(failure.getMessage().contains("Cutover A index contract drift detected"));
            s.execute("rollback");
        }
    }

    @Test
    void cleanInstallCreatesExactAdministratorContractAndCanRerun() throws Exception {
        try (var c = connect(); var s = c.createStatement()) {
            migrate(s);
            migrate(s);
            try (var r = s.executeQuery("select column_name, data_type, character_maximum_length, is_nullable "
                    + "from information_schema.columns where table_schema=current_schema() and table_name='administrador' order by ordinal_position")) {
                assertTrue(r.next()); assertEquals("id", r.getString(1)); assertEquals("integer", r.getString(2)); assertEquals("NO", r.getString(4));
                assertTrue(r.next()); assertEquals("email", r.getString(1)); assertEquals("character varying", r.getString(2)); assertEquals(254, r.getInt(3)); assertEquals("NO", r.getString(4));
                assertTrue(r.next()); assertEquals("senha", r.getString(1)); assertEquals("character varying", r.getString(2)); assertEquals(100, r.getInt(3)); assertEquals("NO", r.getString(4));
                assertTrue(r.next()); assertEquals("ativo", r.getString(1)); assertEquals("boolean", r.getString(2)); assertEquals("NO", r.getString(4));
                assertTrue(r.next()); assertEquals("criado_em", r.getString(1)); assertEquals("timestamp with time zone", r.getString(2)); assertEquals("NO", r.getString(4));
                assertFalse(r.next());
            }
            int first = insertActive(s, "admin@example.test");
            assertEquals(1, first);
            assertThrows(SQLException.class, () -> s.execute("insert into administrador(email, senha) values ('ADMIN@example.test', 'hash')"));
            assertEquals(1, active(s));
        }
    }

    @Test
    void observedProductionUpgradeCreatesAdminDecisionAndModerationWithoutNewForeignKeysOrDataLoss() throws Exception {
        try (var c = connect(); var s = c.createStatement()) {
            installObservedProductionCatalogue(s);
            assertEquals(13, count(s, "select count(*) from information_schema.tables where table_schema=current_schema() and table_type='BASE TABLE'"));
            int foreignKeysBefore = count(s, "select count(*) from information_schema.table_constraints where table_schema=current_schema() and constraint_type='FOREIGN KEY'");
            for (int id = 1; id <= 8; id++) {
                s.execute("insert into estudante(id,nome,email,senha,data_nascimento) overriding system value values(" + id + ",'Estudante " + id + "','estudante" + id + "@example.test','{bcrypt}fixture','2000-01-01')");
                s.execute("insert into perfil(id,usuario,id_estudante) overriding system value values(" + id + ",'estudante" + id + "'," + id + ")");
            }
            s.execute("insert into mentora(id,nome,email,senha,data_nascimento,aprovada) overriding system value values(9,'Mentora','mentora-a@example.test','{bcrypt}fixture','2000-01-01',true)");
            s.execute("insert into perfil(id,usuario,id_mentora) overriding system value values(9,'mentora-a',9)");
            s.execute("insert into mentora(id,nome,email,senha,data_nascimento,aprovada) overriding system value values(10,'Mentora','mentora-b@example.test','{bcrypt}fixture','2000-01-01',true)");
            s.execute("insert into perfil(id,usuario,id_mentora) overriding system value values(10,'mentora-b',10)");
            migrate(s);
            migrate(s);
            assertEquals(16, count(s, "select count(*) from information_schema.tables where table_schema=current_schema() and table_type='BASE TABLE'"));
            assertEquals(foreignKeysBefore, count(s, "select count(*) from information_schema.table_constraints where table_schema=current_schema() and constraint_type='FOREIGN KEY'"));
            assertEquals(3, count(s, "select count(*) from information_schema.tables where table_schema=current_schema() and table_name in ('administrador','decisao_mentora','moderacao')"));
            assertEquals(1, count(s, "select count(*) from mentora where id=9 and email='mentora-a@example.test'"));
            assertEquals(0, count(s, "select count(*) from decisao_mentora"));
            assertEquals(0, count(s, "select count(*) from moderacao"));
        }
    }

    @Test
    void allowsOneOfManyDeleteAndDeactivateButRejectsLastActiveAdmin() throws Exception {
        try (var c = connect(); var s = c.createStatement()) {
            migrate(s);
            int first = insertActive(s, "first@example.test");
            int second = insertActive(s, "second@example.test");
            s.execute("delete from administrador where id=" + second);
            assertEquals(1, active(s));
            var delete = assertThrows(SQLException.class, () -> s.execute("delete from administrador where id=" + first));
            assertEquals("P0001", delete.getSQLState());
            s.execute("insert into administrador(email, senha) values ('second@example.test', 'hash')");
            s.execute("update administrador set ativo=false where id=" + first);
            assertEquals(1, active(s));
            var deactivate = assertThrows(SQLException.class, () -> s.execute("update administrador set ativo=false where ativo"));
            assertEquals("P0001", deactivate.getSQLState());
            assertEquals(1, active(s));
        }
    }

    @Test
    void repeatableReadRejectsRemovalBeforeItCanUseASnapshotStaleFromAnotherTransaction() throws Exception {
        try (var c = connect(); var s = c.createStatement()) {
            migrate(s);
            int first = insertActive(s, "first@example.test");
            insertActive(s, "second@example.test");
            c.setAutoCommit(false);
            s.execute("set transaction isolation level repeatable read");
            var failure = assertThrows(SQLException.class, () -> s.execute("delete from administrador where id=" + first));
            assertEquals("40001", failure.getSQLState());
            c.rollback();
            assertEquals(2, active(s));
        }
    }

    @Test
    void concurrentDeleteAndDeactivateCannotLeaveZeroActiveAdmins() throws Exception {
        assertConcurrentMutation("delete from administrador where id=?", "delete from administrador where id=?");
        assertConcurrentMutation("update administrador set ativo=false where id=?", "update administrador set ativo=false where id=?");
    }

    private void assertConcurrentMutation(String leftSql, String rightSql) throws Exception {
        try (var c = connect(); var s = c.createStatement()) {
            s.execute("drop table if exists administrador cascade");
            migrate(s);
            int first = insertActive(s, "first-" + UUID.randomUUID() + "@example.test");
            int second = insertActive(s, "second-" + UUID.randomUUID() + "@example.test");
            var start = new CountDownLatch(1);
            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                Future<Boolean> left = pool.submit(mutateAfter(start, leftSql, first));
                Future<Boolean> right = pool.submit(mutateAfter(start, rightSql, second));
                start.countDown();
                assertNotEquals(left.get(), right.get(), "exactly one competing last-admin mutation must be rejected");
            } finally {
                pool.shutdownNow();
            }
            assertEquals(1, active(s));
        }
    }

    private Callable<Boolean> mutateAfter(CountDownLatch start, String sql, int id) {
        return () -> {
            assertTrue(start.await(10, java.util.concurrent.TimeUnit.SECONDS));
            try (var c = connect(); var statement = c.prepareStatement(sql.replace("?", Integer.toString(id)))) {
                c.setAutoCommit(false);
                statement.executeUpdate();
                c.commit();
                return true;
            } catch (SQLException expectedInvariant) {
                assertTrue(java.util.Set.of("P0001", "40001").contains(expectedInvariant.getSQLState()), expectedInvariant::getMessage);
                return false;
            }
        };
    }

    private int count(Statement statement, String sql) throws SQLException {
        try (var r = statement.executeQuery(sql)) { assertTrue(r.next()); return r.getInt(1); }
    }
}
