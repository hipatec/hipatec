package com.solucao.hipatec;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.DynamicPropertyRegistry;
import java.nio.file.*;
import com.jayway.jsonpath.JsonPath;

@TestPropertySource(properties={"spring.datasource.url=jdbc:h2:file:${HIPATEC_TEST_SCRATCH}/materiais042;DB_CLOSE_ON_EXIT=FALSE"})
class MateriaisAulaTests extends TiposAulaTests {
 static final Path materiais;
 static { try { materiais=Files.createTempDirectory("hipatec042-media-"); Files.write(materiais.resolve("a.pdf"),java.util.Base64.getDecoder().decode("JVBERi0xLjQKMSAwIG9iago8PCAvVHlwZSAvQ2F0YWxvZyAvUGFnZXMgMiAwIFIgPj4KZW5kb2JqCjIgMCBvYmoKPDwgL1R5cGUgL1BhZ2VzIC9LaWRzIFszIDAgUl0gL0NvdW50IDEgPj4KZW5kb2JqCjMgMCBvYmoKPDwgL1R5cGUgL1BhZ2UgL1BhcmVudCAyIDAgUiAvTWVkaWFCb3ggWzAgMCAyMDAgMjAwXSAvUmVzb3VyY2VzIDw8IC9Gb250IDw8IC9GMSA0IDAgUiA+PiA+PiAvQ29udGVudHMgNSAwIFIgPj4KZW5kb2JqCjQgMCBvYmoKPDwgL1R5cGUgL0ZvbnQgL1N1YnR5cGUgL1R5cGUxIC9CYXNlRm9udCAvSGVsdmV0aWNhID4+CmVuZG9iago1IDAgb2JqCjw8IC9MZW5ndGggNTggPj4Kc3RyZWFtCkJUIC9GMSAxMiBUZiAyMCAxMDAgVGQgKEhpcGF0ZWMgMDQyIC0gZml4dHVyZSBsb2NhbCkgVGogRVQKZW5kc3RyZWFtCmVuZG9iagp4cmVmCjAgNgowMDAwMDAwMDAwIDY1NTM1IGYgCjAwMDAwMDAwMDkgMDAwMDAgbiAKMDAwMDAwMDA1OCAwMDAwMCBuIAowMDAwMDAwMTE1IDAwMDAwIG4gCjAwMDAwMDAyNDEgMDAwMDAgbiAKMDAwMDAwMDMxMSAwMDAwMCBuIAp0cmFpbGVyCjw8IC9TaXplIDYgL1Jvb3QgMSAwIFIgPj4Kc3RhcnR4cmVmCjQxOQolJUVPRgo=")); Files.write(materiais.resolve("a.mp4"),java.util.Base64.getDecoder().decode("AAAAIGZ0eXBpc29tAAACAGlzb21pc28yYXZjMW1wNDEAAANcbW9vdgAAAGxtdmhkAAAAAAAAAAAAAAAAAAAD6AAAASwAAQAAAQAAAAAAAAAAAAAAAAEAAAAAAAAAAAAAAAAAAAABAAAAAAAAAAAAAAAAAABAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAgAAAod0cmFrAAAAXHRraGQAAAADAAAAAAAAAAAAAAABAAAAAAAAASwAAAAAAAAAAAAAAAAAAAAAAAEAAAAAAAAAAAAAAAAAAAABAAAAAAAAAAAAAAAAAABAAAAAACAAAAAgAAAAAAAkZWR0cwAAABxlbHN0AAAAAAAAAAEAAAEsAAAIAAABAAAAAAH/bWRpYQAAACBtZGhkAAAAAAAAAAAAAAAAAAAoAAAAEABVxAAAAAAALWhkbHIAAAAAAAAAAHZpZGUAAAAAAAAAAAAAAABWaWRlb0hhbmRsZXIAAAABqm1pbmYAAAAUdm1oZAAAAAEAAAAAAAAAAAAAACRkaW5mAAAAHGRyZWYAAAAAAAAAAQAAAAx1cmwgAAAAAQAAAWpzdGJsAAAAvnN0c2QAAAAAAAAAAQAAAK5hdmMxAAAAAAAAAAEAAAAAAAAAAAAAAAAAAAAAACAAIABIAAAASAAAAAAAAAABFUxhdmM2Mi4xMS4xMDAgbGlieDI2NAAAAAAAAAAAAAAAGP//AAAANGF2Y0MBZAAK/+EAF2dkAAqs2UlsBEAAAAMAQAAABQPEiWWAAQAGaOvjyyLA/fj4AAAAABBwYXNwAAAAAQAAAAEAAAAUYnRydAAAAAAAAEtqAAAAAAAAABhzdHRzAAAAAAAAAAEAAAADAAAEAAAAABRzdHNzAAAAAAAAAAEAAAABAAAAKGN0dHMAAAAAAAAAAwAAAAEAAAgAAAAAAQAADAAAAAABAAAEAAAAABxzdHNjAAAAAAAAAAEAAAABAAAAAwAAAAEAAAAgc3RzegAAAAAAAAAAAAAAAwAAArwAAAAMAAAADAAAABRzdGNvAAAAAAAAAAEAAAOMAAAAYXVkdGEAAABZbWV0YQAAAAAAAAAhaGRscgAAAAAAAAAAbWRpcmFwcGwAAAAAAAAAAAAAAAAsaWxzdAAAACSpdG9vAAAAHGRhdGEAAAABAAAAAExhdmY2Mi4zLjEwMAAAAAhmcmVlAAAC3G1kYXQAAAKgBgX//5zcRem95tlIt5Ys2CDZI+7veDI2NCAtIGNvcmUgMTY1IC0gSC4yNjQvTVBFRy00IEFWQyBjb2RlYyAtIENvcHlsZWZ0IDIwMDMtMjAyNSAtIGh0dHA6Ly93d3cudmlkZW9sYW4ub3JnL3gyNjQuaHRtbCAtIG9wdGlvbnM6IGNhYmFjPTEgcmVmPTMgZGVibG9jaz0xOjA6MCBhbmFseXNlPTB4MzoweDExMyBtZT1oZXggc3VibWU9NyBwc3k9MSBwc3lfcmQ9MS4wMDowLjAwIG1peGVkX3JlZj0xIG1lX3JhbmdlPTE2IGNocm9tYV9tZT0xIHRyZWxsaXM9MSA4eDhkY3Q9MSBjcW09MCBkZWFkem9uZT0yMSwxMSBmYXN0X3Bza2lwPTEgY2hyb21hX3FwX29mZnNldD0tMiB0aHJlYWRzPTEgbG9va2FoZWFkX3RocmVhZHM9MSBzbGljZWRfdGhyZWFkcz0wIG5yPTAgZGVjaW1hdGU9MSBpbnRlcmxhY2VkPTAgYmx1cmF5X2NvbXBhdD0wIGNvbnN0cmFpbmVkX2ludHJhPTAgYmZyYW1lcz0zIGJfcHlyYW1pZD0yIGJfYWRhcHQ9MSBiX2JpYXM9MCBkaXJlY3Q9MSB3ZWlnaHRiPTEgb3Blbl9nb3A9MCB3ZWlnaHRwPTIga2V5aW50PTI1MCBrZXlpbnRfbWluPTEwIHNjZW5lY3V0PTQwIGludHJhX3JlZnJlc2g9MCByY19sb29rYWhlYWQ9NDAgcmM9Y3JmIG1idHJlZT0xIGNyZj0yMy4wIHFjb21wPTAuNjAgcXBtaW49MCBxcG1heD02OSBxcHN0ZXA9NCBpcF9yYXRpbz0xLjQwIGFxPTE6MS4wMACAAAAAFGWIhAA///73aJ8Cm1pDeoDXRY7/AAAACEGaImxDf/6rAAAACAGeQXkN/0xB")); Files.writeString(materiais.resolve("invalido.pdf"),"<html>incompatível</html>"); } catch(Exception e) { throw new ExceptionInInitializerError(e); } }
 @DynamicPropertySource static void config(DynamicPropertyRegistry r) { r.add("hipatec.materiais.diretorio",()->materiais.toString()); }
 @org.junit.jupiter.api.AfterAll static void limpar() throws Exception { try(var s=Files.walk(materiais)){for(var p:s.sorted(java.util.Comparator.reverseOrder()).toList())Files.delete(p);} }
 void biblioteca(int cursoId) throws Exception {
  Path destino=Files.createDirectory(materiais.resolve(Integer.toString(cursoId)));
  for(String nome:new String[]{"a.pdf","a.mp4","invalido.pdf"})Files.copy(materiais.resolve(nome),destino.resolve(nome));
 }
 @Test void bibliotecaLegadaRealistaMantemHiperlinkSemAplicarPoliticaDeUpload() throws Exception {
  var dona=mentora(estudante.getId()+79000,"legacy-pdf-block7@example.test");
  int id=JsonPath.read(criar(dona,"cursos",java.util.UUID.randomUUID().toString(),"PDF legado realista"),"$.id");
  String saved=editar(id,dona,programa("{\"titulo\":\"PDF\",\"tipo\":\"PDF\",\"link\":\"material:realista.pdf\"}"),200);
  byte[] bytes=RealisticPdfFixture.create("URI");Files.createDirectory(materiais.resolve(""+id));Files.write(materiais.resolve(id+"/realista.pdf"),bytes);
  int aula=JsonPath.read(saved,"$.modulos[0].aulas[0].id");String url="/cursos/"+id+"/aulas/"+aula+"/material";
  mvc.perform(get(url).session(dona)).andExpect(status().isOk()).andExpect(content().bytes(bytes)).andExpect(content().contentType("application/pdf"));
  mvc.perform(get(url).header("Range","bytes=0-7").session(dona)).andExpect(status().isPartialContent()).andExpect(content().bytes(java.util.Arrays.copyOf(bytes,8)));
 }
 @Test void materialExigeAutorizacaoTipoOrigemEReadback() throws Exception {
  var dona=mentora(estudante.getId()+71000,"material@example.test");
  int id=JsonPath.read(criar(dona,"cursos",java.util.UUID.randomUUID().toString(),"Material TEST"),"$.id");
  for(String link:new String[]{"https://arbitrario.test/a.pdf","javascript:alert(1)","data:application/pdf,x","file:///tmp/a.pdf","material:../a.pdf","material:a.mp4"})
   editar(id,dona,programa("{\"titulo\":\"A\",\"tipo\":\"PDF\",\"link\":\""+link+"\"}"),400);
  String saved=editar(id,dona,programa("{\"titulo\":\"A\",\"tipo\":\"PDF\",\"link\":\"material:a.pdf\"}"),200);
  biblioteca(id);
  int aula=JsonPath.read(saved,"$.modulos[0].aulas[0].id"); String url="/cursos/"+id+"/aulas/"+aula+"/material";
  mvc.perform(get(url)).andExpect(status().isUnauthorized());
  int outroCurso=JsonPath.read(criar(dona,"cursos",java.util.UUID.randomUUID().toString(),"Outro curso TEST"),"$.id");
  String outro=editar(outroCurso,dona,programa("{\"titulo\":\"Tentativa de referência cruzada\",\"tipo\":\"PDF\",\"link\":\"material:a.pdf\"}"),200);
  int outraAula=JsonPath.read(outro,"$.modulos[0].aulas[0].id");
  mvc.perform(get("/cursos/"+outroCurso+"/aulas/"+outraAula+"/material").session(dona)).andExpect(status().isNotFound());
  var aluna=entrar("estudantes",estudante.getEmail()); mvc.perform(get(url).session(aluna)).andExpect(status().isForbidden());
  mvc.perform(put("/cursos/"+id).session(aluna).with(csrf()).contentType("application/json").content(saved)).andExpect(status().isForbidden());
  var outra=mentora(estudante.getId()+72000,"aprendiz-material@example.test");
  mvc.perform(get(url).session(outra)).andExpect(status().isForbidden());
  mvc.perform(put("/cursos/"+id).session(outra).with(csrf()).contentType("application/json").content(saved)).andExpect(status().isForbidden());
  mvc.perform(put("/cursos/"+id).session(dona).contentType("application/json").content(saved)).andExpect(status().isForbidden());
  mvc.perform(put("/cursos/"+id+"/inscricao").session(outra).with(csrf())).andExpect(status().isOk());
  mvc.perform(get(url).session(entrar("mentoras","aprendiz-material@example.test"))).andExpect(status().isOk());
  mvc.perform(get("/cursos/"+id+"/aulas/2147483647/material").session(dona)).andExpect(status().isNotFound());
  mvc.perform(get(url).session(dona)).andExpect(status().isOk()).andExpect(content().contentType("application/pdf")).andExpect(header().string("Cache-Control","no-store"));
  mvc.perform(put("/cursos/"+id+"/inscricao").session(aluna).with(csrf())).andExpect(status().isOk());
  mvc.perform(get(url).session(entrar("estudantes",estudante.getEmail()))).andExpect(status().isOk()).andExpect(content().bytes(Files.readAllBytes(materiais.resolve("a.pdf"))));
  var jdbc=context.getBean(org.springframework.jdbc.core.JdbcTemplate.class);
  jdbc.update("UPDATE aula_curso SET link='material:invalido.pdf' WHERE id=?",aula);mvc.perform(get(url).session(dona)).andExpect(status().isUnsupportedMediaType());
  jdbc.update("UPDATE aula_curso SET link='material:ausente.pdf' WHERE id=?",aula);mvc.perform(get(url).session(dona)).andExpect(status().isNotFound());
  jdbc.update("UPDATE aula_curso SET tipo='VIDEO',link='material:a.mp4' WHERE id=?",aula);mvc.perform(get(url).session(aluna)).andExpect(status().isOk()).andExpect(content().contentType("video/mp4"));
  jdbc.update("UPDATE aula_curso SET tipo='VIDEO',link='material:a.pdf' WHERE id=?",aula);mvc.perform(get(url).session(dona)).andExpect(status().isUnsupportedMediaType());
  Path pasta=materiais.resolve(Integer.toString(id));
  Files.createSymbolicLink(pasta.resolve("atalho.pdf"),materiais.resolve("a.pdf"));
  jdbc.update("UPDATE aula_curso SET tipo='PDF',link='material:atalho.pdf' WHERE id=?",aula);mvc.perform(get(url).session(dona)).andExpect(status().isNotFound());
  try(var f=new java.io.RandomAccessFile(pasta.resolve("grande.pdf").toFile(),"rw")){f.setLength(10*1024*1024+1);}
  jdbc.update("UPDATE aula_curso SET link='material:grande.pdf' WHERE id=?",aula);mvc.perform(get(url).session(dona)).andExpect(status().is(413));
  jdbc.update("UPDATE curso SET publicado=false WHERE id=?",id);mvc.perform(get(url).session(aluna)).andExpect(status().isForbidden());
 }
 java.net.http.HttpClient cliente() { return java.net.http.HttpClient.newBuilder().cookieHandler(new java.net.CookieManager(null,java.net.CookiePolicy.ACCEPT_ALL)).connectTimeout(java.time.Duration.ofSeconds(5)).build(); }
 java.net.http.HttpResponse<byte[]> http(java.net.http.HttpClient c,String metodo,String caminho,String corpo,int esperado) throws Exception {
  var b=java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:"+port+caminho)).timeout(java.time.Duration.ofSeconds(10));
  if(!"GET".equals(metodo)) {
   var token=http(c,"GET","/auth/csrf",null,200);
   String json=new String(token.body(),java.nio.charset.StandardCharsets.UTF_8);
   b.header(JsonPath.read(json,"$.headerName"),JsonPath.read(json,"$.token")).header("Content-Type","application/json");
  }
  b.method(metodo,corpo==null?java.net.http.HttpRequest.BodyPublishers.noBody():java.net.http.HttpRequest.BodyPublishers.ofString(corpo));
  var r=c.send(b.build(),java.net.http.HttpResponse.BodyHandlers.ofByteArray());assertEquals(esperado,r.statusCode(),metodo+" "+caminho);return r;
 }
 java.net.http.HttpClient loginHttp(String role,String email) throws Exception {
  var c=cliente();http(c,"POST","/auth/login","{\"role\":\""+role+"\",\"email\":\""+email+"\",\"senha\":\"TesteLocal123!\"}",200);return c;
 }
 @Test void httpRealCriaReleReordenaEPreservaInscricaoProgresso() throws Exception {
  mentora(estudante.getId()+73000,"http042@example.test");
  var dona=loginHttp("mentoras","http042@example.test");
  for(String dominio:new String[]{"cursos","mentorias"}) {
   String key=java.util.UUID.randomUUID().toString();
   String payload="{\"titulo\":\"HTTP042\",\"formato\":\"Online\",\"requisicaoId\":\""+key+"\"}";
   int id=JsonPath.read(new String(http(dona,"POST","/"+dominio,payload,201).body()),"$.id");
   assertEquals(id,(int)JsonPath.read(new String(http(dona,"POST","/"+dominio,payload,201).body()),"$.id"));
   var novaDona=loginHttp("mentoras","http042@example.test");
   assertEquals(id,(int)JsonPath.read(new String(http(novaDona,"GET","/"+dominio+"/intencoes/"+key,null,200).body()),"$.id"));
   if(!"cursos".equals(dominio)) continue;
   biblioteca(id);
   String saved=new String(http(dona,"PUT","/cursos/"+id,programa("{\"titulo\":\"PDF\",\"tipo\":\"PDF\",\"link\":\"material:a.pdf\"},{\"titulo\":\"Vídeo\",\"tipo\":\"VIDEO\",\"link\":\"material:a.mp4\"}"),200).body());
   int aula=JsonPath.read(saved,"$.modulos[0].aulas[0].id");
   var aluna=loginHttp("estudantes",estudante.getEmail());
   String url="/cursos/"+id+"/aulas/"+aula+"/material";
   http(aluna,"GET",url,null,403);http(aluna,"PUT","/cursos/"+id,saved,403);
   http(aluna,"PUT","/cursos/"+id+"/inscricao","{}",200);
   assertArrayEquals(Files.readAllBytes(materiais.resolve("a.pdf")),http(aluna,"GET",url,null,200).body());
   http(aluna,"PUT","/cursos/"+id+"/aulas/"+aula+"/conclusao","{\"versao\":1,\"conteudoConferido\":true}",200);
   var documento=JsonPath.parse(saved); java.util.List<Object> aulas=documento.read("$.modulos[0].aulas");java.util.Collections.reverse(aulas);documento.set("$.modulos[0].aulas",aulas);
   http(novaDona,"PUT","/cursos/"+id,documento.jsonString(),200);
   var nova=loginHttp("estudantes",estudante.getEmail());String readback=new String(http(nova,"GET","/cursos/"+id,null,200).body());
   assertTrue((boolean)JsonPath.read(readback,"$.inscrita"));assertEquals(1,(int)JsonPath.read(readback,"$.concluidas"));assertEquals(aula,(int)JsonPath.read(readback,"$.modulos[0].aulas[1].id"));
   assertArrayEquals(Files.readAllBytes(materiais.resolve("a.pdf")),http(nova,"GET",url,null,200).body());
   http(nova,"DELETE","/cursos/"+id+"/inscricao","{}",200);
   http(nova,"GET",url,null,403);
   http(nova,"GET","/cursos/"+id,null,403);
   http(nova,"DELETE","/cursos/"+id+"/inscricao","{}",200);
   http(nova,"PUT","/cursos/"+id+"/inscricao","{}",200);
   String retomada=new String(http(nova,"GET","/cursos/"+id,null,200).body());
   assertEquals(1,(int)JsonPath.read(retomada,"$.concluidas"));

  }
 }

 @Test void httpRealMentoriaEncerradaEntregaSoGravacaoEAposCancelarNegaConteudo() throws Exception {
  mentora(estudante.getId()+75000,"gravacao-http-a2r2@example.test");
  var dona=loginHttp("mentoras","gravacao-http-a2r2@example.test");
  var aluna=loginHttp("estudantes",estudante.getEmail());
  int id=JsonPath.read(new String(http(dona,"POST","/mentorias","{\"titulo\":\"Gravação HTTP\",\"formato\":\"Online\",\"requisicaoId\":\""+java.util.UUID.randomUUID()+"\"}",201).body()),"$.id");
  context.getBean(org.springframework.jdbc.core.JdbcTemplate.class).update("update mentoria set capacidade=2,link_encontro='https://meet.google.com/abc-defg-hij',link_gravacao='https://example.test/gravacao' where id=?",id);
  String conteudo="/mentorias/"+id+"/conteudo",participacao="/mentorias/"+id+"/participacao";
  http(cliente(),"GET",conteudo,null,401);http(aluna,"GET",conteudo,null,403);
  http(aluna,"PUT",participacao,"{\"status\":\"ATIVA\"}",200);
  String aberta=new String(http(aluna,"GET",conteudo,null,200).body());assertEquals("https://meet.google.com/abc-defg-hij",JsonPath.read(aberta,"$.linkEncontro"));
  http(dona,"POST","/mentorias/"+id+"/encerrar","{}",200);
  String encerrada=new String(http(aluna,"GET",conteudo,null,200).body());
  assertEquals("ATIVA",JsonPath.read(encerrada,"$.participacao"));assertNull(JsonPath.read(encerrada,"$.linkEncontro"));assertEquals("https://example.test/gravacao",JsonPath.read(encerrada,"$.linkGravacao"));
  String resumo=new String(http(aluna,"GET","/mentorias/"+id+"/apresentacao",null,200).body());assertFalse(resumo.contains("linkGravacao"));assertFalse(resumo.contains("linkEncontro"));
  for(int n=0;n<2;n++) http(aluna,"PUT",participacao,"{\"status\":\"CANCELADA\"}",200);
  http(aluna,"GET",conteudo,null,403);http(aluna,"PUT",participacao,"{\"status\":\"ATIVA\"}",409);
 }

}
