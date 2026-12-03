package com.solucao.hipatec;

import com.google.firebase.*;
import com.google.firebase.database.*;
import com.google.auth.oauth2.*;
import com.solucao.hipatec.model.*;
import com.solucao.hipatec.repository.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import tools.jackson.databind.json.JsonMapper;
import java.net.*;
import java.net.http.*;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** HTTP real, sessão real, PostgreSQL descartável e SDK contra emulador RTDB. Nenhum mock de armazenamento. */
class ComentarioMidiaHttpTests {
    final String schema="midia_"+UUID.randomUUID().toString().replace("-","");
    String jdbc() { return Objects.requireNonNull(System.getenv("HIPATEC_BLOCK6_TEST_JDBC")); }
    boolean upgrade;
    void preparar() throws Exception {
        assertTrue(java.util.Set.of("jdbc:postgresql://127.0.0.1:19841/hipatec_test_6261126","jdbc:postgresql://127.0.0.1:19847/hipatec_test_7261126").contains(jdbc()));
        try(var c=java.sql.DriverManager.getConnection(jdbc(),"postgres","");var st=c.createStatement()) { st.execute("CREATE SCHEMA "+schema); }
        try(var c=java.sql.DriverManager.getConnection(jdbc()+"?currentSchema="+schema,"postgres","");var st=c.createStatement()) {
            st.execute(java.nio.file.Files.readString(Path.of("src/test/resources/integracao-real-legado.sql")));
            try(var files=java.nio.file.Files.list(Path.of("../database/migrations"))) {
                // This fixture models the legacy product schema used by this HTTP test.
                // B+ candidates are reconciled only from the observed Neon catalogue by
                // DomainSchemaPostgresHttpGateTests; applying them after superseded
                // historical migrations creates intentional-contract drift, not a
                // production-like migration path.
                for(var file:files.filter(p -> p.toString().endsWith(".sql")
                        && !p.getFileName().toString().startsWith("20261203_")).sorted().toList()) {
                    if(upgrade && file.getFileName().toString().equals("20261126_comentario_midia.sql")) {
                        try(var r=st.executeQuery("select count(*) from information_schema.tables where table_schema='"+schema+"' and table_name='comentario_midia'")) {r.next();assertEquals(0,r.getInt(1));}
                        st.execute("update mentoria set descricao='Legado preservado no upgrade' where id=1");
                    }
                    st.execute(java.nio.file.Files.readString(file));
                }
                if(upgrade) try(var r=st.executeQuery("select descricao from mentoria where id=1")) {r.next();assertEquals("Legado preservado no upgrade",r.getString(1));}
            }
            st.execute(java.nio.file.Files.readString(Path.of("sql/vaga-autoria.sql")));
        }
    }
    final JsonMapper json=JsonMapper.builder().build();
    boolean atrasarAck;
    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods=false)
    @org.springframework.context.annotation.Import(IntegracaoRealLocal.Config.class)
    static class Falhas {
        @org.springframework.context.annotation.Bean
        org.springframework.boot.web.servlet.FilterRegistrationBean<jakarta.servlet.Filter> atrasoRotulado() {
            var bean=new org.springframework.boot.web.servlet.FilterRegistrationBean<jakarta.servlet.Filter>();
            bean.setFilter((request,response,chain)-> {
                chain.doFilter(request,response);
                if("true".equals(((jakarta.servlet.http.HttpServletRequest)request).getHeader("X-Block6-Delay-Ack"))) {
                    System.out.println("INJECAO ROTULADA: atrasar ACK HTTP após handler real");
                    try { Thread.sleep(1200); } catch(InterruptedException e) { Thread.currentThread().interrupt(); throw new java.io.IOException(e); }
                }
            }); return bean;
        }
    }
    ConfigurableApplicationContext iniciar(String ddl) {
        return new SpringApplication(Falhas.class).run(
            "--spring.config.location=optional:classpath:/social-isolado.properties",
            "--spring.datasource.url="+jdbc()+"?currentSchema="+schema,
            "--spring.datasource.username=postgres", "--spring.datasource.password=",
            "--spring.datasource.driver-class-name=org.postgresql.Driver", "--spring.jpa.hibernate.ddl-auto="+ddl,
            "--server.address=127.0.0.1", "--server.port=0", "--server.servlet.session.cookie.secure=false",
            "--spring.main.banner-mode=off", "--hipatec.firebase.enabled=false", "--hipatec.posts.enabled=false");
    }
    class Cliente {
        final HttpClient http=HttpClient.newBuilder().cookieHandler(new CookieManager(null,CookiePolicy.ACCEPT_ALL)).build();
        final String base; String csrf;
        Cliente(ConfigurableApplicationContext app) { base="http://127.0.0.1:"+((WebServerApplicationContext)app).getWebServer().getPort(); }
        tools.jackson.databind.JsonNode call(String method,String route,Object body,int status) throws Exception {
            var builder=HttpRequest.newBuilder(URI.create(base+route)).timeout(java.time.Duration.ofSeconds(20));
            if(csrf!=null) builder.header("X-XSRF-TOKEN",csrf);
            if(body!=null) builder.header("Content-Type","application/json");
            var response=http.send(builder.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(),HttpResponse.BodyHandlers.ofString());
            assertEquals(status,response.statusCode(),method+" "+route.replaceAll("[0-9a-f]{8}-[0-9a-f-]{27}","[synthetic-id]"));
            return response.body().isBlank()?json.nullNode():json.readTree(response.body());
        }
        void entrar() throws Exception {
            var token=call("GET","/auth/csrf",null,200); csrf=token.get("token").asText();
            call("POST","/auth/login",Map.of("role","estudantes","email","social024@example.test","senha","Sintetica024!"),200);
            csrf=call("GET","/auth/csrf",null,200).get("token").asText();
        }
    }
    byte[] png(int width,int height) throws Exception {
        var out=new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(width,height,java.awt.image.BufferedImage.TYPE_INT_RGB),"png",out);
        return out.toByteArray();
    }
    HttpResponse<byte[]> upload(Cliente c,String post,String uuid,String parent,byte[] bytes,String mime) throws Exception {
        return upload(c,post,uuid,parent,bytes,mime,"Imagem sintética");
    }
    HttpResponse<byte[]> upload(Cliente c,String post,String uuid,String parent,byte[] bytes,String mime,String texto) throws Exception {
        var out=new java.io.ByteArrayOutputStream(); String boundary="block6Boundary";
        var fields=new LinkedHashMap<String,String>();fields.put("texto",texto);fields.put("requisicaoId",uuid);
        if(parent!=null) fields.put("comentarioPaiId",parent);
        for(var f:fields.entrySet()) out.write(("--"+boundary+"\r\nContent-Disposition: form-data; name=\""+f.getKey()+"\"\r\n\r\n"+f.getValue()+"\r\n").getBytes());
        out.write(("--"+boundary+"\r\nContent-Disposition: form-data; name=\"imagem\"; filename=\"fixture.png\"\r\nContent-Type: "+mime+"\r\n\r\n").getBytes());
        out.write(bytes);out.write(("\r\n--"+boundary+"--\r\n").getBytes());
        var request=HttpRequest.newBuilder(URI.create(c.base+"/posts/"+post+"/comment")).header("Content-Type","multipart/form-data; boundary="+boundary);
        if(c.csrf!=null)request.header("X-XSRF-TOKEN",c.csrf);
        if(atrasarAck) request.header("X-Block6-Delay-Ack","true").timeout(java.time.Duration.ofMillis(500));
        return c.http.send(request.POST(HttpRequest.BodyPublishers.ofByteArray(out.toByteArray())).build(),HttpResponse.BodyHandlers.ofByteArray());
    }
    void status(int expected,HttpResponse<?> response) { assertEquals(expected,response.statusCode()); }
    HttpResponse<byte[]> download(Cliente c,String post,String id) throws Exception {
        return c.http.send(HttpRequest.newBuilder(URI.create(c.base+"/posts/"+post+"/comments/"+id+"/imagem")).GET().build(),HttpResponse.BodyHandlers.ofByteArray());
    }
    @Test void upgradePreservaLegadoEValidaOrm() throws Exception { upgrade=true; uploadPrivadoConcorrenciaValidacaoReinicioEModeracao(); }
    @Test void uploadPrivadoConcorrenciaValidacaoReinicioEModeracao() throws Exception {
        preparar(); assertTrue(java.util.Set.of("127.0.0.1:18924","127.0.0.1:18927").contains(System.getenv("FIREBASE_DATABASE_EMULATOR_HOST")));
        var firebase=FirebaseApp.initializeApp(FirebaseOptions.builder().setCredentials(GoogleCredentials.create(new AccessToken("owner",new Date(Long.MAX_VALUE))))
            .setProjectId("demo-block6").setDatabaseUrl("http://"+System.getenv("FIREBASE_DATABASE_EMULATOR_HOST")+"?ns=demo-block6-"+schema.replace("_","-")).build());
        String post=null,comment=null,uuid=UUID.randomUUID().toString(); byte[] png=png(8,8);
        try {
            try(var app=iniciar("validate")) {
                var conta=new Estudante();conta.setNome("Sintética");conta.setEmail("social024@example.test");
                conta.setSenha("{bcrypt}"+app.getBean(BCryptPasswordEncoder.class).encode("Sintetica024!"));
                conta=app.getBean(EstudanteRepository.class).save(conta);
                var perfil=new Perfil();perfil.setId_estudante(conta.getId());perfil.setUsuario("block6");
                int autor=app.getBean(PerfilRepository.class).save(perfil).getId();
                var c=new Cliente(app);c.entrar();
                String puuid=UUID.randomUUID().toString();post=autor+"-"+puuid;comment=autor+"-"+uuid;
                c.call("POST","/posts",Map.of("conteudo","Alvo bloco6","requisicaoId",puuid),200);
                var restrita=new Mentora();restrita.setNome("Pendente sintética");restrita.setEmail("pending6@example.test");restrita.setAprovada(false);
                restrita.setSenha("{bcrypt}"+app.getBean(BCryptPasswordEncoder.class).encode("Sintetica024!"));app.getBean(MentoraRepository.class).save(restrita);
                var rc=new Cliente(app);rc.csrf=rc.call("GET","/auth/csrf",null,200).path("token").asText();
                rc.call("POST","/auth/login",Map.of("role","mentoras","email","pending6@example.test","senha","Sintetica024!"),200);
                rc.csrf=rc.call("GET","/auth/csrf",null,200).path("token").asText();
                status(403,download(rc,post,comment));status(403,upload(rc,post,uuid,null,png,"image/png"));
                var anon=new Cliente(app);
                status(401,upload(anon,post,uuid,null,png,"image/png"));status(401,download(anon,post,comment));
                String token=c.csrf;c.csrf=null;status(403,upload(c,post,uuid,null,png,"image/png"));c.csrf=token;
                status(400,upload(c,post,uuid,null,"SVG".getBytes(),"image/png"));
                status(400,upload(c,post,uuid,null,png,"image/jpeg"));
                status(400,upload(c,post,uuid,null,png(4097,1),"image/png"));
                status(413,upload(c,post,uuid,null,new byte[5242881],"image/png"));
                status(404,upload(c,post,uuid,"outro-post-pai",png,"image/png"));
                var midia=app.getBean(com.solucao.hipatec.service.ComentarioMidiaService.class);
                org.springframework.test.util.ReflectionTestUtils.setField(midia,"quotaAutor",1L);
                status(507,upload(c,post,uuid,null,png,"image/png"));
                org.springframework.test.util.ReflectionTestUtils.setField(midia,"quotaAutor",20971520L);
                try(var db=java.sql.DriverManager.getConnection(jdbc()+"?currentSchema="+schema,"postgres","");var st=db.createStatement()) {
                    st.execute("ALTER TABLE comentario_midia ADD CONSTRAINT block6_storage_failure CHECK (false) NOT VALID");
                    try { System.out.println("INJECAO ROTULADA: constraint SQL recusa armazenamento");status(500,upload(c,post,uuid,null,png,"image/png")); }
                    finally { st.execute("ALTER TABLE comentario_midia DROP CONSTRAINT block6_storage_failure"); }
                }
                assertEquals("AUSENTE",c.call("GET","/posts/"+post+"/intencoes/"+uuid,null,200).path("status").asText());
                final String target=post;
                var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
                try {
                    var a=pool.submit(()->upload(c,target,uuid,null,png,"image/png"));
                    var b=pool.submit(()->upload(c,target,uuid,null,png,"image/png"));
                    status(200,a.get());status(200,b.get());
                } finally { pool.shutdownNow(); }
                assertEquals(1,c.call("GET","/posts/"+post+"/comments",null,200).size());
                status(409,upload(c,post,uuid,null,png(9,9),"image/png"));
                status(409,upload(c,post,uuid,comment,png,"image/png"));
                var read=download(c,post,comment);status(200,read);assertArrayEquals(png,read.body());
                assertEquals("image/png",read.headers().firstValue("content-type").orElseThrow());
                assertTrue(read.headers().firstValue("cache-control").orElseThrow().contains("no-store"));
                c.call("POST","/posts/"+post+"/comment",Map.of("texto","Imagem sintética","requisicaoId",uuid),409);
                // SQL durable intent count, no second media on double click.
                try(var db=java.sql.DriverManager.getConnection(jdbc()+"?currentSchema="+schema,"postgres","");var st=db.createStatement();var r=st.executeQuery("select count(*) from comentario_midia")) {r.next();assertEquals(1,r.getInt(1));}
            }
            try(var app=iniciar("validate")) {
                var c=new Cliente(app);c.entrar();status(200,download(c,post,comment));status(200,upload(c,post,uuid,null,png,"image/png"));
                String delayed=UUID.randomUUID().toString();
                atrasarAck=true;
                try { upload(c,post,delayed,null,png,"image/png"); fail("ACK deve exceder prazo sintético"); }
                catch(java.net.http.HttpTimeoutException expected) { System.out.println("INJECAO ROTULADA: cliente perdeu ACK"); }
                finally { atrasarAck=false; }
                String delayedComment=comment.substring(0,comment.indexOf("-"))+"-"+delayed;
                for(int n=0;n<20 && !"CONFIRMADA".equals(c.call("GET","/posts/"+post+"/intencoes/"+delayed,null,200).path("status").asText());n++) Thread.sleep(50);
                status(200,upload(c,post,delayed,null,png,"image/png"));status(200,download(c,post,delayedComment));
                String offline=UUID.randomUUID().toString();
                FirebaseDatabase.getInstance().goOffline();
                try {
                    System.out.println("INJECAO ROTULADA: SDK RTDB offline durante upload HTTP real");
                    status(500,upload(c,post,offline,null,png,"image/png"));
                    try(var db=java.sql.DriverManager.getConnection(jdbc()+"?currentSchema="+schema,"postgres","");var q=db.prepareStatement("select bytes from comentario_midia where comentario_id=?")) {
                        q.setString(1,comment);try(var r=q.executeQuery()){assertTrue(r.next());assertArrayEquals(png,r.getBytes(1));}
                    }
                } finally { FirebaseDatabase.getInstance().goOnline(); }
                status(200,upload(c,post,offline,null,png,"image/png"));
                status(200,download(c,post,comment));
                String otherUuid=UUID.randomUUID().toString(), other=comment.substring(0,comment.indexOf("-"))+"-"+otherUuid;
                c.call("POST","/posts",Map.of("conteudo","Outro post real","requisicaoId",otherUuid),200);
                status(404,upload(c,other,UUID.randomUUID().toString(),comment,png,"image/png"));
                status(404,download(c,other,comment));
                String maxId=UUID.randomUUID().toString();byte[] padded=Arrays.copyOf(png,5242880);
                status(200,upload(c,post,maxId,null,padded,"image/png"));
                var sanitized=download(c,post,comment.substring(0,comment.indexOf("-"))+"-"+maxId);
                status(200,sanitized);assertArrayEquals(png,sanitized.body());
                var jpeg=new java.io.ByteArrayOutputStream();
                javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(8,8,java.awt.image.BufferedImage.TYPE_INT_RGB),"jpeg",jpeg);
                String jpgId=UUID.randomUUID().toString();status(200,upload(c,post,jpgId,null,jpeg.toByteArray(),"image/jpeg"));
                var jpg=download(c,post,comment.substring(0,comment.indexOf("-"))+"-"+jpgId);
                status(200,jpg);assertEquals("image/jpeg",jpg.headers().firstValue("content-type").orElseThrow());
                assertNotNull(javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(jpg.body())));
                String reply=UUID.randomUUID().toString();status(200,upload(c,post,reply,comment,png,"image/png"));
                String author=comment.substring(0,comment.indexOf("-"));String rid=author+"-"+reply;
                status(200,download(c,post,rid));
                app.getBean(com.solucao.hipatec.service.PostService.class).moderarComentario(post,comment);
                status(404,download(c,post,comment));status(404,download(c,post,rid));
                status(404,upload(c,post,UUID.randomUUID().toString(),comment,png,"image/png"));
                try(var db=java.sql.DriverManager.getConnection(jdbc()+"?currentSchema="+schema,"postgres","");var st=db.createStatement()) { st.execute("update comentario_midia set criado_em=now()-interval '2 days'"); }
                int removidas=0;
                for(int n=0;n<20;n++) removidas+=app.getBean(com.solucao.hipatec.service.ComentarioMidiaService.class).reconciliar();
                assertEquals(1,removidas);
                // Existing reply reference remains allocated even though its removed parent blocks access.
                assertEquals(0,app.getBean(com.solucao.hipatec.service.ComentarioMidiaService.class).reconciliar());
                status(409,upload(c,post,uuid,null,png,"image/png"));
                String abandoned=UUID.randomUUID().toString(), abandonedId=author+"-"+abandoned;
                try(var db=java.sql.DriverManager.getConnection(jdbc()+"?currentSchema="+schema,"postgres","");var q=db.prepareStatement("insert into comentario_midia(id,post_id,comentario_id,autor_id,intencao_hash,imagem_hash,mime,bytes,criado_em) select ?,post_id,?,autor_id,intencao_hash,imagem_hash,mime,bytes,now()-interval '2 days' from comentario_midia where comentario_id=?")) {
                    q.setString(1,post+":"+abandonedId);q.setString(2,abandonedId);q.setString(3,rid);assertEquals(1,q.executeUpdate());
                }
                System.out.println("INJECAO ROTULADA: reserva SQL abandonada antes de publicar referência RTDB");
                var cleaner=app.getBean(com.solucao.hipatec.service.ComentarioMidiaService.class);
                int reclaimed=cleaner.reconciliar();
                for(int n=0;n<20 && reclaimed==0;n++) reclaimed+=cleaner.reconciliar(); // Bounded one-row batches plus cursor rewind.
                assertEquals(1,reclaimed);
                var late=new Comentario();late.setAutorId(Integer.parseInt(author));late.setTexto("Gravação tardia");late.setRequisicaoId(abandoned);
                final String finalPost=post;
                var rejected=assertThrows(org.springframework.web.server.ResponseStatusException.class,()->app.getBean(com.solucao.hipatec.service.PostService.class).comentar(finalPost,late));
                assertEquals(409,rejected.getStatusCode().value());
                status(200,download(c,post,delayedComment));
            }
        } finally { firebase.delete(); }
    }
    void copiarReserva(String source,String post,String id) throws Exception {
        try(var db=java.sql.DriverManager.getConnection(jdbc()+"?currentSchema="+schema,"postgres","");
            var q=db.prepareStatement("insert into comentario_midia(id,post_id,comentario_id,autor_id,intencao_hash,imagem_hash,mime,bytes,criado_em) select ?,?,?,autor_id,intencao_hash,imagem_hash,mime,bytes,now()-interval '2 days' from comentario_midia where id=?")) {
            q.setString(1,post+":"+id);q.setString(2,post);q.setString(3,id);q.setString(4,source);assertEquals(1,q.executeUpdate());
        }
    }
    byte[] bytesReserva(String id) throws Exception {
        try(var db=java.sql.DriverManager.getConnection(jdbc()+"?currentSchema="+schema,"postgres","");var q=db.prepareStatement("select bytes from comentario_midia where id=?")) {
            q.setString(1,id);try(var r=q.executeQuery()) { assertTrue(r.next());return r.getBytes(1); }
        }
    }
    byte[] metadata(byte[] original,boolean png) throws Exception {
        var out=new java.io.ByteArrayOutputStream();
        byte[] marker="block6-private-metadata".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        if(png) {
            // Real PNG tEXt chunk before IEND, with correct length and CRC.
            int cut=original.length-12;out.write(original,0,cut);
            var data=new java.io.ByteArrayOutputStream();data.write("Comment".getBytes());data.write(0);data.write(marker);
            var stream=new java.io.DataOutputStream(out);stream.writeInt(data.size());
            byte[] type="tEXt".getBytes();out.write(type);out.write(data.toByteArray());
            var crc=new java.util.zip.CRC32();crc.update(type);crc.update(data.toByteArray());stream.writeInt((int)crc.getValue());
            out.write(original,cut,12);
        } else {
            // JPEG COM segment embedded immediately after SOI, before image data.
            out.write(original,0,2);out.write(0xff);out.write(0xfe);
            new java.io.DataOutputStream(out).writeShort(marker.length+2);out.write(marker);out.write(original,2,original.length-2);
        }
        return out.toByteArray();
    }
    @Test void manutencaoCorrompidaNaoBloqueiaOutroPostECoberturaHttp() throws Exception {
        preparar();
        var firebase=FirebaseApp.initializeApp(FirebaseOptions.builder().setCredentials(GoogleCredentials.create(new AccessToken("owner",new Date(Long.MAX_VALUE))))
            .setProjectId("demo-block6").setDatabaseUrl("http://"+System.getenv("FIREBASE_DATABASE_EMULATOR_HOST")+"?ns=demo-block6-"+schema.replace("_","-")).build());
        try(var app=iniciar("validate")) {
            var conta=new Estudante();conta.setNome("Sintética");conta.setEmail("social024@example.test");
            conta.setSenha("{bcrypt}"+app.getBean(BCryptPasswordEncoder.class).encode("Sintetica024!"));conta=app.getBean(EstudanteRepository.class).save(conta);
            var perfil=new Perfil();perfil.setId_estudante(conta.getId());perfil.setUsuario("fix6");int autor=app.getBean(PerfilRepository.class).save(perfil).getId();
            var c=new Cliente(app);c.entrar();String puuid=UUID.randomUUID().toString(),post=autor+"-"+puuid;
            c.call("POST","/posts",Map.of("conteudo","Outro post válido","requisicaoId",puuid),200);
            String uuid=UUID.randomUUID().toString(),id=autor+"-"+uuid;byte[] png=png(8,8);
            status(200,upload(c,post,uuid,null,png,"image/png"));
            var midia=app.getBean(com.solucao.hipatec.service.ComentarioMidiaService.class);
            copiarReserva(post+":"+id,"000-corrupt","uncertain");
            copiarReserva(post+":"+id,"001-orphan","abandoned");
            FirebaseDatabase.getInstance().getReference("posts/000-corrupt").setValueAsync("corrupted-post-row").get();
            var logger=(ch.qos.logback.classic.Logger)org.slf4j.LoggerFactory.getLogger(com.solucao.hipatec.service.ComentarioMidiaService.class);
            var logs=new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>();logs.start();logger.addAppender(logs);
            try {
                System.out.println("INJECAO ROTULADA: linha RTDB corrompida na manutenção; upload em outro post");
                status(200,upload(c,post,UUID.randomUUID().toString(),null,png,"image/png"));
                assertArrayEquals(png,bytesReserva("000-corrupt:uncertain"));
                assertEquals("000-corrupt:uncertain",org.springframework.test.util.ReflectionTestUtils.getField(midia,"cursorReconciliacao"));
                assertArrayEquals(png,bytesReserva("001-orphan:abandoned")); // Exactly one row per upload.
                assertTrue(logs.list.stream().anyMatch(e->e.getFormattedMessage().contains("000-corrupt:uncertain") && e.getThrowableProxy()!=null));
                status(200,upload(c,post,UUID.randomUUID().toString(),null,png,"image/png"));
                assertNull(bytesReserva("001-orphan:abandoned"));
                assertArrayEquals(png,bytesReserva("000-corrupt:uncertain"));
                // Global offline is not evidence that a reference is absent.
                org.springframework.test.util.ReflectionTestUtils.setField(midia,"cursorReconciliacao","");
                FirebaseDatabase.getInstance().goOffline();
                try { assertEquals(0,midia.reconciliar());assertArrayEquals(png,bytesReserva("000-corrupt:uncertain")); }
                finally { FirebaseDatabase.getInstance().goOnline(); }
                assertEquals("000-corrupt:uncertain",org.springframework.test.util.ReflectionTestUtils.getField(midia,"cursorReconciliacao"));
            } finally { logger.detachAppender(logs);logs.stop(); }
            status(200,download(c,post,id));
            status(409,upload(c,post,uuid,null,png,"image/png","Texto diferente"));
            org.springframework.test.util.ReflectionTestUtils.setField(midia,"quotaTotal",1L);
            try { status(507,upload(c,post,UUID.randomUUID().toString(),null,png,"image/png")); }
            finally { org.springframework.test.util.ReflectionTestUtils.setField(midia,"quotaTotal",104857600L); }
            var admin=new Administrador();admin.setEmail("admin-fix6@example.test");admin.setSenha("{bcrypt}"+app.getBean(BCryptPasswordEncoder.class).encode("Sintetica024!"));
            admin=app.getBean(AdministradorRepository.class).saveAndFlush(admin);
            var repo=app.getBean(ModeracaoRepository.class);
            for(String alvo:List.of(id,"")) {
                var mod=new Moderacao();mod.setPostId(post);mod.setComentarioId(alvo);mod.setAdministradorId(admin.getId());mod.setMotivo("Teste SQL");mod=repo.saveAndFlush(mod);
                try {
                    status(404,download(c,post,id));
                    status(404,upload(c,post,UUID.randomUUID().toString(),alvo.isEmpty()?null:id,png,"image/png"));
                } finally { repo.deleteById(mod.getId()); }
                status(200,download(c,post,id));
            }
            for(boolean isPng:List.of(true,false)) {
                var output=new java.io.ByteArrayOutputStream();javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(8,8,java.awt.image.BufferedImage.TYPE_INT_RGB),isPng?"png":"jpeg",output);
                byte[] marked=metadata(output.toByteArray(),isPng);
                assertNotNull(javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(marked)));
                assertTrue(new String(marked,java.nio.charset.StandardCharsets.ISO_8859_1).contains("block6-private-metadata"));
                String key=UUID.randomUUID().toString(),mime=isPng?"image/png":"image/jpeg";
                status(200,upload(c,post,key,null,marked,mime));var read=download(c,post,autor+"-"+key);status(200,read);
                assertFalse(new String(read.body(),java.nio.charset.StandardCharsets.ISO_8859_1).contains("block6-private-metadata"));
                var decoded=javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(read.body()));assertNotNull(decoded);assertEquals(8,decoded.getWidth());assertEquals(8,decoded.getHeight());
            }
            FirebaseDatabase.getInstance().getReference("posts/"+post+"/excluido").setValueAsync(true).get();
            status(404,download(c,post,id));status(404,upload(c,post,UUID.randomUUID().toString(),null,png,"image/png"));
            FirebaseDatabase.getInstance().getReference("posts/"+post+"/excluido").setValueAsync(false).get();
            // Real repeated HTTP requests exhaust the same per-author limiter; no counter manipulation.
            int result=0;
            for(int n=0;n<21 && result!=429;n++) { result=upload(c,post,uuid,null,png,"image/png").statusCode();assertTrue(result==200 || result==429); }
            assertEquals(429,result);status(200,download(c,post,id));
        } finally { firebase.delete(); }
    }
    @Test void migracaoManualReverteFalhaEntreStatements() throws Exception {
        assertTrue(java.util.Set.of("jdbc:postgresql://127.0.0.1:19841/hipatec_test_6261126","jdbc:postgresql://127.0.0.1:19847/hipatec_test_7261126").contains(jdbc()));
        try(var c=java.sql.DriverManager.getConnection(jdbc(),"postgres","");var st=c.createStatement()) {
            st.execute("CREATE SCHEMA "+schema);st.execute("SET search_path TO "+schema);
            String sql=java.nio.file.Files.readString(Path.of("../database/migrations/20261126_comentario_midia.sql"));
            assertTrue(sql.strip().startsWith("BEGIN;"));assertTrue(sql.strip().endsWith("COMMIT;"));
            for(String statement:sql.split(";")) {
                if(statement.isBlank()) continue;
                if(statement.contains("CREATE INDEX comentario_midia_criado")) {
                    assertThrows(java.sql.SQLException.class,()->st.execute("CREATE INDEX broken ON missing_table(id)"));break;
                }
                st.execute(statement);
            }
            st.execute("ROLLBACK");
            try(var r=st.executeQuery("select count(*) from information_schema.tables where table_schema='"+schema+"' and table_name='comentario_midia'")) {r.next();assertEquals(0,r.getInt(1));}
            // Execute statement-by-statement, as the manual SQL mechanism does, then inspect committed indexes.
            for(String statement:sql.split(";")) if(!statement.isBlank()) st.execute(statement);
            try(var r=st.executeQuery("select count(*) from pg_indexes where schemaname='"+schema+"' and tablename='comentario_midia'")) {r.next();assertEquals(4,r.getInt(1));}
            st.execute("DROP SCHEMA "+schema+" CASCADE");
        }
    }

}
