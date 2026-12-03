package com.solucao.hipatec;

import static org.junit.jupiter.api.Assertions.*;
import com.solucao.hipatec.config.*;
import com.solucao.hipatec.controller.SessaoController;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;

/** Socket HTTP, cookies/CSRF e PostgreSQL reais. Falha (não pula) se falta o banco descartável. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class VagaCandidaturaHttpTests {
    static final String SENHA = "SinteticaBlock4!";
    static final ObjectMapper JSON = new ObjectMapper();
    final String schema = "block5_" + UUID.randomUUID().toString().replace("-", "");
    String baseJdbc, base, hash; ConfigurableApplicationContext app; JdbcTemplate jdbc; int admin;
    Clock inicio;
    @BeforeAll void iniciar() throws Exception {
        baseJdbc = Objects.requireNonNull(System.getenv("HIPATEC_BLOCK5_TEST_JDBC"), "Banco descartável obrigatório");
        assertTrue(java.util.Set.of("jdbc:postgresql://127.0.0.1:19840/hipatec_block5", "jdbc:postgresql://127.0.0.1:19841/hipatec_test_6261126","jdbc:postgresql://127.0.0.1:19847/hipatec_test_7261126").contains(baseJdbc));
        try (var c = DriverManager.getConnection(baseJdbc,"postgres",""); var sql = c.createStatement()) {
            sql.execute("CREATE SCHEMA " + schema);
            sql.execute("SET search_path TO " + schema);
            sql.execute(Files.readString(Path.of("src/test/resources/integracao-real-legado.sql")));
            try (var paths = Files.list(Path.of("../database/migrations"))) {
                // This legacy HTTP fixture must not consume B+ reconciliation candidates;
                // DomainSchemaPostgresHttpGateTests applies those from the observed catalogue.
                for (var p : paths.filter(f -> f.toString().endsWith(".sql")
                        && !f.getFileName().toString().startsWith("20261203_")).sorted().toList()) sql.execute(Files.readString(p));
            }
            sql.execute(Files.readString(Path.of("sql/vaga-autoria.sql")));
        }
        app = iniciar(baseJdbc + "?currentSchema=" + schema, 0);
        jdbc = app.getBean(JdbcTemplate.class);
        base = "http://127.0.0.1:" + ((org.springframework.boot.web.server.context.WebServerApplicationContext)app).getWebServer().getPort();
        hash = "{bcrypt}" + app.getBean(BCryptPasswordEncoder.class).encode(SENHA);
        admin = jdbc.queryForObject("insert into administrador(email,senha) values ('admin-block4@example.test',?) returning id",Integer.class,hash);
    }
    @BeforeEach void limitesDaTentativa() {
        ReflectionTestUtils.setField(app.getBean(SessaoController.class), "tentativas", new LimiteTentativas());
        inicio = Clock.fixed(Instant.now(), ZoneOffset.UTC);
        ReflectionTestUtils.setField(app.getBean(Acesso.class), "clock", inicio);
    }
    @AfterAll void fechar() throws Exception {
        if (app != null) app.close();
        if (baseJdbc != null) try (var c=DriverManager.getConnection(baseJdbc,"postgres",""); var s=c.createStatement()) { s.execute("DROP SCHEMA " + schema + " CASCADE"); }
    }
    record Ator(int id, String email, String role) {}
    Ator mentora(String estado) {
        String email = UUID.randomUUID()+"@example.test";
        int id = jdbc.queryForObject("insert into mentora(nome,email,senha,aprovada,versao_credenciais) values ('Sintética',?,?,?,0) returning id",Integer.class,email,hash,estado.equals("APROVADA"));
        jdbc.update("insert into perfil(id_mentora,usuario,usuario_identidade,email_identidade) values (?,?,?,?)",id,"m"+id,"m"+id,email);
        if (!estado.equals("PENDENTE")) decisao(id, estado.equals("APROVADA") ? "APROVAR" : estado.equals("RECUSADA") ? "RECUSAR" : "REVOGAR");
        return new Ator(id,email,"mentoras");
    }
    void decisao(int id,String acao) { jdbc.update("insert into decisao_mentora(mentora_id,administrador_id,acao,motivo) values (?,?,?,'Sintético')",id,admin,acao); }
    class Cliente {
        final CookieManager cookies = new CookieManager(null,CookiePolicy.ACCEPT_ALL);
        final HttpClient http = HttpClient.newBuilder().cookieHandler(cookies).build();
        HttpResponse<String> pedir(String method,String path,String body,String token) throws Exception {
            var b=HttpRequest.newBuilder(URI.create(base+path)).timeout(Duration.ofSeconds(20)).header("Content-Type","application/json");
            if(token!=null) b.header("X-XSRF-TOKEN",token);
            return http.send(b.method(method,body==null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
        }
        String csrf() throws Exception { var r=pedir("GET","/auth/csrf",null,null); assertEquals(200,r.statusCode()); return JSON.readTree(r.body()).get("token").asText(); }
        HttpResponse<String> post(String path,Object body) throws Exception { return pedir("POST",path,JSON.writeValueAsString(body),csrf()); }
        HttpResponse<String> login(Ator a,String senha) throws Exception { return post("/auth/login",Map.of("role",a.role(),"email",a.email(),"senha",senha)); }
        int get(String path) throws Exception { return pedir("GET",path,null,null).statusCode(); }
    }
    Cliente entrar(Ator a) throws Exception { var c=new Cliente(); assertEquals(200,c.login(a,SENHA).statusCode()); return c; }
    Map<String,String> exclusao(String senha) { return Map.of("senha",senha,"confirmacao","EXCLUIR"); }


    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods=false)
    @org.springframework.context.annotation.Import({SessaoRestritaLocal.Config.class,
        com.solucao.hipatec.controller.VagaController.class, com.solucao.hipatec.service.VagaService.class})
    static class Config {}
    static ConfigurableApplicationContext iniciar(String url, int port) {
        if (!url.matches("jdbc:postgresql://127\\.0\\.0\\.1:(19840/hipatec_block5|19841/hipatec_test_6261126|19847/hipatec_test_7261126)\\?currentSchema=block5_[a-z0-9]+")) throw new IllegalArgumentException();
        return new org.springframework.boot.SpringApplication(Config.class).run(
            "--spring.config.location=optional:classpath:/block5-isolated.properties",
            "--spring.datasource.url="+url,"--spring.datasource.username=postgres","--spring.datasource.password=",
            "--spring.datasource.driver-class-name=org.postgresql.Driver","--spring.jpa.hibernate.ddl-auto=validate",
            "--server.address=127.0.0.1","--server.port="+port,
            "--server.servlet.session.cookie.secure=false","--server.servlet.session.cookie.same-site=lax",
            "--spring.jpa.open-in-view=false",
            "--hipatec.frontend-origin=http://127.0.0.1:15025",
            "--hipatec.firebase.enabled=false","--hipatec.posts.enabled=false",
            "--hipatec.recuperacao-senha.url=http://127.0.0.1:15025/redefinir-senha","--hipatec.mail.from=synthetic@example.test");
    }
    Map<String,Object> vaga(String url) {
        var dados=new HashMap<String,Object>();
        dados.put("empresa","Empresa sintética"); dados.put("titulo","Pesquisa"); dados.put("descricao","Descrição preservada");
        dados.put("pais","Brasil"); dados.put("cidade","Cidade"); dados.put("url",url);
        return dados;
    }
    long criar(Cliente c,String url) throws Exception {
        var r=c.post("/vagas",vaga(url)); assertEquals(201,r.statusCode(),r.body());
        return JSON.readTree(r.body()).get("id").asLong();
    }
    HttpResponse<String> atualizar(Cliente c,long id,String url) throws Exception {
        return c.pedir("PUT","/vagas/"+id,JSON.writeValueAsString(vaga(url)),c.csrf());
    }
    void rele(Cliente c,long id,String url) throws Exception {
        var r=c.pedir("GET","/vagas/"+id,null,null); assertEquals(200,r.statusCode());
        var json=JSON.readTree(r.body());
        if(url==null) assertTrue(json.get("url").isNull()); else assertEquals(url,json.get("url").asText());
        assertEquals(url,app.getBean(com.solucao.hipatec.repository.VagaRepository.class).findById(id).orElseThrow().getUrl());
    }
    @Test void criaReleAdicionaTrocaRemoveNosDoisPapeis() throws Exception {
        var dono=entrar(mentora("APROVADA")); var administrador=entrar(new Ator(admin,"admin-block4@example.test","administradores"));
        for(var c:List.of(dono,administrador)) {
            long id=criar(c,null); rele(c,id,null);
            String limite="https://example.com/"+"a".repeat(980);
            assertEquals(200,atualizar(c,id,limite).statusCode()); rele(c,id,limite);
            String troca="https://careers.example.com/jobs/42?lang=pt#apply";
            assertEquals(200,atualizar(c,id,troca).statusCode()); rele(c,id,troca);
            var lista=c.pedir("GET","/vagas",null,null); assertEquals(200,lista.statusCode()); assertTrue(lista.body().contains(troca));
            assertEquals(200,atualizar(c,id,"").statusCode()); rele(c,id,null);
            long comUrl=criar(c,troca); rele(c,comUrl,troca);
            assertEquals(200,atualizar(c,comUrl,null).statusCode()); rele(c,comUrl,null);
        }
    }
    @Test void corpusHttpNaoPersisteInvalidosNemDestroiLinkExistente() throws Exception {
        var c=entrar(mentora("APROVADA")); String url="https://example.com/jobs"; long id=criar(c,url);
        for(String invalida:VagaUrlTests.invalidas().toList()) {
            assertEquals(400,c.post("/vagas",vaga(invalida)).statusCode(),invalida);
            assertEquals(400,atualizar(c,id,invalida).statusCode(),invalida); rele(c,id,url);
        }
        assertEquals(1,jdbc.queryForObject("select count(*) from vaga where autor_id=? and autor_role='mentoras'",Integer.class,
            app.getBean(com.solucao.hipatec.repository.VagaRepository.class).findById(id).orElseThrow().getAutorId()));
    }
    @Test void autoriaCsrfAnonimaEstudanteEAdminSemExcecao() throws Exception {
        var c=entrar(mentora("APROVADA")); var outra=entrar(mentora("APROVADA"));
        var adm=entrar(new Ator(admin,"admin-block4@example.test","administradores"));
        String email=UUID.randomUUID()+"@example.test";
        int eid=jdbc.queryForObject("insert into estudante(email,senha) values (?,?) returning id",Integer.class,email,hash);
        var estudante=entrar(new Ator(eid,email,"estudantes"));
        long id=criar(c,"https://example.com/job"); long aid=criar(adm,null);
        for(var outro:List.of(outra,adm,estudante)) assertEquals(403,atualizar(outro,id,"https://example.com/evil").statusCode());
        assertEquals(403,atualizar(c,aid,"https://example.com/evil").statusCode());
        assertEquals(403,estudante.post("/vagas",vaga(null)).statusCode());
        assertEquals(401,new Cliente().get("/vagas/"+id));
        assertEquals(401,new Cliente().post("/vagas",vaga(null)).statusCode());
        for(var metodo:List.of("POST","PUT")) {
            String path=metodo.equals("POST")?"/vagas":"/vagas/"+id;
            assertEquals(403,c.pedir(metodo,path,JSON.writeValueAsString(vaga(null)),null).statusCode());
            assertEquals(403,c.pedir(metodo,path,JSON.writeValueAsString(vaga(null)),"invalido").statusCode());
        }
        rele(c,id,"https://example.com/job");
    }
    @Test void legadoInvalidoSemLinkMantemDetalhesEPermiteRemocao() throws Exception {
        var c=entrar(mentora("APROVADA")); long id=criar(c,null);
        jdbc.update("update vaga set url='javascript:alert(1)' where id=?",id);
        var r=c.pedir("GET","/vagas/"+id,null,null);
        assertEquals(200,r.statusCode()); var j=JSON.readTree(r.body());
        assertTrue(j.get("url").isNull()); assertEquals("Descrição preservada",j.get("descricao").asText());
        assertFalse(c.pedir("GET","/vagas",null,null).body().contains("javascript:"));
        assertEquals(200,atualizar(c,id,"").statusCode()); rele(c,id,null);
    }
}
