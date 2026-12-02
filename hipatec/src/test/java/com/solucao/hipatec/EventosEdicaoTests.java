package com.solucao.hipatec;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;

class EventosEdicaoTests extends EventosCapacidadeTests {
 String edicao(String modo, String capacidade, long versao) {
  return "{\"titulo\":\"Editado\",\"data\":\"2099-11-30\",\"horario\":\"14:35\",\"local\":\"Sala nova\",\"descricao\":\"Descrição nova\",\"visibilidade\":\"PUBLICO\",\"modoCapacidade\":\""+modo+"\",\"capacidade\":"+capacidade+",\"versao\":"+versao+"}";
 }
 @Test void edicaoCompletaReadbackAutorizacaoConflitoEParticipacoes() throws Exception {
  var dona=mentora("dona@example.test");var aluna=entrar("estudantes",estudante.getEmail());var outra=mentora("outra@example.test");
  int id=criarEvento(dona,",\"modoCapacidade\":\"LIMITADA\",\"capacidade\":2");
  assertEquals(200,participar(aluna,id,"ATIVA"));
  String url="/eventos/"+id, body=edicao("LIMITADA","2",0);
  mvc.perform(put(url).session(outra).with(csrf()).contentType("application/json").content(body)).andExpect(status().isForbidden());
  mvc.perform(put(url).session(dona).with(csrf()).contentType("application/json").content(body)).andExpect(status().isOk()).andExpect(jsonPath("$.versao").value(1));
  mvc.perform(get(url).session(entrar("mentoras","dona@example.test"))).andExpect(status().isOk())
   .andExpect(jsonPath("$.titulo").value("Editado")).andExpect(jsonPath("$.data").value("2099-11-30"))
   .andExpect(jsonPath("$.horario").value("14:35")).andExpect(jsonPath("$.local").value("Sala nova"))
   .andExpect(jsonPath("$.descricao").value("Descrição nova")).andExpect(jsonPath("$.participantes").value(1))
   .andExpect(jsonPath("$.capacidade").value(2)).andExpect(jsonPath("$.modoCapacidade").value("LIMITADA"));
  mvc.perform(put(url).session(dona).with(csrf()).contentType("application/json").content(body.replace("Editado","Obsoleto"))).andExpect(status().isConflict()).andExpect(jsonPath("$.codigo").value("VERSAO_CONCORRENTE"));
  mvc.perform(get(url).session(aluna)).andExpect(jsonPath("$.participacao").value("ATIVA")).andExpect(jsonPath("$.titulo").value("Editado"));
  assertEquals(1,context.getBean(org.springframework.jdbc.core.JdbcTemplate.class).queryForObject("select count(*) from inscricao_evento where evento_id=?",Integer.class,id));
 }
 @Test void edicaoPrivadaDaAlunaValidaCamposENaoRevelaDadosAAlheia() throws Exception {
  var dona=entrar("estudantes",estudante.getEmail());var outra=mentora("outra@example.test");
  int id=com.jayway.jsonpath.JsonPath.read(publicar(dona,evento("PRIVADO","")),"$.id");String url="/eventos/"+id;
  String privado=edicao("FECHADA","null",0).replace("PUBLICO","PRIVADO");
  mvc.perform(put(url).session(outra).with(csrf()).contentType("application/json").content(privado)).andExpect(status().isNotFound());
  mvc.perform(put(url).session(dona).contentType("application/json").content(privado)).andExpect(status().isForbidden());
  mvc.perform(put(url).session(dona).with(csrf()).contentType("application/json").content(privado.replace("2099-11-30","2099-02-30"))).andExpect(status().isBadRequest());
  mvc.perform(put(url).session(dona).with(csrf()).contentType("application/json").content(privado.replace("PRIVADO","PUBLICO"))).andExpect(status().isForbidden());
  mvc.perform(put(url).session(dona).with(csrf()).contentType("application/json").content(privado)).andExpect(status().isOk()).andExpect(jsonPath("$.participantes").value(0));
  mvc.perform(get(url).session(dona)).andExpect(jsonPath("$.titulo").value("Editado")).andExpect(jsonPath("$.visibilidade").value("PRIVADO"));
 }
 @Test void duasEdicoesConcorrentesDaMesmaVersaoNaoSobrescrevemSilenciosamente() throws Exception {
  var dona=mentora("dona@example.test");int id=criarEvento(dona,",\"modoCapacidade\":\"SEM_LIMITE\"");
  var start=new java.util.concurrent.CountDownLatch(1);var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
  try {
   var a=pool.submit(()->{start.await();return mvc.perform(put("/eventos/"+id).session(dona).with(csrf()).contentType("application/json").content(edicao("SEM_LIMITE","null",0))).andReturn().getResponse().getStatus();});
   var b=pool.submit(()->{start.await();return mvc.perform(put("/eventos/"+id).session(dona).with(csrf()).contentType("application/json").content(edicao("SEM_LIMITE","null",0).replace("Editado","Outra aba"))).andReturn().getResponse().getStatus();});
   start.countDown();assertEquals(java.util.Set.of(200,409),java.util.Set.of(a.get(20,java.util.concurrent.TimeUnit.SECONDS),b.get(20,java.util.concurrent.TimeUnit.SECONDS)));
   mvc.perform(get("/eventos/"+id).session(dona)).andExpect(jsonPath("$.versao").value(1)).andExpect(jsonPath("$.participantes").value(0));
  } finally {pool.shutdownNow();}
 }
 @Test void edicaoPreservaSemLimiteFechadaZeroECancelamento() throws Exception {
  var dona=mentora("dona@example.test");var aluna=entrar("estudantes",estudante.getEmail());
  for(String modo:new String[]{"SEM_LIMITE","FECHADA"}) {
   int id=criarEvento(dona,modo.equals("FECHADA")?"":",\"modoCapacidade\":\"SEM_LIMITE\"");
   String url="/eventos/"+id;
   if(modo.equals("SEM_LIMITE")) assertEquals(200,participar(aluna,id,"ATIVA"));
   mvc.perform(put(url).session(dona).with(csrf()).contentType("application/json").content(edicao(modo,"null",0))).andExpect(status().isOk()).andExpect(jsonPath("$.modoCapacidade").value(modo)).andExpect(jsonPath("$.capacidade").value(0));
   mvc.perform(post(url+"/cancelar").session(dona).with(csrf())).andExpect(status().isOk());
   mvc.perform(put(url).session(dona).with(csrf()).contentType("application/json").content(edicao(modo,"null",2).replace("Editado","Após cancelamento"))).andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("CANCELADO")).andExpect(jsonPath("$.aceitaInscricao").value(false));
   mvc.perform(get(url).session(aluna)).andExpect(jsonPath("$.estado").value("CANCELADO"));
  }
 }
 @Test void edicaoNaoReduzAbaixoDasInscricoesNemOcultaEventoComInscritas() throws Exception {
  var dona=mentora("dona@example.test");var a=entrar("estudantes",estudante.getEmail());var b=mentora("outra@example.test");
  int id=criarEvento(dona,",\"modoCapacidade\":\"SEM_LIMITE\"");participar(a,id,"ATIVA");participar(b,id,"ATIVA");
  String url="/eventos/"+id;
  mvc.perform(put(url).session(dona).with(csrf()).contentType("application/json").content(edicao("LIMITADA","1",0))).andExpect(status().isConflict()).andExpect(jsonPath("$.codigo").value("CAPACIDADE_INSUFICIENTE"));
  mvc.perform(put(url).session(dona).with(csrf()).contentType("application/json").content(edicao("FECHADA","null",0).replace("PUBLICO","PRIVADO"))).andExpect(status().isConflict()).andExpect(jsonPath("$.codigo").value("VISIBILIDADE_COM_HISTORICO"));
  mvc.perform(get(url).session(dona)).andExpect(jsonPath("$.participantes").value(2)).andExpect(jsonPath("$.versao").value(0));
  mvc.perform(put(url).session(dona).with(csrf()).contentType("application/json").content(edicao("LIMITADA","3",0))).andExpect(status().isOk()).andExpect(jsonPath("$.versao").value(1)).andExpect(jsonPath("$.participantes").value(2));
 }
 @Test void canceladoPermiteEditarCapacidadeSemApagarInscricoesHistoricas() throws Exception {
  var dona=mentora("dona@example.test");var a=entrar("estudantes",estudante.getEmail());var b=mentora("outra@example.test");
  int id=criarEvento(dona,",\"modoCapacidade\":\"SEM_LIMITE\"");
  assertEquals(200,participar(a,id,"ATIVA"));assertEquals(200,participar(b,id,"ATIVA"));
  String url="/eventos/"+id;
  mvc.perform(post(url+"/cancelar").session(dona).with(csrf())).andExpect(status().isOk()).andExpect(jsonPath("$.participantes").value(0));
  mvc.perform(put(url).session(dona).with(csrf()).contentType("application/json").content(edicao("LIMITADA","1",1)))
   .andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("CANCELADO")).andExpect(jsonPath("$.capacidade").value(1))
   .andExpect(jsonPath("$.titulo").value("Editado")).andExpect(jsonPath("$.participantes").value(0)).andExpect(jsonPath("$.aceitaInscricao").value(false));
  mvc.perform(get(url).session(a)).andExpect(jsonPath("$.estado").value("CANCELADO")).andExpect(jsonPath("$.participacao").value("CANCELADA_PELO_EVENTO"));
  var jdbc=context.getBean(org.springframework.jdbc.core.JdbcTemplate.class);
  assertEquals(2,jdbc.queryForObject("select count(*) from inscricao_evento where evento_id=? and status='ATIVA'",Integer.class,id));
  assertEquals("CANCELADO",jdbc.queryForObject("select estado from evento where id=?",String.class,id));
  assertEquals(409,participar(mentora("nova@example.test"),id,"ATIVA"));
 }
}
