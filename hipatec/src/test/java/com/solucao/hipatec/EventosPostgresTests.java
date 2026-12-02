package com.solucao.hipatec;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Exige o container descartável explícito da tentativa; não consulta configuração real. */
@org.springframework.test.annotation.DirtiesContext(classMode = org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
// Ausente: skip explícito. Presente (inclusive vazia): validação estrita abaixo.
@org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named = "HIPATEC_EVENTOS_TEST_JDBC", matches = "(?s).*", disabledReason = "PostgreSQL descartável não fornecido: HIPATEC_EVENTOS_TEST_JDBC ausente")
class EventosPostgresTests extends EventosEdicaoTests {
 @DynamicPropertySource static void postgres(DynamicPropertyRegistry p) throws Exception {
  String url=System.getenv("HIPATEC_EVENTOS_TEST_JDBC");
  if (!java.util.Set.of("jdbc:postgresql://127.0.0.1:19838/hipatec037","jdbc:postgresql://127.0.0.1:19842/hipatec037","jdbc:postgresql://127.0.0.1:19848/hipatec037").contains(url)) throw new IllegalStateException("PostgreSQL descartável037 obrigatório");
  try(var c=java.sql.DriverManager.getConnection(url,"hipatec037","synthetic037");var s=c.createStatement();var r=s.executeQuery("select current_database(),current_setting('server_version')")) {
   assertTrue(r.next());assertEquals("hipatec037",r.getString(1));assertTrue(r.getString(2).startsWith("17.11"));
  }
  p.add("server.servlet.session.cookie.secure",()->"false");
  p.add("server.servlet.session.cookie.same-site",()->"lax");
  p.add("server.address",()->"127.0.0.1");
  p.add("spring.datasource.url",()->url);p.add("spring.datasource.username",()->"hipatec037");p.add("spring.datasource.password",()->"synthetic037");
  p.add("spring.datasource.driver-class-name",()->"org.postgresql.Driver");
 }
 class Cliente {
  final java.net.http.HttpClient http=java.net.http.HttpClient.newBuilder().cookieHandler(new java.net.CookieManager(null,java.net.CookiePolicy.ACCEPT_ALL)).build();
  String token;
  tools.jackson.databind.JsonNode call(String method,String path,String body,int status) throws Exception {
   var req=java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:"+port+path)).header("Content-Type","application/json");
   if(token!=null)req.header("X-XSRF-TOKEN",token);
   var res=http.send(req.method(method,body==null?java.net.http.HttpRequest.BodyPublishers.noBody():java.net.http.HttpRequest.BodyPublishers.ofString(body)).build(),java.net.http.HttpResponse.BodyHandlers.ofString());
   assertEquals(status,res.statusCode(),method+" "+path);
   return res.body().isBlank()?null:new tools.jackson.databind.ObjectMapper().readTree(res.body());
  }
  Cliente(String role,String email) throws Exception {
   token=call("GET","/auth/csrf",null,200).get("token").asText();
   call("POST","/auth/login","{\"role\":\""+role+"\",\"email\":\""+email+"\",\"senha\":\"TesteLocal123!\"}",200);
   token=call("GET","/auth/csrf",null,200).get("token").asText();
  }
 }
 @Test
 @org.springframework.test.annotation.DirtiesContext(methodMode = org.springframework.test.annotation.DirtiesContext.MethodMode.BEFORE_METHOD)
 void httpRealEditaRelêNovaSessaoENegaAlheia() throws Exception {
  // Contexto novo: csrf() do MockMvc troca o repositório do filtro para os testes simulados.
  // Esta prova usa exclusivamente cookies/CSRF produzidos pelo servidor real.
  var m=new com.solucao.hipatec.model.Mentora();m.setEmail("dona@example.test");m.setNome("Dona sintética");m.setSenha(estudante.getSenha());m.setAprovada(true);m=mentoras.save(m);
  var perfil=new com.solucao.hipatec.model.Perfil();perfil.setUsuario("dona");perfil.setId_mentora(m.getId());perfis.save(perfil);
  var dona=new Cliente("mentoras","dona@example.test");var aluna=new Cliente("estudantes",estudante.getEmail());
  var criado=dona.call("POST","/eventos",evento("PUBLICO",",\"modoCapacidade\":\"LIMITADA\",\"capacidade\":2").replace("2026-12-01","2099-12-01"),201);
  long id=criado.get("id").asLong();String url="/eventos/"+id;
  aluna.call("PUT",url+"/participacao","{\"status\":\"ATIVA\"}",200);
  aluna.call("PUT",url,edicao("LIMITADA","2",0),403);
  dona.call("PUT",url,edicao("LIMITADA","2",0),200);
  dona.call("PUT",url,edicao("LIMITADA","2",0),409);
  var relido=new Cliente("mentoras","dona@example.test").call("GET",url,null,200);
  assertEquals("Editado",relido.get("titulo").asText());assertEquals(1,relido.get("versao").asLong());assertEquals(1,relido.get("participantes").asInt());
  var jdbc=context.getBean(org.springframework.jdbc.core.JdbcTemplate.class);
  assertEquals("Editado",jdbc.queryForObject("select titulo from evento where id=?",String.class,id));
  assertEquals(1,jdbc.queryForObject("select count(*) from inscricao_evento where evento_id=? and status='ATIVA'",Integer.class,id));
  assertEquals("ATIVA",aluna.call("GET",url,null,200).get("participacao").asText());
  System.out.println("HTTP037 POST->PUT->GET nova sessão->SQL: versão=1, participantes=1, alheia=403, obsoleta=409");
 }
 @Test void migracaoRealPreservaZeroELinhasDeInscricao() throws Exception {
  var jdbc=context.getBean(org.springframework.jdbc.core.JdbcTemplate.class);
  jdbc.execute("create schema modo037");
  try(var c=jdbc.getDataSource().getConnection();var s=c.createStatement()) {
   c.setAutoCommit(false);
   s.execute("set local search_path to modo037");
   s.execute("create table evento(id bigint primary key,capacidade integer not null); create table inscricao_evento(evento_id bigint,perfil_id integer,status varchar(30)); insert into evento values(1,0),(2,2); insert into inscricao_evento values(2,8,'ATIVA')");
   s.execute(java.nio.file.Files.readString(java.nio.file.Path.of("../database/migrations/20261115_eventos_modo_capacidade.sql")));
   try(var r=s.executeQuery("select modo_capacidade from evento order by id")){assertTrue(r.next());assertEquals("FECHADA",r.getString(1));assertTrue(r.next());assertEquals("LIMITADA",r.getString(1));}
   try(var r=s.executeQuery("select count(*) from inscricao_evento where status='ATIVA'")){assertTrue(r.next());assertEquals(1,r.getInt(1));}
   c.rollback();
  } finally {jdbc.execute("drop schema modo037 cascade");}
 }
}
