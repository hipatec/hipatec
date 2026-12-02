package com.solucao.hipatec;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.solucao.hipatec.config.*;
import com.solucao.hipatec.controller.VagaController;
import com.solucao.hipatec.service.VagaService;
import com.solucao.hipatec.model.*;
import com.solucao.hipatec.repository.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import java.util.List;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK, classes = VagaLocalidadeTests.Config.class, properties = {
    "spring.config.location=optional:classpath:/vagas-isolated-test.properties",
    "spring.datasource.url=jdbc:h2:mem:vagas_localidades_isolado;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver", "spring.datasource.username=sa",
    "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.jpa.open-in-view=false", "spring.data.redis.repositories.enabled=false"
})
class VagaLocalidadeTests {
    @Configuration(proxyBeanMethods = false) @EnableAutoConfiguration
    @EntityScan("com.solucao.hipatec.model")
    @EnableJpaRepositories("com.solucao.hipatec.repository")
    @Import({SecurityConfig.class, VagaController.class, VagaService.class})
    static class Config {}
    @Autowired WebApplicationContext context;
    @Autowired VagaRepository vagas;
    @Autowired MentoraRepository mentoras;
    @Autowired EstudanteRepository estudantes;
    @Autowired AdministradorRepository admins;
    MockMvc mvc;
    MockHttpSession dona, outra, estudante, admin;
    @BeforeEach void preparar() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        vagas.deleteAll();
        dona = mentora(); outra = mentora();
        var e = new Estudante(); e.setEmail(java.util.UUID.randomUUID()+"@test.local"); e.setSenha("hash"); e=estudantes.save(e);
        estudante = sessao(e.getId(), "estudantes", "ESTUDANTE");
        var a = new Administrador(); a.setEmail(java.util.UUID.randomUUID()+"@test.local"); a.setSenha("hash"); a=admins.save(a);
        admin = sessao(a.getId(), "administradores", "ADMIN");
    }
    MockHttpSession mentora() {
        var m = new Mentora(); m.setEmail(java.util.UUID.randomUUID()+"@test.local"); m.setSenha("hash"); m.setAprovada(true); m=mentoras.save(m);
        return sessao(m.getId(), "mentoras", "MENTORA");
    }
    MockHttpSession sessao(Integer id, String role, String authority) {
        var s = new MockHttpSession();
        s.setAttribute("SPRING_SECURITY_CONTEXT", new SecurityContextImpl(new UsernamePasswordAuthenticationToken(
            ("mentoras".equals(role) ? context.getBean(com.solucao.hipatec.config.Acesso.class).emitirMentora(id, "hash") : new UsuarioSessao(id, role, "hash")), null, List.of(new SimpleGrantedAuthority("ROLE_"+authority)))));
        return s;
    }
    String body(String pais, String estado, String cidade) {
        return """
            {"empresa":"Organização TEST","titulo":"Pesquisa","descricao":"Descrição",
             "pais":"%s","estado":"%s","cidade":"%s","autorId":999999,"autorRole":"administradores"}
            """.formatted(pais, estado, cidade);
    }
    long criar(MockHttpSession s, String body) throws Exception {
        var res=mvc.perform(post("/vagas").session(s).with(csrf()).contentType("application/json").content(body))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return ((Number) com.jayway.jsonpath.JsonPath.read(res, "$.id")).longValue();
    }
    @Test void persisteReleEditaNomesInternacionaisEManuais() throws Exception {
        for (String[] local : new String[][]{{"Brasil","São Paulo","São José dos Campos"},{"Portugal","Lisboa","Lisboa"},{"Canada","Québec","Montréal"},{"Vatican","", "Vaticano"},{"País manual","Região d’Água","Cidade não listada"}}) {
            long id=criar(dona, body(local[0],local[1],local[2]));
            assertEquals(local[2], vagas.findById(id).orElseThrow().getCidade());
            mvc.perform(get("/vagas/"+id).session(dona)).andExpect(status().isOk())
                .andExpect(jsonPath("$.pais").value(local[0])).andExpect(jsonPath("$.estado").value(local[1]))
                .andExpect(jsonPath("$.cidade").value(local[2])).andExpect(jsonPath("$.editavel").value(true));
            mvc.perform(put("/vagas/"+id).session(dona).with(csrf()).contentType("application/json").content(body(local[0], "", "Nome antigo")))
                .andExpect(status().isOk());
            assertEquals("Nome antigo", vagas.findById(id).orElseThrow().getCidade());
        }
        mvc.perform(get("/vagas").session(estudante)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(5));
    }
    @Test void validaLimitesEControlesSemExigirCatalogo() throws Exception {
        for (String field : List.of("pais", "estado", "cidade")) {
            for (String invalid : List.of("a".repeat(101), "A" + (char)92 + "u0000B", "A" + (char)92 + "u202eB")) {
                String json=body(field.equals("pais") ? invalid : "Brasil",
                    field.equals("estado") ? invalid : "SP", field.equals("cidade") ? invalid : "Cidade");
                mvc.perform(post("/vagas").session(dona).with(csrf()).contentType("application/json").content(json)).andExpect(status().isBadRequest());
            }
        }
        criar(dona, body("p".repeat(100), "é".repeat(100), "c".repeat(100)));
        assertEquals(1, vagas.count());
    }
    @Test void sessaoCsrfAutoriaEPapeis() throws Exception {
        String dados=body("Portugal","Lisboa","Lisboa");
        mvc.perform(get("/vagas")).andExpect(status().isUnauthorized());
        mvc.perform(post("/vagas").with(csrf()).contentType("application/json").content(dados)).andExpect(status().isUnauthorized());
        mvc.perform(post("/vagas").session(dona).contentType("application/json").content(dados)).andExpect(status().isForbidden());
        mvc.perform(post("/vagas").session(estudante).with(csrf()).contentType("application/json").content(dados)).andExpect(status().isForbidden());
        long id=criar(dona,dados);
        assertNotEquals(999999, vagas.findById(id).orElseThrow().getAutorId());
        for (var s : List.of(outra, estudante, admin)) {
            mvc.perform(put("/vagas/"+id).session(s).with(csrf()).contentType("application/json").content(dados)).andExpect(status().isForbidden());
            mvc.perform(get("/vagas/"+id).session(s)).andExpect(jsonPath("$.editavel").value(false));
        }
        long adminId=criar(admin,dados);
        mvc.perform(put("/vagas/"+adminId).session(admin).with(csrf()).contentType("application/json").content(body("Canada","Québec","Montréal"))).andExpect(status().isOk());
        mvc.perform(delete("/vagas/"+id).session(dona).with(csrf())).andExpect(status().isNotFound());
    }
    @Test void legadoSemDonoPermaneceLegivelSemApropriacao() throws Exception {
        long id=criar(dona,body("Nome antigo de país","Região antiga","Cidade histórica"));
        var v=vagas.findById(id).orElseThrow(); v.setAutorId(null); v.setAutorRole(null); vagas.saveAndFlush(v);
        mvc.perform(get("/vagas/"+id).session(dona)).andExpect(jsonPath("$.cidade").value("Cidade histórica")).andExpect(jsonPath("$.editavel").value(false));
        mvc.perform(put("/vagas/"+id).session(admin).with(csrf()).contentType("application/json").content(body("Brasil","","Nova"))).andExpect(status().isForbidden());
        assertNull(vagas.findById(id).orElseThrow().getAutorId());
    }
}
