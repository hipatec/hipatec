package com.solucao.hipatec;

import static org.junit.jupiter.api.Assertions.*;
import java.sql.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Somente o PostgreSQL descartável explicitamente fornecido; nunca usa application.properties. */
@EnabledIfEnvironmentVariable(named = "HIPATEC_TEST_POSTGRES_HOST", matches = ".+")
@org.springframework.test.annotation.DirtiesContext(classMode = org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@org.springframework.test.context.TestExecutionListeners(listeners = {CredenciaisPostgresTests.SchemaCleanup.class, CredenciaisPostgresTests.SchemaAudit.class},
        mergeMode = org.springframework.test.context.TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS)
class CredenciaisPostgresTests extends RecuperacaoSenhaTests {
    private static String required(String suffix) {
        String value = System.getenv("HIPATEC_TEST_POSTGRES_" + suffix);
        if (value == null || value.isBlank()) throw new IllegalStateException("Falta variável PostgreSQL: " + suffix);
        return value;
    }

    private static String validatedUrl(String host, String port, String database, String jdbc) {
        if (!"127.0.0.1".equals(host)) throw new IllegalStateException("PostgreSQL deve usar o literal 127.0.0.1");
        if (!database.matches("hipatec_(?:attempt[0-9]+|test_[0-9]+)"))
            throw new IllegalStateException("Banco deve seguir hipatec_attemptN ou hipatec_test_N");
        if (!port.matches("[0-9]{1,5}") || Integer.parseInt(port) < 1 || Integer.parseInt(port) > 65535)
            throw new IllegalStateException("Porta PostgreSQL inválida");
        String expected = "jdbc:postgresql://" + host + ":" + port + "/" + database;
        if (!expected.equals(jdbc)) throw new IllegalStateException("JDBC URL diverge das variáveis isoladas");
        return expected;
    }

    private static void validateServer(String database, String version) {
        if (!required("DATABASE").equals(database) || !version.matches("18\\.3(?:\\s.*)?"))
            throw new IllegalStateException("Banco/versão PostgreSQL incorretos");
    }

    private static String url() {
        return validatedUrl(required("HOST"), required("PORT"), required("DATABASE"), required("JDBC_URL"));
    }

    private static Connection connection() throws SQLException {
        var c = DriverManager.getConnection(url(), required("USER"), required("PASSWORD"));
        try (var s = c.createStatement(); var r = s.executeQuery("select current_database(), current_setting('server_version')")) {
            if (!r.next()) throw new IllegalStateException("Servidor sem identificação");
            validateServer(r.getString(1), r.getString(2));
            return c;
        } catch (RuntimeException | SQLException error) {
            c.close();
            throw error;
        }
    }

    private static final Set<String> createdSchemas = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static String jpaSchema;

    private static final Set<String> ownedSchemas = java.util.concurrent.ConcurrentHashMap.newKeySet();
    static {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try { cleanupSchemas(); }
            catch (Exception error) { System.err.println("Falha na limpeza de schemas próprios: " + error.getClass().getSimpleName()); }
        }, "credenciais-schema-cleanup"));
    }

    public static class SchemaCleanup extends org.springframework.test.context.support.AbstractTestExecutionListener {
        // afterTestClass roda em ordem inversa: DirtiesContext (3000) fecha JPA antes do DROP.
        @Override public int getOrder() { return 1000; }
        @Override public void afterTestClass(org.springframework.test.context.TestContext context) throws Exception {
            cleanupSchemas();
        }
    }

    /** Executa depois do cleanup e antes do shutdown hook: remoção do callback deve falhar. */
    public static class SchemaAudit extends org.springframework.test.context.support.AbstractTestExecutionListener {
        @Override public int getOrder() { return 0; }
        @Override public void afterTestClass(org.springframework.test.context.TestContext context) throws Exception {
            assertFalse(createdSchemas.isEmpty(), "Auditoria não pode ser vazia");
            try (var c = connection(); var q = c.prepareStatement("select count(*) from pg_namespace where nspname=?")) {
                for (String schema : Set.copyOf(createdSchemas)) {
                    q.setString(1, schema);
                    try (var r = q.executeQuery()) {
                        assertTrue(r.next()); assertEquals(0, r.getInt(1), "Schema restante pós-classe: " + schema);
                    }
                }
            }
            System.out.println("POST_CLASS_AUDIT=" + createdSchemas.size());
        }
    }

    private static void cleanupSchemas() throws SQLException {
        for (String schema : Set.copyOf(ownedSchemas)) dropOwnedSchema(schema);
    }

    private static void createSchema(Connection c, String schema) throws SQLException {
        try (var s = c.createStatement()) {
            s.execute("create schema " + schema);
            ownedSchemas.add(schema);
            createdSchemas.add(schema);
            System.out.println("SCHEMA_CREATED=" + schema);
        }
    }

    private static void dropOwnedSchema(String schema) throws SQLException {
        if (!ownedSchemas.contains(schema)) throw new IllegalArgumentException("Schema não pertence à execução");
        try (var c = connection(); var s = c.createStatement()) {
            s.execute("drop schema if exists " + schema + " cascade");
            try (var q = c.prepareStatement("select count(*) from pg_namespace where nspname=?")) {
                q.setString(1, schema);
                try (var r = q.executeQuery()) { assertTrue(r.next()); assertEquals(0, r.getInt(1)); }
            }
            ownedSchemas.remove(schema);
            System.out.println("SCHEMA_ABSENT=" + schema);
        }
    }

    @DynamicPropertySource
    static void postgres(DynamicPropertyRegistry properties) throws Exception {
        String schema = "credenciais_" + UUID.randomUUID().toString().replace("-", "");
        try (var c = connection()) { createSchema(c, schema); }
        jpaSchema = schema;
        properties.add("spring.datasource.url", () -> url() + "?currentSchema=" + schema);
        properties.add("spring.datasource.username", () -> required("USER"));
        properties.add("spring.datasource.password", () -> required("PASSWORD"));
        properties.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        properties.add("logging.level.org.hibernate.orm.jdbc.error", () -> "OFF");
    }

    @Test
    void guardaRecusaAlvoInadequadoSemConectar() {
        assertThrows(IllegalStateException.class, () -> validatedUrl("localhost", "18846", "hipatec_attempt018",
                "jdbc:postgresql://localhost:18846/hipatec_attempt018"));
        assertThrows(IllegalStateException.class, () -> validatedUrl("127.0.0.1", "18843", "hipatec",
                "jdbc:postgresql://127.0.0.1:18843/hipatec"));
        assertThrows(IllegalStateException.class, () -> validatedUrl("192.0.2.1", "18843", "test",
                "jdbc:postgresql://192.0.2.1:18843/test"));
        assertThrows(IllegalStateException.class, () -> validatedUrl("127.0.0.1", "18843", "test",
                "jdbc:postgresql://127.0.0.1:5432/test"));
        for (String version : new String[]{"18.30", "18.2", "19.3"})
            assertThrows(IllegalStateException.class, () -> validateServer(required("DATABASE"), version));
        validateServer(required("DATABASE"), "18.3 (Debian build)");
        for (String name : List.of("latest_prod", "prod_test", "attempt", "test", "hipatec_attempt", "hipatec_test", "hipatec_attempt017_prod", "hipatec_attempt017?x", "HIPATEC_ATTEMPT017"))
            assertThrows(IllegalStateException.class, () -> validatedUrl("127.0.0.1", "18844", name,
                    "jdbc:postgresql://127.0.0.1:18844/" + name), name);
        for (String name : List.of("hipatec_attempt017", "hipatec_test_017"))
            assertEquals("jdbc:postgresql://127.0.0.1:18844/" + name,
                    validatedUrl("127.0.0.1", "18844", name, "jdbc:postgresql://127.0.0.1:18844/" + name));
        for (String port : List.of("0", "65536", "-1", "abc"))
            assertThrows(IllegalStateException.class, () -> validatedUrl("127.0.0.1", port, "hipatec_attempt017", "invalid"));
        assertThrows(IllegalStateException.class, () -> validateServer("other", "18.3"));
    }

    @Test
    void postgresAplicaReadOnlyERejeitaLockDeEscrita() throws Exception {
        var tx = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        tx.setReadOnly(true);
        tx.executeWithoutResult(status -> {
            assertEquals("on", em.createNativeQuery("show transaction_read_only", String.class).getSingleResult());
            assertThrows(RuntimeException.class,
                    () -> em.createNativeQuery("select * from recuperacao_senha for update").getResultList());
            status.setRollbackOnly();
        });
    }

    private interface MigrationCheck { void run(Connection c) throws Exception; }

    private void legacy(MigrationCheck check) throws Exception { legacy(false, check); }

    private void legacy(boolean versionedFixture, MigrationCheck check) throws Exception {
        String schema = "migration_" + UUID.randomUUID().toString().replace("-", "");
        try (var c = connection(); var s = c.createStatement()) {
            createSchema(c, schema);
            try {
                s.execute("set search_path to " + schema);
                if (versionedFixture) s.execute(Files.readString(Path.of("src/test/resources/integracao-real-legado.sql")));
                else s.execute("create table estudante(id integer primary key, email text COLLATE \"C\"); create table mentora(id integer primary key, email text COLLATE \"C\");"
                        + "create table perfil(id integer primary key, usuario text COLLATE \"C\", id_estudante integer, id_mentora integer);"
                        + "create table recuperacao_senha(id text primary key)");
                check.run(c);
            } finally {
                try { s.execute("rollback"); } finally { dropOwnedSchema(schema); }
            }
        }
    }

    private void seed(Connection c, int id, String usuario, String email) throws Exception {
        try (var a = c.prepareStatement("insert into estudante(id,email) values (?,?)");
             var b = c.prepareStatement("insert into perfil(id,usuario,id_estudante,id_mentora) values (?,?,?,null)")) {
            a.setInt(1,id); a.setString(2,email); a.executeUpdate();
            b.setInt(1,id); b.setString(2,usuario); b.setInt(3,id); b.executeUpdate();
        }
    }

    private void seedMentora(Connection c, int id, String usuario, String email) throws Exception {
        try (var a = c.prepareStatement("insert into mentora(id,email) values (?,?)");
             var b = c.prepareStatement("insert into perfil(id,usuario,id_mentora) values (?,?,?)")) {
            a.setInt(1,id); a.setString(2,email); a.executeUpdate();
            b.setInt(1,id + 100); b.setString(2,usuario); b.setInt(3,id); b.executeUpdate();
        }
    }

    private List<String> snapshot(Connection c) throws SQLException {
        var rows = new ArrayList<String>();
        try (var s = c.createStatement()) {
            for (String table : List.of("estudante", "mentora", "perfil", "recuperacao_senha")) {
                try (var r = s.executeQuery("select row_to_json(t)::text from " + table + " t order by id")) {
                    while (r.next()) rows.add(table + ":" + r.getString(1));
                }
            }
        }
        return rows;
    }

    @Test
    void migracaoAbortaEmailDuplicadoEntrePapeisEPreservaTudo() throws Exception {
        legacy(true, c -> {
            seed(c, 1, "aluna", "ÉRICA@example.test");
            seedMentora(c, 1, "mentora", "\tÉrica@EXAMPLE.TEST\r");
            var before = snapshot(c);
            var error = assertThrows(SQLException.class, () -> migrate(c));
            assertTrue(error.getMessage().contains("emails duplicados"));
            assertRollback(c);
            assertEquals(before, snapshot(c));
        });
    }

    @Test
    void migracaoAbortaVinculosAusentesEAmbiguosSemEscolherConta() throws Exception {
        for (boolean mentora : new boolean[]{false, true}) {
            for (String defect : List.of("ausente", "duplicado", "dois-papeis")) legacy(true, c -> {
                seed(c, 1, "aluna", "aluna@example.test");
                seedMentora(c, 1, "mentora", "mentora@example.test");
                try (var st = c.createStatement()) {
                    int perfil = mentora ? 101 : 1;
                    String vinculo = mentora ? "id_mentora" : "id_estudante";
                    if (defect.equals("ausente")) st.executeUpdate("delete from perfil where id=" + perfil);
                    else if (defect.equals("duplicado")) st.executeUpdate("insert into perfil(id,usuario," + vinculo + ") values (200,'extra',1)");
                    else {
                        st.executeUpdate("delete from perfil where id=" + (mentora ? 1 : 101));
                        st.executeUpdate("update perfil set " + (mentora ? "id_estudante" : "id_mentora") + "=1 where id=" + perfil);
                    }
                }
                var before = snapshot(c);
                var error = assertThrows(SQLException.class, () -> migrate(c));
                assertTrue(error.getMessage().contains("Vinculo conta/perfil"));
                assertRollback(c);
                assertEquals(before, snapshot(c));
            });
        }
    }

    @Test
    void migracaoCompativelComFixtureLocalEBackfillMentora() throws Exception {
        legacy(true, c -> {
            seed(c, 1, "ALUNA", "aluna@example.test");
            seedMentora(c, 1, " MÉNTORA ", " MÉNTORA@EXAMPLE.TEST ");
            migrate(c);
            try (var st = c.createStatement(); var r = st.executeQuery(
                    "select p.usuario_identidade,p.email_identidade,m.email,m.versao_credenciais from perfil p join mentora m on m.id=p.id_mentora")) {
                assertTrue(r.next()); assertEquals("méntora", r.getString(1));
                assertEquals("méntora@example.test", r.getString(2));
                assertEquals(" MÉNTORA@EXAMPLE.TEST ", r.getString(3)); assertEquals(0, r.getLong(4));
                assertFalse(r.next());
            }
            try (var st = c.createStatement(); var r = st.executeQuery(
                    "select column_name,data_type,character_maximum_length from information_schema.columns where table_schema=current_schema() and table_name='perfil' and column_name in ('usuario','usuario_identidade','email_identidade') order by column_name")) {
                for (var expected : List.of(Map.entry("email_identidade",254), Map.entry("usuario",255), Map.entry("usuario_identidade",100))) {
                    assertTrue(r.next()); assertEquals(expected.getKey(),r.getString(1));
                    assertEquals("character varying",r.getString(2)); assertEquals(expected.getValue().intValue(),r.getInt(3));
                }
                assertFalse(r.next());
            }
        });
    }

    private Map<String, List<String>> credentialColumns(Connection c, String schema) throws SQLException {
        var result = new TreeMap<String, List<String>>();
        try (var q = c.prepareStatement("select table_name,column_name,data_type,character_maximum_length,is_nullable,column_default "
                + "from information_schema.columns where table_schema=? and ("
                + "(table_name in ('estudante','mentora') and column_name in ('email','senha','versao_credenciais')) or "
                + "(table_name='perfil' and column_name in ('usuario','usuario_identidade','email_identidade')) or "
                + "(table_name='recuperacao_senha' and column_name='credenciais_hash')) order by 1,2")) {
            q.setString(1,schema);
            try (var r = q.executeQuery()) {
                while (r.next()) result.put(r.getString(1)+"."+r.getString(2),
                        Arrays.asList(r.getString(3),r.getString(4),r.getString(5),r.getString(6)));
            }
        }
        return result;
    }

    private List<String> credentialIndexes(Connection c, String schema) throws SQLException {
        var result = new ArrayList<String>();
        try (var q = c.prepareStatement("select a.attname,i.indisunique,i.indisvalid,i.indisready,i.indpred is null,i.indexprs is null,i.indnkeyatts,i.indnatts "
                + "from pg_index i join pg_class t on t.oid=i.indrelid join pg_namespace n on n.oid=t.relnamespace "
                + "join pg_attribute a on a.attrelid=t.oid and a.attnum=any(i.indkey) "
                + "where n.nspname=? and t.relname='perfil' and a.attname in ('usuario_identidade','email_identidade') order by 1")) {
            q.setString(1,schema);
            try (var r=q.executeQuery()) { while(r.next()) {
                result.add(r.getString(1)+":"+r.getBoolean(2)+":"+r.getBoolean(3)+":"+r.getBoolean(4)+":"+r.getBoolean(5)+":"+r.getBoolean(6)+":"+r.getInt(7)+":"+r.getInt(8));
            }}
        }
        return result;
    }

    // Parcialmente sintético: email/senha das contas e perfil.usuario vêm da fixture base.
    // A migração cria versao_credenciais, credenciais_hash, usuario_identidade, email_identidade
    // e os dois índices de identidade; esta comparação não prova equivalência com produção.
    @Test
    void comparaCatalogosMigracaoEHibernateNoMesmoPostgres() throws Exception {
        legacy(true, c -> {
            migrate(c);
            String migrated;
            try(var st=c.createStatement(); var r=st.executeQuery("select current_schema()")) { assertTrue(r.next()); migrated=r.getString(1); }
            var sql = credentialColumns(c, migrated);
            var jpa = credentialColumns(c, jpaSchema);
            assertEquals(10, sql.size()); assertEquals(sql.keySet(), jpa.keySet());
            System.out.println("CATALOG_MIGRATION=" + sql); System.out.println("CATALOG_JPA=" + jpa);
            for (String key : sql.keySet()) {
                assertEquals(jpa.get(key).subList(0,2), sql.get(key).subList(0,2), key);
                if (key.endsWith(".versao_credenciais")) {
                    // Backfill impõe NOT NULL DEFAULT 0; Hibernate inicializa @Version na escrita.
                    assertEquals(Arrays.asList("bigint",null,"NO","0"), sql.get(key));
                    assertEquals(Arrays.asList("bigint",null,"YES",null), jpa.get(key));
                } else assertEquals(jpa.get(key), sql.get(key), key);
            }
            var expected = List.of("email_identidade:true:true:true:true:true:1:1", "usuario_identidade:true:true:true:true:true:1:1");
            assertEquals(expected, credentialIndexes(c, migrated));
            assertEquals(expected, credentialIndexes(c, jpaSchema));
        });
    }

    @Test
    void limpaSchemaProprioMesmoQuandoCallbackFalha() {
        var before = Set.copyOf(ownedSchemas);
        assertThrows(IllegalArgumentException.class, () -> legacy(c -> {
            throw new IllegalArgumentException("falha sintética antes da migração");
        }));
        assertEquals(before, ownedSchemas);
    }

    private void migrate(Connection c) throws Exception {
        try (var s = c.createStatement()) {
            s.execute(Files.readString(Path.of("../database/migrations/20261116_credenciais_identidade.sql")));
        }
    }

    @Test
    void migracaoNormalizaCaixaAcentosETodosOsCaracteresTrimRepresentaveis() throws Exception {
        legacy(c -> {
            String trim = java.util.stream.IntStream.rangeClosed(1,32)
                    .mapToObj(i -> Character.toString((char)i)).collect(java.util.stream.Collectors.joining());
            String letters = "ABCDEFGHIJKLMNOPQRSTUVWXYZÀÁÂÃÄÅÆÇÈÉÊËÌÍÎÏÐÑÒÓÔÕÖØÙÚÛÜÝÞßÿ";
            String user = trim + letters + trim;
            String email = trim + "ÉRICA@EXAMPLE.TEST" + trim;
            seed(c,1,user,email);
            migrate(c);
            try (var s = c.createStatement(); var r = s.executeQuery("select usuario_identidade,email_identidade from perfil")) {
                assertTrue(r.next());
                assertEquals(user.trim().toLowerCase(Locale.ROOT), r.getString(1));
                assertEquals(email.trim().toLowerCase(Locale.ROOT), r.getString(2));
            }
            try (var query = c.prepareStatement("select pg_temp.hipatec_identidade(?)")) {
                for (int code = 32; code <= 255; code++) {
                    if (code > 126 && !(code >= 192 && code <= 214)
                            && !(code >= 216 && code <= 246) && !(code >= 248)) continue;
                    String value = Character.toString((char) code);
                    query.setString(1, value);
                    try (var r = query.executeQuery()) {
                        assertTrue(r.next()); assertEquals(value.trim().toLowerCase(Locale.ROOT), r.getString(1));
                    }
                }
            }
            // O callback de produção deve conservar a mesma chave do backfill.
            var perfil = new com.solucao.hipatec.model.Perfil(); perfil.setUsuario(user);
            org.springframework.test.util.ReflectionTestUtils.invokeMethod(perfil, "normalizarIdentidade");
            assertEquals(user.trim().toLowerCase(Locale.ROOT), perfil.getUsuarioIdentidade());
        });
    }

    @Test
    void migracaoAbortaDuplicadosDeUsuarioEEmailSemAlterarLegado() throws Exception {
        for (boolean email : new boolean[]{false,true}) legacy(c -> {
            seed(c,1,"ÉRICA", "ÉRICA@EXAMPLE.TEST");
            seed(c,2,email ? "outra" : "\tÉrica\n", email ? "\tÉrica@example.test\r" : "outra@example.test");
            assertThrows(SQLException.class, () -> migrate(c));
            assertRollback(c);
            try (var statement = c.createStatement(); var r = statement.executeQuery("select usuario,email from perfil join estudante on perfil.id_estudante=estudante.id order by perfil.id")) {
                assertTrue(r.next()); assertEquals("ÉRICA", r.getString(1)); assertEquals("ÉRICA@EXAMPLE.TEST", r.getString(2));
                assertTrue(r.next()); assertEquals(email ? "outra" : "\tÉrica\n", r.getString(1));
                assertEquals(email ? "\tÉrica@example.test\r" : "outra@example.test", r.getString(2));
                assertFalse(r.next());
            }
        });
    }

    @Test
    void migracaoRecusaUnicodeForaDoDominioSemConversaoSilenciosa() throws Exception {
        for (String unsupported : new String[]{"İ", "ΟΣ", "e\u0301", "\u00a0nome"}) legacy(c -> {
            seed(c,1,unsupported,"local@example.test");
            assertThrows(SQLException.class, () -> migrate(c));
            assertRollback(c);
        });
    }

    // Caracterização adicionada após o RED original da 015; não possui RED herdado.
    @Test
    void migracaoInstalaAmbosIndicesERejeitaDuplicataDireta() throws Exception {
        legacy(c -> {
            seed(c,1,"ÉRICA","ÉRICA@example.test");
            seed(c,2,"outra","outra@example.test");
            migrate(c);
            for (String column : new String[]{"usuario_identidade", "email_identidade"}) {
                try (var statement = c.createStatement()) {
                    var error = assertThrows(SQLException.class, () -> statement.executeUpdate(
                            "update perfil set " + column + "=(select " + column + " from perfil where id=1) where id=2"));
                    assertEquals("23505", error.getSQLState());
                }
            }
        });
    }

    // Caracterização adicionada após o RED original da 015; não possui RED herdado.
    @Test
    void migracaoFalhaDepoisDoDdlTambemReverteColunasEDados() throws Exception {
        legacy(c -> {
            seed(c,1,"x".repeat(101),"local@example.test");
            assertThrows(SQLException.class, () -> migrate(c));
            assertRollback(c);
            try (var s = c.createStatement(); var r = s.executeQuery("select usuario from perfil")) {
                assertTrue(r.next()); assertEquals("x".repeat(101),r.getString(1));
            }
        });
    }

    private void assertRollback(Connection c) throws Exception {
        try (var s = c.createStatement()) {
            s.execute("rollback");
            try (var r = s.executeQuery("select count(*) from information_schema.columns where table_schema=current_schema() and column_name in ('versao_credenciais','usuario_identidade','email_identidade','credenciais_hash')")) {
                assertTrue(r.next()); assertEquals(0,r.getInt(1));
            }
            try (var r = s.executeQuery("select count(*) from perfil")) { assertTrue(r.next()); assertTrue(r.getInt(1)>0); }
        }
    }
}
