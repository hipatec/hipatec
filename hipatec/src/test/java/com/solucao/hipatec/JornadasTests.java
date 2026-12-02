package com.solucao.hipatec;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.jdbc.core.JdbcTemplate;
import com.solucao.hipatec.model.Perfil;
import com.jayway.jsonpath.JsonPath;

class JornadasTests extends CursosTests {
  @org.junit.jupiter.api.BeforeEach
  void conferirLimpezaDasMentoras() {
    assertEquals(0, mentoras.count(), "A limpeza herdada deve remover as fixtures SQL versionadas");
  }

  MockHttpSession mentora(int id, String email) throws Exception {
    var jdbc = context.getBean(JdbcTemplate.class);
    // Inserts SQL devem inicializar @Version: null faz o JPA tratar a conta como nova.
    jdbc.update("insert into mentora(id,nome,email,senha,aprovada,versao_credenciais) values(?,?,?,?,true,0)", id, "Mentora TEST", email, "{bcrypt}" + encoder.encode("TesteLocal123!"));
    var p = new Perfil(); p.setId_mentora(id); p.setUsuario(email); perfis.save(p);
    return entrar("mentoras", email);
  }
  String criar(MockHttpSession sessao, String dominio, String chave, String titulo) throws Exception {
    return mvc.perform(post("/"+dominio).session(sessao).with(csrf()).contentType("application/json")
      .content("{\"titulo\":\""+titulo+"\",\"descricao\":\"TEST\",\"formato\":\"Online\",\"requisicaoId\":\""+chave+"\"}"))
      .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
  }
  @Test void mentoraEstudaSemColidirComEstudanteNemVirarAlunaDoProprioCurso() throws Exception {
    long totalEstudantes = estudantes.count();
    var aluna = entrar("estudantes", estudante.getEmail());
    var aprendiz = mentora(estudante.getId(), "aprendiz@example.test");
    var dona = mentora(estudante.getId()+10000, "dona@example.test");
    int id = JsonPath.read(criar(dona,"cursos",java.util.UUID.randomUUID().toString(),"Curso TEST"), "$.id");
    var programa = mvc.perform(put("/cursos/"+id).session(dona).with(csrf()).contentType("application/json")
      .content("{\"titulo\":\"Curso TEST\",\"versao\":0,\"publicado\":true,\"modulos\":[{\"titulo\":\"M\",\"aulas\":[{\"titulo\":\"A\",\"tipo\":\"TEXTO\",\"texto\":\"Conteúdo TEST\"}]}]}"))
      .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    int aula = JsonPath.read(programa,"$.modulos[0].aulas[0].id"); int versao = JsonPath.read(programa,"$.versao");
    mvc.perform(put("/cursos/"+id+"/inscricao").session(aprendiz).with(csrf())).andExpect(status().isOk()).andExpect(jsonPath("$.inscrita").value(true));
    for (int i=0;i<2;i++) mvc.perform(put("/cursos/"+id+"/aulas/"+aula+"/conclusao").session(aprendiz).with(csrf()).contentType("application/json").content("{\"versao\":"+versao+"}"))
      .andExpect(status().isOk()).andExpect(jsonPath("$.concluidas").value(1));
    mvc.perform(get("/cursos/minhas").session(aprendiz)).andExpect(jsonPath("$[0].id").value(id)).andExpect(jsonPath("$[0].concluidas").value(1));
    mvc.perform(get("/cursos/"+id+"/apresentacao").session(aluna)).andExpect(jsonPath("$.inscrita").value(false)).andExpect(jsonPath("$.concluidas").value(0)).andExpect(jsonPath("$.modulos[0].aulas[0].texto").doesNotExist());
    mvc.perform(put("/cursos/"+id+"/inscricao").session(aluna).with(csrf())).andExpect(status().isOk()).andExpect(jsonPath("$.concluidas").value(0));
    mvc.perform(put("/cursos/"+id+"/inscricao").session(dona).with(csrf())).andExpect(status().isForbidden());
    mvc.perform(get("/cursos/minhas").session(dona)).andExpect(jsonPath("$.length()").value(0));
    mvc.perform(put("/cursos/"+id).session(aprendiz).with(csrf()).contentType("application/json").content(programa)).andExpect(status().isForbidden());
    assertEquals(totalEstudantes, estudantes.count());
    assertTrue(estudantes.findByEmailIgnoreCase("aprendiz@example.test").isEmpty());
    assertEquals(estudante.getId(), mentoras.findByEmailIgnoreCase("aprendiz@example.test").get(0).getId());
  }
  @Test void consultaIntencaoIsoladaPorTitularEReplayNaoDuplica() throws Exception {
    var dona=mentora(estudante.getId()+20000,"autora@example.test");
    var outra=mentora(estudante.getId()+30000,"outra@example.test");
    for (String dominio : new String[]{"cursos","mentorias"}) {
      var chave=java.util.UUID.randomUUID().toString();
      int id=JsonPath.read(criar(dona,dominio,chave,"Original"),"$.id");
      mvc.perform(get("/"+dominio+"/intencoes/"+chave).session(dona)).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id));
      mvc.perform(get("/"+dominio+"/intencoes/"+chave).session(outra)).andExpect(status().isOk()).andExpect(content().string(""));
      assertEquals(id,(int)JsonPath.read(criar(dona,dominio,chave,"Original"),"$.id"));
      mvc.perform(post("/"+dominio).session(dona).with(csrf()).contentType("application/json").content("{\"titulo\":\"Alterado\",\"formato\":\"Online\",\"requisicaoId\":\""+chave+"\"}"))
        .andExpect(status().isConflict());
      mvc.perform(get("/"+dominio+"/intencoes/"+chave)).andExpect(status().isUnauthorized());
    }
  }
}
