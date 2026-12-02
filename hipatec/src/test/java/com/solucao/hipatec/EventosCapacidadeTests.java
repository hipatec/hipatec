package com.solucao.hipatec;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;
import com.solucao.hipatec.model.*;
import com.jayway.jsonpath.JsonPath;

class EventosCapacidadeTests extends EventosTests {
 @org.junit.jupiter.api.BeforeEach @Override void preparar() {
  context.getBean(org.springframework.jdbc.core.JdbcTemplate.class).update("delete from inscricao_evento");
  super.preparar();
 }
 MockHttpSession mentora(String email) throws Exception {
  var m=new Mentora();m.setEmail(email);m.setNome("TEST");m.setSenha(estudante.getSenha());m.setAprovada(true);m=mentoras.save(m);
  var p=new Perfil();p.setUsuario(email);p.setId_mentora(m.getId());perfis.save(p);return entrar("mentoras",email);
 }
 int criarEvento(MockHttpSession s,String extra) throws Exception {
  return JsonPath.read(publicar(s,evento("PUBLICO",extra).replace("2026-12-01","2099-12-01")),"$.id");
 }
 int participar(MockHttpSession s,int id,String estado) throws Exception {
  return mvc.perform(put("/eventos/"+id+"/participacao").session(s).with(csrf()).contentType("application/json").content("{\"status\":\""+estado+"\"}")).andReturn().getResponse().getStatus();
 }
 @Test void abertoNaoEsgotaEGetNuncaInscreve() throws Exception {
  var dona=mentora("dona@example.test");var aluna=entrar("estudantes",estudante.getEmail());var outra=mentora("outra@example.test");
  int id=criarEvento(dona,",\"modoCapacidade\":\"SEM_LIMITE\"");
  mvc.perform(get("/eventos/"+id).session(aluna)).andExpect(jsonPath("$.modoCapacidade").value("SEM_LIMITE")).andExpect(jsonPath("$.participantes").value(0));
  assertEquals(200,participar(aluna,id,"ATIVA"));assertEquals(200,participar(outra,id,"ATIVA"));assertEquals(200,participar(aluna,id,"ATIVA"));
  mvc.perform(get("/eventos/"+id).session(entrar("estudantes",estudante.getEmail()))).andExpect(jsonPath("$.participantes").value(2)).andExpect(jsonPath("$.participacao").value("ATIVA"));
  assertEquals(409,participar(dona,id,"ATIVA"));
  mvc.perform(get("/eventos/"+id)).andExpect(status().isUnauthorized());
 }
 @Test void ultimaVagaConcorrenteCancelamentoLiberaSemReativar() throws Exception {
  var dona=mentora("dona@example.test");var a=entrar("estudantes",estudante.getEmail());var b=mentora("outra@example.test");
  int id=criarEvento(dona,",\"modoCapacidade\":\"LIMITADA\",\"capacidade\":1");
  var start=new java.util.concurrent.CountDownLatch(1);var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
  try {
   var fa=pool.submit(()->{start.await();return participar(a,id,"ATIVA");});var fb=pool.submit(()->{start.await();return participar(b,id,"ATIVA");});start.countDown();
   int ra=fa.get(20,java.util.concurrent.TimeUnit.SECONDS), rb=fb.get(20,java.util.concurrent.TimeUnit.SECONDS);
   assertEquals(java.util.Set.of(200,409),java.util.Set.of(ra,rb));
   var winner=ra==200?a:b;var loser=ra==200?b:a;
   assertEquals(200,participar(winner,id,"ATIVA"));assertEquals(200,participar(winner,id,"CANCELADA"));assertEquals(200,participar(winner,id,"CANCELADA"));assertEquals(409,participar(winner,id,"ATIVA"));assertEquals(200,participar(loser,id,"ATIVA"));
   mvc.perform(get("/eventos/"+id).session(dona)).andExpect(jsonPath("$.participantes").value(1));
  } finally {pool.shutdownNow();}
 }

 @Test void modoVersaoOwnershipReducaoEFechamentoPreservamInscritas() throws Exception {
  var dona=mentora("dona@example.test");var aluna=entrar("estudantes",estudante.getEmail());var outra=mentora("outra@example.test");
  int id=criarEvento(dona,",\"modoCapacidade\":\"SEM_LIMITE\"");
  assertEquals(200,participar(aluna,id,"ATIVA"));assertEquals(200,participar(outra,id,"ATIVA"));
  var url="/eventos/"+id+"/capacidade";
  var limitado="{\"modoCapacidade\":\"LIMITADA\",\"capacidade\":1,\"versao\":0}";
  mvc.perform(put(url).session(dona).with(csrf()).contentType("application/json").content(limitado)).andExpect(status().isConflict());
  mvc.perform(put(url).session(outra).with(csrf()).contentType("application/json").content(limitado)).andExpect(status().isForbidden());
  mvc.perform(get("/eventos/"+id).session(dona)).andExpect(jsonPath("$.modoCapacidade").value("SEM_LIMITE")).andExpect(jsonPath("$.participantes").value(2));
  mvc.perform(put(url).session(dona).with(csrf()).contentType("application/json").content(limitado.replace(":1,",":2,"))).andExpect(status().isOk()).andExpect(jsonPath("$.capacidade").value(2));
  mvc.perform(put(url).session(dona).with(csrf()).contentType("application/json").content(limitado)).andExpect(status().isConflict());
  mvc.perform(put(url).session(dona).with(csrf()).contentType("application/json").content("{\"modoCapacidade\":\"FECHADA\",\"versao\":1}")).andExpect(status().isOk()).andExpect(jsonPath("$.participantes").value(2)).andExpect(jsonPath("$.aceitaInscricao").value(false));
  mvc.perform(post("/eventos/"+id+"/cancelar").session(dona).with(csrf())).andExpect(status().isOk());
  mvc.perform(put("/eventos/"+id+"/participacao").session(aluna).with(csrf()).contentType("application/json").content("{\"status\":\"ATIVA\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.participacao").value("CANCELADA_PELO_EVENTO"));
  mvc.perform(get("/eventos/"+id).session(aluna)).andExpect(jsonPath("$.participacao").value("CANCELADA_PELO_EVENTO")).andExpect(jsonPath("$.participantes").value(0)).andExpect(jsonPath("$.aceitaInscricao").value(false));
 }
 @Test void legadoZeroContinuaFechadoEValidacaoRecusaCombinacoes() throws Exception {
  var dona=mentora("dona@example.test");var aluna=entrar("estudantes",estudante.getEmail());
  int id=criarEvento(dona,"");
  mvc.perform(get("/eventos/"+id).session(aluna)).andExpect(jsonPath("$.modoCapacidade").value("FECHADA"));assertEquals(409,participar(aluna,id,"ATIVA"));
  for(String extra:new String[]{",\"modoCapacidade\":\"LIMITADA\",\"capacidade\":0",",\"modoCapacidade\":\"LIMITADA\",\"capacidade\":-1",",\"modoCapacidade\":\"LIMITADA\",\"capacidade\":10001",",\"modoCapacidade\":\"INVALIDO\"",",\"modoCapacidade\":\"SEM_LIMITE\",\"capacidade\":20"})
   mvc.perform(post("/eventos").session(dona).with(csrf()).contentType("application/json").content(evento("PUBLICO",extra))).andExpect(status().isBadRequest());
 }
 @Test void intencaoDoEventoIsoladaEReplayComMesmoModoNaoDuplica() throws Exception {
  var dona=mentora("dona@example.test");var outra=mentora("outra@example.test");
  String corpo=evento("PUBLICO",",\"modoCapacidade\":\"SEM_LIMITE\"");
  int id=JsonPath.read(publicar(dona,corpo),"$.id");String chave=JsonPath.read(corpo,"$.requisicaoId");
  mvc.perform(get("/eventos/intencoes/"+chave).session(dona)).andExpect(jsonPath("$.id").value(id));
  mvc.perform(get("/eventos/intencoes/"+chave).session(outra)).andExpect(content().string(""));
  assertEquals(id,(int)JsonPath.read(publicar(dona,corpo),"$.id"));
  mvc.perform(post("/eventos").session(dona).with(csrf()).contentType("application/json").content(corpo.replace("SEM_LIMITE","FECHADA"))).andExpect(status().isConflict());
 }

 @Test void capacidadeFracionariaNuncaEArredondadaSilenciosamente() throws Exception {
  var dona=mentora("dona@example.test");
  mvc.perform(post("/eventos").session(dona).with(csrf()).contentType("application/json").content(evento("PUBLICO",",\"modoCapacidade\":\"LIMITADA\",\"capacidade\":1.5"))).andExpect(status().isBadRequest());
 }
}
