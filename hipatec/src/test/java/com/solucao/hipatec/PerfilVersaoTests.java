package com.solucao.hipatec;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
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
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/** Edição de perfil com versaoBase: envio atrasado/repetido não sobrescreve gravação mais nova nem faz upload. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, classes = PerfilVersaoTests.Config.class, properties = {
    "spring.config.location=optional:classpath:/application-sessao-test.properties",
    "spring.datasource.url=jdbc:h2:mem:perfilversao;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=15000",
    "spring.datasource.driver-class-name=org.h2.Driver", "spring.jpa.hibernate.ddl-auto=create-drop",
    "hipatec.firebase.enabled=false", "hipatec.posts.enabled=false",
    "hipatec.recuperacao-senha.url=http://localhost:8100/redefinir-senha",
    "hipatec.mail.from=teste@hipatec.local"
})
class PerfilVersaoTests {
  @TestConfiguration(proxyBeanMethods = false)
  @EnableAutoConfiguration
  @EntityScan("com.solucao.hipatec.model")
  @Import({ SecurityConfig.class, CloudinaryConfig.class, SessaoController.class, com.solucao.hipatec.service.AdminService.class, com.solucao.hipatec.service.ContaService.class, EstudanteController.class, MentoraController.class,
      EstudanteService.class, MentoraService.class, PerfilController.class, PerfilService.class, SeguimentoController.class })
  static class Config {
    @Bean BCryptPasswordEncoder encoder() { return new BCryptPasswordEncoder(4); }
    @Bean CloudinaryService cloudinaryService() { return mock(CloudinaryService.class); }
    @Bean PostService posts() { return mock(PostService.class); }
    @Bean JavaMailSender mail() { return mock(JavaMailSender.class); }
  }

  @Autowired WebApplicationContext context;
  @Autowired EstudanteRepository estudantes;
  @Autowired MentoraRepository mentoras;
  @Autowired PerfilRepository perfis;
  @Autowired SeguimentoRepository seguimentos;
  @Autowired BCryptPasswordEncoder encoder;
  @Autowired CloudinaryService cloudinary;
  MockMvc mvc;
  Estudante estudante;
  MockHttpSession sessao;
  static int ip;

  @BeforeEach
  void preparar() throws Exception {
    mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    seguimentos.deleteAll(); perfis.deleteAll(); estudantes.deleteAll(); mentoras.deleteAll();
    reset(cloudinary);
    estudante = new Estudante();
    estudante.setEmail("versao@example.test"); estudante.setNome("Aluna");
    estudante.setSenha("{bcrypt}" + encoder.encode("TesteLocal123!"));
    estudante = estudantes.save(estudante);
    var perfil = new Perfil(); perfil.setId_estudante(estudante.getId()); perfil.setUsuario("aluna"); perfil.setBiografia("");
    perfis.save(perfil);
    String endereco = "198.51.100." + (++ip);
    sessao = (MockHttpSession) mvc.perform(post("/auth/login").with(csrf()).with(r -> { r.setRemoteAddr(endereco); return r; })
        .contentType("application/json").content("{\"role\":\"estudantes\",\"email\":\"versao@example.test\",\"senha\":\"TesteLocal123!\"}"))
        .andExpect(status().isOk()).andReturn().getRequest().getSession(false);
  }

  String url() { return "/perfil/estudantes/" + estudante.getId(); }

  String versaoAtual() throws Exception {
    return com.jayway.jsonpath.JsonPath.read(mvc.perform(get(url()).session(sessao)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.versao");
  }

  MockMultipartHttpServletRequestBuilder salvar(String bio, String versaoBase) {
    var b = multipart(url()); b.with(r -> { r.setMethod("PUT"); return r; });
    b.session(sessao).with(csrf()).param("nome", "Aluna").param("usuario", "aluna").param("biografia", bio);
    if (versaoBase != null) b.param("versaoBase", versaoBase);
    return b;
  }

  @Test
  void semVersaoBaseMantemComportamentoAnterior() throws Exception {
    mvc.perform(salvar("Sem base", null)).andExpect(status().isOk());
    assertEquals("Sem base", perfis.buscarPorEstudante(estudante.getId()).getBiografia());
  }

  @Test
  void versaoBaseAtualGravaEMudaVersaoJaVersaoAntigaRecebe409SemGravarNemEnviarArquivo() throws Exception {
    String v0 = versaoAtual();
    mvc.perform(salvar("Primeira", v0)).andExpect(status().isOk()).andExpect(jsonPath("$.versao").value(org.hamcrest.Matchers.not(v0)));
    // Repetição do envio antigo (mesma base) com foto: conflito, nada gravado, nenhum upload.
    var foto = new MockMultipartFile("pfp", "foto.png", "image/png", new byte[] { (byte) 0x89, 'P', 'N', 'G' });
    mvc.perform(salvar("Atrasada", v0).file(foto)).andExpect(status().isConflict());
    assertEquals("Primeira", perfis.buscarPorEstudante(estudante.getId()).getBiografia());
    verify(cloudinary, never()).uploadFile(any());
  }

  @Test
  void originalLentoComFotoSeguraALinhaERetryConcorrenteRecebe409SemUploadDuplicado() throws Exception {
    String v0 = versaoAtual();
    var dentroDoUpload = new CountDownLatch(1); var liberar = new CountDownLatch(1);
    when(cloudinary.uploadFile(any())).thenAnswer(i -> { dentroDoUpload.countDown(); assertTrue(liberar.await(20, TimeUnit.SECONDS)); return "http://127.0.0.1/test-media/nova.png"; });
    var pool = Executors.newFixedThreadPool(2);
    try {
      var foto = new MockMultipartFile("pfp", "foto.png", "image/png", new byte[] { (byte) 0x89, 'P', 'N', 'G' });
      Future<Integer> original = pool.submit(() -> mvc.perform(salvar("Original lento", v0).file(foto)).andReturn().getResponse().getStatus());
      assertTrue(dentroDoUpload.await(10, TimeUnit.SECONDS), "original deveria estar no upload, com a linha travada");
      // Retry (texto alterado) com a mesma base enquanto o original ainda processa.
      Future<Integer> retry = pool.submit(() -> mvc.perform(salvar("Retry editado", v0).file(foto)).andReturn().getResponse().getStatus());
      Thread.sleep(500);
      assertFalse(retry.isDone(), "retry deve aguardar a trava do perfil");
      liberar.countDown();
      assertEquals(200, original.get(15, TimeUnit.SECONDS));
      assertEquals(409, retry.get(15, TimeUnit.SECONDS));
    } finally { pool.shutdownNow(); }
    var perfil = perfis.buscarPorEstudante(estudante.getId());
    assertEquals("Original lento", perfil.getBiografia());
    assertEquals("http://127.0.0.1/test-media/nova.png", perfil.getPfp());
    verify(cloudinary, times(1)).uploadFile(any());
    // Com a versão relida, o novo envio é aceito.
    mvc.perform(salvar("Retry editado", versaoAtual())).andExpect(status().isOk());
    assertEquals("Retry editado", perfis.buscarPorEstudante(estudante.getId()).getBiografia());
  }

  @Test
  void retryGravaPrimeiroEOriginalAtrasadoRecebe409() throws Exception {
    String v0 = versaoAtual();
    mvc.perform(salvar("Retry primeiro", v0)).andExpect(status().isOk());
    mvc.perform(salvar("Original que chegou depois", v0)).andExpect(status().isConflict());
    assertEquals("Retry primeiro", perfis.buscarPorEstudante(estudante.getId()).getBiografia());
  }
}
