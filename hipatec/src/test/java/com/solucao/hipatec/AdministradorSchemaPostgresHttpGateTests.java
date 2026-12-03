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
 * only the observed Neon catalogue plus the reconciled administrator migration, and
 * starts Spring with Hibernate validate before exercising real session/role routes.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AdministradorSchemaPostgresHttpGateTests {
    private static final String IMAGE = "postgres:18.3";
    private static final String DATABASE = "hipatec_admin_http_gate";
    private static final String PASSWORD = "SinteticaAdministradorGate!2026";
    private static final Path CATALOGUE = Path.of("src/test/resources/neon-catalogue-20261202");
    private static final Path MIGRATION = Path.of("../database/migrations/20261203_administrador_schema.sql");

    private final String schema = "admin_http_gate_" + UUID.randomUUID().toString().replace("-", "");
    private final String container = "hipatec-admin-http-gate-" + UUID.randomUUID().toString().substring(0, 8);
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
        application = new SpringApplication(GateConfig.class).run(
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
        assertEquals(java.util.Set.of("Administrador", "Estudante", "Mentora", "Perfil",
                        "DecisaoMentora", "Denuncia", "Moderacao"),
                application.getBean(jakarta.persistence.EntityManagerFactory.class).getMetamodel().getEntities()
                        .stream().map(jakarta.persistence.metamodel.EntityType::getName)
                        .collect(java.util.stream.Collectors.toSet()));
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
        mvc.perform(post("/admin/mentoras/9/decisoes").session(admin).with(csrf())
                .contentType("application/json").content("{\"acao\":\"APROVAR\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.situacao").value("APROVADA"));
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
            statement.execute(Files.readString(MIGRATION));
            statement.execute(Files.readString(MIGRATION));
            statement.execute("insert into administrador(email,senha) values ('admin-http-gate@example.test','" + hash + "')");
        }
    }

    private void assertTopology() throws Exception {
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

    // The community-only query references Seguimento, outside the A managed model.
    interface GatePerfilRepository extends com.solucao.hipatec.repository.PerfilRepository {
        @Override
        default java.util.List<com.solucao.hipatec.model.Perfil> sugestoes(Integer proprio) {
            throw new UnsupportedOperationException("Community suggestions are outside the A gate");
        }
    }

    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods = false)
    @org.springframework.boot.autoconfigure.EnableAutoConfiguration(exclude = {
            org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration.class,
            org.springframework.boot.data.jpa.autoconfigure.DataJpaRepositoriesAutoConfiguration.class })
    @org.springframework.context.annotation.Import({
            com.solucao.hipatec.config.SecurityConfig.class, com.solucao.hipatec.controller.SessaoController.class,
            com.solucao.hipatec.controller.AdminController.class, com.solucao.hipatec.service.AdminService.class,
            com.solucao.hipatec.service.EstudanteService.class, com.solucao.hipatec.service.MentoraService.class,
            com.solucao.hipatec.service.ContaService.class })
    static class GateConfig {
        @org.springframework.context.annotation.Bean
        org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes managedTypes() {
            return org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes.of(
                    com.solucao.hipatec.model.Administrador.class.getName(),
                    com.solucao.hipatec.model.Estudante.class.getName(),
                    com.solucao.hipatec.model.Mentora.class.getName(),
                    com.solucao.hipatec.model.Perfil.class.getName(),
                    com.solucao.hipatec.model.DecisaoMentora.class.getName(),
                    com.solucao.hipatec.model.Denuncia.class.getName(),
                    com.solucao.hipatec.model.Moderacao.class.getName());
        }
        private <T> T repository(jakarta.persistence.EntityManager entityManager, Class<T> type) {
            return new org.springframework.data.jpa.repository.support.JpaRepositoryFactory(entityManager).getRepository(type);
        }
        @org.springframework.context.annotation.Bean BCryptPasswordEncoder encoder() { return new BCryptPasswordEncoder(4); }
        @org.springframework.context.annotation.Bean com.solucao.hipatec.repository.AdministradorRepository administradores(jakarta.persistence.EntityManager em) { return repository(em, com.solucao.hipatec.repository.AdministradorRepository.class); }
        @org.springframework.context.annotation.Bean com.solucao.hipatec.repository.EstudanteRepository estudantes(jakarta.persistence.EntityManager em) { return repository(em, com.solucao.hipatec.repository.EstudanteRepository.class); }
        @org.springframework.context.annotation.Bean com.solucao.hipatec.repository.MentoraRepository mentoras(jakarta.persistence.EntityManager em) { return repository(em, com.solucao.hipatec.repository.MentoraRepository.class); }
        @org.springframework.context.annotation.Bean com.solucao.hipatec.repository.PerfilRepository perfis(jakarta.persistence.EntityManager em) { return repository(em, GatePerfilRepository.class); }
        @org.springframework.context.annotation.Bean com.solucao.hipatec.repository.DecisaoMentoraRepository decisoes(jakarta.persistence.EntityManager em) { return repository(em, com.solucao.hipatec.repository.DecisaoMentoraRepository.class); }
        @org.springframework.context.annotation.Bean com.solucao.hipatec.repository.DenunciaRepository denuncias(jakarta.persistence.EntityManager em) { return repository(em, com.solucao.hipatec.repository.DenunciaRepository.class); }
        @org.springframework.context.annotation.Bean com.solucao.hipatec.repository.ModeracaoRepository moderacoes(jakarta.persistence.EntityManager em) { return repository(em, com.solucao.hipatec.repository.ModeracaoRepository.class); }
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
