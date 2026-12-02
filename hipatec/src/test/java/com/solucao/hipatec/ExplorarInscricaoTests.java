package com.solucao.hipatec;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import com.jayway.jsonpath.JsonPath;

/** API com login, CSRF e banco em arquivo; nenhuma inscrição é simulada. */
@TestPropertySource(properties = "spring.datasource.url=jdbc:h2:file:${HIPATEC_TEST_SCRATCH}/explorar;DB_CLOSE_DELAY=0;DB_CLOSE_ON_EXIT=FALSE;LOCK_TIMEOUT=10000")
class ExplorarInscricaoTests extends JornadasTests {
 @Test void cursoNaoDuplicaEmCorridaEReleEmNovaSessao() throws Exception {
  var aprendiz=mentora(estudante.getId(),"curso-aprendiz041@example.test");
  var dona=mentora(estudante.getId()+43000,"curso-dona041@example.test");
  int id=JsonPath.read(criar(dona,"cursos",java.util.UUID.randomUUID().toString(),"Curso concorrente"),"$.id");
  mvc.perform(put("/cursos/"+id).session(dona).with(csrf()).contentType("application/json")
    .content("{\"titulo\":\"Curso concorrente\",\"descricao\":\"Conteúdo persistido\",\"versao\":0,\"publicado\":true,\"modulos\":[{\"titulo\":\"Programa\",\"aulas\":[{\"titulo\":\"Introdução\",\"tipo\":\"TEXTO\",\"texto\":\"Privado\"}]}]}"))
    .andExpect(status().isOk());
  mvc.perform(get("/cursos/"+id+"/apresentacao").session(aprendiz)).andExpect(jsonPath("$.descricao").value("Conteúdo persistido"))
    .andExpect(jsonPath("$.modulos[0].aulas[0].titulo").value("Introdução"))
    .andExpect(jsonPath("$.modulos[0].aulas[0].texto").doesNotExist());
  var pool=java.util.concurrent.Executors.newFixedThreadPool(2); var largada=new java.util.concurrent.CountDownLatch(1);
  try {
   var tarefas=new java.util.ArrayList<java.util.concurrent.Future<Integer>>();
   for(int n=0;n<2;n++) tarefas.add(pool.submit(() -> { largada.await();
    return mvc.perform(put("/cursos/"+id+"/inscricao").session(aprendiz).with(csrf())).andReturn().getResponse().getStatus(); }));
   largada.countDown(); for(var t:tarefas) assertEquals(200,t.get(15,java.util.concurrent.TimeUnit.SECONDS));
  } finally { pool.shutdownNow(); assertTrue(pool.awaitTermination(10,java.util.concurrent.TimeUnit.SECONDS)); }
  aprendiz.invalidate(); var nova=entrar("mentoras","curso-aprendiz041@example.test");
  mvc.perform(get("/cursos/"+id).session(nova)).andExpect(jsonPath("$.inscrita").value(true))
    .andExpect(jsonPath("$.modulos[0].aulas[0].texto").value("Privado"));
  mvc.perform(put("/cursos/"+id+"/inscricao").session(nova).with(csrf())).andExpect(status().isOk());
  assertEquals(1,context.getBean(JdbcTemplate.class).queryForObject("select count(*) from inscricao_curso where curso_id=?",Integer.class,id));
  assertEquals(1,estudantes.count());
 }
 @Test void mentoraAprendeComMesmaContaEInscricaoSobreviveANovaSessao() throws Exception {
  var aprendiz = mentora(estudante.getId(), "aprendiz041@example.test");
  var dona = mentora(estudante.getId()+41000, "dona041@example.test");
  int id = JsonPath.read(criar(dona,"mentorias",java.util.UUID.randomUUID().toString(),"Mentoria persistida"),"$.id");
  var jdbc = context.getBean(JdbcTemplate.class);
  jdbc.update("update mentoria set capacidade=3 where id=?",id);
  var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
  var largada=new java.util.concurrent.CountDownLatch(1);
  try {
   var tarefas=new java.util.ArrayList<java.util.concurrent.Future<Integer>>();
   for(int n=0;n<2;n++) tarefas.add(pool.submit(() -> {
    largada.await();
    return mvc.perform(put("/mentorias/"+id+"/participacao").session(aprendiz).with(csrf()).contentType("application/json").content("{\"status\":\"ATIVA\"}"))
     .andReturn().getResponse().getStatus();
   }));
   largada.countDown();
   for(var t:tarefas) assertEquals(200,t.get(15,java.util.concurrent.TimeUnit.SECONDS));
  } finally { pool.shutdownNow(); assertTrue(pool.awaitTermination(10,java.util.concurrent.TimeUnit.SECONDS)); }
  aprendiz.invalidate();
  var nova = entrar("mentoras","aprendiz041@example.test");
  mvc.perform(get("/mentorias/"+id).session(nova)).andExpect(status().isOk()).andExpect(jsonPath("$.participacao").value("ATIVA"));
  assertEquals(1,estudantes.count());
  assertEquals(1,jdbc.queryForObject("select count(*) from inscricao_mentoria where mentoria_id=? and mentora_id=?",Integer.class,id,estudante.getId()));
  assertEquals(0,jdbc.queryForObject("select count(*) from inscricao_mentoria where mentoria_id=? and estudante_id=?",Integer.class,id,estudante.getId()));
  var aluna=entrar("estudantes",estudante.getEmail());
  mvc.perform(get("/mentorias/"+id).session(aluna)).andExpect(jsonPath("$.participacao").isEmpty());
  mvc.perform(put("/mentorias/"+id+"/participacao").session(aluna).with(csrf()).contentType("application/json").content("{\"status\":\"ATIVA\"}"))
   .andExpect(status().isOk()).andExpect(jsonPath("$.participantes").value(2));
  mvc.perform(put("/mentorias/"+id+"/participacao").session(nova).with(csrf()).contentType("application/json").content("{\"status\":\"ATIVA\"}"))
   .andExpect(status().isOk()).andExpect(jsonPath("$.participantes").value(2));
  mvc.perform(put("/mentorias/"+id+"/participacao").session(dona).with(csrf()).contentType("application/json").content("{\"status\":\"ATIVA\"}"))
   .andExpect(status().isForbidden());
  mvc.perform(post("/mentorias/"+id+"/encerrar").session(aluna).with(csrf())).andExpect(status().isForbidden());
  mvc.perform(get("/mentorias/"+id)).andExpect(status().isUnauthorized());
  mvc.perform(put("/mentorias/"+id+"/participacao").session(nova).contentType("application/json").content("{\"status\":\"ATIVA\"}"))
   .andExpect(status().isForbidden());
  mvc.perform(put("/mentorias/"+id+"/participacao").session(nova).with(csrf()).contentType("application/json").content("{\"status\":\"CANCELADA\"}"))
   .andExpect(status().isOk()).andExpect(jsonPath("$.participantes").value(1));
  mvc.perform(put("/mentorias/"+id+"/participacao").session(nova).with(csrf()).contentType("application/json").content("{\"status\":\"ATIVA\"}"))
   .andExpect(status().isConflict());
 }
 @Test void concorrenciaDaUltimaVagaEVisibilidadeDosDadosPersistidos() throws Exception {
  var dona=mentora(estudante.getId()+42000,"autora041@example.test");
  var mentora=mentora(estudante.getId(),"outra041@example.test");
  var aluna=entrar("estudantes",estudante.getEmail());
  int id=JsonPath.read(criar(dona,"mentorias",java.util.UUID.randomUUID().toString(),"Última vaga"),"$.id");
  var jdbc=context.getBean(JdbcTemplate.class);
  jdbc.update("update mentoria set capacidade=1, link_encontro='https://example.test/privado' where id=?",id);
  mvc.perform(get("/mentorias/"+id).session(aluna)).andExpect(jsonPath("$.descricao").value("TEST")).andExpect(jsonPath("$.linkEncontro").doesNotExist());
  var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
  var largada=new java.util.concurrent.CountDownLatch(1);
  try {
   var tarefas=new java.util.ArrayList<java.util.concurrent.Future<Integer>>();
   for(var s:java.util.List.of(mentora,aluna)) tarefas.add(pool.submit(() -> { largada.await();
    return mvc.perform(put("/mentorias/"+id+"/participacao").session(s).with(csrf()).contentType("application/json").content("{\"status\":\"ATIVA\"}"))
      .andReturn().getResponse().getStatus(); }));
   largada.countDown(); var resultados=new java.util.ArrayList<Integer>();
   for(var t:tarefas) resultados.add(t.get(15,java.util.concurrent.TimeUnit.SECONDS));
   java.util.Collections.sort(resultados); assertEquals(java.util.List.of(200,409),resultados);
  } finally { pool.shutdownNow(); assertTrue(pool.awaitTermination(10,java.util.concurrent.TimeUnit.SECONDS)); }
  assertEquals(1,jdbc.queryForObject("select count(*) from inscricao_mentoria where mentoria_id=? and status='ATIVA'",Integer.class,id));
  mvc.perform(post("/mentorias/"+id+"/encerrar").session(dona).with(csrf())).andExpect(status().isOk());
  mvc.perform(get("/mentorias/"+id).session(aluna)).andExpect(jsonPath("$.estado").value("ENCERRADA"));
  int rascunho=JsonPath.read(criar(dona,"cursos",java.util.UUID.randomUUID().toString(),"Rascunho041"),"$.id");
  mvc.perform(get("/cursos/"+rascunho).session(aluna)).andExpect(status().isNotFound());
  String catalogo=mvc.perform(get("/cursos").session(aluna)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  assertFalse(catalogo.contains("Rascunho041"));
 }
}
