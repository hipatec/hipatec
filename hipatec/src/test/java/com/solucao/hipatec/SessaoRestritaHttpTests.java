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
class SessaoRestritaHttpTests {
    static final String SENHA = "SinteticaBlock4!";
    static final ObjectMapper JSON = new ObjectMapper();
    final String schema = "block4_" + UUID.randomUUID().toString().replace("-", "");
    String baseJdbc, base, hash; ConfigurableApplicationContext app; JdbcTemplate jdbc; int admin;
    Clock inicio;
    @BeforeAll void iniciar() throws Exception {
        baseJdbc = Objects.requireNonNull(System.getenv("HIPATEC_TEST_POSTGRES_JDBC_URL"), "Banco descartável obrigatório");
        assertTrue(java.util.Set.of("jdbc:postgresql://127.0.0.1:19839/hipatec_test_4261126", "jdbc:postgresql://127.0.0.1:19841/hipatec_test_6261126","jdbc:postgresql://127.0.0.1:19847/hipatec_test_7261126").contains(baseJdbc));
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
        app = SessaoRestritaLocal.iniciar(baseJdbc + "?currentSchema=" + schema, 0);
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

    @Test void tresEstadosMinimosEExclusaoPropria() throws Exception {
        for(var estado:List.of("PENDENTE","RECUSADA","REVOGADA")) {
            var a=mentora(estado); var outro=mentora("PENDENTE"); var c=new Cliente();
            var resposta=c.login(a,SENHA); assertEquals(200,resposta.statusCode());
            var json=JSON.readTree(resposta.body()); assertEquals(estado,json.get("situacao").asText());
            assertEquals("EXCLUSAO_RESTRITA",json.get("escopo").asText()); assertFalse(json.has("id")); assertFalse(json.has("role")); assertFalse(json.has("senhaHash"));
            assertEquals(200,c.get("/auth/restrita"));
            var corpo=new HashMap<String,Object>(exclusao(SENHA)); corpo.put("id",outro.id()); corpo.put("role","estudantes");
            assertEquals(204,c.post("/auth/restrita/excluir",corpo).statusCode());
            assertEquals(0,jdbc.queryForObject("select count(*) from mentora where id=?",Integer.class,a.id()));
            assertEquals(1,jdbc.queryForObject("select count(*) from conta_excluida where origem='mentora' and origem_id=?",Integer.class,a.id()));
            assertEquals(1,jdbc.queryForObject("select count(*) from mentora where id=?",Integer.class,outro.id()));
            assertEquals(401,c.get("/auth/restrita")); assertEquals(204,c.post("/auth/logout",Map.of()).statusCode());
        }
    }
    @Test void senhaIncorretaNaoRevelaEstadoEConfirmacaoReautentica() throws Exception {
        var a=mentora("RECUSADA"); var c=new Cliente(); var erro=c.login(a,"errada");
        assertEquals(401,erro.statusCode()); assertFalse(erro.body().contains("RECUSADA"));
        assertEquals(401,c.get("/auth/restrita")); assertEquals(200,c.login(a,SENHA).statusCode());
        assertEquals(403,c.post("/auth/restrita/excluir",exclusao("errada")).statusCode());
        assertEquals(400,c.post("/auth/restrita/excluir",Map.of("senha",SENHA,"confirmacao","excluir")).statusCode());
        assertEquals(1,jdbc.queryForObject("select count(*) from mentora where id=?",Integer.class,a.id()));
    }
    // Este bootstrap parcial não registra Post/Vaga/Perfil/Onboarding: estes caminhos
    // provam isolamento do middleware, não execução dos respectivos controllers.
    @Test void isolamentoDenyDefaultEmTodasFamiliasEVerbos() throws Exception {
        var c=entrar(mentora("PENDENTE")); String token=c.csrf();
        for(var path:List.of("/auth/session","/auth/conta/excluir","/auth/conta/excluir-sem-sessao","/perfil","/perfil/mentoras/1","/perfil/sugestoes","/perfil/1/seguir","/posts","/posts/1/comment","/mentorias","/mentorias/1","/cursos","/cursos/1/aulas/1/material","/vagas","/vagas/1","/eventos","/eventos/1","/api/onboarding/status","/admin/mentoras","/estudantes","/mentoras","/auth/login","/auth/recuperacao-senha","/rota-futura"))
            for(var method:List.of("GET","POST","PUT","DELETE")) assertEquals(403,c.pedir(method,path,"{}",token).statusCode(),method+" "+path);
        assertEquals(401,new Cliente().post("/auth/conta/excluir-sem-sessao",Map.of()).statusCode());
    }
    @Test void csrfRotacionaESessaoNaoReutilizaId() throws Exception {
        var a=mentora("PENDENTE"); var c=new Cliente(); var antigo=c.csrf();
        assertEquals(200,c.login(a,SENHA).statusCode()); String novo=c.csrf(); assertNotEquals(antigo,novo);
        assertEquals(403,c.pedir("POST","/auth/restrita/excluir",JSON.writeValueAsString(exclusao(SENHA)),antigo).statusCode());
        assertEquals(403,c.pedir("POST","/auth/restrita/excluir","{}",null).statusCode());
        var cookie=c.cookies.getCookieStore().getCookies().stream().filter(x->x.getName().equals("JSESSIONID")).findFirst().orElseThrow(); assertTrue(cookie.isHttpOnly());
        assertEquals(204,c.post("/auth/logout",Map.of()).statusCode());
        assertEquals(200,c.login(a,SENHA).statusCode());
        assertNotEquals(cookie.getValue(),c.cookies.getCookieStore().getCookies().stream().filter(x->x.getName().equals("JSESSIONID")).findFirst().orElseThrow().getValue());
    }
    @Test void corsRestritaPermiteSomenteOrigemMetodoECabecalhosDoContrato() throws Exception {
        var c=entrar(mentora("PENDENTE"));
        for (String origem : List.of("http://127.0.0.1:15024", "https://nao-autorizado.example")) {
            for (String metodo : List.of("POST", "PATCH")) {
                for (String cabecalho : List.of("content-type,x-xsrf-token", "authorization")) {
                    var req=HttpRequest.newBuilder(URI.create(base+"/auth/restrita/excluir"))
                        .header("Origin",origem).header("Access-Control-Request-Method",metodo)
                        .header("Access-Control-Request-Headers",cabecalho).method("OPTIONS",HttpRequest.BodyPublishers.noBody()).build();
                    var r=c.http.send(req,HttpResponse.BodyHandlers.ofString());
                    boolean permitido=origem.equals("http://127.0.0.1:15024") && metodo.equals("POST") && cabecalho.startsWith("content-type");
                    assertEquals(permitido ? 200 : 403,r.statusCode());
                    assertEquals(permitido ? origem : "",r.headers().firstValue("Access-Control-Allow-Origin").orElse(""));
                    if(permitido) assertEquals("true",r.headers().firstValue("Access-Control-Allow-Credentials").orElseThrow());
                }
            }
        }
        assertEquals(200,c.get("/auth/restrita"));
        assertEquals(403,c.pedir("POST","/auth/restrita/excluir","{}",null).statusCode());
    }

    @Test void cookiesSecureSameSiteNoneNoServidorReal() throws Exception {
        // Servidor descartável separado; HTTP inspeciona Set-Cookie. Não simula aceitação TLS pelo browser.
        try(var secure=SessaoRestritaLocal.iniciar(baseJdbc+"?currentSchema="+schema,0,true)) {
            int port=((org.springframework.boot.web.server.context.WebServerApplicationContext)secure).getWebServer().getPort();
            String url="http://127.0.0.1:"+port;
            var http=HttpClient.newHttpClient();
            var csrf=http.send(HttpRequest.newBuilder(URI.create(url+"/auth/csrf")).build(),HttpResponse.BodyHandlers.ofString());
            String cookie=csrf.headers().allValues("Set-Cookie").stream().filter(x->x.startsWith("XSRF-TOKEN=")).findFirst().orElseThrow();
            assertTrue(cookie.contains("Secure")); assertTrue(cookie.contains("SameSite=None")); assertFalse(cookie.contains("HttpOnly"));
            var a=mentora("PENDENTE");
            var login=http.send(HttpRequest.newBuilder(URI.create(url+"/auth/login"))
                .header("Content-Type","application/json").header("Cookie",cookie.split(";",2)[0])
                .header("X-XSRF-TOKEN",JSON.readTree(csrf.body()).get("token").asText())
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(Map.of("role",a.role(),"email",a.email(),"senha",SENHA)))).build(),HttpResponse.BodyHandlers.ofString());
            assertEquals(200,login.statusCode());
            String session=login.headers().allValues("Set-Cookie").stream().filter(x->x.startsWith("JSESSIONID=")).findFirst().orElseThrow();
            assertTrue(session.contains("Secure")); assertTrue(session.contains("HttpOnly")); assertTrue(session.contains("SameSite=None"));
        }
    }

    @Test void expiracaoAbsolutaMesmoComAtividade() throws Exception {
        var c=entrar(mentora("PENDENTE"));
        ReflectionTestUtils.setField(app.getBean(Acesso.class),"clock",Clock.offset(inicio,Duration.ofSeconds(299)));
        assertEquals(200,c.get("/auth/restrita"));
        ReflectionTestUtils.setField(app.getBean(Acesso.class),"clock",Clock.offset(inicio,Duration.ofSeconds(300)));
        assertEquals(401,c.get("/auth/restrita")); assertEquals(204,c.post("/auth/logout",Map.of()).statusCode());
    }
    @Test void senhaAlteradaInvalidaELogoutAnonimoComCsrf() throws Exception {
        var a=mentora("PENDENTE"); var c=entrar(a);
        jdbc.update("update mentora set senha=? where id=?", "{bcrypt}"+new BCryptPasswordEncoder(4).encode("OutraSenha!"), a.id());
        assertEquals(401,c.get("/auth/restrita")); assertEquals(204,c.post("/auth/logout",Map.of()).statusCode());
        var anonimo=new Cliente(); assertEquals(403,anonimo.pedir("POST","/auth/logout","{}",null).statusCode());
        assertEquals(204,anonimo.post("/auth/logout",Map.of()).statusCode()); assertEquals(204,anonimo.post("/auth/logout",Map.of()).statusCode());
    }
    @Test void transicaoAdminNuncaPromoveENaoRessuscitaSessaoPlena() throws Exception {
        var a=mentora("PENDENTE"); var c=entrar(a); var adm=entrar(new Ator(admin,"admin-block4@example.test","administradores"));
        String path="/admin/mentoras/"+a.id()+"/decisoes";
        assertEquals(200,adm.post(path,Map.of("acao","APROVAR")).statusCode()); assertEquals(401,c.get("/auth/restrita"));
        var plena=entrar(a); assertEquals(200,plena.get("/auth/session"));
        assertEquals(200,adm.post(path,Map.of("acao","REVOGAR","motivo","Sintético")).statusCode());
        assertEquals(200,adm.post(path,Map.of("acao","APROVAR")).statusCode());
        assertEquals(401,plena.get("/auth/session")); assertEquals(204,plena.post("/auth/logout",Map.of()).statusCode());
    }
    @Test void limiteLoginEExclusaoPorOrigemEConta() throws Exception {
        var a=mentora("PENDENTE"); var c=entrar(a);
        for(int i=0;i<20;i++) assertEquals(403,c.post("/auth/restrita/excluir",exclusao("errada")).statusCode());
        assertEquals(429,c.post("/auth/restrita/excluir",exclusao(SENHA)).statusCode());
        var outro=entrar(mentora("PENDENTE")); assertEquals(429,outro.post("/auth/restrita/excluir",exclusao(SENHA)).statusCode());
        var anon=new Cliente();
        for(int i=0;i<18;i++) assertEquals(401,anon.login(a,"errada").statusCode());
        assertEquals(429,anon.login(a,SENHA).statusCode());
    }
    @Test void exclusoesConcorrentesTemUmTombstone() throws Exception {
        var a=mentora("PENDENTE"); var c=entrar(a); var d=entrar(a); String ct=c.csrf(),dt=d.csrf();
        var pool=Executors.newFixedThreadPool(2); var barreira=new CyclicBarrier(2);
        try {
            var tarefas=List.<Callable<Integer>>of(()->{barreira.await();return c.pedir("POST","/auth/restrita/excluir",JSON.writeValueAsString(exclusao(SENHA)),ct).statusCode();},
                ()->{barreira.await();return d.pedir("POST","/auth/restrita/excluir",JSON.writeValueAsString(exclusao(SENHA)),dt).statusCode();});
            var resultados=pool.invokeAll(tarefas); var codigos=List.of(resultados.get(0).get(),resultados.get(1).get());
            assertEquals(1,codigos.stream().filter(x->x==204).count()); assertTrue(codigos.contains(401),codigos.toString());
            assertEquals(1,jdbc.queryForObject("select count(*) from conta_excluida where origem='mentora' and origem_id=?",Integer.class,a.id()));
        } finally {pool.shutdownNow();}
    }
    @Test void decisaoConcorrenteRevalidadaDepoisDaTrava() throws Exception {
        var a=mentora("PENDENTE"); var c=entrar(a); String token=c.csrf();
        var pool=Executors.newSingleThreadExecutor();
        try (var conn=DriverManager.getConnection(baseJdbc+"?currentSchema="+schema,"postgres","")) {
            conn.setAutoCommit(false);
            try(var st=conn.createStatement()) { st.executeQuery("select id from mentora where id="+a.id()+" for update").close(); }
            var futuro=pool.submit(()->c.pedir("POST","/auth/restrita/excluir",JSON.writeValueAsString(exclusao(SENHA)),token).statusCode());
            long prazo=System.nanoTime()+TimeUnit.SECONDS.toNanos(8); boolean bloqueada=false;
            while(System.nanoTime()<prazo) {
                bloqueada=jdbc.queryForObject("select count(*) from pg_stat_activity where datname=current_database() and wait_event_type='Lock' and query like '%mentora%'",Integer.class)>0;
                if(bloqueada) break;
                Thread.sleep(20);
            }
            assertTrue(bloqueada,"O pedido HTTP deve aguardar a trava real da conta");
            try(var st=conn.createStatement()) {
                st.executeUpdate("update mentora set aprovada=true where id="+a.id());
                st.executeUpdate("insert into decisao_mentora(mentora_id,administrador_id,acao) values ("+a.id()+","+admin+",'APROVAR')");
            }
            conn.commit(); assertEquals(401,futuro.get(10,TimeUnit.SECONDS));
            assertEquals(1,jdbc.queryForObject("select count(*) from mentora where id=?",Integer.class,a.id()));
        } finally { pool.shutdownNow(); }
    }

    // Origem TCP real distinta: não confia em X-Forwarded-For enviado pela cliente.
    int loginOutraOrigem(Ator a, String origem) throws Exception {
        return pedirOutraOrigem(new Cliente(), "/auth/login", Map.of("role",a.role(),"email",a.email(),"senha","errada"), origem);
    }
    int pedirOutraOrigem(Cliente c, String caminho, Object dados, String origem) throws Exception {
        String token=c.csrf();
        String cookies=String.join("; ",c.cookies.getCookieStore().getCookies().stream().map(k->k.getName()+"="+k.getValue()).toList());
        byte[] body=JSON.writeValueAsBytes(dados);
        try(var socket=new java.net.Socket()) {
            socket.bind(new InetSocketAddress(origem,0)); socket.connect(new InetSocketAddress("127.0.0.1",URI.create(base).getPort())); socket.setSoTimeout(10000);
            var output=socket.getOutputStream();
            output.write(("POST "+caminho+" HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\nContent-Type: application/json\r\nX-XSRF-TOKEN: "+token+"\r\nCookie: "+cookies+"\r\nContent-Length: "+body.length+"\r\n\r\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII)); output.write(body); output.flush();
            var resposta=new String(socket.getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
            return Integer.parseInt(resposta.split(" ")[1]);
        }
    }
    @Test void limiteDaContaPersisteAoMudarOrigemTcp() throws Exception {
        var a=mentora("PENDENTE");
        for(int i=0;i<20;i++) {
            var identificador=i%2==0 ? a : new Ator(a.id(),"m"+a.id(),a.role());
            assertEquals(401,loginOutraOrigem(identificador,"127.0.0."+(i%2+2)));
        }
        // O limite canônico não revela associação entre email e usuário, mesmo com senha válida.
        for (String alias : List.of(a.email(), "m"+a.id())) {
            for (String senha : List.of("errada", SENHA)) {
                assertEquals(401,pedirOutraOrigem(new Cliente(), "/auth/login",
                    Map.of("role",a.role(),"email",alias,"senha",senha), "127.0.0.4"));
            }
        }
        // Tentativas bloqueadas pela conta ainda consomem a origem: a 21a recebe 429.
        for (int i=4;i<20;i++) assertEquals(401,loginOutraOrigem(mentora("PENDENTE"),"127.0.0.4"));
        assertEquals(429,loginOutraOrigem(mentora("PENDENTE"),"127.0.0.4"));
        // Outra conta na origem nova não herdou o bloqueio da conta anterior.
        assertEquals(401,loginOutraOrigem(mentora("PENDENTE"),"127.0.0.5"));
    }

    @Test void respostaCanonicaEsgotadaIgualACredencialInvalida() throws Exception {
        var a=mentora("PENDENTE");
        var normal=new Cliente().login(a,"errada");
        var esperado=(tools.jackson.databind.node.ObjectNode)JSON.readTree(normal.body()); esperado.remove("timestamp");
        for(int i=1;i<20;i++) assertEquals(401,loginOutraOrigem(i%2==0 ? a : new Ator(a.id(),"m"+a.id(),a.role()),"127.0.0.2"));
        for(String alias:List.of(a.email(),"m"+a.id())) for(String senha:List.of("errada",SENHA)) {
            var c=new Cliente(); var r=c.login(new Ator(a.id(),alias,a.role()),senha);
            assertEquals(normal.statusCode(),r.statusCode());
            assertEquals(normal.headers().firstValue("Content-Type"),r.headers().firstValue("Content-Type"));
            var recebido=(tools.jackson.databind.node.ObjectNode)JSON.readTree(r.body()); recebido.remove("timestamp");
            assertEquals(esperado,recebido); assertEquals(401,c.get("/auth/restrita"));
        }
    }

    @Test void limiteExclusaoDaContaEntreOrigens() throws Exception {
        var c=entrar(mentora("PENDENTE"));
        for(int i=0;i<20;i++) assertEquals(403,pedirOutraOrigem(c,"/auth/restrita/excluir",exclusao("errada"),"127.0.0."+(i%2+2)));
        assertEquals(429,pedirOutraOrigem(c,"/auth/restrita/excluir",exclusao(SENHA),"127.0.0.4"));
        var outra=entrar(mentora("PENDENTE"));
        assertEquals(403,pedirOutraOrigem(outra,"/auth/restrita/excluir",exclusao("errada"),"127.0.0.4"));
    }

    @Test void auxiliaresPlenosNaoAceitamPrincipalRestrito() {
        var a=mentora("PENDENTE"); var acesso=app.getBean(Acesso.class); var principal=acesso.emitirMentora(a.id(),hash);
        var auth=org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(principal,null,
            List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority(UsuarioSessao.RESTRITA)));
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(auth);
        try {
            assertThrows(org.springframework.web.server.ResponseStatusException.class, acesso::atual);
            assertThrows(org.springframework.web.server.ResponseStatusException.class, acesso::perfil);
            assertThrows(org.springframework.web.server.ResponseStatusException.class, ()->acesso.proprio("mentoras",a.id()));
        } finally {org.springframework.security.core.context.SecurityContextHolder.clearContext();}
    }

    @Test void regressaoPlenaEstudanteMentoraAdmin() throws Exception {
        var m=entrar(mentora("APROVADA")); assertEquals(200,m.get("/auth/session")); assertEquals(200,m.get("/cursos")); assertEquals(403,m.get("/auth/restrita"));
        String email=UUID.randomUUID()+"@example.test"; int id=jdbc.queryForObject("insert into estudante(nome,email,senha,versao_credenciais) values ('Sintética',?,?,0) returning id",Integer.class,email,hash);
        var e=entrar(new Ator(id,email,"estudantes")); assertEquals(200,e.get("/auth/session")); assertEquals(403,e.get("/admin/mentoras"));
        var adm=entrar(new Ator(admin,"admin-block4@example.test","administradores")); assertEquals(200,adm.get("/admin/mentoras")); assertEquals(403,adm.get("/auth/restrita"));
    }
}
