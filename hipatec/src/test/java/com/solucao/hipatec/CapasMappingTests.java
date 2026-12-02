package com.solucao.hipatec;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;

import com.solucao.hipatec.controller.CapaController;
import com.solucao.hipatec.service.CapaService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;

class CapasMappingTests {
    @TempDir Path pasta;
    String url() { return "jdbc:h2:file:" + pasta.resolve("capas") + ";MODE=MSSQLServer"; }
    String usuario() { return "sa"; }
    String driver() { return "org.h2.Driver"; }
    ConfigurableApplicationContext iniciar(String ddl) {
        return new SpringApplication(CursosTests.Config.class, CapaController.class, CapaService.class, com.solucao.hipatec.config.PostMultipartConfig.class).run(
            "--spring.config.location=optional:classpath:/mapping-isolado.properties",
            "--spring.datasource.url=" + url(), "--spring.datasource.username=" + usuario(), "--spring.datasource.password=",
            "--spring.datasource.driver-class-name=" + driver(), "--spring.jpa.hibernate.ddl-auto=" + ddl,
            "--server.servlet.session.cookie.secure=false", "--server.servlet.session.cookie.same-site=lax",
            "--server.address=127.0.0.1", "--server.port=0", "--spring.main.banner-mode=off",
            "--hipatec.firebase.enabled=false", "--hipatec.posts.enabled=false",
            "--hipatec.recuperacao-senha.url=http://localhost/redefinir-senha", "--hipatec.mail.from=teste@hipatec.local");
    }
    MockMvc mvc(ConfigurableApplicationContext app) {
        return MockMvcBuilders.webAppContextSetup((WebApplicationContext)app).apply(springSecurity()).build();
    }
    MockHttpSession entrar(MockMvc mvc) throws Exception {
        return (MockHttpSession)mvc.perform(post("/auth/login").with(csrf()).contentType("application/json")
            .content("{\"role\":\"mentoras\",\"email\":\"mapping@example.test\",\"senha\":\"TesteLocal123!\"}"))
            .andExpect(status().isOk()).andReturn().getRequest().getSession(false);
    }
    void prepararBase() throws Exception {
        // Somente a fixture legada usa geração de schema; as colunas sob teste vêm de DDL independente.
        try (var app = iniciar("create")) {
            var jdbc = app.getBean(JdbcTemplate.class);
            String hash = "{bcrypt}" + app.getBean(BCryptPasswordEncoder.class).encode("TesteLocal123!");
            jdbc.update("insert into mentora(id,nome,email,senha,aprovada,versao_credenciais) values(1,'Teste','mapping@example.test',?,true,0)",hash);
            var perfil = new com.solucao.hipatec.model.Perfil(); perfil.setId_mentora(1); perfil.setUsuario("mapping");
            app.getBean(com.solucao.hipatec.repository.PerfilRepository.class).save(perfil);
            jdbc.update("insert into curso(id,id_mentora,titulo,publicado,versao) values(1,1,'Legado curso',false,0)");
            jdbc.update("insert into mentoria(id,id_mentora,titulo,capacidade,estado,versao) values(1,1,'Legado mentoria',0,'ABERTA',0)");
        }
        try (var connection = DriverManager.getConnection(url(),"sa",""); var sql = connection.createStatement()) {
            for (String tabela : new String[]{"curso","mentoria"}) {
                sql.execute("alter table " + tabela + " drop column capa");
                sql.execute("alter table " + tabela + " drop column capa_revisao");
            }
        }
        try (var connection = DriverManager.getConnection(url(),"sa",""); var sql = connection.createStatement()) {
            // Mesmo artefato manual; adaptação exclusivamente do tipo binário no H2.
            sql.execute(java.nio.file.Files.readString(Path.of("../database/migrations/20261126_catalogo_capas.sql"))
                .replace("BYTEA", "VARBINARY(2097152)"));
        }
    }
    @Test void migracaoAntesDeValidateUploadMaiorQueUmMiBEReinicio() throws Exception {
        prepararBase();
        var imagem = new BufferedImage(800,600,BufferedImage.TYPE_INT_RGB);
        var random = new java.util.Random(180011);
        for(int y=0;y<600;y++) for(int x=0;x<800;x++) imagem.setRGB(x,y,random.nextInt());
        var out = new ByteArrayOutputStream(); assertTrue(ImageIO.write(imagem,"png",out));
        byte[] png = out.toByteArray();
        assertTrue(png.length > 1024*1024 && png.length <= 2097152);
        var salvas = new java.util.HashMap<String,byte[]>();
        var revisoes = new java.util.HashMap<String,String>();
        try (var app = iniciar("validate")) {
            assertEquals("validate",app.getEnvironment().getProperty("spring.jpa.hibernate.ddl-auto"));
            var jdbc = app.getBean(JdbcTemplate.class); var mvc = mvc(app); var sessao = entrar(mvc);
            for(String tipo : new String[]{"cursos","mentorias"}) {
                String tabela = tipo.equals("cursos") ? "curso" : "mentoria";
                assertEquals(1,jdbc.queryForObject("select count(*) from " + tabela + " where capa is null and capa_revisao is null",Integer.class));
                if (url().startsWith("jdbc:h2:")) assertEquals(2097152,jdbc.queryForObject("select character_maximum_length from information_schema.columns where table_name=? and column_name='CAPA'",Integer.class,tabela.toUpperCase()));
                mvc.perform(get("/"+tipo+"/1/capa").session(sessao)).andExpect(status().isNotFound());
                String resposta = mvc.perform(multipart(org.springframework.http.HttpMethod.PUT,"/"+tipo+"/1/capa")
                    .file(new MockMultipartFile("arquivo","ruido.png","image/png",png)).param("versao","0").session(sessao).with(csrf()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.versao").value(1)).andReturn().getResponse().getContentAsString();
                revisoes.put(tipo,com.jayway.jsonpath.JsonPath.read(resposta,"$.capaRevisao"));
                byte[] salva = mvc.perform(get("/"+tipo+"/1/capa").session(sessao)).andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsByteArray();
                assertTrue(salva.length>1024*1024); assertArrayEquals(png,salva); salvas.put(tipo,salva);
                assertEquals(salva.length,jdbc.queryForObject("select octet_length(capa) from "+tabela+" where id=1",Integer.class));
                System.out.println("MAPPING " + tabela + " validate OK: upload="+png.length+", persistidos="+salva.length);
            }
        }
        // Novo EntityManagerFactory e sessão: nenhuma leitura pode vir do primeiro nível de cache.
        try (var app = iniciar("validate")) {
            var mvc = mvc(app); var sessao = entrar(mvc);
            for(String tipo : new String[]{"cursos","mentorias"}) {
                assertArrayEquals(salvas.get(tipo),mvc.perform(get("/"+tipo+"/1/capa").session(sessao))
                    .andExpect(status().isOk()).andExpect(content().contentType("image/png")).andReturn().getResponse().getContentAsByteArray());
                mvc.perform(get("/"+tipo+"/1/apresentacao").session(sessao)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.versao").value(1)).andExpect(jsonPath("$.capaRevisao").value(revisoes.get(tipo)));
            }
        }
    }
}
