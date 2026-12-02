package com.solucao.hipatec;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.solucao.hipatec.config.*;
import com.solucao.hipatec.controller.*;
import com.solucao.hipatec.service.*;
import com.solucao.hipatec.model.*;
import com.solucao.hipatec.repository.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.mail.javamail.JavaMailSender;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, classes = EventosTests.Config.class, properties = {
    "spring.config.location=optional:classpath:/application-sessao-test.properties",
    "spring.datasource.url=jdbc:h2:mem:eventos;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver", "spring.jpa.hibernate.ddl-auto=create-drop",
    "hipatec.firebase.enabled=false", "hipatec.posts.enabled=false",
    "hipatec.recuperacao-senha.url=http://localhost:8100/redefinir-senha",
    "hipatec.mail.from=teste@hipatec.local"
})
class EventosTests {
  @TestConfiguration(proxyBeanMethods = false)
  @EnableAutoConfiguration
  @EntityScan("com.solucao.hipatec.model")
  // @EnableJpaRepositories("com.solucao.hipatec.repository")
  @Import({ SecurityConfig.class, CloudinaryConfig.class, SessaoController.class, com.solucao.hipatec.service.AdminService.class, com.solucao.hipatec.service.ContaService.class, EstudanteController.class, MentoraController.class,
      EstudanteService.class, MentoraService.class, PerfilController.class, PerfilService.class,
      PostController.class, MentoriaController.class, MentoriaService.class, HomeController.class,
      SeguimentoController.class, EventoController.class, EventoService.class })
  static class Config {
    @Bean
    BCryptPasswordEncoder encoder() {
      return new BCryptPasswordEncoder(4);
    }

    // @Bean
    // com.cloudinary.Cloudinary cloudinaryClient() {
    // return mock(com.cloudinary.Cloudinary.class);
    // }

    @Bean
    CloudinaryService cloudinaryService() {
      return mock(CloudinaryService.class);
    }

    @Bean
    PostService posts() {
      return mock(PostService.class);
    }

    @Bean
    JavaMailSender mail() {
      return mock(JavaMailSender.class);
    }
  }

  @org.springframework.boot.test.web.server.LocalServerPort
  int port;
  @Autowired
  WebApplicationContext context;
  @Autowired
  EstudanteRepository estudantes;
  @Autowired
  MentoraRepository mentoras;
  @Autowired
  PerfilRepository perfis;
  @Autowired
  SeguimentoRepository seguimentos;
  @Autowired
  BCryptPasswordEncoder encoder;
  @Autowired
  PostService posts;
  @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
  EventoRepository eventos;
  MockMvc mvc;
  Estudante estudante;
  static int ip;
  String endereco;

  @BeforeEach
  void preparar() {
    org.springframework.test.util.ReflectionTestUtils.setField(context.getBean(SessaoController.class), "tentativas", new LimiteTentativas());
    mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    context.getBean(EventoRepository.class).deleteAll();
    seguimentos.deleteAll();
    perfis.deleteAll();
    estudantes.deleteAll();
    mentoras.deleteAll();
    reset(posts);
    estudante = new Estudante();
    estudante.setEmail("aluna@example.test");
    estudante.setNome("Aluna");
    estudante.setSenha("{bcrypt}" + encoder.encode("TesteLocal123!"));
    estudante = estudantes.save(estudante);
    var perfil = new Perfil();
    perfil.setId_estudante(estudante.getId());
    perfil.setUsuario("aluna");
    perfis.save(perfil);
    endereco = "192.0.2." + (++ip);
  }

  MockHttpSession entrar(String role, String email) throws Exception {
    return (MockHttpSession) mvc.perform(post("/auth/login").with(csrf()).with(r -> {
      r.setRemoteAddr(endereco);
      return r;
    })
        .contentType("application/json")
        .content("{\"role\":\"" + role + "\",\"email\":\"" + email + "\",\"senha\":\"TesteLocal123!\"}"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.senhaHash").doesNotExist()).andReturn().getRequest()
        .getSession(false);
  }

  @Test
  void criaDiaCivilRecuperaENovaSessao() throws Exception {
    var sessao = entrar("estudantes", estudante.getEmail());
    String corpo = "{\"titulo\":\"Estudo\",\"data\":\"2026-12-01\",\"visibilidade\":\"PRIVADO\",\"requisicaoId\":\"11111111-1111-4111-8111-111111111111\"}";
    mvc.perform(post("/eventos").session(sessao).with(csrf()).contentType("application/json").content(corpo))
      .andExpect(status().isCreated()).andExpect(jsonPath("$.data").value("2026-12-01"))
      .andExpect(jsonPath("$.horario").isEmpty()).andExpect(jsonPath("$.fuso").value("America/Sao_Paulo"));
    mvc.perform(post("/eventos").session(sessao).with(csrf()).contentType("application/json").content(corpo)).andExpect(status().isCreated());
    var novaSessao = entrar("estudantes", estudante.getEmail());
    mvc.perform(get("/eventos?de=2026-12-01&ate=2026-12-31").session(novaSessao))
      .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
  }
  String evento(String visibilidade, String extra) {
    return "{\"titulo\":\"Encontro\",\"data\":\"2026-12-01\",\"visibilidade\":\""+visibilidade+"\",\"requisicaoId\":\""+java.util.UUID.randomUUID()+"\""+extra+"}";
  }
  String publicar(MockHttpSession sessao, String corpo) throws Exception {
    return mvc.perform(post("/eventos").session(sessao).with(csrf()).contentType("application/json").content(corpo))
      .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
  }
  @Test void acessoPrivadoPublicoCsrfEIdentidadesColidentes() throws Exception {
    var dona = entrar("estudantes", estudante.getEmail());
    var mentora = new Mentora(); mentora.setEmail("mentora@example.test"); mentora.setSenha(estudante.getSenha()); mentora.setAprovada(true);
    mentora = mentoras.save(mentora);
    var perfil = new Perfil(); perfil.setId_mentora(mentora.getId()); perfil.setUsuario("mentora"); perfis.save(perfil);
    var outra = entrar("mentoras", mentora.getEmail());
    var privado = publicar(dona, evento("PRIVADO", ",\"proprietarioPerfilId\":9999"));
    var id = new tools.jackson.databind.ObjectMapper().readTree(privado).get("id").asLong();
    mvc.perform(get("/eventos/"+id).session(dona)).andExpect(status().isOk());
    mvc.perform(get("/eventos/"+id).session(outra)).andExpect(status().isNotFound());
    mvc.perform(get("/eventos/"+id)).andExpect(status().isUnauthorized());
    mvc.perform(get("/eventos?de=2026-12-01&ate=2026-12-31")).andExpect(status().isUnauthorized());
    mvc.perform(post("/eventos").session(dona).contentType("application/json").content(evento("PRIVADO", ""))).andExpect(status().isForbidden());
    mvc.perform(post("/eventos").session(dona).with(csrf()).contentType("application/json").content(evento("PUBLICO", ""))).andExpect(status().isForbidden());
    publicar(outra, evento("PUBLICO", ",\"horario\":\"14:30\""));
    mvc.perform(get("/eventos?de=2026-12-01&ate=2026-12-31").session(dona)).andExpect(jsonPath("$.length()").value(2));
    mvc.perform(get("/eventos?de=2026-12-01&ate=2026-12-31").session(outra)).andExpect(jsonPath("$.length()").value(1));
    mentora.setAprovada(false); mentoras.save(mentora);
    mvc.perform(get("/eventos/"+id).session(outra)).andExpect(status().isUnauthorized());
  }
  @Test void validaEntradasIntervalosELimitesSemGravar() throws Exception {
    var sessao = entrar("estudantes", estudante.getEmail());
    String valido = evento("PRIVADO", "");
    for (String corpo : new String[]{valido.replace("Encontro", " "), valido.replace("Encontro", "x".repeat(161)),
        valido.replace("2026-12-01", "2026-02-30"), valido.replace("2026-12-01", "1999-12-31"),
        evento("INVALIDO", ""), evento("PRIVADO", ",\"horario\":\"25:00\""),
        evento("PRIVADO", ",\"horario\":\"12:30:01\""),
        evento("PRIVADO", ",\"horario\":\"00:30\"").replace("2026-12-01", "2018-11-04"),
        evento("PRIVADO", ",\"descricao\":\""+"x".repeat(4001)+"\"")}) {
      mvc.perform(post("/eventos").session(sessao).with(csrf()).contentType("application/json").content(corpo)).andExpect(status().isBadRequest());
    }
    mvc.perform(get("/eventos?de=2026-12-31&ate=2026-12-01").session(sessao)).andExpect(status().isBadRequest());
    mvc.perform(get("/eventos?de=2026-01-01&ate=2028-12-01").session(sessao)).andExpect(status().isBadRequest());
    assertEquals(0, context.getBean(EventoRepository.class).count());
  }
  @Test void repeticaoComDadosDiferentesNaoSobrescreve() throws Exception {
    var sessao = entrar("estudantes", estudante.getEmail()); var corpo = evento("PRIVADO", "");
    publicar(sessao, corpo);
    mvc.perform(post("/eventos").session(sessao).with(csrf()).contentType("application/json").content(corpo.replace("Encontro", "Outro")))
      .andExpect(status().isConflict());
    assertEquals(1, context.getBean(EventoRepository.class).count());
    assertEquals("Encontro", context.getBean(EventoRepository.class).findAll().get(0).getTitulo());
  }
  @Test void falhaDePersistenciaNaoConfirmaNemGrava() throws Exception {
    var sessao = entrar("estudantes", estudante.getEmail());
    doThrow(new org.springframework.dao.DataAccessResourceFailureException("falha sintética"))
      .when(eventos).saveAndFlush(any(Evento.class));
    assertThrows(Exception.class, () -> mvc.perform(post("/eventos").session(sessao).with(csrf())
      .contentType("application/json").content(evento("PRIVADO", ""))));
    assertEquals(0, eventos.count());
  }

  @Test void catalogoNaoEInscricaoEPrivadoNaoAceitaParticipante() throws Exception {
    var sessao = entrar("estudantes", estudante.getEmail());
    mvc.perform(get("/mentorias/minhas").session(sessao)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    var privado = publicar(sessao, evento("PRIVADO", ""));
    var id = new tools.jackson.databind.ObjectMapper().readTree(privado).get("id").asLong();
    mvc.perform(put("/eventos/"+id+"/participacao").session(sessao).with(csrf()).contentType("application/json").content("{\"status\":\"ATIVA\"}"))
      .andExpect(status().isConflict());
  }

  // Fase 4 refinement-20261115: mentoria ao vivo com link Google Meet fornecido pela mentora.
  @Test void mentoriaAoVivoValidaMeetFormatoDataEAcessoAoLink() throws Exception {
    var repo = context.getBean(MentoriaRepository.class);
    context.getBean(InscricaoMentoriaRepository.class).deleteAll(); repo.deleteAll();
    // ConteudosTests herda esta classe e lista /mentorias no mesmo banco: não deixar dados para trás.
    try { mentoriaAoVivo(repo); } finally { context.getBean(InscricaoMentoriaRepository.class).deleteAll(); repo.deleteAll(); }
  }

  private void mentoriaAoVivo(MentoriaRepository repo) throws Exception {
    var mentora = new Mentora(); mentora.setNome("Mentora"); mentora.setEmail("mentora@example.test");
    mentora.setSenha(estudante.getSenha()); mentora.setAprovada(true); mentora = mentoras.save(mentora);
    var p = new Perfil(); p.setId_mentora(mentora.getId()); p.setUsuario("mentora"); perfis.save(p);
    var dona = entrar("mentoras", mentora.getEmail());
    var json = new tools.jackson.databind.ObjectMapper();
    var criada = json.readTree(mvc.perform(post("/mentorias").session(dona).with(csrf()).contentType("application/json")
        .content("{\"titulo\":\"Mentoria TEST\",\"descricao\":\"Sintética\",\"formato\":\"Online\",\"area\":\"Dados\",\"requisicaoId\":\"00000000-0000-4000-8000-000000000004\"}"))
      .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
    int id = criada.get("id").asInt();
    var sp = java.time.ZoneId.of("America/Sao_Paulo");
    var futuro = java.time.LocalDateTime.now(sp).plusDays(7).withSecond(0).withNano(0).toString();
    var passado = java.time.LocalDateTime.now(sp).minusHours(1).withSecond(0).withNano(0).toString();
    java.util.function.BiFunction<String, String, String> corpo = (extra, versao) ->
      "{\"titulo\":\"Mentoria TEST\",\"descricao\":\"Sintética\",\"area\":\"Dados\",\"capacidade\":1,\"versao\":" + versao + "," + extra + "}";
    var meet = "https://meet.google.com/abc-defg-hij";
    String[][] invalidos = {
      { "\"formato\":\"Presencial\",\"encontro\":\"" + futuro + "\",\"linkEncontro\":\"" + meet + "\"", "presencial" },
      { "\"formato\":\"Online\",\"encontro\":\"" + futuro + "\",\"linkEncontro\":\"https://example.test/sala\"", "Google Meet" },
      { "\"formato\":\"Online\",\"encontro\":\"" + futuro + "\",\"linkEncontro\":\"" + meet + "?authuser=aluna@example.test\"", "Google Meet" },
      { "\"formato\":\"Online\",\"encontro\":\"" + futuro + "\",\"linkEncontro\":\"http://meet.google.com/abc-defg-hij\"", "HTTPS" },
      { "\"formato\":\"Online\",\"linkEncontro\":\"" + meet + "\"", "data e o horário" },
      { "\"formato\":\"Online\",\"encontro\":\"" + passado + "\",\"linkEncontro\":\"" + meet + "\"", "futuros" },
    };
    for (var caso : invalidos)
      mvc.perform(put("/mentorias/" + id).session(dona).with(csrf()).contentType("application/json").content(corpo.apply(caso[0], "0")))
        .andExpect(status().isBadRequest()).andExpect(r -> assertTrue(r.getResponse().getErrorMessage().contains(caso[1]), caso[1] + " ≠ " + r.getResponse().getErrorMessage()));
    var semAlteracao = repo.findById(id).orElseThrow();
    assertNull(semAlteracao.getLinkEncontro()); assertNull(semAlteracao.getEncontro()); assertEquals(0L, semAlteracao.getVersao());

    var estudanteSessao = entrar("estudantes", estudante.getEmail());
    mvc.perform(put("/mentorias/" + id).session(estudanteSessao).with(csrf()).contentType("application/json")
        .content(corpo.apply("\"formato\":\"Online\",\"encontro\":\"" + futuro + "\",\"linkEncontro\":\"" + meet + "\"", "0"))).andExpect(status().isForbidden());
    mvc.perform(put("/mentorias/" + id).session(dona).with(csrf()).contentType("application/json")
        .content(corpo.apply("\"formato\":\"Híbrido\",\"encontro\":\"" + futuro + "\",\"linkEncontro\":\"" + meet + "\"", "0")))
      .andExpect(status().isOk()).andExpect(jsonPath("$.linkEncontro").value(meet)).andExpect(jsonPath("$.formato").value("Híbrido"));
    // Link inalterado não autoriza apagar a data (achado do roteiro de navegador, rodada 3).
    mvc.perform(put("/mentorias/" + id).session(dona).with(csrf()).contentType("application/json")
        .content(corpo.apply("\"formato\":\"Híbrido\",\"linkEncontro\":\"" + meet + "\"", "1")))
      .andExpect(status().isBadRequest());

    // A2: catálogo e resposta de inscrição são metadados; links exigem leitura autorizada separada.
    mvc.perform(get("/mentorias").session(estudanteSessao)).andExpect(jsonPath("$[0].linkEncontro").doesNotExist()).andExpect(jsonPath("$[0].encontro").exists());
    mvc.perform(put("/mentorias/" + id + "/participacao").session(estudanteSessao).with(csrf()).contentType("application/json").content("{\"status\":\"ATIVA\"}"))
      .andExpect(status().isOk()).andExpect(jsonPath("$.linkEncontro").doesNotExist());
    mvc.perform(get("/mentorias/" + id + "/conteudo").session(estudanteSessao)).andExpect(status().isOk()).andExpect(jsonPath("$.linkEncontro").value(meet));
    mvc.perform(put("/mentorias/" + id + "/participacao").session(estudanteSessao).with(csrf()).contentType("application/json").content("{\"status\":\"CANCELADA\"}"))
      .andExpect(status().isOk()).andExpect(jsonPath("$.linkEncontro").doesNotExist());

    mvc.perform(get("/mentorias/" + id + "/conteudo").session(estudanteSessao)).andExpect(status().isForbidden());

    // Encontro já passado e não alterado continua editável (correção de descrição/gravação); trocar para Presencial exige remover o link.
    var registrada = repo.findById(id).orElseThrow(); registrada.setEncontro(java.time.LocalDateTime.parse(passado)); repo.saveAndFlush(registrada);
    var v = repo.findById(id).orElseThrow().getVersao();
    mvc.perform(put("/mentorias/" + id).session(dona).with(csrf()).contentType("application/json")
        .content(corpo.apply("\"formato\":\"Presencial\",\"encontro\":\"" + passado + "\",\"linkGravacao\":\"https://example.test/gravacao\"", String.valueOf(v))))
      .andExpect(status().isOk()).andExpect(jsonPath("$.linkEncontro").doesNotExist()).andExpect(jsonPath("$.linkGravacao").value("https://example.test/gravacao"));

    // Fuso: "agora" é America/Sao_Paulo, independente do fuso da JVM (suíte também roda com -Duser.timezone=UTC/Asia/Tokyo).
    // +2 h em Brasília ainda é passado em UTC: uma regressão para UTC recusaria. −1 min em Brasília é futuro em fusos atrás: uma regressão aceitaria.
    var agoraSp = java.time.LocalDateTime.now(sp).withSecond(0).withNano(0);
    v = repo.findById(id).orElseThrow().getVersao();
    mvc.perform(put("/mentorias/" + id).session(dona).with(csrf()).contentType("application/json")
        .content(corpo.apply("\"formato\":\"Online\",\"encontro\":\"" + agoraSp.minusMinutes(1) + "\",\"linkEncontro\":\"" + meet + "\"", String.valueOf(v))))
      .andExpect(status().isBadRequest());
    var doisH = agoraSp.plusHours(2);
    mvc.perform(put("/mentorias/" + id).session(dona).with(csrf()).contentType("application/json")
        .content(corpo.apply("\"formato\":\"Online\",\"encontro\":\"" + doisH + "\",\"linkEncontro\":\"" + meet + "\"", String.valueOf(v))))
      .andExpect(status().isOk());
    // Recarga devolve o mesmo horário civil enviado, sem deslocamento de fuso.
    var relido = json.readTree(mvc.perform(get("/mentorias/minhas").session(entrar("mentoras", mentora.getEmail())))
      .andReturn().getResponse().getContentAsString()).get(0).get("encontro").asText();
    assertEquals(doisH, java.time.LocalDateTime.parse(relido));

    // Transição: link legado não-Meet (contrato anterior aceitava qualquer HTTPS) não trava edições não relacionadas.
    var legado = "https://example.test/encontro";
    var antiga = repo.findById(id).orElseThrow(); antiga.setLinkEncontro(legado); repo.saveAndFlush(antiga);
    v = repo.findById(id).orElseThrow().getVersao();
    mvc.perform(put("/mentorias/" + id).session(dona).with(csrf()).contentType("application/json")
        .content(corpo.apply("\"formato\":\"Online\",\"encontro\":\"" + doisH + "\",\"linkEncontro\":\"" + legado + "\"", String.valueOf(v)).replace("Sintética", "Descrição corrigida")))
      .andExpect(status().isOk()).andExpect(jsonPath("$.linkEncontro").value(legado)).andExpect(jsonPath("$.descricao").value("Descrição corrigida"));
    v = repo.findById(id).orElseThrow().getVersao();
    mvc.perform(put("/mentorias/" + id).session(dona).with(csrf()).contentType("application/json")
        .content(corpo.apply("\"formato\":\"Online\",\"encontro\":\"" + doisH + "\",\"linkEncontro\":\"https://example.test/outra-sala\"", String.valueOf(v))))
      .andExpect(status().isBadRequest());
    mvc.perform(put("/mentorias/" + id).session(dona).with(csrf()).contentType("application/json")
        .content(corpo.apply("\"formato\":\"Presencial\",\"encontro\":\"" + doisH + "\",\"linkEncontro\":\"" + legado + "\"", String.valueOf(v))))
      .andExpect(status().isBadRequest());
    // Recusas não apagam o link legado autorizado.
    mvc.perform(get("/mentorias/minhas").session(dona)).andExpect(jsonPath("$[0].linkEncontro").doesNotExist());
    mvc.perform(get("/mentorias/" + id + "/conteudo").session(dona)).andExpect(jsonPath("$.linkEncontro").value(legado));
  }
}
