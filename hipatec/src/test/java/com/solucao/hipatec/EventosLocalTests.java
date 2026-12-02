package com.solucao.hipatec;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import com.solucao.hipatec.model.*;
import com.solucao.hipatec.repository.*;

/** Usa SOMENTE banco novo e exclusivo de teste; nunca abre o arquivo do preview. */
class EventosLocalTests {
    @org.junit.jupiter.api.io.TempDir
    Path diretorio;

    @org.junit.jupiter.api.BeforeEach
    void registrarDiretorio() throws Exception {
        System.out.println("H2_TEST_DIRECTORY=" + diretorio);
        EventosLocalApplication.registrarDiretorioDescartavel(diretorio);
    }

    MockMvc mvc;
    MockHttpSession login() throws Exception {
        return (MockHttpSession) mvc.perform(post("/auth/login").with(csrf()).contentType("application/json")
            .content("{\"role\":\"estudantes\",\"email\":\"aluna@example.test\",\"senha\":\"TesteLocal123!\"}"))
            .andExpect(status().isOk()).andReturn().getRequest().getSession(false);
    }
    void conectar(org.springframework.context.ConfigurableApplicationContext context) {
        mvc = MockMvcBuilders.webAppContextSetup((WebApplicationContext) context).apply(springSecurity()).build();
    }
    @Test void guardaRecusaBancoForaDoDiretorioSemAbrirArquivo() throws Exception {
        Path externo = diretorio.resolveSibling("nao-autorizado");
        assertThrows(IllegalArgumentException.class, () -> EventosLocalApplication.validarBanco(externo, diretorio));
        assertThrows(IllegalArgumentException.class, () -> EventosLocalApplication.servir(externo, "0", diretorio));
        assertThrows(IllegalArgumentException.class, () -> EventosLocalApplication.executar(
                new String[]{"preparar", externo.toString(), "nao-ler.sql"}, diretorio));
        assertThrows(IllegalArgumentException.class, () -> EventosLocalApplication.validarBanco(
                diretorio.resolve("eventos;INIT=RUNSCRIPT"), diretorio));
        Path link = diretorio.resolve("atalho.mv.db");
        Files.createSymbolicLink(link, externo);
        assertThrows(IllegalArgumentException.class, () -> EventosLocalApplication.validarBanco(
                diretorio.resolve("atalho"), diretorio));
        assertFalse(Files.exists(Path.of(externo + ".mv.db")));
    }

    @Test void recusaDiretorioExistenteNaoRegistradoAntesDeAbrirH2() throws Exception {
        Path alheio = Files.createDirectory(diretorio.resolve("nao-registrado"));
        Path banco = alheio.resolve("existente");
        Path arquivo = Path.of(banco + ".mv.db");
        Files.writeString(arquivo, "sentinela: nao abrir");
        assertThrows(IllegalArgumentException.class, () -> EventosLocalApplication.validarBanco(banco, alheio));
        assertThrows(IllegalArgumentException.class, () -> EventosLocalApplication.servir(banco, "0", alheio));
        assertThrows(IllegalArgumentException.class, () -> EventosLocalApplication.executar(new String[]{"verificar", banco.toString()}, alheio));
        assertThrows(IllegalArgumentException.class, () -> EventosLocalApplication.registrarDiretorioDescartavel(alheio));
        Path link = diretorio.resolve("diretorio-link"); Files.createSymbolicLink(link, alheio);
        assertThrows(IllegalArgumentException.class, () -> EventosLocalApplication.registrarDiretorioDescartavel(link));
        assertEquals("sentinela: nao abrir", Files.readString(arquivo));
    }

    @Test void preparacaoLegadaInicializaComModelosAtuais() throws Exception {
        Path banco = diretorio.resolve("eventos");
        EventosLocalApplication.executar(new String[]{"preparar", banco.toString(), "../database/migrations/20261113_create_evento.sql"}, diretorio);
        try (var context = EventosLocalApplication.servir(banco, "0", diretorio)) {
            conectar(context);
            var sessao = login(); assertNotNull(sessao);
            mvc.perform(post("/eventos").session(sessao).with(csrf()).contentType("application/json")
                    .content("{\"titulo\":\"Fixture atual\",\"data\":\"2026-12-01\",\"visibilidade\":\"PRIVADO\",\"requisicaoId\":\"22222222-2222-4222-8222-222222222222\"}"))
                    .andExpect(status().isCreated());
            assertEquals(1, context.getBean(EventoRepository.class).findAll().size());
            var mentorias = context.getBean(MentoriaRepository.class);
            assertEquals(1, mentorias.findAll().size());
            var legada = mentorias.findAll().get(0);
            assertNull(legada.getCapa()); assertNull(legada.getCapaRevisao());
            legada.setCapa(new byte[]{1, 2, 3}); legada.setCapaRevisao("fixture-legada");
            mentorias.saveAndFlush(legada);
            var relida = mentorias.findById(legada.getId()).orElseThrow();
            assertArrayEquals(new byte[]{1, 2, 3}, relida.getCapa());
            assertEquals("fixture-legada", relida.getCapaRevisao());
            var estudantes = context.getBean(EstudanteRepository.class).findAll();
            var mentoras = context.getBean(MentoraRepository.class).findAll();
            var perfis = context.getBean(PerfilRepository.class).findAll();
            assertEquals(2, estudantes.size()); assertEquals(2, mentoras.size()); assertEquals(4, perfis.size());
            estudantes.forEach(c -> assertNotNull(c.getVersaoCredenciais()));
            mentoras.forEach(c -> assertNotNull(c.getVersaoCredenciais()));
            // As duas mentoras precedem a migração: o DEFAULT não pode inventar cadastro retroativo.
            mentoras.forEach(c -> assertNull(c.getDataCadastro()));
            perfis.forEach(p -> { assertEquals(p.getUsuario(), p.getUsuarioIdentidade());
                assertEquals(p.getUsuario()+"@example.test", p.getEmailIdentidade()); });
        }
        assertThrows(IllegalStateException.class, () -> EventosLocalApplication.executar(
                new String[]{"preparar", banco.toString(), "../database/migrations/20261113_create_evento.sql"}, diretorio));
    }

    @Test void feedComEstadoEEventosSobrevivemAoReabrirArquivo() throws Exception {
        Path banco = diretorio.resolve("eventos");
        String url = "jdbc:h2:file:" + banco + ";MODE=PostgreSQL;DB_CLOSE_ON_EXIT=FALSE";
        long eventoId;
        // Schema novo de teste, criado uma vez. Boots seguintes usam ddl-auto=none.
        try (var context = new SpringApplication(EventosTests.Config.class).run(
                "--spring.config.location=optional:classpath:/application-eventos-local.properties",
                "--spring.datasource.url=" + url, "--spring.datasource.username=sa", "--spring.datasource.password=",
                "--spring.datasource.driver-class-name=org.h2.Driver", "--spring.jpa.hibernate.ddl-auto=create",
                "--server.address=127.0.0.1", "--server.port=0",
                "--hipatec.firebase.enabled=false", "--hipatec.posts.enabled=false")) {
            var conta = new Estudante(); conta.setNome("Aluna fixture"); conta.setEmail("aluna@example.test");
            conta.setSenha("{bcrypt}" + context.getBean(org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder.class).encode("TesteLocal123!"));
            conta = context.getBean(EstudanteRepository.class).save(conta);
            var perfil = new Perfil(); perfil.setUsuario("aluna"); perfil.setId_estudante(conta.getId());
            context.getBean(PerfilRepository.class).save(perfil);
            conectar(context);
            String resposta = mvc.perform(post("/eventos").session(login()).with(csrf()).contentType("application/json")
                .content("{\"titulo\":\"Anterior ao boot combinado\",\"data\":\"2026-12-01\",\"visibilidade\":\"PRIVADO\",\"requisicaoId\":\"11111111-1111-4111-8111-111111111111\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
            eventoId = new tools.jackson.databind.ObjectMapper().readTree(resposta).get("id").asLong();
        }
        for (int boot = 0; boot < 2; boot++) {
            try (var context = EventosLocalApplication.servir(banco, "0", diretorio)) {
                conectar(context);
                var sessao = login();
                mvc.perform(get("/posts")).andExpect(status().isUnauthorized());
                mvc.perform(get("/eventos/" + eventoId).session(sessao)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.titulo").value("Anterior ao boot combinado"));
                assertEquals(1, context.getBean(EventoRepository.class).count());
                assertEquals(1, context.getBean(EstudanteRepository.class).count());
                assertEquals(1, context.getBean(PerfilRepository.class).count());
                mvc.perform(get("/posts").session(sessao)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].id").value("fixture-social-local"))
                    .andExpect(jsonPath("$[0].conteudo").value(org.hamcrest.Matchers.containsString("Fixture local de teste")));
                mvc.perform(post("/posts").session(sessao).with(csrf()).contentType("application/json")
                    .content("{\"conteudo\":\"Post sintético criado no teste\",\"autorId\":99999}"))
                    .andExpect(status().isOk());
                String lista = mvc.perform(get("/posts").session(sessao)).andExpect(jsonPath("$.length()").value(2))
                    .andExpect(jsonPath("$[0].conteudo").value("Post sintético criado no teste"))
                    .andReturn().getResponse().getContentAsString();
                var postCriado = new tools.jackson.databind.ObjectMapper().readTree(lista).get(0);
                String id = postCriado.get("id").asText();
                int autor = postCriado.get("autorId").asInt();
                assertNotEquals(99999, autor);
                mvc.perform(get("/posts/autor/" + autor).session(sessao)).andExpect(jsonPath("$.length()").value(2));
                for (int i = 0; i < 2; i++) mvc.perform(post("/posts/" + id + "/like").session(sessao).with(csrf())).andExpect(status().isOk());
                mvc.perform(post("/posts/" + id + "/comment").session(sessao).with(csrf()).contentType("application/json")
                    .content("{\"texto\":\"Comentário sintético\"}")).andExpect(status().isOk());
                var novaSessao = login();
                mvc.perform(get("/posts/" + id + "/interacoes").session(novaSessao))
                    .andExpect(jsonPath("$.likesCount").value(1)).andExpect(jsonPath("$.commentsCount").value(1))
                    .andExpect(jsonPath("$.curtidoUsuario").value(true));
                mvc.perform(get("/posts/" + id + "/comments").session(novaSessao))
                    .andExpect(jsonPath("$[0].texto").value("Comentário sintético"))
                    .andExpect(jsonPath("$[0].autorId").value(autor)).andExpect(jsonPath("$[0].id").isNotEmpty());
                mvc.perform(delete("/posts/" + id + "/like").session(novaSessao).with(csrf())).andExpect(status().isOk());
                mvc.perform(get("/posts/" + id + "/interacoes").session(novaSessao))
                    .andExpect(jsonPath("$.likesCount").value(0)).andExpect(jsonPath("$.curtidoUsuario").value(false));
                for (int i = 0; i < 2; i++) mvc.perform(post("/posts/" + id + "/repost").session(novaSessao).with(csrf())).andExpect(status().isOk());
                mvc.perform(get("/posts").session(sessao)).andExpect(jsonPath("$[0].repostsCount").value(1));
                mvc.perform(get("/eventos?de=2026-12-01&ate=2026-12-31").session(novaSessao))
                    .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(eventoId));
            }
        }
    }
}
