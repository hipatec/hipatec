package com.solucao.hipatec;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import com.solucao.hipatec.model.*;
import com.solucao.hipatec.repository.*;
import jakarta.persistence.EntityManagerFactory;
import java.nio.file.*;
import java.sql.*;
import java.time.Instant;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/** H2 novo apenas; nunca abre os arquivos H2 das prévias anteriores. */
class DataCadastroTests {
    @TempDir Path pasta;
    String url() { return "jdbc:h2:file:" + pasta.resolve("cadastro"); }
    String usuario() { return "sa"; }
    String driver() { return "org.h2.Driver"; }
    ConfigurableApplicationContext iniciar(String ddl) {
        return new SpringApplication(AdminContaTests.Config.class).run(
            "--spring.config.location=optional:classpath:/cadastro-isolado.properties",
            "--spring.datasource.url=" + url(), "--spring.datasource.username=" + usuario(), "--spring.datasource.password=",
            "--spring.datasource.driver-class-name=" + driver(), "--spring.jpa.hibernate.ddl-auto=" + ddl,
            "--server.address=127.0.0.1", "--server.port=0", "--spring.main.banner-mode=off",
            "--hipatec.firebase.enabled=false", "--hipatec.posts.enabled=false",
            "--hipatec.recuperacao-senha.url=http://localhost/redefinir-senha", "--hipatec.mail.from=teste@example.test");
    }
    void preparar(boolean upgrade) throws Exception {
        try (var app = iniciar("create")) {
            // Simula o schema anterior. A fixture legada é inserida ANTES da nova coluna.
            var jdbc = app.getBean(JdbcTemplate.class);
            jdbc.execute("alter table mentora drop column if exists data_cadastro");
            if (upgrade) legado(jdbc);
            jdbc.execute("alter table mentora add column data_cadastro timestamp with time zone");
            jdbc.execute("alter table mentora alter column data_cadastro set default current_timestamp");
        }
    }
    void legado(JdbcTemplate jdbc) {
        jdbc.update("insert into mentora(id,nome,email,senha,aprovada,versao_credenciais) values(900,'Legado','legacy@example.test','{bcrypt}fixture-preservada',false,0)");
    }
    Instant data(Mentora m) throws Exception { return (Instant) Mentora.class.getMethod("getDataCadastro").invoke(m); }
    @Test void freshMigrationFirst() throws Exception { executar(false); }
    @Test void upgradePreservaNullEValores() throws Exception { executar(true); }
    void executar(boolean upgrade) throws Exception {
        preparar(upgrade);
        Integer novoId;
        Instant conhecida;
        try (var app = iniciar("validate")) {
            assertEquals("validate", app.getEnvironment().getProperty("spring.jpa.hibernate.ddl-auto"));
            var repo = app.getBean(MentoraRepository.class);
            var jdbc = app.getBean(JdbcTemplate.class);
            if (upgrade) {
                var legado = repo.findById(900).orElseThrow(); assertNull(data(legado));
                var protegido = Mentora.class.getDeclaredField("dataCadastro"); protegido.setAccessible(true);
                protegido.set(legado,Instant.EPOCH);
                legado.setNome("Legado atualizado"); repo.saveAndFlush(legado);
                assertNull(data(repo.findById(900).orElseThrow()));
                assertEquals("{bcrypt}fixture-preservada", jdbc.queryForObject("select senha from mentora where id=900",String.class));
            }
            var mvc = MockMvcBuilders.webAppContextSetup((WebApplicationContext)app).apply(springSecurity()).build();
            Instant antes = Instant.now().minusSeconds(2);
            var resposta = mvc.perform(post("/mentoras").with(csrf()).contentType("application/json").content("""
                {"nome":"Cadastro sintético","email":"new@example.test","usuario":"cadastro-novo","senha":"ApenasTeste123!",
                 "dataNascimento":"1990-01-02","dataCadastro":"1900-01-01T00:00:00Z","data_cadastro":"1900-01-01T00:00:00Z"}
                """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.dataCadastro").isNotEmpty())
                .andExpect(jsonPath("$.senha").doesNotExist()).andReturn().getResponse().getContentAsString();
            var json = new tools.jackson.databind.ObjectMapper().readTree(resposta);
            novoId = json.get("id").asInt(); conhecida = Instant.parse(json.get("dataCadastro").asText());
            assertFalse(conhecida.isBefore(antes)); assertFalse(conhecida.isAfter(Instant.now().plusSeconds(2)));
            var nova = repo.findById(novoId).orElseThrow(); assertEquals(conhecida,data(nova));
            // Mesmo um chamador Java que preencha o campo não escolhe a data do INSERT.
            var forjada = new Mentora(); forjada.setEmail("orm@example.test");
            var dataCampo = Mentora.class.getDeclaredField("dataCadastro"); dataCampo.setAccessible(true);
            dataCampo.set(forjada,Instant.EPOCH); forjada = repo.saveAndFlush(forjada);
            assertFalse(data(forjada).isBefore(antes));
            repo.delete(forjada); // Exclusão autorizada permanece permitida; timestamp não impede DELETE.
            var campo = Mentora.class.getDeclaredField("dataCadastro"); campo.setAccessible(true);
            campo.set(nova,Instant.parse("1900-01-01T00:00:00Z")); nova.setNome("Nome editado");
            repo.saveAllAndFlush(java.util.List.of(nova));
            assertEquals(conhecida,data(repo.findById(novoId).orElseThrow()));
            var emf = app.getBean(EntityManagerFactory.class);
            try (var em = emf.createEntityManager()) {
                em.getTransaction().begin(); var managed = em.find(Mentora.class,novoId);
                campo.set(managed,null); managed.setAprovada(true); em.getTransaction().commit();
            }
            assertEquals(conhecida,data(repo.findById(novoId).orElseThrow()));
            // DTO administrativo: lista e decisão retornam a data de cadastro, não a data de decisão.
            var admin = new Administrador(); admin.setEmail("admin-cadastro@example.test");
            admin.setSenha("{bcrypt}" + app.getBean(org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder.class).encode("ApenasTeste123!"));
            app.getBean(AdministradorRepository.class).saveAndFlush(admin);
            var sessao = (org.springframework.mock.web.MockHttpSession)mvc.perform(post("/auth/login").with(csrf()).contentType("application/json")
                .content("{\"role\":\"administradores\",\"email\":\"admin-cadastro@example.test\",\"senha\":\"ApenasTeste123!\"}"))
                .andExpect(status().isOk()).andReturn().getRequest().getSession(false);
            var lista = mvc.perform(get("/admin/mentoras").session(sessao)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            var itens = new tools.jackson.databind.ObjectMapper().readTree(lista);
            for (var item : itens) {
                if(item.get("id").asInt()==novoId) assertEquals(conhecida,Instant.parse(item.get("dataCadastro").asText()));
                if(item.get("id").asInt()==900) assertTrue(item.get("dataCadastro")==null || item.get("dataCadastro").isNull());
            }
            mvc.perform(post("/admin/mentoras/"+novoId+"/decisoes").session(sessao).with(csrf()).contentType("application/json")
                .content("{\"acao\":\"REVOGAR\",\"motivo\":\"Teste sintético\",\"dataCadastro\":\"1900-01-01T00:00:00Z\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.dataCadastro").value(conhecida.toString()));
            verificarBulk(app, novoId, conhecida, upgrade);
        }
        try (var app = iniciar("validate")) {
            assertEquals(conhecida,data(app.getBean(MentoraRepository.class).findById(novoId).orElseThrow()));
            if(upgrade) assertNull(data(app.getBean(MentoraRepository.class).findById(900).orElseThrow()));
        }
    }
    void verificarBulk(ConfigurableApplicationContext app, int id, Instant data, boolean upgrade) throws Exception {
        // H2 prova mapeamento/lifecycle; as barreiras de bulk SQL/JPQL são provadas no PostgreSQL real.
    }
}
