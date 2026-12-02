package com.solucao.hipatec;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import com.solucao.hipatec.controller.OnBoardingController;
import com.solucao.hipatec.repository.OnBoardingRepository;

@Import(OnBoardingController.class)
class OnboardingIntegracaoTests extends PerfilVersaoTests {
  @Autowired OnBoardingRepository onboarding;
  @Test void sessaoRealPersisteSomenteParaSuaEstudante() throws Exception {
    mvc.perform(get("/api/onboarding/status").session(sessao)).andExpect(status().isOk()).andExpect(jsonPath("$.concluido").value(false));
    String body = "{\"nivelExperiencia\":\"iniciante\",\"areasInteresse\":[\"tecnologia\"],\"objetivos\":[\"aprender\"],\"principalDificuldade\":\"tempo\",\"formatoAprendizado\":\"texto\",\"estudanteId\":999999}";
    mvc.perform(post("/api/onboarding/respostas").session(sessao).with(csrf()).contentType("application/json").content(body)).andExpect(status().isOk());
    assertEquals("iniciante", onboarding.findByEstudanteId(estudante.getId().longValue()).orElseThrow().getNivelExperiencia());
    assertFalse(onboarding.existsByEstudanteId(999999L));
    mvc.perform(get("/api/onboarding/respostas").session(sessao)).andExpect(status().isOk()).andExpect(jsonPath("$.estudanteId").value(estudante.getId()));
    mvc.perform(get("/api/onboarding/status").session(sessao)).andExpect(jsonPath("$.concluido").value(true));
  }
  @Test void recusaAnonimoOutrosPapeisEMetodosNaoDeclarados() throws Exception {
    // Uma resposta existente torna a prova de ausência de mutação não vazia.
    sessaoRealPersisteSomenteParaSuaEstudante();
    long quantidade = onboarding.count();
    String antes = mvc.perform(get("/api/onboarding/respostas").session(sessao))
        .andReturn().getResponse().getContentAsString();
    for (String caminho : new String[]{"/api/onboarding/status", "/api/onboarding/respostas"}) {
      mvc.perform(get(caminho)).andExpect(status().isUnauthorized());
      for (String role : new String[]{"MENTORA", "ADMIN"})
        mvc.perform(get(caminho).with(user("outro").roles(role))).andExpect(status().isForbidden());
    }
    mvc.perform(post("/api/onboarding/respostas").with(csrf()).contentType("application/json").content("{}"))
        .andExpect(status().isUnauthorized());
    mvc.perform(delete("/api/onboarding/respostas").with(csrf())).andExpect(status().isUnauthorized());
    for (String role : new String[]{"MENTORA", "ADMIN"})
      mvc.perform(post("/api/onboarding/respostas").with(user("outro").roles(role)).with(csrf()).contentType("application/json").content("{}")).andExpect(status().isForbidden());
    // Método não declarado: negação 404; métodos declarados sem papel continuam 403.
    mvc.perform(delete("/api/onboarding/respostas").session(sessao).with(csrf())).andExpect(status().isNotFound());
    mvc.perform(post("/api/onboarding/respostas").session(sessao).contentType("application/json").content("{}"))
        .andExpect(status().isForbidden());
    mvc.perform(post("/api/onboarding/respostas").session(sessao).with(csrf()).contentType("application/json").content("{}")).andExpect(status().isBadRequest());
    assertEquals(quantidade, onboarding.count());
    mvc.perform(get("/api/onboarding/respostas").session(sessao)).andExpect(content().string(antes));
  }
}
