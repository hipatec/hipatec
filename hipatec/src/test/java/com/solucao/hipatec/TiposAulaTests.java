package com.solucao.hipatec;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;
import com.jayway.jsonpath.JsonPath;

class TiposAulaTests extends JornadasTests {
 String editar(int id, MockHttpSession s, String body, int status) throws Exception {
  return mvc.perform(put("/cursos/"+id).session(s).with(csrf()).contentType("application/json").content(body))
   .andExpect(status().is(status)).andReturn().getResponse().getContentAsString();
 }
 String programa(String aula) { return "{\"titulo\":\"Tipos TEST\",\"versao\":0,\"publicado\":true,\"modulos\":[{\"titulo\":\"M\",\"aulas\":["+aula+"]}]}"; }
 @Test void editarLegadoNaoNormalizaConteudoNemApagaProgresso() throws Exception {
  var dona=mentora(estudante.getId()+50000,"legado@example.test");
  int id=JsonPath.read(criar(dona,"cursos",java.util.UUID.randomUUID().toString(),"Legado TEST"),"$.id");
  String saved=editar(id,dona,programa("{\"titulo\":\"Legado\",\"tipo\":\"PDF\",\"link\":\"material:a.pdf\"}"),200);
  int aula=JsonPath.read(saved,"$.modulos[0].aulas[0].id");
  var jdbc=context.getBean(org.springframework.jdbc.core.JdbcTemplate.class);
  jdbc.update("UPDATE aula_curso SET tipo='LEGADO',texto=NULL,link='https://example.test/a.pdf' WHERE id=?",aula);
  var aluna=entrar("estudantes",estudante.getEmail());
  mvc.perform(put("/cursos/"+id+"/inscricao").session(aluna).with(csrf())).andExpect(status().isOk());
  mvc.perform(put("/cursos/"+id+"/aulas/"+aula+"/conclusao").session(aluna).with(csrf()).contentType("application/json").content("{\"versao\":1,\"conteudoConferido\":true}")).andExpect(status().isOk());
  saved=mvc.perform(get("/cursos/"+id).session(dona)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  editar(id,dona,saved.replace("Legado", "Renomeado"),200);
  mvc.perform(get("/cursos/"+id).session(aluna)).andExpect(jsonPath("$.concluidas").value(1)).andExpect(jsonPath("$.modulos[0].aulas[0].texto").isEmpty());
  assertNull(jdbc.queryForObject("SELECT texto FROM aula_curso WHERE id=?",String.class,aula));
  jdbc.update("UPDATE aula_curso SET tipo='PDF',link=NULL,texto='Incompatível' WHERE id=?",aula);
  mvc.perform(put("/cursos/"+id+"/aulas/"+aula+"/conclusao").session(aluna).with(csrf()).contentType("application/json").content("{\"versao\":2,\"conteudoConferido\":true}")).andExpect(status().isConflict());
 }
 @Test void textoMigradoComEspacosELinkVazioNaoPerdeProgressoAoRenomear() throws Exception {
  var dona=mentora(estudante.getId()+60000,"texto-migrado@example.test");
  int id=JsonPath.read(criar(dona,"cursos",java.util.UUID.randomUUID().toString(),"Texto migrado TEST"),"$.id");
  String saved=editar(id,dona,programa("{\"titulo\":\"Aula migrada\",\"tipo\":\"TEXTO\",\"texto\":\"Conteúdo\"}"),200);
  int aula=JsonPath.read(saved,"$.modulos[0].aulas[0].id");
  var jdbc=context.getBean(org.springframework.jdbc.core.JdbcTemplate.class);
  jdbc.update("UPDATE aula_curso SET texto='  Conteúdo  ',link='' WHERE id=?",aula);
  var aluna=entrar("estudantes",estudante.getEmail());
  mvc.perform(put("/cursos/"+id+"/inscricao").session(aluna).with(csrf())).andExpect(status().isOk());
  mvc.perform(put("/cursos/"+id+"/aulas/"+aula+"/conclusao").session(aluna).with(csrf()).contentType("application/json").content("{\"versao\":1}")).andExpect(status().isOk());
  saved=mvc.perform(get("/cursos/"+id).session(dona)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  editar(id,dona,saved.replace("Aula migrada","Aula renomeada"),200);
  mvc.perform(get("/cursos/"+id).session(aluna)).andExpect(jsonPath("$.concluidas").value(1));
  assertEquals("  Conteúdo  ",jdbc.queryForObject("SELECT texto FROM aula_curso WHERE id=?",String.class,aula));
  assertEquals("",jdbc.queryForObject("SELECT link FROM aula_curso WHERE id=?",String.class,aula));
 }
 @Test void tiposPersistemValidamEProtegemProgresso() throws Exception {
  var dona=mentora(estudante.getId()+40000,"tipos@example.test");
  int id=JsonPath.read(criar(dona,"cursos",java.util.UUID.randomUUID().toString(),"Tipos TEST"),"$.id");
  for(String a : new String[]{
   "{\"titulo\":\"A\",\"texto\":\"Sem tipo\"}",
   "{\"titulo\":\"A\",\"tipo\":\"INVALIDO\",\"texto\":\"texto\"}",
   "{\"titulo\":\"A\",\"tipo\":\"TEXTO\",\"texto\":\" \"}",
   "{\"titulo\":\"A\",\"tipo\":\"TEXTO\",\"texto\":\"texto\",\"link\":\"https://example.test/a\"}",
   "{\"titulo\":\"A\",\"tipo\":\"PDF\"}",
   "{\"titulo\":\"A\",\"tipo\":\"VIDEO\",\"link\":\"javascript:alert(1)\"}",
   "{\"titulo\":\"A\",\"tipo\":\"PDF\",\"link\":\"https://user:pass@example.test/a.pdf\"}",
   "{\"titulo\":\"A\",\"tipo\":\"VIDEO\",\"texto\":\"incompativel\",\"link\":\"https://example.test/a\"}",
   "{\"titulo\":\"A\",\"tipo\":\"LEGADO\",\"link\":\"https://example.test/a\"}"}) editar(id,dona,programa(a),400);
  String saved=editar(id,dona,programa("{\"titulo\":\"A\",\"tipo\":\"TEXTO\",\"texto\":\"<script>alert(1)</script> Conteúdo\"},{\"titulo\":\"PDF\",\"tipo\":\"PDF\",\"link\":\"material:a.pdf\"},{\"titulo\":\"Vídeo\",\"tipo\":\"VIDEO\",\"link\":\"material:a.mp4\"}"),200);
  var aluna=entrar("estudantes",estudante.getEmail());
  mvc.perform(get("/cursos/"+id).session(aluna)).andExpect(status().isForbidden());
  mvc.perform(get("/cursos/"+id+"/apresentacao").session(aluna)).andExpect(jsonPath("$.modulos[0].aulas[1].link").doesNotExist());
  mvc.perform(put("/cursos/"+id+"/inscricao").session(aluna).with(csrf())).andExpect(status().isOk());
  int aula=JsonPath.read(saved,"$.modulos[0].aulas[1].id"); int versao=JsonPath.read(saved,"$.versao");
  String endpoint="/cursos/"+id+"/aulas/"+aula+"/conclusao";
  mvc.perform(put(endpoint).session(aluna).with(csrf()).contentType("application/json").content("{\"versao\":"+versao+"}")).andExpect(status().isBadRequest());
  for(int i=0;i<2;i++) mvc.perform(put(endpoint).session(aluna).with(csrf()).contentType("application/json").content("{\"versao\":"+versao+",\"conteudoConferido\":true}")).andExpect(status().isOk()).andExpect(jsonPath("$.concluidas").value(1));
  saved=editar(id,dona,saved.replace("\"tipo\":\"PDF\"","\"tipo\":\"VIDEO\"").replace("material:a.pdf","material:a.mp4"),200);
  mvc.perform(get("/cursos/"+id).session(entrar("estudantes",estudante.getEmail()))).andExpect(jsonPath("$.concluidas").value(0)).andExpect(jsonPath("$.modulos[0].aulas[1].id").value(aula)).andExpect(jsonPath("$.modulos[0].aulas[1].tipo").value("VIDEO"));
  mvc.perform(put(endpoint).session(aluna).with(csrf()).contentType("application/json").content("{\"versao\":"+versao+",\"conteudoConferido\":true}")).andExpect(status().isConflict());
 }
}
