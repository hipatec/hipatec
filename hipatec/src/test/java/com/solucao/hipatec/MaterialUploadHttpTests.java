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
class MaterialUploadHttpTests {
    static final String SENHA = "SinteticaBlock4!";
    static final ObjectMapper JSON = new ObjectMapper();
    final String schema = "block7_http_" + UUID.randomUUID().toString().replace("-", "");
    String baseJdbc, base, hash; ConfigurableApplicationContext app; JdbcTemplate jdbc; int admin;
    Clock inicio;
    Path files,library,uploads;
    com.google.firebase.FirebaseApp firebase;
    @BeforeAll void iniciar() throws Exception {
        baseJdbc = Objects.requireNonNull(System.getenv("HIPATEC_TEST_POSTGRES_JDBC_URL"), "Banco descartável obrigatório");
        assertTrue(baseJdbc.matches("jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/hipatec_test_[0-9]+"), "Only disposable local test database");
        files=Files.createTempDirectory("block7-http-");library=Files.createDirectory(files.resolve("library"));uploads=Files.createDirectory(files.resolve("private"));
        Files.setPosixFilePermissions(uploads,java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"));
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
        if(com.google.firebase.FirebaseApp.getApps().isEmpty()) {
            assertTrue(Objects.toString(System.getenv("FIREBASE_DATABASE_EMULATOR_HOST"),"").matches("127\\.0\\.0\\.1:[0-9]+"));
            firebase=com.google.firebase.FirebaseApp.initializeApp(com.google.firebase.FirebaseOptions.builder()
                .setCredentials(com.google.auth.oauth2.GoogleCredentials.create(new com.google.auth.oauth2.AccessToken("owner",new java.util.Date(Long.MAX_VALUE))))
                .setProjectId("demo-block7-http").setDatabaseUrl("http://"+System.getenv("FIREBASE_DATABASE_EMULATOR_HOST")+"?ns=demo-"+schema.replace('_','-')).build());
        }
        app = iniciar(baseJdbc + "?currentSchema=" + schema, 0);
        jdbc = app.getBean(JdbcTemplate.class);
        base = "http://127.0.0.1:" + ((org.springframework.boot.web.server.context.WebServerApplicationContext)app).getWebServer().getPort();
        hash = "{bcrypt}" + app.getBean(BCryptPasswordEncoder.class).encode(SENHA);
        admin = jdbc.queryForObject("insert into administrador(email,senha) values ('admin-block4@example.test',?) returning id",Integer.class,hash);
    }
    @BeforeEach void limitesDaTentativa() {
        ReflectionTestUtils.setField(app.getBean(com.solucao.hipatec.service.MaterialUploadService.class), "rate", new LimiteTentativas());
        ReflectionTestUtils.setField(app.getBean(SessaoController.class), "tentativas", new LimiteTentativas());
        inicio = Clock.fixed(Instant.now(), ZoneOffset.UTC);
        ReflectionTestUtils.setField(app.getBean(Acesso.class), "clock", inicio);
    }
    @AfterAll void fechar() throws Exception {
        if (app != null) app.close();
        if(firebase!=null)firebase.delete();
        if(files!=null)try(var paths=Files.walk(files)){for(var p:paths.sorted(Comparator.reverseOrder()).toList())Files.delete(p);}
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


    ConfigurableApplicationContext iniciar(String url, int port) {
        return new org.springframework.boot.SpringApplication(Block7Laboratorio.Config.class).run(
            "--spring.config.location=optional:classpath:/block7-http-isolated.properties",
            "--spring.datasource.url="+url,"--spring.datasource.username=postgres","--spring.datasource.password=",
            "--spring.datasource.driver-class-name=org.postgresql.Driver","--spring.jpa.hibernate.ddl-auto=validate",
            "--server.address=127.0.0.1","--server.port="+port,
            "--server.servlet.session.cookie.secure=false","--server.servlet.session.cookie.same-site=lax",
            "--spring.jpa.open-in-view=false",
            "--hipatec.materiais.diretorio="+library,"--hipatec.uploads.diretorio="+uploads,
            "--hipatec.firebase.enabled=false","--hipatec.posts.enabled=false");
    }
    int course(Cliente c) throws Exception {
        var r=c.post("/cursos",Map.of("titulo","HTTP material","formato","Online","requisicaoId",UUID.randomUUID().toString()));
        assertEquals(201,r.statusCode(),r.body());return JSON.readTree(r.body()).get("id").asInt();
    }
    HttpResponse<byte[]> multipart(Cliente c,String method,String path,String field,byte[] bytes,String mime,boolean csrf) throws Exception {
        String boundary="block7boundary";
        byte[] prefix=("--"+boundary+"\r\nContent-Disposition: form-data; name=\""+field+"\"; filename=\"material.bin\"\r\nContent-Type: "+mime+"\r\n\r\n").getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] suffix=("\r\n--"+boundary+"--\r\n").getBytes(java.nio.charset.StandardCharsets.UTF_8);
        // Client and server share this test JVM: do not duplicate the entire large body.
        var body=HttpRequest.BodyPublishers.concat(HttpRequest.BodyPublishers.ofByteArray(prefix),
            HttpRequest.BodyPublishers.ofByteArray(bytes),HttpRequest.BodyPublishers.ofByteArray(suffix));
        assertEquals((long)prefix.length+bytes.length+suffix.length,body.contentLength());
        var b=HttpRequest.newBuilder(URI.create(base+path)).timeout(Duration.ofSeconds(60)).header("Content-Type","multipart/form-data; boundary="+boundary);
        if(csrf)b.header("X-XSRF-TOKEN",c.csrf());
        return c.http.send(b.method(method,body).build(),HttpResponse.BodyHandlers.ofByteArray());
    }
    String uploadPath(int course,long version,String key,String type,byte[] bytes) throws Exception {
        return "/material-upload?curso="+course+"&versao="+version+"&intencao="+key+"&tipo="+type+"&sha256="+MaterialUploadTests.sha(bytes);
    }
    HttpResponse<byte[]> upload(Cliente c,int course,long version,String key,byte[] bytes,String type) throws Exception {
        return multipart(c,"POST",uploadPath(course,version,key,type,bytes),"arquivo",bytes,type.equals("PDF")?"application/pdf":"video/mp4",true);
    }
    tools.jackson.databind.JsonNode ok(HttpResponse<byte[]> r,int status) {
        assertEquals(status,r.statusCode(),new String(r.body()));return status!=200 || r.body().length==0?null:JSON.readTree(r.body());
    }
    tools.jackson.databind.JsonNode save(Cliente c,int id,Object body) throws Exception {
        var r=c.pedir("PUT","/cursos/"+id,JSON.writeValueAsString(body),c.csrf());assertEquals(200,r.statusCode(),r.body());return JSON.readTree(r.body());
    }
    tools.jackson.databind.JsonNode bind(Cliente c,int id,String reference) throws Exception {
        return save(c,id,Map.of("titulo","Rascunho preservado","versao",0,"publicado",true,"modulos",List.of(Map.of("titulo","M","aulas",List.of(Map.of("titulo","PDF","tipo","PDF","link",reference))))));
    }
    HttpResponse<byte[]> download(Cliente c,String method,String path,String range) throws Exception {
        var b=HttpRequest.newBuilder(URI.create(base+path)).timeout(Duration.ofSeconds(20));if(range!=null)b.header("Range",range);
        return c.http.send(b.method(method,HttpRequest.BodyPublishers.noBody()).build(),HttpResponse.BodyHandlers.ofByteArray());
    }
    String material(int id,tools.jackson.databind.JsonNode saved) {return "/cursos/"+id+"/aulas/"+saved.get("modulos").get(0).get("aulas").get(0).get("id").asInt()+"/material";}
    @Test void realisticUploadActionsIdempotencyAndLegacyGetRange() throws Exception {
        var c=entrar(mentora("APROVADA"));int id=course(c);byte[] pdf=RealisticPdfFixture.create("GoTo");String key=UUID.randomUUID().toString();
        var receipt=ok(upload(c,id,0,key,pdf,"PDF"),200);
        assertEquals(receipt,ok(upload(c,id,0,key,pdf,"PDF"),200));
        var status=c.pedir("GET","/material-upload?curso="+id+"&intencao="+key,null,null);assertEquals(200,status.statusCode());assertEquals(receipt,JSON.readTree(status.body()));
        byte[] changed=Arrays.copyOf(pdf,pdf.length+1);changed[pdf.length]=' ';
        ok(upload(c,id,0,key,changed,"PDF"),409);
        assertEquals(receipt,JSON.readTree(c.pedir("GET","/material-upload?curso="+id+"&intencao="+key,null,null).body()));
        for(String action:List.of("URI","Launch","JavaScript"))ok(upload(c,id,0,UUID.randomUUID().toString(),RealisticPdfFixture.create(action),"PDF"),415);
        var saved=bind(c,id,receipt.get("referencia").asText());String url=material(id,saved);
        assertArrayEquals(pdf,download(c,"GET",url,null).body());
        assertArrayEquals(Arrays.copyOf(pdf,8),download(c,"GET",url,"bytes=0-7").body());
        // Existing library with hyperlink and form retains its original read policy.
        byte[] legacy;
        try(var doc=org.apache.pdfbox.Loader.loadPDF(RealisticPdfFixture.create("URI"))) {
            doc.getDocumentCatalog().setAcroForm(new org.apache.pdfbox.pdmodel.interactive.form.PDAcroForm(doc));
            var out=new java.io.ByteArrayOutputStream();doc.save(out);legacy=out.toByteArray();
        }
        Files.createDirectory(library.resolve(""+id));Files.write(library.resolve(id+"/legacy.pdf"),legacy);
        ((tools.jackson.databind.node.ObjectNode)saved.get("modulos").get(0).get("aulas").get(0)).put("link","material:legacy.pdf");save(c,id,saved);
        var get=download(c,"GET",url,null);assertEquals(200,get.statusCode());assertArrayEquals(legacy,get.body());assertEquals("application/pdf",get.headers().firstValue("Content-Type").orElseThrow());
        var range=download(c,"GET",url,"bytes=0-7");assertEquals(206,range.statusCode());assertArrayEquals(Arrays.copyOf(legacy,8),range.body());
        assertEquals("bytes 0-7/"+legacy.length,range.headers().firstValue("Content-Range").orElseThrow());
    }
    @RepeatedTest(4) void realParserExactLimitsMimeAndOldDispatcher(RepetitionInfo repetition) throws Exception {
        var c=entrar(mentora("APROVADA"));int id=course(c);byte[] pdf=RealisticPdfFixture.create(null);
        byte[] full=Arrays.copyOf(pdf,10*1024*1024);Arrays.fill(full,pdf.length,full.length,(byte)' ');
        byte[] mp4=Files.readAllBytes(Path.of("src/test/resources/block7/aula.mp4"));byte[] video=Arrays.copyOf(mp4,32*1024*1024);
        java.nio.ByteBuffer.wrap(video,mp4.length,8).putInt(video.length-mp4.length).put("free".getBytes());
        // Repeat both orders on the same client, including a valid 32 MiB upload after 413.
        for(String type:repetition.getCurrentRepetition()%2==1?List.of("PDF","VIDEO"):List.of("VIDEO","PDF")) {
            byte[] bytes=type.equals("PDF")?full:video;
            var receipt=ok(upload(c,id,0,UUID.randomUUID().toString(),bytes,type),200);
            assertEquals(bytes.length,receipt.get("tamanho").asLong());
            assertEquals(MaterialUploadTests.sha(bytes),receipt.get("sha256").asText());
            ok(upload(c,id,0,UUID.randomUUID().toString(),Arrays.copyOf(bytes,bytes.length+1),type),413);
        }
        ok(upload(c,id,0,UUID.randomUUID().toString(),video,"VIDEO"),200);
        ok(multipart(c,"POST",uploadPath(id,0,UUID.randomUUID().toString(),"PDF",pdf),"arquivo",pdf,"text/html",true),415);
        ok(upload(c,id,0,UUID.randomUUID().toString(),"invalid".getBytes(),"PDF"),415);
        byte[] large=new byte[6*1024*1024+1];
        for(String path:List.of("/posts","/perfil/mentoras/1","/cursos/"+id+"/capa","/posts/invalid/comment")) {
            var r=multipart(c,path.startsWith("/perfil")||path.endsWith("/capa")?"PUT":"POST",path,"imagem",large,"image/jpeg",true);
            assertEquals(413,r.statusCode(),path);
        }
    }
    @Test void authorizationCsrfRangeAndCredentialRevocation() throws Exception {
        var actor=mentora("APROVADA");var c=entrar(actor);int id=course(c);byte[] pdf=RealisticPdfFixture.create(null);
        var other=entrar(mentora("APROVADA"));var restricted=entrar(mentora("PENDENTE"));var adm=entrar(new Ator(admin,"admin-block4@example.test","administradores"));
        String key=UUID.randomUUID().toString();
        long before;try(var paths=Files.list(uploads)){before=paths.filter(p->p.toString().endsWith(".reserve")).count();}
        ok(upload(new Cliente(),id,0,key,pdf,"PDF"),401);
        for(var denied:List.of(other,restricted,adm))ok(upload(denied,id,0,key,pdf,"PDF"),403);
        ok(multipart(c,"POST",uploadPath(id,0,key,"PDF",pdf),"arquivo",pdf,"application/pdf",false),403);
        try(var paths=Files.list(uploads)){assertEquals(before,paths.filter(p->p.toString().endsWith(".reserve")).count());}
        var r=ok(upload(c,id,0,key,pdf,"PDF"),200);var saved=bind(c,id,r.get("referencia").asText());String url=material(id,saved);
        for(var denied:List.of(other,restricted,adm))for(String method:List.of("GET","HEAD"))assertEquals(403,download(denied,method,url,"bytes=0-7").statusCode());
        assertEquals(200,other.pedir("PUT","/cursos/"+id+"/inscricao","{}",other.csrf()).statusCode());
        var range=download(other,"GET",url,"bytes=0-7");assertEquals(206,range.statusCode());assertArrayEquals(Arrays.copyOf(pdf,8),range.body());
        var head=download(other,"HEAD",url,"bytes=0-7");assertEquals(206,head.statusCode());assertEquals(0,head.body().length);assertEquals("8",head.headers().firstValue("Content-Length").orElseThrow());
        for(String invalid:List.of("bytes=999999-","bytes=7-2","bytes=0-1,3-4"))assertEquals(416,download(other,"GET",url,invalid).statusCode());
        assertEquals(200,other.pedir("DELETE","/cursos/"+id+"/inscricao",null,other.csrf()).statusCode());assertEquals(403,download(other,"GET",url,null).statusCode());
        var password=c.post("/perfil/mentoras/"+actor.id(),Map.of("senhaAtual",SENHA,"novaSenha","OutraSinteticaBlock7!","confirmacao","OutraSinteticaBlock7!"));
        assertEquals(204,password.statusCode(),password.body());
        for(String method:List.of("HEAD","GET"))assertEquals(401,download(c,method,url,"bytes=0-7").statusCode());
    }
    void ageReservations() throws Exception {
        try(var entries=Files.list(uploads)){for(var path:entries.filter(p->p.toString().endsWith(".reserve")).toList()) {
            var props=new Properties();try(var in=Files.newInputStream(path)){props.load(in);}props.setProperty("created","0");try(var out=Files.newOutputStream(path)){props.store(out,"");}
        }}
    }
    tools.jackson.databind.JsonNode reconcile(Cliente c,int id,long version) throws Exception {
        var r=c.post("/material-upload?curso="+id+"&versao="+version+"&acao=conciliar",Map.of());assertEquals(200,r.statusCode(),r.body());return JSON.readTree(r.body());
    }
    @Test void quotaReplacementReconciliationBoundedPreservesReferencesAndReservations() throws Exception {
        var c=entrar(mentora("APROVADA"));int id=course(c);byte[] pdf=RealisticPdfFixture.create(null);
        var storage=app.getBean(com.solucao.hipatec.service.MaterialUploadStorage.class);
        ReflectionTestUtils.setField(storage,"courseQuota",2L*pdf.length);
        try {
            String original=UUID.randomUUID().toString(), replacement=UUID.randomUUID().toString();
            var first=ok(upload(c,id,0,original,pdf,"PDF"),200);var next=ok(upload(c,id,0,replacement,pdf,"PDF"),200);
            var saved=bind(c,id,next.get("referencia").asText());String url=material(id,saved);
            ok(upload(c,id,1,UUID.randomUUID().toString(),pdf,"PDF"),507);
            var young=reconcile(c,id,1);assertEquals(0,young.get("removidos").asInt());assertEquals(2L*pdf.length,young.get("bytesReservados").asLong());assertEquals(24,young.get("carenciaHoras").asInt());
            ageReservations();var freed=reconcile(c,id,1);assertEquals(1,freed.get("removidos").asInt());assertEquals(pdf.length,freed.get("bytesReservados").asLong());
            assertArrayEquals(pdf,download(c,"GET",url,null).body());
            ok(upload(c,id,1,UUID.randomUUID().toString(),pdf,"PDF"),200);
            assertEquals(0,reconcile(c,id,1).get("removidos").asInt());
            assertEquals(409,upload(c,id,1,original,pdf,"PDF").statusCode());
        } finally {ReflectionTestUtils.setField(storage,"courseQuota",128L*1024*1024);}
    }
    @Test void uncertainAckAndFilesystem503ResumeSameIntentWithoutChangingHash() throws Exception {
        var c=entrar(mentora("APROVADA"));int id=course(c);byte[] pdf=RealisticPdfFixture.create(null);String key=UUID.randomUUID().toString();
        var receipt=ok(upload(c,id,0,key,pdf,"PDF"),200);
        // Received bytes with lost ACK: status/readback recovers the original receipt.
        assertEquals(receipt,JSON.readTree(c.pedir("GET","/material-upload?curso="+id+"&intencao="+key,null,null).body()));
        Path blob=uploads.resolve(receipt.get("referencia").asText().substring(10,74)+".blob");
        Files.delete(blob);Files.createSymbolicLink(blob,uploads.resolve("missing-test-target"));
        ok(upload(c,id,0,key,pdf,"PDF"),503);
        assertEquals(pdf.length,app.getBean(com.solucao.hipatec.service.MaterialUploadStorage.class).reservedBytes(id));
        Files.delete(blob);
        byte[] changed=Arrays.copyOf(pdf,pdf.length+1);changed[pdf.length]=' ';
        ok(upload(c,id,0,key,changed,"PDF"),409);
        assertEquals(receipt,ok(upload(c,id,0,key,pdf,"PDF"),200));
        var saved=bind(c,id,receipt.get("referencia").asText());ageReservations();
        assertEquals(0,reconcile(c,id,1).get("removidos").asInt());
        assertArrayEquals(pdf,download(c,"GET",material(id,saved),null).body());
    }

}
