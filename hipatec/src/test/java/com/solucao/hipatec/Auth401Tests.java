package com.solucao.hipatec;

import com.solucao.hipatec.config.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringJUnitConfig(Auth401Tests.Config.class)
@WebAppConfiguration
class Auth401Tests {
  @Configuration @EnableWebMvc @EnableWebSecurity
  @Import({SecurityConfig.class, Endpoints.class})
  static class Config {}
  @RestController static class Endpoints {
    @GetMapping({"/", "/auth/csrf", "/posts", "/perfil", "/posts/1/interacoes", "/cursos", "/admin/teste"})
    String get() { return "ok"; }
    @PostMapping({"/auth/login", "/estudantes", "/mentoras", "/auth/recuperacao-senha", "/auth/validar-redefinicao", "/auth/redefinir-senha", "/posts", "/cursos"})
    String post() { return "ok"; }
  }
  @MockitoBean Acesso acesso;
  @Autowired WebApplicationContext context;
  MockMvc mvc;
  @BeforeEach void setup() { mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build(); }
  @ParameterizedTest @ValueSource(strings={"/posts", "/perfil", "/posts/1/interacoes", "/posts/autor/1", "/cursos", "/eventos", "/cursos/1/material", "/perfil/estudantes/1", "/desconhecido"})
  void privadoAnonimo401(String path) throws Exception { mvc.perform(get(path)).andExpect(status().isUnauthorized()); }
  @ParameterizedTest @ValueSource(strings={"/posts", "/cursos", "/eventos", "/auth/conta/excluir-sem-sessao"})
  void mutacaoAnonimaSemCsrf401(String path) throws Exception { mvc.perform(post(path)).andExpect(status().isUnauthorized()); }
  @Test void deleteAnonimo401() throws Exception { mvc.perform(delete("/posts/1")).andExpect(status().isUnauthorized()); }
  @ParameterizedTest @ValueSource(strings={"/", "/auth/csrf"})
  void bootstrapPublico(String path) throws Exception { mvc.perform(get(path)).andExpect(status().isOk()); }
  @ParameterizedTest @ValueSource(strings={"/auth/login", "/estudantes", "/mentoras", "/auth/recuperacao-senha", "/auth/validar-redefinicao", "/auth/redefinir-senha"})
  void fluxoPublicoMantemCsrf(String path) throws Exception {
    mvc.perform(post(path)).andExpect(status().isForbidden());
    mvc.perform(post(path).with(csrf())).andExpect(status().isOk());
  }
  @Test void sessaoSemCsrf403() throws Exception { mvc.perform(post("/posts").with(user("teste").roles("ESTUDANTE"))).andExpect(status().isForbidden()); }
  @Test void sessaoCsrfValido200() throws Exception { mvc.perform(post("/posts").with(user("teste").roles("ESTUDANTE")).with(csrf())).andExpect(status().isOk()); }
  @Test void papelIncorreto403() throws Exception { mvc.perform(post("/cursos").with(user("teste").roles("ESTUDANTE")).with(csrf())).andExpect(status().isForbidden()); }
  @Test void adminProibido403() throws Exception { mvc.perform(get("/admin/teste").with(user("teste").roles("ESTUDANTE"))).andExpect(status().isForbidden()); }
  @Test void inexistenteAutenticado404() throws Exception { mvc.perform(get("/desconhecido").with(user("teste"))).andExpect(status().isNotFound()); }
  @Test void csrfInvalidoComSessao403() throws Exception { mvc.perform(post("/posts").with(user("teste")).with(csrf().useInvalidToken())).andExpect(status().isForbidden()); }
  @Test void sessaoRevogadaAntesDoCsrf401() throws Exception {
    var principal = new UsuarioSessao(1, "estudantes", "hash-sintetico");
    var auth = new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(principal, null,
      org.springframework.security.core.authority.AuthorityUtils.createAuthorityList("ROLE_ESTUDANTE"));
    // Acesso mock devolve false: mesma revogação usada em senha alterada/conta inativa.
    mvc.perform(post("/posts").with(authentication(auth))).andExpect(status().isUnauthorized());
    mvc.perform(get("/posts").with(authentication(auth))).andExpect(status().isUnauthorized());
  }

  @Test void preflightNaoExigeSessao() throws Exception {
    mvc.perform(options("/posts").header("Origin", "http://localhost:8100").header("Access-Control-Request-Method", "POST"))
      .andExpect(status().isOk()).andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:8100"));
  }
  @Test void erro401PreservaCorsParaFrontend() throws Exception {
    mvc.perform(get("/posts").header("Origin", "http://localhost:8100"))
      .andExpect(status().isUnauthorized()).andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:8100"));
  }

  @Test void logoutAnonimoIdempotenteComCsrf() throws Exception {
    for (int i = 0; i < 2; i++) mvc.perform(post("/auth/logout").with(csrf())).andExpect(status().isNoContent());
  }
  @Test void logoutAnonimoSemCsrfOuInvalido403() throws Exception {
    mvc.perform(post("/auth/logout")).andExpect(status().isForbidden());
    mvc.perform(post("/auth/logout").with(csrf().useInvalidToken())).andExpect(status().isForbidden());
  }
  @Test void logoutRevogadoComCsrf204SemCsrf403() throws Exception {
    var principal = new UsuarioSessao(1, "estudantes", "hash-antigo");
    var auth = new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(principal, null,
      org.springframework.security.core.authority.AuthorityUtils.createAuthorityList("ROLE_ESTUDANTE"));
    mvc.perform(post("/auth/logout").with(authentication(auth)).with(csrf())).andExpect(status().isNoContent());
    mvc.perform(post("/auth/logout").with(authentication(auth))).andExpect(status().isForbidden());
    mvc.perform(post("/auth/logout").with(authentication(auth)).with(csrf().useInvalidToken())).andExpect(status().isForbidden());
  }
  @Test void logoutNaoLiberaOutrosMetodosNemDados() throws Exception {
    mvc.perform(get("/auth/logout")).andExpect(status().isUnauthorized());
    mvc.perform(post("/posts").with(csrf())).andExpect(status().isUnauthorized());
  }
}
