package com.solucao.hipatec;

import com.google.auth.oauth2.*;
import com.google.firebase.*;
import com.solucao.hipatec.config.UsuarioSessao;
import com.solucao.hipatec.model.*;
import com.solucao.hipatec.repository.*;
import com.solucao.hipatec.service.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import static org.junit.jupiter.api.Assertions.*;

/** Opt-in: SQL H2 real e PostService/SDK RTDB reais; nunca usa Firebase remoto. */
@EnabledIfEnvironmentVariable(named="FIREBASE_DATABASE_EMULATOR_HOST", matches="127\\.0\\.0\\.1:[0-9]+")
class ModeracaoEvidenciaRealTests {
    @Test void evidenciaEscapadaEFalhaSqlAntesDaRemocaoReal() throws Exception {
        String host = System.getenv("FIREBASE_DATABASE_EMULATOR_HOST");
        var firebase = FirebaseApp.initializeApp(FirebaseOptions.builder()
            .setCredentials(GoogleCredentials.create(new AccessToken("owner", new java.util.Date(Long.MAX_VALUE))))
            .setDatabaseUrl("http://" + host + "?ns=demo-hipatec-evidencia-r2")
            .setProjectId("demo-hipatec-evidencia-r2").build());
        try (var context = new SpringApplication(IntegracaoRealLocal.Config.class).run(
            "--spring.config.location=optional:classpath:/isolated-evidence-test.properties",
            "--spring.datasource.url=jdbc:h2:mem:evidencia-r2;DB_CLOSE_DELAY=-1",
            "--spring.datasource.username=sa", "--spring.datasource.password=",
            "--spring.datasource.driver-class-name=org.h2.Driver", "--spring.jpa.hibernate.ddl-auto=create-drop",
            "--server.address=127.0.0.1", "--server.port=0",
            "--hipatec.firebase.enabled=false", "--hipatec.posts.enabled=false")) {
            var admins = context.getBean(AdministradorRepository.class);
            var admin = new Administrador(); admin.setEmail("evidencia@example.test"); admin.setSenha("TEST-isolado"); admin = admins.save(admin);
            SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new UsuarioSessao(admin.getId(), "administradores", admin.getSenha()), null, java.util.List.of()));
            var posts = context.getBean(PostService.class);
            var service = context.getBean(AdminService.class);
            var registros = context.getBean(ModeracaoRepository.class);
            var jdbc = context.getBean(JdbcTemplate.class);
            var post = new Post(); post.setAutorId(42); post.setRequisicaoId(java.util.UUID.randomUUID().toString());
            String texto = "\"\\😀".repeat(1000);
            post.setConteudo(texto); post.setImagemUrl("https://example.test/" + "x".repeat(1500)); post.setImagemHash("TEST-midia");
            posts.criar(post);
            assertEquals(texto, posts.recuperar(post.getId()).getConteudo());
            assertEquals("CONFIRMADA", posts.consultarIntencao(42, post.getRequisicaoId(), null).status());
            assertEquals("AUSENTE", posts.consultarIntencao(43, post.getRequisicaoId(), null).status());
            assertEquals("AUSENTE", posts.consultarIntencao(42, java.util.UUID.randomUUID().toString(), null).status());
            var comentario = new Comentario(); comentario.setAutorId(42); comentario.setTexto("TEST comentário integral");
            String chaveComentario = java.util.UUID.randomUUID().toString(); comentario.setRequisicaoId(chaveComentario);
            posts.comentar(post.getId(), comentario);
            assertEquals("CONFIRMADA", posts.consultarIntencao(42, chaveComentario, post.getId()).status());
            assertEquals("AUSENTE", posts.consultarIntencao(43, chaveComentario, post.getId()).status());
            var repetido = new Comentario(); repetido.setAutorId(42); repetido.setTexto(comentario.getTexto()); repetido.setRequisicaoId(chaveComentario);
            posts.comentar(post.getId(), repetido);
            assertEquals(1, posts.listarComentarios(post.getId()).size());
            repetido.setRequisicaoId(chaveComentario); repetido.setTexto("alterado");
            assertEquals(409, assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> posts.comentar(post.getId(), repetido)).getStatusCode().value());
            posts.moderarComentario(post.getId(), comentario.getId());
            assertEquals("REMOVIDA", posts.consultarIntencao(42, chaveComentario, post.getId()).status());
            jdbc.execute("ALTER TABLE moderacao ADD CONSTRAINT falha_intencao CHECK (status <> 'PENDENTE')");
            try {
                assertThrows(RuntimeException.class, () -> service.moderar(post.getId(), null, "TEST falha SQL"));
                assertEquals(texto, posts.recuperar(post.getId()).getConteudo());
                assertTrue(registros.findByPostIdAndComentarioId(post.getId(), "").isEmpty());
            } finally { jdbc.execute("ALTER TABLE moderacao DROP CONSTRAINT falha_intencao"); }
            var registro = service.moderar(post.getId(), null, "TEST evidência longa");
            assertEquals("CONCLUIDA", registro.getStatus());
            assertTrue(registro.getEvidencia().length() > 5000);
            var json = new com.fasterxml.jackson.databind.ObjectMapper().readTree(registro.getEvidencia());
            assertEquals(post.getImagemUrl(), json.get("imagemUrl").asText());
            assertEquals("TEST-midia", json.get("imagemHash").asText());
            assertEquals(texto, json.get("conteudo").asText());
            assertFalse(json.has("conteudoTruncado"));
            var removido = assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> posts.recuperar(post.getId()));
            assertEquals(404, removido.getStatusCode().value());
            assertEquals("REMOVIDA", posts.consultarIntencao(42, post.getRequisicaoId(), null).status());
            assertEquals(registro.getEvidencia(), service.moderar(post.getId(), null, "TEST retry").getEvidencia());
            // Intenção legada: SQL parcial confirmado, remoção anterior falhou. Nunca perder o original.
            var legado = new Post(); legado.setAutorId(42); legado.setConteudo(texto);
            legado.setRequisicaoId(java.util.UUID.randomUUID().toString()); posts.criar(legado);
            var m = new Moderacao(); m.setAdministradorId(admin.getId()); m.setPostId(legado.getId());
            m.setComentarioId(""); m.setMotivo("TEST legado"); m.setEvidencia("{\"conteudo\":\"trecho\",\"conteudoTruncado\":true}");
            m = registros.saveAndFlush(m);
            String evidenciaAntiga = m.getEvidencia();
            jdbc.execute("ALTER TABLE moderacao ADD CONSTRAINT falha_suplemento CHECK (evidencia_integral IS NULL)");
            try {
                assertThrows(RuntimeException.class, () -> service.moderar(legado.getId(), null, "TEST retry legado"));
                assertEquals(texto, posts.recuperar(legado.getId()).getConteudo());
            } finally { jdbc.execute("ALTER TABLE moderacao DROP CONSTRAINT falha_suplemento"); }
            var recuperada = service.moderar(legado.getId(), null, "TEST retry legado");
            assertEquals(evidenciaAntiga, recuperada.getEvidencia());
            assertEquals(texto, new com.fasterxml.jackson.databind.ObjectMapper().readTree(recuperada.getEvidenciaIntegral()).get("conteudo").asText());
            assertEquals("CONCLUIDA", recuperada.getStatus());
            assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> posts.recuperar(legado.getId()));
            System.out.println("TEST REAL: SQL falhou -> RTDB preservado; intenção+hash SQL -> RTDB removido; JSON=" + registro.getEvidencia().length());
        } finally { SecurityContextHolder.clearContext(); firebase.delete(); }
    }
}
