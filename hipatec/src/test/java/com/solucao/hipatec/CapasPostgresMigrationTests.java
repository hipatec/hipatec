package com.solucao.hipatec;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.sql.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/** Banco descartável explícito, schema exclusivo; todos os SQL vêm do repositório. */
@EnabledIfEnvironmentVariable(named="HIPATEC_TEST_POSTGRES_JDBC_URL", matches="jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/hipatec_test_[0-9]+")
class CapasPostgresMigrationTests extends CapasMappingTests {
    private final String schema = "capas_" + java.util.UUID.randomUUID().toString().replace("-", "");
    private boolean upgrade;
    private boolean schemaCriado;
    private String base() { return System.getenv("HIPATEC_TEST_POSTGRES_JDBC_URL"); }
    @Override String url() { return base() + "?currentSchema=" + schema; }
    @Override String usuario() { return "postgres"; }
    @Override String driver() { return "org.postgresql.Driver"; }
    @Override void prepararBase() throws Exception {
        try (var c = DriverManager.getConnection(base(), usuario(), ""); var sql = c.createStatement()) {
            try (var rows = sql.executeQuery("select current_database(),current_setting('server_version')")) {
                assertTrue(rows.next());
                assertEquals(System.getenv("HIPATEC_TEST_POSTGRES_DATABASE"), rows.getString(1));
                assertTrue(rows.getString(2).startsWith("18.3"));
            }
            sql.execute("CREATE SCHEMA " + schema);
            schemaCriado = true;
        }
        try (var c = DriverManager.getConnection(url(), usuario(), ""); var sql = c.createStatement()) {
            sql.execute(Files.readString(Path.of("src/test/resources/integracao-real-legado.sql")));
            try (var files = Files.list(Path.of("../database/migrations"))) {
                // This fixture verifies the historical cover migration. B+ candidates
                // are reconciled only from the observed Neon catalogue by
                // DomainSchemaPostgresHttpGateTests.
                for (var file : files.filter(p -> p.toString().endsWith(".sql")
                        && !p.getFileName().toString().startsWith("20261203_")).sorted().toList()) {
                    if (upgrade && file.getFileName().toString().equals("20261126_catalogo_capas.sql")) {
                        semearDados(c, sql);
                        try (var rows = sql.executeQuery("select titulo from mentoria where id=1")) {
                            assertTrue(rows.next()); assertEquals("Mentoria anterior sintética", rows.getString(1));
                        }
                        // A base anterior deve realmente não ter as colunas sob teste.
                        try (var rows = sql.executeQuery("select count(*) from information_schema.columns where table_schema='" + schema + "' and column_name in ('capa','capa_revisao')")) {
                            assertTrue(rows.next()); assertEquals(0, rows.getInt(1));
                        }
                    }
                    sql.execute(Files.readString(file));
                }
            }
            sql.execute(Files.readString(Path.of("sql/vaga-autoria.sql")));
            if (!upgrade) semearDados(c, sql);
            try (var rows = sql.executeQuery("select titulo,descricao from curso where id=1")) {
                assertTrue(rows.next()); assertEquals("Legado curso", rows.getString(1));
                assertEquals("Descrição preservada", rows.getString(2));
            }
        }
    }
    private void semearDados(Connection c, Statement sql) throws Exception {
            String hash = "{bcrypt}" + new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder(4).encode("TesteLocal123!");
            try (var insert = c.prepareStatement("insert into mentora(id,nome,email,senha,aprovada,versao_credenciais) values(1,'Teste','mapping@example.test',?,true,0)")) {
                insert.setString(1,hash); insert.executeUpdate();
            }
            sql.execute("insert into perfil(id,id_mentora,usuario,usuario_identidade,email_identidade) values(1,1,'mapping','mapping','mapping@example.test')");
            sql.execute("insert into curso(id,id_mentora,titulo,descricao,instituicao,formato,requisicao_id,publicado,versao) values(1,1,'Legado curso','Descrição preservada','Hipatec','Online','11111111-1111-4111-8111-111111111111',false,0)");
            sql.execute("update mentoria set id_mentora=1 where id=1");
    }
    @Override @Test void migracaoAntesDeValidateUploadMaiorQueUmMiBEReinicio() throws Exception {
        super.migracaoAntesDeValidateUploadMaiorQueUmMiBEReinicio();
        // Socket HTTP real, sessão/CSRF reais e bytes relidos depois de outro boot validate.
        byte[] png;
        try (var c = DriverManager.getConnection(url(), usuario(), ""); var sql = c.createStatement();
             var rows = sql.executeQuery("select capa from curso where id=1")) {
            assertTrue(rows.next()); png = rows.getBytes(1);
        }
        for (int boot = 0; boot < 2; boot++) try (var app = iniciar("validate")) {
            int port = ((org.springframework.boot.web.server.context.WebServerApplicationContext)app).getWebServer().getPort();
            var http = java.net.http.HttpClient.newBuilder().cookieHandler(new java.net.CookieManager(null, java.net.CookiePolicy.ACCEPT_ALL)).build();
            String origin = "http://127.0.0.1:" + port;
            var json = new tools.jackson.databind.ObjectMapper();
            String token = json.readTree(http.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(origin+"/auth/csrf")).GET().build(), java.net.http.HttpResponse.BodyHandlers.ofString()).body()).get("token").asText();
            var login = java.net.http.HttpRequest.newBuilder(java.net.URI.create(origin+"/auth/login"))
                .header("X-XSRF-TOKEN",token).header("Content-Type","application/json")
                .POST(java.net.http.HttpRequest.BodyPublishers.ofString("{\"role\":\"mentoras\",\"email\":\"mapping@example.test\",\"senha\":\"TesteLocal123!\"}")).build();
            assertEquals(200,http.send(login,java.net.http.HttpResponse.BodyHandlers.ofString()).statusCode());
            token = json.readTree(http.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(origin+"/auth/csrf")).GET().build(), java.net.http.HttpResponse.BodyHandlers.ofString()).body()).get("token").asText();
            for (String tipo : new String[]{"cursos","mentorias"}) {
                var uri = java.net.URI.create(origin+"/"+tipo+"/1/capa");
                if (boot == 0) {
                    String boundary = "hipatecBlock1Boundary";
                    var bytes = new java.io.ByteArrayOutputStream();
                    bytes.write(("--"+boundary+"\r\nContent-Disposition: form-data; name=\"versao\"\r\n\r\n1\r\n--"+boundary+"\r\nContent-Disposition: form-data; name=\"arquivo\"; filename=\"ruido.png\"\r\nContent-Type: image/png\r\n\r\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    bytes.write(png); bytes.write(("\r\n--"+boundary+"--\r\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    var upload = java.net.http.HttpRequest.newBuilder(uri).header("X-XSRF-TOKEN",token)
                        .header("Content-Type","multipart/form-data; boundary="+boundary)
                        .PUT(java.net.http.HttpRequest.BodyPublishers.ofByteArray(bytes.toByteArray())).build();
                    var response = http.send(upload,java.net.http.HttpResponse.BodyHandlers.ofString());
                    assertEquals(200,response.statusCode(),response.body());
                    assertEquals(2,json.readTree(response.body()).get("versao").asInt());
                }
                var read = http.send(java.net.http.HttpRequest.newBuilder(uri).GET().build(),java.net.http.HttpResponse.BodyHandlers.ofByteArray());
                assertEquals(200,read.statusCode()); assertArrayEquals(png,read.body());
                System.out.println("HTTP REAL " + tipo + " boot=" + boot + " bytes=" + read.body().length + " ddl=validate");
            }
        }
    }
    @Test void upgradeDaBaseAnterior() throws Exception {
        upgrade = true;
        migracaoAntesDeValidateUploadMaiorQueUmMiBEReinicio();
    }
    @AfterEach void limparSomenteSchemaProprio() throws Exception {
        if (!schemaCriado) return;
        try (var c = DriverManager.getConnection(base(), usuario(), ""); var sql = c.createStatement()) {
            sql.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
        }
    }
}
