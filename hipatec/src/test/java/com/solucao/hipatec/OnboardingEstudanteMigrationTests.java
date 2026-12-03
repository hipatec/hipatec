package com.solucao.hipatec;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.sql.*;
import java.security.MessageDigest;
import java.util.HexFormat;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/** Apenas PG18.3 descartável allowlisted; catálogo observado sem linhas de produção. */
@EnabledIfEnvironmentVariable(named="HIPATEC_TEST_POSTGRES_JDBC_URL", matches="jdbc:postgresql://127\\.0\\.0\\.1:19841/hipatec_test_6261126")
class OnboardingEstudanteMigrationTests {
    private final String schema = "onboarding_" + java.util.UUID.randomUUID().toString().replace("-", "");
    private boolean criado;
    private String base() { return System.getenv("HIPATEC_TEST_POSTGRES_JDBC_URL"); }
    private String url() { return base()+"?currentSchema="+schema; }
    private static final Path MIGRACAO = Path.of("../database/migrations/20261202_onboarding_estudante_bigint.sql");
    @BeforeEach void preparar() throws Exception {
        try(var c=DriverManager.getConnection(base(),"postgres","");var s=c.createStatement()) {
            try(var r=s.executeQuery("select current_database(),current_setting('server_version')")) {
                assertTrue(r.next());assertEquals("hipatec_test_6261126",r.getString(1));assertTrue(r.getString(2).startsWith("18.3"));
            }
            s.execute("create schema "+schema);criado=true;
        }
    }
    @AfterEach void limpar() throws Exception {
        if(criado) try(var c=DriverManager.getConnection(base(),"postgres","");var s=c.createStatement()) {s.execute("drop schema "+schema+" cascade");}
    }
    private Connection conectar() throws SQLException { return DriverManager.getConnection(url(),"postgres",""); }
    private void migrar(Statement s) throws Exception { s.execute(Files.readString(MIGRACAO)); }
    private String valor(Statement s,String query) throws SQLException {
        try(var r=s.executeQuery(query)){assertTrue(r.next());return r.getString(1);}
    }
    private String tipo(Statement s) throws SQLException { return valor(s,"select format_type(atttypid,atttypmod) from pg_attribute where attrelid='onboarding_respostas'::regclass and attname='estudante_id'"); }
    private String constraints(Statement s) throws SQLException { return valor(s,"select string_agg(conname||':'||pg_get_constraintdef(oid),';' order by conname) from pg_constraint where conrelid='onboarding_respostas'::regclass"); }
    private String indices(Statement s) throws SQLException { return valor(s,"select string_agg(indexdef,';' order by indexname) from pg_indexes where schemaname=current_schema() and tablename='onboarding_respostas'"); }
    private void rejeitar(Statement s,String sql,String estado) throws Exception {
        assertEquals(estado,assertThrows(SQLException.class,()->s.execute(sql)).getSQLState());
    }
    @Test void upgradeCatalogoObservadoPopuladoPreservaValoresFkIndicesEValidate() throws Exception {
        try(var c=conectar();var s=c.createStatement()) {
            var hashes=java.util.Map.of("01-sequences.sql","49165ac02cddd7abf60f8266f5cdf4d9","02-tables.sql","83b377e2af8a794603971b40d72b0059","03-constraints.sql","0d3ab642d5a0d0a7b7e5ee4556923fa8","04-indexes.sql","a92894638ca44bff71f946e7967b05bb");
            for(String n:hashes.keySet().stream().sorted().toList()) {
                byte[] bytes=Files.readAllBytes(Path.of("src/test/resources/neon-catalogue-20261202",n));
                assertEquals(hashes.get(n),HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest(bytes)));
                s.execute(new String(bytes,java.nio.charset.StandardCharsets.UTF_8).replace("public.",schema+"."));
            }
            assertEquals("13",valor(s,"select count(*) from information_schema.tables where table_schema=current_schema()"));
            assertEquals("109",valor(s,"select count(*) from information_schema.columns where table_schema=current_schema()"));
            assertEquals("34",valor(s,"select count(*) from pg_indexes where schemaname=current_schema()"));
            for(String n:new String[]{"evento_mentoria","inscricao_mentoria","seguimento","vaga"}) s.execute("alter sequence "+n+"_id_seq owned by "+n+".id");
            // Historical chain qualified here; later cutover candidates have independent gates.
            // data_cadastro is already in the observed catalogue, so its one-time ADD is excluded.
            for(String migration : new String[]{
                    "20261114_admin_moderacao_exclusao.sql",
                    "20261114_cursos_aprendizado.sql",
                    "20261114_denuncia_intencao_remocao.sql",
                    "20261114_mentorias_eventos_participacao.sql",
                    "20261114_moderacao_duravel.sql",
                    "20261115_aulas_tipo.sql",
                    "20261115_cursos_mentora_aprendiz.sql",
                    "20261115_eventos_modo_capacidade.sql",
                    "20261115_evidencia_integral.sql",
                    "20261116_credenciais_identidade.sql",
                    "20261116_mentorias_mentora_aprendiz.sql",
                    "20261126_catalogo_capas.sql",
                    "20261126_comentario_midia.sql"}) {
                s.execute(Files.readString(Path.of("../database/migrations", migration)));
            }
            s.execute(Files.readString(Path.of("sql/vaga-autoria.sql")));
            assertEquals("integer",tipo(s));
            for(long id:new long[]{Integer.MIN_VALUE,0,Integer.MAX_VALUE}) {
                s.execute("insert into estudante(id,nome,email,senha,data_nascimento) overriding system value values("+id+",'Sintética','s"+id+"@example.test','fixture-sem-login','2000-01-01')");
                s.execute("insert into onboarding_respostas(estudante_id,nivel_experiencia,formato_aprendizado,principal_dificuldade,data_conclusao) values("+id+",'INICIANTE','VIDEO','TEMPO','2026-01-01')");
            }
            String dados=valor(s,"select jsonb_agg(to_jsonb(o) order by id)::text from onboarding_respostas o");
            String fk=constraints(s),ix=indices(s);
            migrar(s);assertEquals("bigint",tipo(s));migrar(s);
            assertEquals(dados,valor(s,"select jsonb_agg(to_jsonb(o) order by id)::text from onboarding_respostas o"));
            assertEquals(fk,constraints(s));assertEquals(ix,indices(s));
            assertEquals("true",valor(s,"select attnotnull::text from pg_attribute where attrelid='onboarding_respostas'::regclass and attname='estudante_id'"));
            rejeitar(s,"update onboarding_respostas set estudante_id=2147483648 where estudante_id=0","23503");
            rejeitar(s,"update onboarding_respostas set estudante_id=null where estudante_id=0","23502");
            rejeitar(s,"delete from estudante where id=0","23503");
            // Amplia somente a FK: identidade da estudante continua integer, sem migração inferida.
            assertEquals("integer",valor(s,"select data_type from information_schema.columns where table_schema=current_schema() and table_name='estudante' and column_name='id'"));
        }
        try(var app=new ValidateHarness(url()).iniciar("validate")) {
            assertEquals("validate",app.getEnvironment().getProperty("spring.jpa.hibernate.ddl-auto"));
        }
        try(var c=conectar();var s=c.createStatement()) {assertEquals("3",valor(s,"select count(*) from onboarding_respostas"));}
    }
    @Test void bigintFreshNoopPreservaLongLimitesFkEIdentidade() throws Exception {
        try(var c=conectar();var s=c.createStatement()) {
            s.execute("create table estudante(id bigint primary key); create table onboarding_respostas(id bigint generated always as identity primary key,estudante_id bigint not null unique references estudante(id))");
            s.execute("insert into estudante values(-9223372036854775808),(9223372036854775807); insert into onboarding_respostas(estudante_id) values(-9223372036854775808),(9223372036854775807)");
            String dados=valor(s,"select jsonb_agg(to_jsonb(o) order by id)::text from onboarding_respostas o"),fk=constraints(s),ix=indices(s);
            String arquivo=valor(s,"select pg_relation_filenode('onboarding_respostas')::text");
            migrar(s);migrar(s);
            assertEquals(arquivo,valor(s,"select pg_relation_filenode('onboarding_respostas')::text"));
            assertEquals(dados,valor(s,"select jsonb_agg(to_jsonb(o) order by id)::text from onboarding_respostas o"));assertEquals(fk,constraints(s));assertEquals(ix,indices(s));
            s.execute("insert into estudante values(3); insert into onboarding_respostas(estudante_id) values(3)");assertEquals("3",valor(s,"select id from onboarding_respostas where estudante_id=3"));
            rejeitar(s,"insert into onboarding_respostas(estudante_id) values(3)","23505");
            rejeitar(s,"insert into onboarding_respostas(estudante_id) values(4)","23503");
        }
    }
    @Test void tipoInesperadoAbortaSemConverterDados() throws Exception {
        try(var c=conectar();var s=c.createStatement()) {
            s.execute("create table onboarding_respostas(estudante_id text not null); insert into onboarding_respostas values('não-converter')");
            assertThrows(SQLException.class,()->migrar(s));s.execute("rollback");
            assertEquals("text",tipo(s));assertEquals("não-converter",valor(s,"select estudante_id from onboarding_respostas"));
        }
    }
    @Test void colunaAusenteAborta() throws Exception {
        try(var c=conectar();var s=c.createStatement()) {
            s.execute("create table onboarding_respostas(id bigint)");assertThrows(SQLException.class,()->migrar(s));s.execute("rollback");
            assertEquals("1",valor(s,"select count(*) from information_schema.columns where table_schema=current_schema() and table_name='onboarding_respostas'"));
        }
    }
    @Test void schemaSelecionadoSemTabelaAbortaSemFallback() throws Exception {
        try(var c=conectar();var s=c.createStatement()) {
            s.execute("create temp table onboarding_respostas(estudante_id integer)");
            assertThrows(SQLException.class,()->migrar(s));s.execute("rollback");
            assertEquals("integer",tipo(s));
        }
    }
    private static class ValidateHarness extends CapasMappingTests {
        private final String jdbc;
        ValidateHarness(String jdbc) {this.jdbc=jdbc;}
        @Override String url(){return jdbc;}
        @Override String usuario(){return "postgres";}
        @Override String driver(){return "org.postgresql.Driver";}
    }
}
