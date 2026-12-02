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

/** HTTP real, sessão real, H2 em arquivo e SDK contra emulador RTDB. Nenhum mock de armazenamento. */
class PostImagemLocalTests {
    @TempDir Path pasta;
    final JsonMapper json=JsonMapper.builder().build();
    ConfigurableApplicationContext iniciar(String ddl) {
        return new SpringApplication(IntegracaoRealLocal.Config.class).run(
            "--spring.config.location=optional:classpath:/social-isolado.properties",
            "--spring.datasource.url=jdbc:h2:file:"+pasta.resolve("social")+";MODE=MSSQLServer",
            "--spring.datasource.username=sa", "--spring.datasource.password=",
            "--spring.datasource.driver-class-name=org.h2.Driver", "--spring.jpa.hibernate.ddl-auto="+ddl,
            "--server.address=127.0.0.1", "--server.port=18031", "--server.servlet.session.cookie.secure=false",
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
    @Test void aceitaCincoMiBNaFronteiraMultipart() throws Exception {
        var host=System.getenv("FIREBASE_DATABASE_EMULATOR_HOST");
        assertTrue(java.util.Set.of("127.0.0.1:18924","127.0.0.1:18927").contains(host));
        var firebase=FirebaseApp.initializeApp(FirebaseOptions.builder()
            .setCredentials(GoogleCredentials.create(new AccessToken("owner",new Date(Long.MAX_VALUE))))
            .setProjectId("demo-hipatec-029").setDatabaseUrl("http://"+host+"?ns=demo-hipatec-029").build());
        try (var app=iniciar("create")) {
            var multipart=app.getBean(jakarta.servlet.MultipartConfigElement.class);
            System.out.println("ATTEMPT029 multipart maxFileSize="+multipart.getMaxFileSize()+" maxRequestSize="+multipart.getMaxRequestSize());
            var conta=new Estudante(); conta.setNome("Sintética"); conta.setEmail("social024@example.test");
            conta.setSenha("{bcrypt}"+app.getBean(BCryptPasswordEncoder.class).encode("Sintetica024!"));
            conta=app.getBean(EstudanteRepository.class).save(conta);
            var perfil=new Perfil(); perfil.setId_estudante(conta.getId()); perfil.setUsuario("imagem029");
            int perfilId=app.getBean(PerfilRepository.class).save(perfil).getId();
            var c=new Cliente(app); c.entrar();
            var png=new java.io.ByteArrayOutputStream();
            javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(1,1,java.awt.image.BufferedImage.TYPE_INT_RGB),"png",png);
            byte[] bytes=Arrays.copyOf(png.toByteArray(),5*1024*1024);
            String uuid=UUID.randomUUID().toString();
            String boundary="hipatec029";
            var body=new java.io.ByteArrayOutputStream();
            body.write(("--"+boundary+"\r\nContent-Disposition: form-data; name=\"conteudo\"\r\n\r\nImagem real\r\n"
                +"--"+boundary+"\r\nContent-Disposition: form-data; name=\"requisicaoId\"\r\n\r\n"+uuid+"\r\n"
                +"--"+boundary+"\r\nContent-Disposition: form-data; name=\"imagem\"; filename=\"imagem.png\"\r\nContent-Type: image/png\r\n\r\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
            body.write(bytes); body.write(("\r\n--"+boundary+"--\r\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
            var resposta=c.http.send(HttpRequest.newBuilder(URI.create(c.base+"/posts"))
                .header("X-XSRF-TOKEN",c.csrf).header("Content-Type","multipart/form-data; boundary="+boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build(),HttpResponse.BodyHandlers.ofString());
            assertEquals(200,resposta.statusCode(),"Uma imagem PNG com exatamente 5 MiB precisa alcançar o controller e persistir");
            var post=app.getBean(com.solucao.hipatec.service.PostService.class).recuperar(perfilId+"-"+uuid);
            assertEquals(java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes)),post.getImagemHash());
        } finally { firebase.delete(); }
    }
    byte[] png(int tamanho) throws Exception {
        var out = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(1,1,java.awt.image.BufferedImage.TYPE_INT_RGB), "png", out);
        return Arrays.copyOf(out.toByteArray(), Math.max(tamanho, out.size()));
    }
    void enviar(Cliente c, String id, byte[] bytes, String mime, int status) throws Exception {
        String boundary = "imagem031";
        var body = new java.io.ByteArrayOutputStream();
        body.write(("--"+boundary+"\r\nContent-Disposition: form-data; name=\"conteudo\"\r\n\r\nImagem real\r\n"
            +"--"+boundary+"\r\nContent-Disposition: form-data; name=\"requisicaoId\"\r\n\r\n"+id+"\r\n"
            +"--"+boundary+"\r\nContent-Disposition: form-data; name=\"imagem\"; filename=\"imagem.png\"\r\nContent-Type: "+mime+"\r\n\r\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        body.write(bytes); body.write(("\r\n--"+boundary+"--\r\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var request=HttpRequest.newBuilder(URI.create(c.base+"/posts")).timeout(java.time.Duration.ofSeconds(30))
            .header("Content-Type","multipart/form-data; boundary="+boundary);
        if(c.csrf!=null) request.header("X-XSRF-TOKEN",c.csrf);
        var response=c.http.send(request.POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build(),HttpResponse.BodyHandlers.ofString());
        assertEquals(status,response.statusCode(),"multipart MIME="+mime+" bytes="+bytes.length);
    }
    void conferir(Cliente c, String postId, byte[] bytes) throws Exception {
        var feed=c.call("GET","/posts",null,200);
        var post=java.util.stream.StreamSupport.stream(feed.spliterator(),false)
            .filter(p->postId.equals(p.path("id").asText())).findFirst().orElseThrow();
        assertEquals(1,java.util.stream.StreamSupport.stream(feed.spliterator(),false).filter(p->postId.equals(p.path("id").asText())).count());
        String url=post.path("imagemUrl").asText();
        assertTrue(url.startsWith(c.base+"/test-media/"));
        // A nova aplicação ocupa a mesma porta local exclusiva e lê os mesmos bytes.
        var uri=URI.create(url);
        assertEquals(URI.create(c.base).getPort(),uri.getPort());
        var response=c.http.send(HttpRequest.newBuilder(uri).GET().build(),HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200,response.statusCode()); assertArrayEquals(bytes,response.body());
        assertEquals(bytes[0] == (byte)0xff ? "image/jpeg" : "image/png", response.headers().firstValue("Content-Type").orElseThrow());
        System.out.println("ATTEMPT031 readback bytes="+bytes.length+" sha256="+post.path("imagemHash").asText()+" url="+url);
        assertEquals(java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes)),post.path("imagemHash").asText());
        c.call("GET","/posts/"+postId+"/interacoes",null,200);
    }
    @Test void contratoImagemComReadbackReinicioFalhasEIdempotencia() throws Exception {
        String host=System.getenv("FIREBASE_DATABASE_EMULATOR_HOST"); assertTrue(java.util.Set.of("127.0.0.1:18924","127.0.0.1:18927").contains(host));
        var firebase=FirebaseApp.initializeApp(FirebaseOptions.builder()
            .setCredentials(GoogleCredentials.create(new AccessToken("owner",new Date(Long.MAX_VALUE))))
            .setProjectId("demo-hipatec-031").setDatabaseUrl("http://"+host+"?ns=demo-hipatec-031").build());
        String id=UUID.randomUUID().toString(), postId; byte[] bytes=png(5*1024*1024);
        try {
            FirebaseDatabase.getInstance(firebase).getReference().removeValueAsync().get();
            try(var app=iniciar("create")) {
                var multipart=app.getBean(jakarta.servlet.MultipartConfigElement.class);
                assertEquals(5*1024*1024,multipart.getMaxFileSize());
                assertEquals(6*1024*1024,multipart.getMaxRequestSize());
                var conta=new Estudante();conta.setNome("Sintética");conta.setEmail("social024@example.test");
                conta.setSenha("{bcrypt}"+app.getBean(BCryptPasswordEncoder.class).encode("Sintetica024!"));
                conta=app.getBean(EstudanteRepository.class).save(conta);
                var perfil=new Perfil();perfil.setId_estudante(conta.getId());perfil.setUsuario("imagem031");
                int perfilId=app.getBean(PerfilRepository.class).save(perfil).getId(); postId=perfilId+"-"+id;
                // API privada: ausência de sessão precede CSRF, também no multipart real.
                var anonimo=new Cliente(app); enviar(anonimo,id,png(100),"image/png",401);
                anonimo.csrf=anonimo.call("GET","/auth/csrf",null,200).get("token").asText();
                enviar(anonimo,id,png(100),"image/png",401);
                var c=new Cliente(app);c.entrar();
                var semCsrf=new Cliente(app);semCsrf.entrar();semCsrf.csrf=null;
                enviar(semCsrf,id,png(100),"image/png",403);
                enviar(c,UUID.randomUUID().toString(),"não é imagem".getBytes(),"image/png",400);
                enviar(c,UUID.randomUUID().toString(),png(100),"text/plain",400);
                enviar(c,UUID.randomUUID().toString(),Arrays.copyOf(png(0),40),"image/png",400);
                enviar(c,UUID.randomUUID().toString(),png(5*1024*1024+1),"image/png",413);
                assertEquals(0,c.call("GET","/posts",null,200).size());
                // Falha real de filesystem: uploads é um arquivo, não um diretório.
                var uploads=Path.of(System.getenv("HIPATEC_TEST_SCRATCH")).resolve("uploads");
                var backup=uploads.resolveSibling("uploads-salvos");
                if(java.nio.file.Files.exists(uploads)) java.nio.file.Files.move(uploads,backup);
                java.nio.file.Files.createDirectories(uploads.getParent());java.nio.file.Files.writeString(uploads,"bloqueio sintético");
                try { enviar(c,id,bytes,"image/png",500); assertEquals(0,c.call("GET","/posts",null,200).size()); }
                finally { java.nio.file.Files.delete(uploads);if(java.nio.file.Files.exists(backup))java.nio.file.Files.move(backup,uploads); }
                enviar(c,id,bytes,"image/png",200); conferir(c,postId,bytes);
                enviar(c,id,bytes,"image/png",200); conferir(c,postId,bytes);
                enviar(c,id,png(200),"image/png",409); conferir(c,postId,bytes);
                assertEquals(perfilId,app.getBean(com.solucao.hipatec.service.PostService.class).recuperar(postId).getAutorId());
                var jpeg=new java.io.ByteArrayOutputStream();
                javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(1,1,java.awt.image.BufferedImage.TYPE_INT_RGB),"jpeg",jpeg);
                String jpegId=UUID.randomUUID().toString();
                enviar(c,jpegId,jpeg.toByteArray(),"image/jpeg",200);conferir(c,perfilId+"-"+jpegId,jpeg.toByteArray());
                assertEquals("CONFIRMADA",c.call("GET","/posts/intencoes/"+id,null,200).path("status").asText());
            }
            try(var app=iniciar("validate")) {
                var c=new Cliente(app);c.entrar();conferir(c,postId,bytes);
                enviar(c,id,bytes,"image/png",200);conferir(c,postId,bytes);
            }
        } finally {firebase.delete();}
    }

}
