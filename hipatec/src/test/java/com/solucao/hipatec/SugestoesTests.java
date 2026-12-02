package com.solucao.hipatec;

import com.solucao.hipatec.model.*;
import org.junit.jupiter.api.Test;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** SQL H2 e autenticação reais. PostService herdado é mock: este teste só prova sugestões. */
class SugestoesTests extends EventosTests {
  @Test void excluiProprioPendenteRevogadaOrfaoESeguidoEmNovaSessao() throws Exception {
    var outra = new Estudante(); outra.setEmail("outra@example.test"); outra.setSenha(estudante.getSenha()); outra = estudantes.save(outra);
    var elegivel = new Perfil(); elegivel.setId_estudante(outra.getId()); elegivel.setUsuario("outra"); elegivel = perfis.save(elegivel);
    for (Boolean aprovada : new Boolean[]{false, null, true}) {
      var mentora = new Mentora(); mentora.setEmail("mentora"+aprovada+"@example.test"); mentora.setSenha(estudante.getSenha()); mentora.setAprovada(aprovada); mentora = mentoras.save(mentora);
      var perfil = new Perfil(); perfil.setUsuario("mentora"+aprovada); perfil.setId_mentora(mentora.getId()); perfis.save(perfil);
    }
    var orfao = new Perfil(); orfao.setUsuario("conta-excluida"); perfis.save(orfao);
    mvc.perform(get("/perfil/sugestoes")).andExpect(status().isUnauthorized());
    var sessao = entrar("estudantes", estudante.getEmail());
    mvc.perform(get("/perfil/sugestoes").session(sessao)).andExpect(status().isOk())
      .andExpect(jsonPath("$.length()").value(2)).andExpect(jsonPath("$[0].id").value(elegivel.getId()));
    mvc.perform(post("/perfil/"+elegivel.getId()+"/seguir").session(sessao).with(csrf())).andExpect(status().isOk());
    mvc.perform(get("/perfil/sugestoes").session(entrar("estudantes",estudante.getEmail())))
      .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].usuario").value("mentoratrue"));
    var m = mentoras.findAll().stream().filter(x -> Boolean.TRUE.equals(x.getAprovada())).findFirst().orElseThrow();
    m.setAprovada(false); mentoras.save(m);
    mvc.perform(get("/perfil/sugestoes").session(sessao)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    mvc.perform(delete("/perfil/"+elegivel.getId()+"/seguir").session(sessao).with(csrf())).andExpect(status().isOk());
    mvc.perform(get("/perfil/sugestoes").session(sessao)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
  }
}
