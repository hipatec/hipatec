package com.solucao.hipatec;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * Full migration-first PostgreSQL gate. It owns a postgres:18.3 container, installs
 * the observed catalogue and A+B+C+D+E+F, and
 * starts Spring with Hibernate validate before exercising real session/role routes.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DomainSchemaPostgresHttpGateTests {
    private static final String IMAGE = "postgres:18.3";
    private static final String DATABASE = "hipatec_admin_http_gate";
    private static final String PASSWORD = "SinteticaAdministradorGate!2026";
    private static final Path CATALOGUE = Path.of("src/test/resources/neon-catalogue-20261202");
    private static final Path MIGRATION = Path.of("../database/migrations/20261203_administrador_schema.sql");

    private final String schema = "admin_http_gate_" + UUID.randomUUID().toString().replace("-", "");
    private final String container = "hipatec-domain-http-gate-" + UUID.randomUUID().toString().substring(0, 8);
    private int port;
    private String jdbc;
    private ConfigurableApplicationContext application;
    private MockMvc mvc;

    @BeforeAll
    void startGate() throws Exception {
        port = freePort();
        jdbc = "jdbc:postgresql://127.0.0.1:" + port + "/" + DATABASE + "?currentSchema=" + schema;
        run(Duration.ofSeconds(30), "docker", "run", "-d", "--rm", "--name", container,
                "-e", "POSTGRES_HOST_AUTH_METHOD=trust", "-e", "POSTGRES_DB=" + DATABASE,
                "-p", "127.0.0.1:" + port + ":5432", IMAGE);
        waitForPostgres();
        try (var c = DriverManager.getConnection(baseJdbc(), "postgres", ""); var statement = c.createStatement()) {
            assertEquals("18", majorVersion(statement));
            statement.execute("create schema " + schema);
        }
        installCatalogueSeedAndMigration();
        application = new SpringApplication(HipatecApplication.class, ExternalBoundary.class).run(
                "--spring.config.location=optional:classpath:/admin-http-gate.properties",
                "--spring.datasource.url=" + jdbc,
                "--spring.datasource.username=postgres", "--spring.datasource.password=",
                "--spring.datasource.driver-class-name=org.postgresql.Driver",
                "--spring.jpa.hibernate.ddl-auto=validate",
                "--spring.jpa.open-in-view=false",
                "--server.address=127.0.0.1", "--server.port=0",
                "--server.servlet.session.cookie.secure=false", "--server.servlet.session.cookie.same-site=lax",
                "--hipatec.firebase.enabled=false", "--hipatec.posts.enabled=false",
                "--hipatec.recuperacao-senha.url=http://localhost/redefinir-senha",
                "--hipatec.mail.from=teste@hipatec.local");
        assertEquals("validate", application.getEnvironment().getProperty("spring.jpa.hibernate.ddl-auto"));
        mvc = MockMvcBuilders.webAppContextSetup((WebApplicationContext) application).apply(springSecurity()).build();
    }

    @AfterAll
    void stopGate() throws Exception {
        if (application != null) application.close();
        run(Duration.ofSeconds(20), "docker", "rm", "-f", container);
    }

    @Test
    void reconciledSchemaValidatesAndMentoraCannotUseAdminPathWhileAdminCan() throws Exception {
        assertTopology();
        var mentora = login("mentoras", "mentora-1@example.test", 200);
        mvc.perform(get("/auth/session").session(mentora))
                .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("mentoras"));
        mvc.perform(get("/admin/mentoras").session(mentora)).andExpect(status().isForbidden());

        var admin = login("administradores", "admin-http-gate@example.test", 200);
        mvc.perform(get("/auth/session").session(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("administradores"));
        mvc.perform(get("/admin/mentoras").session(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].email").value("mentora-1@example.test"));
        for (String route : new String[]{"/cursos", "/cursos/minhas", "/mentorias", "/mentorias/minhas",
                "/eventos?de=2026-01-01&ate=2026-01-31", "/vagas"}) {
            mvc.perform(get(route).session(mentora)).andExpect(status().isOk());
        }
        mvc.perform(get("/admin/mentoras")).andExpect(status().isUnauthorized());
    }

    private MockHttpSession login(String role, String email, int expected) throws Exception {
        return (MockHttpSession) mvc.perform(post("/auth/login").with(csrf()).contentType("application/json")
                .content("{\"role\":\"" + role + "\",\"email\":\"" + email + "\",\"senha\":\"" + PASSWORD + "\"}"))
                .andExpect(status().is(expected)).andReturn().getRequest().getSession(false);
    }

    private void installCatalogueSeedAndMigration() throws Exception {
        String hash = "{bcrypt}" + new BCryptPasswordEncoder(4).encode(PASSWORD);
        try (var c = DriverManager.getConnection(jdbc, "postgres", ""); var statement = c.createStatement()) {
            for (String file : new String[] {"01-sequences.sql", "02-tables.sql", "03-constraints.sql", "04-indexes.sql"})
                statement.execute(Files.readString(CATALOGUE.resolve(file), StandardCharsets.UTF_8).replace("public.", schema + "."));
            assertEquals(13, count(statement, "select count(*) from information_schema.tables where table_schema=current_schema() and table_type='BASE TABLE'"));
            assertEquals(109, count(statement, "select count(*) from information_schema.columns where table_schema=current_schema()"));
            for (int id = 1; id <= 8; id++) {
                statement.execute("insert into estudante(id,nome,email,senha,data_nascimento) overriding system value values(" + id
                        + ",'Estudante " + id + "','estudante-" + id + "@example.test','" + hash + "','2000-01-01')");
                statement.execute("insert into perfil(id,usuario,id_estudante) overriding system value values(" + id + ",'estudante-" + id + "'," + id + ")");
            }
            for (int id = 9; id <= 10; id++) {
                statement.execute("insert into mentora(id,nome,email,senha,data_nascimento,aprovada) overriding system value values(" + id
                        + ",'Mentora " + (id - 8) + "','mentora-" + (id - 8) + "@example.test','" + hash + "','2000-01-01',true)");
                statement.execute("insert into perfil(id,usuario,id_mentora) overriding system value values(" + id + ",'mentora-" + (id - 8) + "'," + id + ")");
            }
            statement.execute("insert into onboarding_respostas(estudante_id,nivel_experiencia,areas_interesse,objetivos,principal_dificuldade,formato_aprendizado,data_conclusao) values(1,'INICIANTE','Dados','Aprender','Tempo','VIDEO','2026-01-01')");
            statement.execute("insert into vaga(empresa,titulo,descricao,publicada_por_perfil_id) values('Fixture','Vaga preservada','Descrição preservada',9)");
            int foreignKeys = count(statement,"select count(*) from pg_constraint where contype='f' and connamespace=current_schema()::regnamespace");
            applyAll(statement);
            applyAll(statement);
            assertEquals(foreignKeys,count(statement,"select count(*) from pg_constraint where contype='f' and connamespace=current_schema()::regnamespace"));
            assertEquals(1,count(statement,"select count(*) from onboarding_respostas where estudante_id=1 and objetivos='Aprender'"));
            assertEquals(1,count(statement,"select count(*) from vaga where publicada_por_perfil_id=9 and autor_id is null and autor_role is null and descricao='Descrição preservada'"));
            assertEquals(22,count(statement,"select count(*) from information_schema.tables where table_schema=current_schema() and table_type='BASE TABLE'"));
            statement.execute("insert into administrador(email,senha) values ('admin-http-gate@example.test','" + hash + "')");
            // Synthetic fixtures only, after reconciliation; migrations never manufacture values.
            statement.execute("insert into curso(id_mentora,titulo,descricao,instituicao,formato,requisicao_id,publicado,versao) values(9,'Curso local','Descrição','Hipatec','Online','curso-fixture',true,0)");
            statement.execute("insert into modulo_curso(curso_id,titulo,ordem) values(1,'Módulo',0)");
            statement.execute("insert into aula_curso(modulo_id,titulo,ordem,texto,tipo) values(1,'Aula',0,'Conteúdo','TEXTO')");
            statement.execute("insert into inscricao_curso(curso_id,estudante_id,criada_em) values(1,1,current_timestamp)");
            statement.execute("insert into progresso_curso(aula_id,estudante_id,concluida_em) values(1,1,current_timestamp)");
            statement.execute("insert into mentoria(titulo,id_mentora,capacidade,estado,versao) values('Mentoria local',9,2,'ABERTA',0)");
            statement.execute("insert into inscricao_mentoria(estudante_id,mentoria_id) values(1,1)");
            statement.execute("insert into evento_mentoria(mentoria_id,titulo,inicio) values(1,'Encontro local','2026-01-02')");
            statement.execute("insert into evento(proprietario_perfil_id,requisicao_id,titulo,data,local,descricao,visibilidade,fuso,capacidade,estado,versao,modo_capacidade) values(9,'evento-fixture','Evento local','2026-01-02','Local','Descrição','PUBLICO','America/Sao_Paulo',2,'ABERTO',0,'LIMITADA')");
            statement.execute("insert into inscricao_evento(evento_id,perfil_id,status,criada_em) values(1,1,'ATIVA',current_timestamp)");
            statement.execute("insert into comentario_midia(id,post_id,comentario_id,autor_id,intencao_hash,imagem_hash,mime,criado_em) values('fixture','post','comment',9,'hash','hash','image/png',current_timestamp)");
            applyAll(statement);
        }
    }

    private static final String[] DOMAINS = {"b_course_content", "c_events_mentoring",
            "d_community_media", "e_onboarding", "f_vagas"};

    private void applyAll(Statement s) throws Exception {
        s.execute(Files.readString(MIGRATION));
        for (String domain : DOMAINS) s.execute(migration(domain));
    }

    private String migration(String domain) throws Exception {
        return Files.readString(Path.of("../database/migrations/20261203_" + domain + ".sql"));
    }

    @Test
    void rejectsDriftInEveryDomainAndRollsBack() throws Exception {
        String[] drift = {"alter table aula_curso alter column tipo type varchar(11)",
                "alter table evento alter column capacidade drop not null",
                "alter table comentario_midia alter column mime type varchar(11)",
                "alter table onboarding_respostas alter column objetivos type varchar(100)",
                "alter table vaga alter column autor_role type varchar(31)"};
        for (int i=0; i<DOMAINS.length; i++) {
            final int index=i;
            try (var c=DriverManager.getConnection(jdbc,"postgres",""); var s=c.createStatement()) {
                s.execute("begin");
                s.execute(drift[i]);
                var error=assertThrows(java.sql.SQLException.class, () -> s.execute(migration(DOMAINS[index])));
                s.execute("rollback");
                assertTrue(error.getMessage().contains("Domain contract drift"), error.getMessage());
                s.execute(migration(DOMAINS[i]));
            }
        }
    }

    @Test
    void realHttpSessionsAndReadOnlyProductRoutes() throws Exception {
        String base="http://127.0.0.1:" + application.getEnvironment().getProperty("local.server.port");
        for (String role : new String[]{"mentoras","administradores"}) {
            var client=java.net.http.HttpClient.newBuilder().cookieHandler(new java.net.CookieManager(null,java.net.CookiePolicy.ACCEPT_ALL)).build();
            var csrf=client.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(base+"/auth/csrf")).build(),java.net.http.HttpResponse.BodyHandlers.ofString());
            assertEquals(200,csrf.statusCode());
            String token=com.jayway.jsonpath.JsonPath.read(csrf.body(),"$.token");
            String header=com.jayway.jsonpath.JsonPath.read(csrf.body(),"$.headerName");
            String email=role.equals("mentoras")?"mentora-1@example.test":"admin-http-gate@example.test";
            var login=client.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(base+"/auth/login"))
                    .header(header,token).header("Content-Type","application/json")
                    .POST(java.net.http.HttpRequest.BodyPublishers.ofString("{\"role\":\""+role+"\",\"email\":\""+email+"\",\"senha\":\""+PASSWORD+"\"}")).build(),java.net.http.HttpResponse.BodyHandlers.ofString());
            assertEquals(200,login.statusCode(),login.body());
            for (String route : new String[]{"/auth/session","/admin/mentoras","/cursos","/cursos/minhas","/cursos/1","/mentorias","/mentorias/1/conteudo","/eventos?de=2026-01-01&ate=2026-01-31","/eventos/1","/vagas","/vagas/1"}) {
                if (role.equals("administradores") && !route.startsWith("/auth") && !route.startsWith("/admin")) continue;
                var response=client.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(base+route)).build(),java.net.http.HttpResponse.BodyHandlers.ofString());
                assertEquals(route.startsWith("/admin") && role.equals("mentoras")?403:200,response.statusCode(),route+": "+response.body());
                if(route.equals("/auth/session")) assertEquals(role,com.jayway.jsonpath.JsonPath.read(response.body(),"$.role"));
            }
        }
    }

    @Test
    void baselineDataRequiringBackfillAbortsAndPreservesRows() throws Exception {
        for (String table : new String[]{"curso","mentoria","evento","onboarding_respostas"}) {
            String isolated="domain_negative_"+UUID.randomUUID().toString().replace("-","");
            try(var c=DriverManager.getConnection(baseJdbc(),"postgres","");var s=c.createStatement()) {
                s.execute("create schema "+isolated);
                try {
                    s.execute("set search_path to "+isolated);
                    for(String f:new String[]{"01-sequences.sql","02-tables.sql","03-constraints.sql","04-indexes.sql"})
                        s.execute(Files.readString(CATALOGUE.resolve(f)).replace("public.",isolated+"."));
                    s.execute("insert into estudante(nome,email,senha,data_nascimento) values('Fixture','a@example.test','fixture','2000-01-01')");
                    s.execute("insert into mentora(nome,email,senha,data_nascimento) values('Fixture','m@example.test','fixture','2000-01-01')");
                    s.execute("insert into perfil(usuario,id_mentora) values('fixture',1)");
                    String sql=switch(table) {
                        case "curso" -> "insert into curso(id_mentora,titulo,descricao,instituicao,formato,requisicao_id) values(1,'Legado','D','I','Online','r')";
                        case "mentoria" -> "insert into mentoria(titulo) values('Legado')";
                        case "evento" -> "insert into evento(proprietario_perfil_id,requisicao_id,titulo,data,local,descricao,visibilidade,fuso) values(1,'r','Legado','2026-01-01','L','D','PUBLICO','America/Sao_Paulo')";
                        default -> "insert into onboarding_respostas(estudante_id,nivel_experiencia,principal_dificuldade,formato_aprendizado,data_conclusao) values(1,'INICIANTE','Tempo','VIDEO','2026-01-01')";
                    };
                    s.execute(sql);
                    String domain=table.equals("curso")?DOMAINS[0]:table.equals("onboarding_respostas")?DOMAINS[3]:DOMAINS[1];
                    var failure=assertThrows(java.sql.SQLException.class,()->s.execute(migration(domain)));
                    s.execute("rollback");
                    assertTrue(failure.getMessage().contains("backfill forbidden"),failure.getMessage());
                    assertEquals(1,count(s,"select count(*) from "+table));
                    assertEquals(109,count(s,"select count(*) from information_schema.columns where table_schema=current_schema()"));
                } finally {
                    s.execute("rollback");
                    s.execute("drop schema "+isolated+" cascade");
                }
            }
        }
    }

    @Test
    void rejectsConstraintDefaultIndexIdentityAndForeignKeyDrift() throws Exception {
        String[][] cases={
                {DOMAINS[0],"alter table curso alter column publicado set default true"},
                {DOMAINS[0],"alter table curso drop constraint curso_titulo_check"},
                {DOMAINS[0],"alter table curso alter column id set generated always"},
                {DOMAINS[0],"alter table curso drop constraint curso_id_mentora_fkey"},
                {DOMAINS[2],"create index unexpected_media_index on comentario_midia(mime)"},
                {DOMAINS[4],"drop index ix_vaga_ativa_publicada_em"},
                {DOMAINS[4],"alter sequence vaga_id_seq increment by 2"}};
        for(var item:cases) try(var c=DriverManager.getConnection(jdbc,"postgres","");var s=c.createStatement()) {
            s.execute("begin");s.execute(item[1]);
            assertThrows(java.sql.SQLException.class,()->s.execute(migration(item[0])));
            s.execute("rollback");
            s.execute(migration(item[0]));
        }
    }

    private void assertTopology() throws Exception {
        var factory=application.getBean(jakarta.persistence.EntityManagerFactory.class);
        assertEquals(22,factory.getMetamodel().getEntities().size());
        try(var em=factory.createEntityManager()) {
            assertEquals("Aprender",em.find(com.solucao.hipatec.model.OnBoarding.class,1L).getObjetivos());
            assertEquals("image/png",em.find(com.solucao.hipatec.model.ComentarioMidia.class,"fixture").getMime());
        }
        try (var c = DriverManager.getConnection(jdbc, "postgres", ""); var statement = c.createStatement()) {
            assertEquals(8, count(statement, "select count(*) from estudante"));
            assertEquals(2, count(statement, "select count(*) from mentora"));
            assertEquals(8, count(statement, "select count(*) from perfil where id_estudante is not null"));
            assertEquals(2, count(statement, "select count(*) from perfil where id_mentora is not null"));
            assertEquals(0, count(statement, "select count(*) from perfil where id_estudante is not null and id_mentora is not null"));
            assertEquals(0, count(statement, "select count(*) from (select email_identidade from perfil group by email_identidade having count(*) > 1) duplicadas"));
            assertEquals(0, count(statement, "select count(*) from (select usuario_identidade from perfil group by usuario_identidade having count(*) > 1) duplicadas"));
        }
    }

    private String baseJdbc() { return jdbc.substring(0, jdbc.indexOf("?")); }

    private static int count(Statement statement, String sql) throws Exception {
        try (var result = statement.executeQuery(sql)) { assertTrue(result.next()); return result.getInt(1); }
    }

    private static String majorVersion(Statement statement) throws Exception {
        try (var result = statement.executeQuery("show server_version_num")) {
            assertTrue(result.next()); return result.getString(1).substring(0, 2);
        }
    }

    private static int freePort() throws IOException {
        try (var socket = new ServerSocket(0)) { return socket.getLocalPort(); }
    }

    private void waitForPostgres() throws Exception {
        Exception last = null;
        for (int attempt = 0; attempt < 60; attempt++) {
            try (Connection ignored = DriverManager.getConnection(baseJdbc(), "postgres", "")) { return; }
            catch (Exception failure) { last = failure; Thread.sleep(250); }
        }
        String logs = run(Duration.ofSeconds(10), "docker", "logs", container);
        throw new IllegalStateException("PostgreSQL 18 did not become ready: " + logs, last);
    }

    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods=false)
    static class ExternalBoundary {
        @org.springframework.context.annotation.Bean
        com.solucao.hipatec.service.PostService posts() {
            return org.mockito.Mockito.mock(com.solucao.hipatec.service.PostService.class);
        }
        @org.springframework.context.annotation.Bean
        org.springframework.mail.javamail.JavaMailSender mail() {
            return org.mockito.Mockito.mock(org.springframework.mail.javamail.JavaMailSender.class);
        }
    }

    private static String run(Duration timeout, String... command) throws Exception {
        var process = new ProcessBuilder(command).redirectErrorStream(true).start();
        if (!process.waitFor(timeout.toMillis(), java.util.concurrent.TimeUnit.MILLISECONDS)) {
            process.destroyForcibly();
            throw new IllegalStateException("Timed out: " + String.join(" ", command));
        }
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (process.exitValue() != 0 && !(command.length >= 3 && "rm".equals(command[1])))
            throw new IllegalStateException("Failed: " + String.join(" ", command) + "\n" + output);
        return output;
    }
}
