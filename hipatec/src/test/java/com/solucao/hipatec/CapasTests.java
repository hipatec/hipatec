package com.solucao.hipatec;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.jdbc.core.JdbcTemplate;
import com.jayway.jsonpath.JsonPath;
import com.solucao.hipatec.controller.CapaController;
import com.solucao.hipatec.service.CapaService;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;

@Import({CapaController.class,CapaService.class})
@org.springframework.test.context.TestPropertySource(properties="spring.jpa.properties.hibernate.session_factory.statement_inspector=com.solucao.hipatec.CapasTests$SqlCapas")
class CapasTests extends JornadasTests {
  public static class SqlCapas implements org.hibernate.resource.jdbc.spi.StatementInspector {
    static final java.util.List<String> consultas=new java.util.concurrent.CopyOnWriteArrayList<>();
    @Override public String inspect(String sql) { consultas.add(sql); return sql; }
  }
  byte[] imagem(int largura,int altura,String formato) throws Exception {
    var b=new BufferedImage(largura,altura,BufferedImage.TYPE_INT_RGB);
    b.setRGB(0,0,0xffaabb);
    var out=new ByteArrayOutputStream(); ImageIO.write(b,formato,out); return out.toByteArray();
  }
  org.springframework.test.web.servlet.ResultActions enviar(String url,MockHttpSession sessao,int versao,String mime,byte[] bytes) throws Exception {
    var request=multipart(org.springframework.http.HttpMethod.PUT,url).file(new MockMultipartFile("arquivo","capa",mime,bytes)).param("versao",String.valueOf(versao)).with(csrf());
    if(sessao!=null) request.session(sessao);
    return mvc.perform(request);
  }
  @Test void capaRealAmbosTiposAutoriaLegadoTrocaRemocaoReloadEFalhaAtomica() throws Exception {
    String email="capas@example.test";
    var dona=mentora(estudante.getId()+61000,email);
    var outra=mentora(estudante.getId()+62000,"outra-capa@example.test");
    var aluna=entrar("estudantes",estudante.getEmail());
    for(String tipo:java.util.List.of("cursos","mentorias")) {
      int id=JsonPath.read(criar(dona,tipo,java.util.UUID.randomUUID().toString(),"Capa real"),"$.id");
      String base="/"+tipo+"/"+id,url=base+"/capa";
      mvc.perform(get(base+"/apresentacao").session(dona)).andExpect(jsonPath("$.capaRevisao").isEmpty());
      mvc.perform(get(url).session(dona)).andExpect(status().isNotFound());
      byte[] png=imagem(32,18,"png");
      mvc.perform(multipart(org.springframework.http.HttpMethod.PUT,url).file(new MockMultipartFile("arquivo","capa.png","image/png",png)).param("versao","0").session(dona)).andExpect(status().isForbidden());
      mvc.perform(multipart(org.springframework.http.HttpMethod.PUT,url).param("versao","0").session(dona).with(csrf())).andExpect(status().isBadRequest());
      enviar(url,null,0,"image/png",png).andExpect(status().isUnauthorized());
      enviar(url,outra,0,"image/png",png).andExpect(status().isForbidden());
      enviar(url,aluna,0,"image/png",png).andExpect(status().isForbidden());
      String resposta=enviar(url,dona,0,"image/png",png).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
      int versao=JsonPath.read(resposta,"$.versao"); String revisao=JsonPath.read(resposta,"$.capaRevisao");
      byte[] salva=mvc.perform(get(url).session(entrar("mentoras",email))).andExpect(status().isOk()).andExpect(content().contentType("image/png")).andExpect(header().string("X-Content-Type-Options","nosniff")).andReturn().getResponse().getContentAsByteArray();
      assertNotNull(ImageIO.read(new java.io.ByteArrayInputStream(salva)));
      if(tipo.equals("cursos")) mvc.perform(get(url).session(outra)).andExpect(status().isNotFound());
      for(var invalido:java.util.List.of(
          new MockMultipartFile("arquivo","x","image/jpeg",png),
          new MockMultipartFile("arquivo","x","image/png","<html>invalid</html>".getBytes()),
          new MockMultipartFile("arquivo","x","image/svg+xml","<svg/>".getBytes()),
          new MockMultipartFile("arquivo","x","image/png",new byte[2*1024*1024+1]),
          new MockMultipartFile("arquivo","x","image/png",imagem(4097,1,"png")),
          new MockMultipartFile("arquivo","x","image/png",imagem(2001,2000,"png")),
          new MockMultipartFile("arquivo","x","image/png",java.util.Arrays.copyOf(png,40)))) {
        enviar(url,dona,versao,invalido.getContentType(),invalido.getBytes()).andExpect(status().isBadRequest());
        assertArrayEquals(salva,mvc.perform(get(url).session(dona)).andReturn().getResponse().getContentAsByteArray());
      }
      enviar(url,dona,0,"image/png",png).andExpect(status().isConflict());
      var jdbc=context.getBean(JdbcTemplate.class);
      String tabela=tipo.equals("cursos")?"curso":"mentoria";
      // Falha real de persistência depois da validação da imagem: a transação deve restaurar a capa anterior.
      jdbc.execute("alter table "+tabela+" add constraint capa_falha_teste check(capa_revisao is null or capa_revisao='"+revisao+"')");
      try {
        final int versaoAtual=versao;
        assertThrows(jakarta.servlet.ServletException.class,()->enviar(url,dona,versaoAtual,"image/png",png));
        assertArrayEquals(salva,mvc.perform(get(url).session(dona)).andReturn().getResponse().getContentAsByteArray());
        mvc.perform(get(base+"/apresentacao").session(dona)).andExpect(jsonPath("$.versao").value(versao));
      } finally { jdbc.execute("alter table "+tabela+" drop constraint capa_falha_teste"); }
      mvc.perform(delete(url).session(outra).with(csrf()).param("versao",""+versao)).andExpect(status().isForbidden());
      // Public DTOs and cover delivery do not return protected lessons or meeting links.
      if(tipo.equals("cursos")) context.getBean(JdbcTemplate.class).update("update curso set publicado=true where id=?",id);
      String publico=mvc.perform(get(base+"/apresentacao").session(aluna)).andExpect(status().isOk()).andExpect(jsonPath("$.capaRevisao").value(revisao)).andReturn().getResponse().getContentAsString();
      assertFalse(publico.contains("\"capa\":")); assertFalse(publico.contains("linkEncontro")); assertFalse(publico.contains("\"texto\":"));
      mvc.perform(get(url).session(aluna)).andExpect(status().isOk());
      mvc.perform(get(url)).andExpect(status().isUnauthorized());
      String troca=enviar(url,dona,versao,"image/jpeg",imagem(20,10,"jpeg")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
      int novaVersao=JsonPath.read(troca,"$.versao");
      assertNotEquals(revisao,JsonPath.read(troca,"$.capaRevisao"));
      mvc.perform(delete(url).session(dona).with(csrf()).param("versao",""+versao)).andExpect(status().isConflict());
      mvc.perform(delete(url).session(dona).with(csrf()).param("versao",""+novaVersao)).andExpect(status().isOk()).andExpect(jsonPath("$.capaRevisao").isEmpty());
      mvc.perform(get(url).session(entrar("mentoras",email))).andExpect(status().isNotFound());
      mvc.perform(get(base+"/apresentacao").session(dona)).andExpect(jsonPath("$.capaRevisao").isEmpty());
    }
  }
  @Test void catalogoEMinhasProjetamSemBytesEPreservamAutoriaMatriculaEContagens() throws Exception {
    var dona=mentora(estudante.getId()+64000,"projecao@example.test");
    var aluna=entrar("estudantes",estudante.getEmail());
    int id=JsonPath.read(criar(dona,"cursos",java.util.UUID.randomUUID().toString(),"Projetado"),"$.id");
    enviar("/cursos/"+id+"/capa",dona,0,"image/png",imagem(32,18,"png")).andExpect(status().isOk());
    SqlCapas.consultas.clear();
    mvc.perform(get("/cursos").session(dona)).andExpect(jsonPath("$[?(@.id == "+id+")].dona").value(org.hamcrest.Matchers.contains(true))).andExpect(jsonPath("$[?(@.id == "+id+")].capaRevisao").isNotEmpty());
    assertFalse(SqlCapas.consultas.stream().anyMatch(s->s.matches("(?s).*\\.capa\\b.*")),SqlCapas.consultas.toString());
    mvc.perform(get("/cursos").session(aluna)).andExpect(jsonPath("$[?(@.id == "+id+")]").isEmpty());
    String curso=mvc.perform(put("/cursos/"+id).session(dona).with(csrf()).contentType("application/json")
      .content("{\"titulo\":\"Projetado\",\"versao\":1,\"publicado\":true,\"modulos\":[{\"titulo\":\"M\",\"aulas\":[{\"titulo\":\"A\",\"tipo\":\"TEXTO\",\"texto\":\"Privado\"}]}]}"))
      .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    int aula=JsonPath.read(curso,"$.modulos[0].aulas[0].id");
    mvc.perform(put("/cursos/"+id+"/inscricao").session(aluna).with(csrf())).andExpect(status().isOk());
    mvc.perform(put("/cursos/"+id+"/aulas/"+aula+"/conclusao").session(aluna).with(csrf()).contentType("application/json").content("{\"versao\":2}")).andExpect(status().isOk());
    for(String rota:java.util.List.of("/cursos","/cursos/minhas")) {
      SqlCapas.consultas.clear();
      mvc.perform(get(rota).session(aluna)).andExpect(status().isOk()).andExpect(jsonPath("$[?(@.id == "+id+")].inscrita").value(org.hamcrest.Matchers.contains(true)))
        .andExpect(jsonPath("$[?(@.id == "+id+")].dona").value(org.hamcrest.Matchers.contains(false))).andExpect(jsonPath("$[?(@.id == "+id+")].totalAulas").value(org.hamcrest.Matchers.contains(1))).andExpect(jsonPath("$[?(@.id == "+id+")].concluidas").value(org.hamcrest.Matchers.contains(1)))
        .andExpect(jsonPath("$[?(@.id == "+id+")].modulos[0].aulas[0].texto").doesNotExist());
      assertFalse(SqlCapas.consultas.stream().anyMatch(s->s.matches("(?s).*\\.capa\\b.*")),SqlCapas.consultas.toString());
    }
  }
  @Test void pngComMetadadosComprimidosEPayloadEhReencodado() throws Exception {
    var dona=mentora(estudante.getId()+65000,"metadata@example.test");
    int id=JsonPath.read(criar(dona,"cursos",java.util.UUID.randomUUID().toString(),"Metadata"),"$.id");
    var writer=ImageIO.getImageWritersByFormatName("png").next();
    var imagem=new BufferedImage(32,18,BufferedImage.TYPE_INT_RGB);
    var metadata=writer.getDefaultImageMetadata(new javax.imageio.ImageTypeSpecifier(imagem),null);
    var root=new javax.imageio.metadata.IIOMetadataNode("javax_imageio_png_1.0");
    var textos=new javax.imageio.metadata.IIOMetadataNode("zTXt");
    var texto=new javax.imageio.metadata.IIOMetadataNode("zTXtEntry");
    texto.setAttribute("keyword","Comment"); texto.setAttribute("compressionMethod","deflate"); texto.setAttribute("text","METADATA_PRIVADO".repeat(50000));
    textos.appendChild(texto);root.appendChild(textos);metadata.mergeTree("javax_imageio_png_1.0",root);
    var bytes=new ByteArrayOutputStream();
    try(var out=ImageIO.createImageOutputStream(bytes)) { writer.setOutput(out);writer.write(null,new javax.imageio.IIOImage(imagem,null,metadata),null); }
    finally { writer.dispose(); }
    bytes.write("<html>PAYLOAD_ANEXADO</html>".getBytes(java.nio.charset.StandardCharsets.UTF_8));
    enviar("/cursos/"+id+"/capa",dona,0,"image/png",bytes.toByteArray()).andExpect(status().isOk());
    byte[] salva=mvc.perform(get("/cursos/"+id+"/capa").session(dona)).andReturn().getResponse().getContentAsByteArray();
    assertTrue(salva.length<1024);assertNotNull(ImageIO.read(new java.io.ByteArrayInputStream(salva)));
    String conteudo=new String(salva,java.nio.charset.StandardCharsets.ISO_8859_1);
    assertFalse(conteudo.contains("zTXt"));assertFalse(conteudo.contains("METADATA_PRIVADO"));assertFalse(conteudo.contains("PAYLOAD_ANEXADO"));
  }
  String edicao(String tipo,int versao) {
    return "{\"titulo\":\"Título editado\",\"versao\":"+versao+(tipo.equals("cursos")?",\"publicado\":false,\"modulos\":[]}":",\"formato\":\"Online\",\"capacidade\":0}");
  }
  @Test void editarPreservaCapaETrocaConcorrenteComEdicaoExigeVersaoAtual() throws Exception {
    var dona=mentora(estudante.getId()+66000,"editar-capa@example.test");
    for(String tipo:java.util.List.of("cursos","mentorias")) {
      int id=JsonPath.read(criar(dona,tipo,java.util.UUID.randomUUID().toString(),"Editar"),"$.id");
      String base="/"+tipo+"/"+id;
      byte[] png=imagem(32,18,"png");
      enviar(base+"/capa",dona,0,"image/png",png).andExpect(status().isOk());
      byte[] antiga=mvc.perform(get(base+"/capa").session(dona)).andReturn().getResponse().getContentAsByteArray();
      mvc.perform(put(base).session(dona).with(csrf()).contentType("application/json").content(edicao(tipo,1))).andExpect(status().isOk());
      assertArrayEquals(antiga,mvc.perform(get(base+"/capa").session(dona)).andReturn().getResponse().getContentAsByteArray());
      var pool=java.util.concurrent.Executors.newFixedThreadPool(2);var inicio=new java.util.concurrent.CountDownLatch(1);
      try {
        var a=pool.submit(()->{inicio.await();return enviar(base+"/capa",dona,2,"image/png",png).andReturn().getResponse().getStatus();});
        var b=pool.submit(()->{inicio.await();return mvc.perform(put(base).session(dona).with(csrf()).contentType("application/json").content(edicao(tipo,2).replace("Título editado","Outra edição"))).andReturn().getResponse().getStatus();});
        inicio.countDown();assertEquals(java.util.Set.of(200,409),java.util.Set.of(a.get(10,java.util.concurrent.TimeUnit.SECONDS),b.get(10,java.util.concurrent.TimeUnit.SECONDS)));
      } finally { pool.shutdownNow(); }
      assertNotNull(ImageIO.read(new java.io.ByteArrayInputStream(mvc.perform(get(base+"/capa").session(dona)).andReturn().getResponse().getContentAsByteArray())));
    }
  }
  @Test void duasTrocasConcorrentesNaoSobrescrevemSilenciosamente() throws Exception {
    var dona=mentora(estudante.getId()+63000,"concorrencia-capa@example.test");
    for(String tipo:java.util.List.of("cursos","mentorias")) {
      int id=JsonPath.read(criar(dona,tipo,java.util.UUID.randomUUID().toString(),"Concorrência"),"$.id");
      var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
      var inicio=new java.util.concurrent.CountDownLatch(1);
      byte[] png=imagem(32,18,"png");
      java.util.concurrent.Callable<Integer> enviar=()-> { inicio.await(); return enviar("/"+tipo+"/"+id+"/capa",dona,0,"image/png",png).andReturn().getResponse().getStatus(); };
      try {
        var a=pool.submit(enviar); var b=pool.submit(enviar); inicio.countDown();
        assertEquals(java.util.Set.of(200,409),java.util.Set.of(a.get(10,java.util.concurrent.TimeUnit.SECONDS),b.get(10,java.util.concurrent.TimeUnit.SECONDS)));
      } finally { pool.shutdownNow(); }
    }
  }
}
