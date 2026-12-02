package com.solucao.hipatec;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import com.jayway.jsonpath.JsonPath;

/** SecurityConfig real, atores separados e persistência descartável; não é browser E2E. */
class ConteudoA2Tests extends JornadasTests {
 @Test void apresentacaoNuncaEntregaConteudoECancelamentoPreservaProgresso() throws Exception {
  var dona=mentora(estudante.getId()+51000,"dona-a2@example.test");
  var outra=mentora(estudante.getId(),"aprendiz-a2@example.test");
  var aluna=entrar("estudantes",estudante.getEmail());
  int id=JsonPath.read(criar(dona,"cursos",java.util.UUID.randomUUID().toString(),"Curso A2"),"$.id");
  String programa=mvc.perform(put("/cursos/"+id).session(dona).with(csrf()).contentType("application/json")
    .content("{\"titulo\":\"Curso A2\",\"versao\":0,\"publicado\":true,\"modulos\":[{\"titulo\":\"Programa\",\"aulas\":[{\"titulo\":\"Introdução\",\"tipo\":\"TEXTO\",\"texto\":\"SEGREDO_A2\"}]}]}"))
    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  int aula=JsonPath.read(programa,"$.modulos[0].aulas[0].id"); int versao=JsonPath.read(programa,"$.versao");
  mvc.perform(get("/cursos/"+id)).andExpect(status().isUnauthorized());
  mvc.perform(get("/cursos/"+id).session(aluna)).andExpect(status().isForbidden());
  for(var ator:java.util.List.of(aluna,outra)) {
   mvc.perform(put("/cursos/"+id+"/inscricao").session(ator).with(csrf())).andExpect(status().isOk());
   mvc.perform(get("/cursos/"+id).session(ator)).andExpect(jsonPath("$.modulos[0].aulas[0].texto").value("SEGREDO_A2"));
  }
  for(var ator:java.util.List.of(dona,aluna,outra)) for(String url:java.util.List.of("/cursos","/cursos/minhas","/cursos/"+id+"/apresentacao")) {
   String json=mvc.perform(get(url).session(ator)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
   assertFalse(json.contains("SEGREDO_A2"),url); assertFalse(json.contains("\"texto\""),url); assertFalse(json.contains("\"link\""),url);
  }
  mvc.perform(put("/cursos/"+id+"/aulas/"+aula+"/conclusao").session(outra).with(csrf()).contentType("application/json").content("{\"versao\":"+versao+"}")).andExpect(status().isOk());
  for(int n=0;n<2;n++) mvc.perform(delete("/cursos/"+id+"/inscricao").session(outra).with(csrf())).andExpect(status().isOk());
  mvc.perform(get("/cursos/"+id).session(outra)).andExpect(status().isForbidden());
  mvc.perform(get("/cursos/"+id+"/aulas/"+aula+"/material").session(outra)).andExpect(status().isForbidden());
  mvc.perform(get("/cursos/"+id).session(aluna)).andExpect(status().isOk());
  assertEquals(1,context.getBean(JdbcTemplate.class).queryForObject("select count(*) from progresso_curso where aula_id=? and mentora_id=?",Integer.class,aula,estudante.getId()));
  mvc.perform(put("/cursos/"+id+"/inscricao").session(outra).with(csrf())).andExpect(jsonPath("$.concluidas").value(1));
 }
 @Test void mentoriaSomenteAtivaConsomeENaoReativaCancelada() throws Exception {
  var dona=mentora(estudante.getId()+52000,"dona-mentoria-a2@example.test");
  var aluna=entrar("estudantes",estudante.getEmail());
  int id=JsonPath.read(criar(dona,"mentorias",java.util.UUID.randomUUID().toString(),"Mentoria A2"),"$.id");
  var jdbc=context.getBean(JdbcTemplate.class);
  jdbc.update("update mentoria set capacidade=2,link_encontro='https://meet.google.com/abc-defg-hij' where id=?",id);
  mvc.perform(get("/mentorias/"+id+"/conteudo")).andExpect(status().isUnauthorized());
  mvc.perform(get("/mentorias/"+id+"/conteudo").session(aluna)).andExpect(status().isForbidden());
  mvc.perform(put("/mentorias/"+id+"/participacao").session(aluna).with(csrf()).contentType("application/json").content("{\"status\":\"ATIVA\"}")).andExpect(status().isOk());
  for(var ator:java.util.List.of(dona,aluna)) for(String url:java.util.List.of("/mentorias","/mentorias/"+id+"/apresentacao")) {
   String json=mvc.perform(get(url).session(ator)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
   assertFalse(json.contains("meet.google.com"),url); assertFalse(json.contains("linkEncontro"),url);
  }
  mvc.perform(get("/mentorias/"+id+"/conteudo").session(aluna)).andExpect(jsonPath("$.linkEncontro").value("https://meet.google.com/abc-defg-hij"));
  mvc.perform(put("/mentorias/"+id+"/participacao").session(aluna).with(csrf()).contentType("application/json").content("{\"status\":\"CANCELADA\"}")).andExpect(status().isOk());
  mvc.perform(get("/mentorias/"+id+"/conteudo").session(aluna)).andExpect(status().isForbidden());
  mvc.perform(put("/mentorias/"+id+"/participacao").session(aluna).with(csrf()).contentType("application/json").content("{\"status\":\"ATIVA\"}")).andExpect(status().isConflict());
 }
 @Test void encerramentoPreservaInscricaoAtivaESomenteGravacao() throws Exception {
  var dona=mentora(estudante.getId()+53000,"gravacao-a2r2@example.test");
  var aluna=entrar("estudantes",estudante.getEmail());
  var aprendiz=mentora(estudante.getId(),"mentora-aprendiz-a2r2@example.test");
  int id=JsonPath.read(criar(dona,"mentorias",java.util.UUID.randomUUID().toString(),"Gravação"),"$.id");
  var jdbc=context.getBean(JdbcTemplate.class);
  jdbc.update("update mentoria set capacidade=3,link_encontro='https://meet.google.com/abc-defg-hij',link_gravacao='https://example.test/gravacao' where id=?",id);
  for(var ator:java.util.List.of(aluna,aprendiz)) {
   mvc.perform(put("/mentorias/"+id+"/participacao").session(ator).with(csrf()).contentType("application/json").content("{\"status\":\"ATIVA\"}")).andExpect(status().isOk());
   mvc.perform(get("/mentorias/"+id+"/conteudo").session(ator)).andExpect(status().isOk()).andExpect(jsonPath("$.linkEncontro").isNotEmpty()).andExpect(jsonPath("$.linkGravacao").isNotEmpty());
  }
  mvc.perform(post("/mentorias/"+id+"/encerrar").session(dona).with(csrf())).andExpect(status().isOk());
  for(var ator:java.util.List.of(aluna,aprendiz)) {
   mvc.perform(get("/mentorias/"+id+"/apresentacao").session(ator)).andExpect(jsonPath("$.estado").value("ENCERRADA")).andExpect(jsonPath("$.participacao").value("ATIVA")).andExpect(jsonPath("$.linkGravacao").doesNotExist()).andExpect(jsonPath("$.linkEncontro").doesNotExist());
   mvc.perform(get("/mentorias/"+id+"/conteudo").session(ator)).andExpect(status().isOk()).andExpect(jsonPath("$.participacao").value("ATIVA")).andExpect(jsonPath("$.linkEncontro").isEmpty()).andExpect(jsonPath("$.linkGravacao").value("https://example.test/gravacao"));
  }
  mvc.perform(get("/mentorias/"+id+"/conteudo").session(dona)).andExpect(status().isOk()).andExpect(jsonPath("$.linkEncontro").isNotEmpty());
  jdbc.update("update inscricao_mentoria set status='CONCLUIDA' where mentoria_id=? and estudante_id=?",id,estudante.getId());
  mvc.perform(get("/mentorias/"+id+"/conteudo").session(aluna)).andExpect(status().isForbidden());
  mvc.perform(put("/mentorias/"+id+"/participacao").session(aprendiz).with(csrf()).contentType("application/json").content("{\"status\":\"CANCELADA\"}")).andExpect(status().isOk());
  mvc.perform(get("/mentorias/"+id+"/conteudo").session(aprendiz)).andExpect(status().isForbidden());
  jdbc.update("delete from inscricao_mentoria where mentoria_id=? and estudante_id=?",id,estudante.getId());
  mvc.perform(get("/mentorias/"+id+"/conteudo").session(aluna)).andExpect(status().isForbidden());
  mvc.perform(put("/mentorias/"+id+"/participacao").session(aluna).with(csrf()).contentType("application/json").content("{\"status\":\"ATIVA\"}")).andExpect(status().isConflict());
 }

 @Test void anonimoAdministracaoEDespublicacaoNaoContornamMatricula() throws Exception {
  var dona=mentora(estudante.getId()+54000,"autora-negativos-a2r2@example.test");
  var aluna=entrar("estudantes",estudante.getEmail());
  int curso=JsonPath.read(criar(dona,"cursos",java.util.UUID.randomUUID().toString(),"Curso privado"),"$.id");
  int mentoria=JsonPath.read(criar(dona,"mentorias",java.util.UUID.randomUUID().toString(),"Mentoria privada"),"$.id");
  var jdbc=context.getBean(JdbcTemplate.class);
  jdbc.update("update curso set publicado=true where id=?",curso);
  mvc.perform(put("/cursos/"+curso+"/inscricao").session(aluna).with(csrf())).andExpect(status().isOk());
  jdbc.update("update curso set publicado=false where id=?",curso);
  mvc.perform(get("/cursos/"+curso).session(aluna)).andExpect(status().isForbidden());
  mvc.perform(get("/cursos/"+curso+"/aulas/1/material").session(aluna)).andExpect(status().isForbidden());
  mvc.perform(get("/cursos/"+curso+"/apresentacao").session(aluna)).andExpect(status().isOk()).andExpect(jsonPath("$.inscrita").value(true)).andExpect(jsonPath("$.publicado").value(false));
  var admin=new com.solucao.hipatec.model.Administrador();admin.setEmail("admin-a2r2-"+java.util.UUID.randomUUID()+"@example.test");admin.setSenha("{bcrypt}"+encoder.encode("TesteLocal123!"));
  var admins=context.getBean(com.solucao.hipatec.repository.AdministradorRepository.class);admin=admins.saveAndFlush(admin);
  var administracao=entrar("administradores",admin.getEmail());
  try {
   for(String url:java.util.List.of("/cursos/"+curso+"/apresentacao","/mentorias/"+mentoria+"/apresentacao","/cursos/"+curso,"/mentorias/"+mentoria+"/conteudo","/cursos/"+curso+"/aulas/1/material","/cursos","/mentorias")) {
    mvc.perform(get(url)).andExpect(status().isUnauthorized());
    mvc.perform(get(url).session(administracao)).andExpect(status().isForbidden());
   }
   mvc.perform(delete("/cursos/"+curso+"/inscricao").with(csrf())).andExpect(status().isUnauthorized());
   mvc.perform(delete("/cursos/"+curso+"/inscricao").session(administracao).with(csrf())).andExpect(status().isForbidden());
   mvc.perform(delete("/cursos/"+curso+"/inscricao").session(dona).with(csrf())).andExpect(status().isForbidden());
   for(int n=0;n<2;n++) mvc.perform(delete("/cursos/"+curso+"/inscricao").session(aluna).with(csrf())).andExpect(status().isOk());
   mvc.perform(get("/cursos/"+curso).session(aluna)).andExpect(status().isNotFound());
  } finally { admins.delete(admin); }
 }

}
