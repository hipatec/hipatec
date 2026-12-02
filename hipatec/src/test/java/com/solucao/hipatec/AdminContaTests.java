package com.solucao.hipatec;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.solucao.hipatec.config.*;
import com.solucao.hipatec.controller.*;
import com.solucao.hipatec.model.*;
import com.solucao.hipatec.repository.*;
import com.solucao.hipatec.service.*;
import java.sql.Connection;
import java.time.LocalDateTime;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

// H2 + MockMvc. O trigger de tombstone aqui é o equivalente H2 (classe abaixo) do trigger PostgreSQL da migração;
// a prova no PostgreSQL 18 real fica no script SQL/HTTP da fase 2 (fora do Git).
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, classes = AdminContaTests.Config.class, properties = {
    "spring.config.location=optional:classpath:/application-sessao-test.properties",
    "spring.datasource.url=jdbc:h2:mem:adminconta;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver", "spring.jpa.hibernate.ddl-auto=create-drop",
    "hipatec.firebase.enabled=false", "hipatec.posts.enabled=false",
    "hipatec.recuperacao-senha.url=http://localhost:8100/redefinir-senha", "hipatec.mail.from=teste@hipatec.local"
})
class AdminContaTests {
  @TestConfiguration(proxyBeanMethods = false)
  @EnableAutoConfiguration
  @EntityScan("com.solucao.hipatec.model")
  @Import({ SecurityConfig.class, CloudinaryConfig.class, SessaoController.class, AdminService.class, ContaService.class,
      AdminController.class, EstudanteController.class, MentoraController.class, EstudanteService.class, MentoraService.class,
      PerfilController.class, PerfilService.class, PostController.class, MentoriaController.class, MentoriaService.class, HomeController.class })
  static class Config {
    @Bean BCryptPasswordEncoder encoder() { return new BCryptPasswordEncoder(4); }
    @Bean CloudinaryService cloudinaryService() { return mock(CloudinaryService.class); }
    @Bean PostService posts() { return mock(PostService.class); }
    @Bean JavaMailSender mail() { return mock(JavaMailSender.class); }
  }

  /** Equivalente H2 de registrar_conta_excluida(): mesma transação do DELETE. */
  public static class Tombstone implements org.h2.api.Trigger {
    String origem; int coluna;
    public void init(Connection c, String schema, String trigger, String tabela, boolean antes, int tipo) throws java.sql.SQLException {
      origem = tabela.toLowerCase();
      try (var st = c.prepareStatement("SELECT ORDINAL_POSITION FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_NAME = ? AND COLUMN_NAME = 'ID'")) {
        st.setString(1, tabela); var rs = st.executeQuery(); rs.next(); coluna = rs.getInt(1) - 1;
      }
    }
    public void fire(Connection c, Object[] antigo, Object[] novo) throws java.sql.SQLException {
      try (var st = c.prepareStatement("INSERT INTO conta_excluida(origem, origem_id) VALUES (?, ?)")) {
        st.setString(1, origem); st.setObject(2, antigo[coluna]); st.executeUpdate();
      }
    }
  }

  static final String SENHA = "TesteLocal123!";
  @Autowired WebApplicationContext context;
  @Autowired EstudanteRepository estudantes;
  @Autowired MentoraRepository mentoras;
  @Autowired PerfilRepository perfis;
  @Autowired SeguimentoRepository seguimentos;
  @Autowired AdministradorRepository admins;
  @Autowired DecisaoMentoraRepository decisoes;
  @Autowired DenunciaRepository denuncias;
  @Autowired ModeracaoRepository moderacoes;
  @Autowired MentoriaRepository mentorias;
  @Autowired BCryptPasswordEncoder encoder;
  @Autowired PostService posts;
  @Autowired JdbcTemplate jdbc;
  MockMvc mvc;
  Estudante aluna; Mentora pendente; Mentora aprovada; Administrador admin;
  Perfil perfilAluna, perfilOutra;
  static int ip;
  String endereco;

  @BeforeEach
  void preparar() {
    mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    jdbc.execute("CREATE TABLE IF NOT EXISTS conta_excluida(id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY, origem VARCHAR(20) NOT NULL, "
        + "origem_id INTEGER NOT NULL, excluido_em TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP NOT NULL, UNIQUE(origem, origem_id))");
    jdbc.execute("DELETE FROM conta_excluida");
    instalarTriggers();
    moderacoes.deleteAll(); denuncias.deleteAll(); jdbc.execute("DELETE FROM inscricao_mentoria"); decisoes.deleteAll(); admins.deleteAll(); mentorias.deleteAll();
    seguimentos.deleteAll(); perfis.deleteAll(); estudantes.deleteAll(); mentoras.deleteAll();
    jdbc.execute("DELETE FROM conta_excluida");
    reset(posts);
    aluna = estudantes.save(conta(new Estudante(), "aluna@example.test"));
    var outra = estudantes.save(conta(new Estudante(), "outra@example.test"));
    perfilAluna = perfil("aluna", aluna.getId(), null);
    perfilOutra = perfil("outra", outra.getId(), null);
    pendente = mentoras.save(conta(new Mentora(), "pendente@example.test"));
    perfil("pendente", null, pendente.getId());
    aprovada = conta(new Mentora(), "mentora@example.test"); aprovada.setAprovada(true); aprovada = mentoras.save(aprovada);
    perfil("mentora", null, aprovada.getId());
    admin = new Administrador(); admin.setEmail("admin-teste@example.test"); admin.setSenha("{bcrypt}" + encoder.encode(SENHA));
    admin = admins.save(admin);
    endereco = "198.51.100." + (++ip);
  }

  void instalarTriggers() {
    for (var tabela : new String[] { "estudante", "mentora" })
      jdbc.execute("CREATE TRIGGER IF NOT EXISTS trg_" + tabela + "_excluida AFTER DELETE ON " + tabela + " FOR EACH ROW CALL \""
          + Tombstone.class.getName() + "\"");
  }

  <T> T conta(T conta, String email) {
    if (conta instanceof Estudante e) { e.setEmail(email); e.setNome("Pessoa " + email); e.setSenha("{bcrypt}" + encoder.encode(SENHA)); }
    if (conta instanceof Mentora m) { m.setEmail(email); m.setNome("Pessoa " + email); m.setSenha("{bcrypt}" + encoder.encode(SENHA)); }
    return conta;
  }

  Perfil perfil(String usuario, Integer estudante, Integer mentora) {
    var p = new Perfil(); p.setUsuario(usuario); p.setId_estudante(estudante); p.setId_mentora(mentora); p.setBiografia("bio " + usuario);
    p.setPfp("https://example.test/" + usuario + ".png");
    return perfis.save(p);
  }

  MockHttpSession entrar(String role, String email, int esperado) throws Exception {
    return (MockHttpSession) mvc.perform(post("/auth/login").with(csrf()).with(r -> { r.setRemoteAddr(endereco); return r; })
        .contentType("application/json").content("{\"role\":\"" + role + "\",\"email\":\"" + email + "\",\"senha\":\"" + SENHA + "\"}"))
        .andExpect(status().is(esperado)).andReturn().getRequest().getSession(false);
  }

  MockHttpSession entrarAdmin() throws Exception { return entrar("administradores", admin.getEmail(), 200); }

  String decisao(String acao, String motivo) {
    return "{\"acao\":\"" + acao + "\"" + (motivo == null ? "" : ",\"motivo\":\"" + motivo + "\"") + "}";
  }

  @Test
  void pessoasComunsPendentesEVisitantesNaoAcessamAdministracao() throws Exception {
    mvc.perform(get("/admin/mentoras")).andExpect(status().isUnauthorized());
    mvc.perform(post("/admin/mentoras/" + pendente.getId() + "/decisoes").with(csrf()).contentType("application/json")
        .content(decisao("APROVAR", null))).andExpect(status().isUnauthorized());
    entrar("mentoras", pendente.getEmail(), 200); // sessão exclusiva de exclusão
    for (var sessao : new MockHttpSession[] { entrar("estudantes", aluna.getEmail(), 200), entrar("mentoras", aprovada.getEmail(), 200) }) {
      mvc.perform(get("/admin/mentoras").session(sessao)).andExpect(status().isForbidden());
      mvc.perform(get("/admin/denuncias").session(sessao)).andExpect(status().isForbidden());
      mvc.perform(post("/admin/mentoras/" + pendente.getId() + "/decisoes").session(sessao).with(csrf()).contentType("application/json")
          .content(decisao("APROVAR", null))).andExpect(status().isForbidden());
      mvc.perform(post("/admin/moderacoes").session(sessao).with(csrf()).contentType("application/json")
          .content("{\"postId\":\"p1\",\"motivo\":\"x\"}")).andExpect(status().isForbidden());
    }
    // E-mail/senha de pessoa comum não viram administração por escolher o papel.
    entrar("administradores", aluna.getEmail(), 401);
    entrar("administradores", aprovada.getEmail(), 401);
    assertFalse(mentoras.findById(pendente.getId()).orElseThrow().getAprovada());
    assertEquals(0, decisoes.count());
    verifyNoInteractions(posts);
  }

  @Test
  void aprovaRecusaRevogaComTrilhaIdempotenciaERevalidacao() throws Exception {
    var adm = entrarAdmin();
    mvc.perform(get("/admin/mentoras").session(adm)).andExpect(status().isOk())
        .andExpect(jsonPath("$[0].id").value(pendente.getId())).andExpect(jsonPath("$[0].situacao").value("PENDENTE"));
    var url = "/admin/mentoras/" + pendente.getId() + "/decisoes";
    mvc.perform(post(url).session(adm).contentType("application/json").content(decisao("APROVAR", null))).andExpect(status().isForbidden()); // sem CSRF
    mvc.perform(post(url).session(adm).with(csrf()).contentType("application/json").content(decisao("RECUSAR", null))).andExpect(status().isBadRequest());
    mvc.perform(post(url).session(adm).with(csrf()).contentType("application/json").content(decisao("RECUSAR", "Dados incompletos")))
        .andExpect(status().isOk()).andExpect(jsonPath("$.situacao").value("RECUSADA"))
        .andExpect(jsonPath("$.historico[0].administradorId").value(admin.getId()))
        .andExpect(jsonPath("$.historico[0].motivo").value("Dados incompletos"));
    // Retry da mesma decisão: idempotente, sem segunda linha.
    mvc.perform(post(url).session(adm).with(csrf()).contentType("application/json").content(decisao("RECUSAR", "Dados incompletos")))
        .andExpect(status().isOk());
    assertEquals(1, decisoes.count());
    mvc.perform(post(url).session(adm).with(csrf()).contentType("application/json").content(decisao("REVOGAR", "x"))).andExpect(status().isConflict());
    mvc.perform(post(url).session(adm).with(csrf()).contentType("application/json").content(decisao("APROVAR", null)))
        .andExpect(status().isOk()).andExpect(jsonPath("$.situacao").value("APROVADA"));
    var sessaoMentora = entrar("mentoras", pendente.getEmail(), 200);
    mvc.perform(get("/auth/session").session(sessaoMentora)).andExpect(status().isOk());
    mvc.perform(post(url).session(adm).with(csrf()).contentType("application/json").content(decisao("RECUSAR", "tarde"))).andExpect(status().isConflict());
    mvc.perform(post(url).session(adm).with(csrf()).contentType("application/json").content(decisao("REVOGAR", "Conduta")))
        .andExpect(status().isOk()).andExpect(jsonPath("$.situacao").value("REVOGADA"));
    // Revogação derruba a sessão plena; novo login só recebe escopo restrito.
    mvc.perform(get("/auth/session").session(sessaoMentora)).andExpect(status().isUnauthorized());
    entrar("mentoras", pendente.getEmail(), 200);
    var trilha = decisoes.findByMentoraIdOrderByIdDesc(pendente.getId());
    assertEquals(java.util.List.of("REVOGAR", "APROVAR", "RECUSAR"), trilha.stream().map(DecisaoMentora::getAcao).toList());
    assertTrue(trilha.stream().allMatch(d -> admin.getId().equals(d.getAdministradorId()) && d.getCriadoEm() != null));
    mvc.perform(post("/admin/mentoras/999999/decisoes").session(adm).with(csrf()).contentType("application/json")
        .content(decisao("APROVAR", null))).andExpect(status().isNotFound());
  }

  @Test
  void administracaoInativadaPerdeSessaoENaoAgeComoPessoa() throws Exception {
    var adm = entrarAdmin();
    mvc.perform(post("/posts").session(adm).with(csrf()).contentType("application/json").content("{\"conteudo\":\"oi\"}"))
        .andExpect(status().isForbidden());
    mvc.perform(post("/mentorias").session(adm).with(csrf()).contentType("application/json").content("{}")).andExpect(status().isForbidden());
    mvc.perform(post("/auth/conta/excluir").session(adm).with(csrf()).contentType("application/json")
        .content("{\"senha\":\"" + SENHA + "\",\"confirmacao\":\"EXCLUIR\"}")).andExpect(status().isForbidden());
    admin.setAtivo(false); admins.save(admin);
    mvc.perform(get("/admin/mentoras").session(adm)).andExpect(status().isUnauthorized());
    entrar("administradores", admin.getEmail(), 401);
  }

  Denuncia denuncia(String comentario) {
    var d = new Denuncia(); d.setPerfilId(perfilOutra.getId()); d.setPostId("post-1"); d.setComentarioId(comentario);
    d.setMotivo("spam"); d.setAutorPerfilId(perfilAluna.getId()); d.setEvidencia("{\"versao\":1,\"publicacao\":{\"conteudo\":\"texto denunciado\"}}");
    return denuncias.save(d);
  }

  @Test
  void decisaoDeDenunciaRemoveComEvidenciaEIdempotencia() throws Exception {
    var adm = entrarAdmin();
    var alvo = denuncia("");
    var comentario = denuncia("c-1");
    mvc.perform(get("/admin/denuncias").session(adm)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
        .andExpect(jsonPath("$[1].evidencia").value(alvo.getEvidencia()));
    var url = "/admin/denuncias/" + alvo.getId() + "/decisao";
    mvc.perform(post(url).session(adm).with(csrf()).contentType("application/json").content("{\"decisao\":\"REMOVER\"}"))
        .andExpect(status().isBadRequest());
    mvc.perform(post(url).session(adm).with(csrf()).contentType("application/json").content("{\"decisao\":\"REMOVER\",\"justificativa\":\"Spam confirmado\"}"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ANALISADA")).andExpect(jsonPath("$.decisao").value("REMOVIDO"))
        .andExpect(jsonPath("$.decididoPor").value(admin.getId()));
    mvc.perform(post(url).session(adm).with(csrf()).contentType("application/json").content("{\"decisao\":\"REMOVER\",\"justificativa\":\"retry\"}"))
        .andExpect(status().isOk());
    mvc.perform(post(url).session(adm).with(csrf()).contentType("application/json").content("{\"decisao\":\"MANTER\",\"justificativa\":\"outra\"}"))
        .andExpect(status().isConflict());
    verify(posts, times(1)).moderarPost("post-1");
    var registro = moderacoes.findByPostIdAndComentarioId("post-1", "").orElseThrow();
    assertEquals(alvo.getEvidencia(), registro.getEvidencia());
    assertEquals("CONCLUIDA", registro.getStatus());
    assertEquals(alvo.getId(), registro.getDenunciaId());
    assertEquals(perfilAluna.getId(), registro.getAutorPerfilId());
    // Denúncia (e sua evidência) não é apagada pela decisão.
    assertEquals(alvo.getEvidencia(), denuncias.findById(alvo.getId()).orElseThrow().getEvidencia());
    mvc.perform(post("/admin/denuncias/" + comentario.getId() + "/decisao").session(adm).with(csrf()).contentType("application/json")
        .content("{\"decisao\":\"MANTER\",\"justificativa\":\"Sem violação\"}")).andExpect(jsonPath("$.decisao").value("MANTIDO"));
    verify(posts, never()).moderarComentario(any(), any());
  }


  @Test
  void moderacaoPreservaJsonIntegralAntesDeRemover() throws Exception {
    var alvo = new Post(); alvo.setId("evidencia-longa"); alvo.setAutorId(perfilAluna.getId());
    String texto = "\"\\😀".repeat(1000);
    alvo.setConteudo(texto); alvo.setImagemUrl("https://example.test/" + "x".repeat(1500));
    alvo.setImagemHash("hash-midia");
    when(posts.recuperar(alvo.getId())).thenReturn(alvo);
    doAnswer(inv -> {
      var registro = moderacoes.findByPostIdAndComentarioId(alvo.getId(), "").orElseThrow();
      assertEquals("PENDENTE", registro.getStatus());
      assertTrue(registro.getEvidencia().length() > 5000);
      var json = new com.fasterxml.jackson.databind.ObjectMapper().readTree(registro.getEvidencia());
      assertEquals(alvo.getImagemUrl(), json.get("imagemUrl").asText());
      assertEquals("hash-midia", json.get("imagemHash").asText());
      assertFalse(json.has("conteudoTruncado"));
      assertEquals(texto, json.get("conteudo").asText());
      return null;
    }).when(posts).moderarPost(alvo.getId());
    mvc.perform(post("/admin/moderacoes").session(entrarAdmin()).with(csrf()).contentType("application/json")
        .content("{\"postId\":\"evidencia-longa\",\"motivo\":\"TEST\"}"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONCLUIDA"));
    verify(posts).moderarPost(alvo.getId());
  }

  @Test
  void falhaSqlNaIntencaoNaoRemoveConteudo() throws Exception {
    var alvo = new Post(); alvo.setId("sql-falha"); alvo.setAutorId(perfilAluna.getId()); alvo.setConteudo("preservar");
    when(posts.recuperar(alvo.getId())).thenReturn(alvo);
    var adm = entrarAdmin();
    jdbc.execute("ALTER TABLE moderacao ADD CONSTRAINT bloqueia_intencao CHECK (post_id <> 'sql-falha')");
    try {
      assertThrows(Exception.class, () -> mvc.perform(post("/admin/moderacoes").session(adm).with(csrf()).contentType("application/json")
          .content("{\"postId\":\"sql-falha\",\"motivo\":\"TEST\"}")));
      assertTrue(moderacoes.findByPostIdAndComentarioId(alvo.getId(), "").isEmpty());
      verify(posts, never()).moderarPost(any());
    } finally { jdbc.execute("ALTER TABLE moderacao DROP CONSTRAINT bloqueia_intencao"); }
  }

  @Test
  void moderacaoGuardaIntencaoDuravelAntesDoRtdbERetryConcluiAposFalhas() throws Exception {
    var adm = entrarAdmin();
    var post = new Post(); post.setId("post-2"); post.setAutorId(perfilAluna.getId()); post.setConteudo("conteúdo de terceira");
    when(posts.recuperar("post-2")).thenReturn(post);
    var corpo = "{\"postId\":\"post-2\",\"motivo\":\"Violação\"}";
    // 1) Falha verificada do SDK (timeout) antes da remoção: 503, intenção+evidência confirmadas, conteúdo intacto.
    doThrow(new java.util.concurrent.TimeoutException("RTDB sem resposta")).when(posts).moderarPost("post-2");
    mvc.perform(post("/admin/moderacoes").session(adm).with(csrf()).contentType("application/json").content(corpo))
        .andExpect(status().isServiceUnavailable());
    var intencao = moderacoes.findByPostIdAndComentarioId("post-2", "").orElseThrow();
    assertEquals("PENDENTE", intencao.getStatus());
    assertTrue(intencao.getEvidencia().contains("conteúdo de terceira"));
    // 2) RTDB remove, mas a conclusão SQL falha: evidência e intenção continuam registradas.
    doAnswer(inv -> { jdbc.execute("ALTER TABLE moderacao ADD CONSTRAINT bloqueia_conclusao CHECK (status <> 'CONCLUIDA')"); return null; })
        .when(posts).moderarPost("post-2");
    assertThrows(Exception.class, () -> mvc.perform(post("/admin/moderacoes").session(adm).with(csrf()).contentType("application/json").content(corpo)));
    jdbc.execute("ALTER TABLE moderacao DROP CONSTRAINT bloqueia_conclusao");
    intencao = moderacoes.findByPostIdAndComentarioId("post-2", "").orElseThrow();
    assertEquals("PENDENTE", intencao.getStatus());
    assertTrue(intencao.getEvidencia().contains("conteúdo de terceira"));
    // 3) Retry: remoção idempotente repetida, conclusão gravada; sem segundo registro e com ator/motivo originais.
    doNothing().when(posts).moderarPost("post-2");
    mvc.perform(post("/admin/moderacoes").session(adm).with(csrf()).contentType("application/json").content("{\"postId\":\"post-2\",\"motivo\":\"outro\"}"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONCLUIDA")).andExpect(jsonPath("$.motivo").value("Violação"))
        .andExpect(jsonPath("$.administradorId").value(admin.getId()));
    assertEquals(1, moderacoes.count());
    mvc.perform(post("/admin/moderacoes").session(adm).with(csrf()).contentType("application/json").content(corpo)).andExpect(status().isOk());
    verify(posts, times(4)).moderarPost("post-2"); // concluída também reconcilia remoção idempotente
    verify(posts, times(1)).recuperar("post-2"); // evidência capturada uma única vez
    mvc.perform(get("/admin/moderacoes").session(adm)).andExpect(jsonPath("$[0].status").value("CONCLUIDA"));
  }

  @Test
  void denunciaDeComentarioRemoveComentarioEDenunciaComRemocaoPendenteNaoAceitaManter() throws Exception {
    var adm = entrarAdmin();
    var d = denuncia("c-1");
    doThrow(new java.util.concurrent.ExecutionException(new RuntimeException("rede"))).when(posts).moderarComentario("post-1", "c-1");
    var url = "/admin/denuncias/" + d.getId() + "/decisao";
    mvc.perform(post(url).session(adm).with(csrf()).contentType("application/json").content("{\"decisao\":\"REMOVER\",\"justificativa\":\"Assédio\"}"))
        .andExpect(status().isServiceUnavailable());
    assertEquals("PENDENTE", denuncias.findById(d.getId()).orElseThrow().getStatus());
    mvc.perform(post(url).session(adm).with(csrf()).contentType("application/json").content("{\"decisao\":\"MANTER\",\"justificativa\":\"x\"}"))
        .andExpect(status().isConflict());
    doNothing().when(posts).moderarComentario("post-1", "c-1");
    mvc.perform(post(url).session(adm).with(csrf()).contentType("application/json").content("{\"decisao\":\"REMOVER\",\"justificativa\":\"Assédio\"}"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.decisao").value("REMOVIDO"));
    var m = moderacoes.findByPostIdAndComentarioId("post-1", "c-1").orElseThrow();
    assertEquals("CONCLUIDA", m.getStatus()); assertEquals(d.getEvidencia(), m.getEvidencia()); assertEquals(d.getId(), m.getDenunciaId());
    verify(posts, times(2)).moderarComentario("post-1", "c-1");
    verify(posts, never()).moderarPost(any());
  }

  @Test
  void retomarPelosConteudosConcluiDenunciaComAtorMotivoEEvidenciaOriginais() throws Exception {
    var adm = entrarAdmin();
    var d = denuncia("c-1");
    doThrow(new java.util.concurrent.TimeoutException()).when(posts).moderarComentario("post-1", "c-1");
    mvc.perform(post("/admin/denuncias/" + d.getId() + "/decisao").session(adm).with(csrf()).contentType("application/json")
        .content("{\"decisao\":\"REMOVER\",\"justificativa\":\"Motivo original\"}"))
        .andExpect(status().isServiceUnavailable());
    doNothing().when(posts).moderarComentario("post-1", "c-1");
    for (int i = 0; i < 2; i++) {
      mvc.perform(post("/admin/moderacoes").session(adm).with(csrf()).contentType("application/json")
          .content("{\"postId\":\"post-1\",\"comentarioId\":\"c-1\",\"motivo\":\"Motivo retry\"}"))
          .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONCLUIDA"));
    }
    // Estado histórico produzido pela versão anterior: intenção concluída, denúncia pendente.
    jdbc.update("UPDATE denuncia SET status='PENDENTE', decisao=NULL, justificativa=NULL, decidido_por=NULL, decidido_em=NULL WHERE id=?", d.getId());
    mvc.perform(post("/admin/moderacoes").session(adm).with(csrf()).contentType("application/json")
        .content("{\"postId\":\"post-1\",\"comentarioId\":\"c-1\",\"motivo\":\"Retry histórico\"}"))
        .andExpect(status().isOk());
    verify(posts, times(4)).moderarComentario("post-1", "c-1");
    var finalizada = denuncias.findById(d.getId()).orElseThrow();
    assertEquals("REMOVIDO", finalizada.getDecisao());
    assertEquals("ANALISADA", finalizada.getStatus());
    assertEquals("Motivo original", finalizada.getJustificativa());
    assertEquals(admin.getId(), finalizada.getDecididoPor());
    assertEquals(d.getEvidencia(), finalizada.getEvidencia());
    assertNotNull(finalizada.getDecididoEm());
    assertEquals(1, moderacoes.count());
  }

  @Test
  void denunciaNaoPodeManterAlvoComRemocaoDiretaPendente() throws Exception {
    var adm = entrarAdmin();
    var d = denuncia("");
    var post = new Post(); post.setId("post-1"); post.setAutorId(perfilAluna.getId()); post.setConteudo("evidência");
    when(posts.recuperar("post-1")).thenReturn(post);
    doThrow(new java.util.concurrent.TimeoutException()).when(posts).moderarPost("post-1");
    mvc.perform(post("/admin/moderacoes").session(adm).with(csrf()).contentType("application/json")
        .content("{\"postId\":\"post-1\",\"motivo\":\"TEST\"}")).andExpect(status().isServiceUnavailable());
    mvc.perform(post("/admin/denuncias/" + d.getId() + "/decisao").session(adm).with(csrf()).contentType("application/json")
        .content("{\"decisao\":\"MANTER\",\"justificativa\":\"TEST\"}")).andExpect(status().isConflict());
    assertEquals("PENDENTE", denuncias.findById(d.getId()).orElseThrow().getStatus());
  }

  @Test
  void retomadaDiretaConcluiDuasDenunciasReutilizadasSemPerderIntencoes() throws Exception {
    var adm = entrarAdmin();
    var d1 = denuncia("");
    var d2 = new Denuncia(); d2.setPerfilId(perfilAluna.getId()); d2.setPostId("post-1"); d2.setComentarioId("");
    d2.setMotivo("segunda"); d2.setEvidencia("evidência segunda"); d2 = denuncias.save(d2);
    var post = new Post(); post.setId("post-1"); post.setAutorId(perfilAluna.getId()); post.setConteudo("evidência direta");
    when(posts.recuperar("post-1")).thenReturn(post);
    doThrow(new java.util.concurrent.TimeoutException()).when(posts).moderarPost("post-1");
    mvc.perform(post("/admin/moderacoes").session(adm).with(csrf()).contentType("application/json")
        .content("{\"postId\":\"post-1\",\"motivo\":\"Direta original\"}")).andExpect(status().isServiceUnavailable());
    var outro = new Administrador(); outro.setEmail("segundo-admin@example.test"); outro.setSenha("{bcrypt}" + encoder.encode(SENHA));
    outro = admins.save(outro);
    var adm2 = entrar("administradores", outro.getEmail(), 200);
    for (var d : java.util.List.of(d1, d2)) {
      mvc.perform(post("/admin/denuncias/" + d.getId() + "/decisao").session(adm2).with(csrf()).contentType("application/json")
          .content("{\"decisao\":\"REMOVER\",\"justificativa\":\"Original " + d.getId() + "\"}"))
          .andExpect(status().isServiceUnavailable());
    }
    // Retry de uma decisão com outro ator/motivo não substitui a intenção original.
    mvc.perform(post("/admin/denuncias/" + d1.getId() + "/decisao").session(adm).with(csrf()).contentType("application/json")
        .content("{\"decisao\":\"REMOVER\",\"justificativa\":\"Retry diferente\"}"))
        .andExpect(status().isServiceUnavailable());
    doNothing().when(posts).moderarPost("post-1");
    mvc.perform(post("/admin/moderacoes").session(adm).with(csrf()).contentType("application/json")
        .content("{\"postId\":\"post-1\",\"motivo\":\"Retomar\"}")).andExpect(status().isOk());
    for (var d : java.util.List.of(d1, d2)) {
      var atual = denuncias.findById(d.getId()).orElseThrow();
      assertEquals("ANALISADA", atual.getStatus());
      assertEquals("REMOVIDO", atual.getDecisao());
      assertEquals(outro.getId(), atual.getDecididoPor());
      assertEquals("Original " + d.getId(), atual.getJustificativa());
      assertEquals(d.getEvidencia(), atual.getEvidencia());
    }
    assertEquals(1, moderacoes.count());
    assertEquals("Direta original", moderacoes.findAll().get(0).getMotivo());
  }

  String exclusao(String senha, String confirmacao) {
    return "{\"senha\":\"" + senha + "\",\"confirmacao\":\"" + confirmacao + "\"}";
  }

  @Test
  void exclusaoPelaTitularRemoveDadosPrivadosAnonimizaPerfilERevogaSessoes() throws Exception {
    seguimentos.save(new Seguimento(null, perfilAluna.getId(), perfilOutra.getId(), LocalDateTime.now()));
    seguimentos.save(new Seguimento(null, perfilOutra.getId(), perfilAluna.getId(), LocalDateTime.now()));
    var denunciaDela = new Denuncia(); denunciaDela.setPerfilId(perfilAluna.getId()); denunciaDela.setPostId("p9"); denunciaDela.setComentarioId("");
    denunciaDela.setMotivo("spam"); denunciaDela = denuncias.save(denunciaDela);
    var sessao = entrar("estudantes", aluna.getEmail(), 200);
    var outraSessao = entrar("estudantes", aluna.getEmail(), 200);
    mvc.perform(post("/auth/conta/excluir").contentType("application/json").content(exclusao(SENHA, "EXCLUIR"))).andExpect(status().isUnauthorized());
    mvc.perform(post("/auth/conta/excluir").session(sessao).contentType("application/json").content(exclusao(SENHA, "EXCLUIR")))
        .andExpect(status().isForbidden()); // sem CSRF
    mvc.perform(post("/auth/conta/excluir").session(sessao).with(csrf()).contentType("application/json").content(exclusao("errada", "EXCLUIR")))
        .andExpect(status().isForbidden());
    mvc.perform(post("/auth/conta/excluir").session(sessao).with(csrf()).contentType("application/json").content(exclusao(SENHA, "sim")))
        .andExpect(status().isBadRequest());
    assertTrue(estudantes.existsById(aluna.getId()));
    mvc.perform(post("/auth/conta/excluir").session(sessao).with(csrf()).contentType("application/json").content(exclusao(SENHA, "EXCLUIR")))
        .andExpect(status().isNoContent());
    assertTrue(sessao.isInvalid());
    mvc.perform(get("/auth/session").session(outraSessao)).andExpect(status().isUnauthorized());
    entrar("estudantes", aluna.getEmail(), 401);
    assertFalse(estudantes.existsById(aluna.getId()));
    var anonimo = perfis.findById(perfilAluna.getId()).orElseThrow();
    assertNull(anonimo.getId_estudante()); assertNull(anonimo.getBiografia()); assertNull(anonimo.getPfp());
    assertEquals("conta-excluida-" + perfilAluna.getId(), anonimo.getUsuario());
    assertEquals(0, seguimentos.count());
    assertTrue(denuncias.existsById(denunciaDela.getId()));
    var tombstones = jdbc.queryForList("SELECT origem, origem_id FROM conta_excluida");
    assertEquals(1, tombstones.size());
    assertEquals("estudante", tombstones.get(0).get("ORIGEM"));
    assertEquals(aluna.getId(), ((Number) tombstones.get(0).get("ORIGEM_ID")).intValue());
  }

  @Test
  void semTombstoneAContaNaoSomeEMentoraComConteudoPrecisaEncerrar() throws Exception {
    seguimentos.save(new Seguimento(null, perfilAluna.getId(), perfilOutra.getId(), LocalDateTime.now()));
    var sessao = entrar("estudantes", aluna.getEmail(), 200);
    jdbc.execute("DROP TRIGGER trg_estudante_excluida");
    try {
      assertThrows(Exception.class, () -> mvc.perform(post("/auth/conta/excluir").session(sessao).with(csrf()).contentType("application/json")
          .content(exclusao(SENHA, "EXCLUIR"))));
    } finally { instalarTriggers(); }
    // Rollback completo: conta, perfil, vínculos e ausência de tombstone.
    assertTrue(estudantes.existsById(aluna.getId()));
    assertEquals(aluna.getId(), perfis.findById(perfilAluna.getId()).orElseThrow().getId_estudante());
    assertEquals("bio aluna", perfis.findById(perfilAluna.getId()).orElseThrow().getBiografia());
    assertEquals(1, seguimentos.count());
    assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM conta_excluida", Integer.class));
    mvc.perform(get("/auth/session").session(sessao)).andExpect(status().isOk());

  }

  @Test
  void mentoraComConteudoExcluiEncerrandoConteudosEPendenteSemSessaoPermaneceProtegida() throws Exception {
    var mentoria = new Mentoria(); mentoria.setTitulo("Mentoria"); mentoria.setIdMentora(aprovada.getId()); mentoria = mentorias.save(mentoria);
    jdbc.update("INSERT INTO inscricao_mentoria(estudante_id, mentoria_id, progresso, status, data_inscricao) VALUES (?, ?, 0, 'ATIVA', CURRENT_TIMESTAMP)",
        aluna.getId(), mentoria.getId());
    var sessaoMentora = entrar("mentoras", aprovada.getEmail(), 200);
    mvc.perform(post("/auth/conta/excluir").session(sessaoMentora).with(csrf()).contentType("application/json").content(exclusao(SENHA, "EXCLUIR")))
        .andExpect(status().isNoContent());
    assertFalse(mentoras.existsById(aprovada.getId()));
    assertEquals(0, mentorias.count());
    assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM inscricao_mentoria", Integer.class));
    assertTrue(estudantes.existsById(aluna.getId())); // a estudante inscrita continua com a conta
    // Credenciais no corpo não substituem sessão; exclusão restrita tem endpoint próprio autenticado.
    var semSessao = "{\"role\":\"mentoras\",\"email\":\"" + pendente.getEmail() + "\",\"senha\":\"%s\",\"confirmacao\":\"%s\"}";
    mvc.perform(post("/auth/conta/excluir-sem-sessao").contentType("application/json").content(semSessao.formatted(SENHA, "EXCLUIR")))
        .andExpect(status().isUnauthorized()); // 401 privado precede CSRF
    mvc.perform(post("/auth/conta/excluir-sem-sessao").with(csrf()).contentType("application/json").content(semSessao.formatted("errada", "EXCLUIR")))
        .andExpect(status().isUnauthorized());
    mvc.perform(post("/auth/conta/excluir-sem-sessao").with(csrf()).contentType("application/json").content(semSessao.formatted(SENHA, "sim")))
        .andExpect(status().isUnauthorized());
    assertTrue(mentoras.existsById(pendente.getId()));
    mvc.perform(post("/auth/conta/excluir-sem-sessao").with(csrf()).contentType("application/json").content(semSessao.formatted(SENHA, "EXCLUIR")))
        .andExpect(status().isUnauthorized());
    assertTrue(mentoras.existsById(pendente.getId()));
    assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM conta_excluida WHERE origem = 'mentora'", Integer.class));
  }
}
