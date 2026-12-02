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
class PostRespostasLocalTests {
    @TempDir Path pasta;
    final JsonMapper json=JsonMapper.builder().build();
    ConfigurableApplicationContext iniciar(String ddl) {
        return new SpringApplication(IntegracaoRealLocal.Config.class).run(
            "--spring.config.location=optional:classpath:/social-isolado.properties",
            "--spring.datasource.url=jdbc:h2:file:"+pasta.resolve("social")+";MODE=MSSQLServer",
            "--spring.datasource.username=sa", "--spring.datasource.password=",
            "--spring.datasource.driver-class-name=org.h2.Driver", "--spring.jpa.hibernate.ddl-auto="+ddl,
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
    @Test void respostaPersistePelaApiEReabreComNovaAplicacaoESessao() throws Exception {
        var host=System.getenv("FIREBASE_DATABASE_EMULATOR_HOST");
        assertTrue(java.util.Set.of("127.0.0.1:18924","127.0.0.1:18927").contains(host),"Pré-requisito obrigatório: emulador isolado");
        var firebase=FirebaseApp.initializeApp(FirebaseOptions.builder()
            .setCredentials(GoogleCredentials.create(new AccessToken("owner",new Date(Long.MAX_VALUE))))
            .setProjectId("demo-hipatec-024").setDatabaseUrl("http://"+host+"?ns=demo-hipatec-024").build());
        try {
            String postId,raizId,respostaId; int perfilId;
            try(var app=iniciar("create")) {
                var conta=new Estudante(); conta.setNome("Sintética"); conta.setEmail("social024@example.test");
                conta.setSenha("{bcrypt}"+app.getBean(BCryptPasswordEncoder.class).encode("Sintetica024!"));
                conta=app.getBean(EstudanteRepository.class).save(conta);
                var perfil=new Perfil(); perfil.setId_estudante(conta.getId()); perfil.setUsuario("social024");
                perfilId=app.getBean(PerfilRepository.class).save(perfil).getId();
                var c=new Cliente(app); c.entrar();
                // Fixture legada no ramo antigo: campos novos ausentes, empate de data e migração atômica.
                String legado="legacy-"+UUID.randomUUID();
                var db=FirebaseDatabase.getInstance();
                db.getReference("posts").child(legado).setValueAsync(Map.of("id",legado,"autorId",perfilId,"conteudo","Legado","dataCriacao",1)).get();
                db.getReference("comments").child(legado).setValueAsync(Map.of(
                    "b",Map.of("id","b","autorId",perfilId,"texto","Raiz B","dataCriacao",1),
                    "a",Map.of("id","a","autorId",perfilId,"texto","Raiz A","dataCriacao",1))).get();
                var antigas=c.call("GET","/posts/"+legado+"/comments",null,200);
                assertEquals("a",antigas.get(0).path("id").asText());
                assertTrue(antigas.get(0).path("comentarioPaiId").isNull());
                c.call("POST","/posts/"+legado+"/comment",Map.of("texto","Resposta ao legado","comentarioPaiId","a"),200);
                var migradas=c.call("GET","/posts/"+legado+"/comments",null,200);
                assertEquals(3,migradas.size()); assertEquals("a",migradas.get(2).path("comentarioPaiId").asText());
                app.getBean(com.solucao.hipatec.service.PostService.class).moderarComentario(legado,"a");
                c.call("POST","/posts/"+legado+"/comment",Map.of("texto","Pai removido","comentarioPaiId","a"),404);
                var orfas=c.call("GET","/posts/"+legado+"/comments",null,200);
                assertEquals(2,orfas.size()); assertEquals("a",orfas.get(1).path("comentarioPaiId").asText());
                String uuid=UUID.randomUUID().toString(); postId=perfilId+"-"+uuid;
                c.call("POST","/posts",Map.of("conteudo","Alvo sintético","requisicaoId",uuid),200);
                String outroUuid=UUID.randomUUID().toString(); String outro=perfilId+"-"+outroUuid;
                c.call("POST","/posts",Map.of("conteudo","Outro alvo","requisicaoId",outroUuid),200);
                String raizUuid=UUID.randomUUID().toString(); raizId=perfilId+"-"+raizUuid;
                c.call("POST","/posts/"+postId+"/comment",Map.of("texto","Raiz","requisicaoId",raizUuid),200);
                String respostaUuid=UUID.randomUUID().toString(); respostaId=perfilId+"-"+respostaUuid;
                var resposta=Map.of("texto","Resposta","requisicaoId",respostaUuid,"comentarioPaiId",raizId);
                String base="/posts/"+postId;
                c.call("POST",base+"/comment",resposta,200); c.call("POST",base+"/comment",resposta,200);
                var comments=c.call("GET",base+"/comments",null,200);
                assertEquals(2,comments.size());
                assertEquals(raizId,comments.get(1).path("comentarioPaiId").asText(),"API deve preservar pai");
                assertEquals(postId,comments.get(1).path("postId").asText());
                assertEquals(perfilId,comments.get(1).path("autorId").asInt());
                c.call("POST",base+"/comment",Map.of("texto","Inválida","comentarioPaiId","ausente"),404);
                c.call("POST","/posts/"+outro+"/comment",Map.of("texto","Inválida","comentarioPaiId",raizId),404);
                c.call("POST",base+"/comment",Map.of("texto","Inválida","comentarioPaiId","../raiz"),400);
                c.call("POST",base+"/comment",Map.of("texto","Forjada","usuarioId",999999),403);
                c.call("POST",base+"/comment",Map.of("texto","Forjada","autorId",999999),403);
                c.call("POST",base+"/comment",Map.of("texto","Forjada","autorNome","Outra"),403);
                c.call("POST",base+"/comment",Map.of("texto","Forjada","autorFoto","https://example.test/forjada.png"),403);
                c.call("POST",base+"/comment",Map.of("texto","Inválida","postId",outro),400);
                c.call("POST",base+"/comment",Map.of("texto","Resposta","requisicaoId",respostaUuid),409);
                c.call("POST",base+"/comment",Map.of("texto","x".repeat(501)),400);
                c.call("POST",base+"/repost-comentario",Map.of("conteudo","x".repeat(501)),400);
                c.call("POST",base+"/comment",Map.of("texto","x".repeat(500)),200);
                c.call("POST",base+"/repost-comentario",Map.of("conteudo","x".repeat(500)),200);
                String edicaoUuid=UUID.randomUUID().toString(); String repostEditavel=perfilId+"-"+edicaoUuid;
                c.call("POST",base+"/repost-comentario",Map.of("conteudo","Antes","requisicaoId",edicaoUuid),200);
                c.call("PUT","/posts/"+repostEditavel,Map.of("conteudo","e".repeat(500),"versao",0),200);
                c.call("PUT","/posts/"+repostEditavel,Map.of("conteudo","e".repeat(501),"versao",1),400);
                assertEquals("e".repeat(500),app.getBean(com.solucao.hipatec.service.PostService.class).recuperar(repostEditavel).getConteudo());
                c.call("PUT",base,Map.of("conteudo","p".repeat(501),"versao",0),200);
                c.call("PUT",base,Map.of("conteudo","p".repeat(5000),"versao",1),200);
                c.call("PUT",base,Map.of("conteudo","p".repeat(5001),"versao",2),400);
                // Leitura independente HTTP do armazenamento, não do cache de PostService.
                var raw=HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://"+host+"/posts/"+postId+"/comments/"+respostaId+".json?ns=demo-hipatec-024")).header("Authorization","Bearer owner").build(),HttpResponse.BodyHandlers.ofString());
                assertEquals(raizId,json.readTree(raw.body()).path("comentarioPaiId").asText());
            }
            firebase.delete();
            firebase=FirebaseApp.initializeApp(FirebaseOptions.builder().setCredentials(GoogleCredentials.create(new AccessToken("owner",new Date(Long.MAX_VALUE))))
                .setProjectId("demo-hipatec-024").setDatabaseUrl("http://"+host+"?ns=demo-hipatec-024").build());
            try(var app=iniciar("validate")) {
                var c=new Cliente(app); c.entrar();
                var comments=c.call("GET","/posts/"+postId+"/comments",null,200);
                assertEquals(3,comments.size());
                assertEquals(respostaId,comments.get(1).path("id").asText());
                assertEquals(raizId,comments.get(1).path("comentarioPaiId").asText());
                assertEquals(perfilId,comments.get(1).path("autorId").asInt());
            }
        } finally { firebase.delete(); }
    }
}
