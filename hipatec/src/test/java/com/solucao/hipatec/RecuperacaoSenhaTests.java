package com.solucao.hipatec;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import com.solucao.hipatec.config.RecuperacaoSenhaConfig;
import com.solucao.hipatec.controller.RecuperacaoSenhaController;
import com.solucao.hipatec.model.Estudante;
import com.solucao.hipatec.model.Mentora;
import com.solucao.hipatec.repository.*;
import com.solucao.hipatec.service.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.StoredProcedureQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest(classes = RecuperacaoSenhaTests.Config.class, properties = {
        "spring.config.location=optional:classpath:/application-recuperacao-test.properties",
        "spring.datasource.url=jdbc:h2:mem:recuperacao;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop", "spring.jpa.show-sql=false",
        "hipatec.firebase.enabled=false",
        "hipatec.posts.enabled=false",
        "hipatec.recuperacao-senha.url=http://localhost:8100/redefinir-senha",
        "hipatec.mail.from=teste@hipatec.local",
        "logging.level.org.hibernate.SQL=OFF"
})
class RecuperacaoSenhaTests {
    @TestConfiguration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @EntityScan("com.solucao.hipatec.model")
    // @EnableJpaRepositories("com.solucao.hipatec.repository")
    @Import({ RecuperacaoSenhaConfig.class, RecuperacaoSenhaService.class, EmailService.class,
            EstudanteService.class, MentoraService.class, PerfilService.class })
    static class Config {
        // Contabiliza na submissão, inclusive antes de a thread aparecer como ativa.
        static final java.util.concurrent.atomic.AtomicInteger tarefasPendentes = new java.util.concurrent.atomic.AtomicInteger();

        @Bean
        static org.springframework.beans.factory.config.BeanPostProcessor acompanharTarefas() {
            return new org.springframework.beans.factory.config.BeanPostProcessor() {
                @Override
                public Object postProcessBeforeInitialization(Object bean, String name) {
                    if (name.equals("recuperacaoSenhaExecutor") && bean instanceof ThreadPoolTaskExecutor executor) {
                        executor.setTaskDecorator(task -> {
                            tarefasPendentes.incrementAndGet();
                            return () -> {
                                try { task.run(); }
                                finally { tarefasPendentes.decrementAndGet(); }
                            };
                        });
                    }
                    return bean;
                }
            };
        }

        @Bean
        JavaMailSender mail() {
            return mock(JavaMailSender.class);
        }


        @Bean
        PostService posts() {
            return mock(PostService.class);
        }
    }

    @Autowired
    RecuperacaoSenhaService service;
    @Autowired
    RecuperacaoSenhaRepository tokens;
    @Autowired
    EstudanteRepository estudantes;
    @Autowired
    MentoraRepository mentoras;
    @Autowired
    EstudanteService estudanteService;
    @Autowired
    MentoraService mentoraService;
    @Autowired
    JavaMailSender mail;
    @Autowired
    BCryptPasswordEncoder encoder;
    @Autowired
    PlatformTransactionManager transactionManager;
    @Autowired
    ThreadPoolTaskExecutor recuperacaoSenhaExecutor;
    @org.springframework.test.context.bean.override.mockito.MockitoBean
    com.solucao.hipatec.config.Acesso acesso;
    @Autowired PerfilService perfilService;
    @Autowired PerfilRepository perfis;
    private MockMvc mvc;

    @BeforeEach
    void preparar() throws Exception {
        aguardarProcessamento();
        tokens.deleteAll();
        perfis.deleteAll();
        estudantes.deleteAll();
        mentoras.deleteAll();
        reset(mail);

        mvc = MockMvcBuilders.standaloneSetup(new RecuperacaoSenhaController(service)).build();

        var estudante = new Estudante();
        estudante.setNome("Estudante de teste");
        estudante.setEmail("estudante@example.test");
        estudante.setSenha("senha-legada");
        estudantes.save(estudante);

        var mentora = new Mentora();
        mentora.setNome("Mentora de teste");
        mentora.setEmail("mentora@example.test");
        mentora.setSenha("senha-legada");
        mentoras.save(mentora);
    }

    private void aguardarProcessamento() throws Exception {
        long prazo = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (Config.tarefasPendentes.get() != 0) {
            if (System.nanoTime() > prazo) {
                fail("Processamento assíncrono não terminou.");
            }

            Thread.sleep(20);
        }
    }

    private String solicitar(String email) throws Exception {
        service.solicitar(email);
        aguardarProcessamento();

        var mensagem = ArgumentCaptor.forClass(SimpleMailMessage.class);

        verify(mail, atLeastOnce()).send(mensagem.capture());

        return mensagem.getValue().getText().split("#token=")[1].split("\\s")[0];
    }

    private Estudante cadastroEstudante(String email, String usuario) {
        var conta = new Estudante();
        conta.setNome("Pessoa"); conta.setEmail(email); conta.setUsuario(usuario);
        conta.setSenha("TesteLocal123!"); conta.setDataNascimento(java.time.LocalDate.of(2000, 1, 1));
        return conta;
    }

    private Mentora cadastroMentora(String email, String usuario) {
        var conta = new Mentora();
        conta.setNome("Pessoa"); conta.setEmail(email); conta.setUsuario(usuario);
        conta.setSenha("TesteLocal123!"); conta.setDataNascimento(java.time.LocalDate.of(2000, 1, 1));
        return conta;
    }

    private void editarCredenciais(String email, String senha) {
        var conta = estudantes.findAll().get(0);
        if (perfis.buscarPorEstudante(conta.getId()) == null) {
            var perfil = new com.solucao.hipatec.model.Perfil();
            perfil.setId_estudante(conta.getId()); perfil.setUsuario("original"); perfis.save(perfil);
        }
        if (senha != null) {
            when(acesso.proprio("estudantes", conta.getId())).thenReturn(true);
            perfilService.alterarSenha("estudantes", conta.getId(), "TesteLocal123!", senha, senha);
        } else {
            perfilService.atualizarPerfil("estudantes", conta.getId(), "Pessoa", "titular", "", email, null, null, null, null);
        }
    }

    @Autowired AdministradorRepository administradores;

    @Test
    void caracterizaAdministradorForaDoNamespacePublico() {
        var admin = new com.solucao.hipatec.model.Administrador();
        admin.setEmail("admin-namespace@example.test"); admin.setSenha("synthetic-hash");
        admin = administradores.saveAndFlush(admin);
        try {
            var estudante = estudanteService.salvar(cadastroEstudante(admin.getEmail(), "admin-namespace"));
            assertEquals(admin.getEmail(), estudante.getEmail());
            assertEquals(1, administradores.findAll().stream().filter(a -> a.getEmail().equals("admin-namespace@example.test")).count());
        } finally { administradores.deleteById(admin.getId()); }
    }

    @Test
    void caracterizaNomeSemTrocaDeCredenciaisInvalidandoLink() throws Exception {
        String token = solicitar("estudante@example.test");
        var conta = estudantes.findAll().get(0);
        var versao = conta.getVersaoCredenciais(); var email = conta.getEmail(); var senha = conta.getSenha();
        conta.setNome("Apenas nome alterado"); conta = estudantes.saveAndFlush(conta);
        assertTrue(conta.getVersaoCredenciais() > versao);
        assertEquals(email,conta.getEmail()); assertEquals(senha,conta.getSenha());
        assertThrows(ResponseStatusException.class, () -> service.validarToken(token));
    }

    @Test
    void caracterizaLinkJaMortoQuandoCredencialMudaDuranteEnvio() throws Exception {
        var chegou = new CountDownLatch(1); var continuar = new CountDownLatch(1);
        doAnswer(invocation -> { chegou.countDown(); assertTrue(continuar.await(10,TimeUnit.SECONDS)); return null; })
                .when(mail).send(any(SimpleMailMessage.class));
        service.solicitar("estudante@example.test");
        try {
            assertTrue(chegou.await(10,TimeUnit.SECONDS));
            var conta=estudantes.findAll().get(0); conta.setSenha("alterada-durante-envio"); estudantes.saveAndFlush(conta);
        } finally { continuar.countDown(); }
        aguardarProcessamento();
        var mensagem=ArgumentCaptor.forClass(SimpleMailMessage.class); verify(mail).send(mensagem.capture());
        String token=mensagem.getValue().getText().split("#token=")[1].split("\\s")[0];
        assertEquals(1,tokens.count());
        assertThrows(ResponseStatusException.class, () -> service.validarToken(token));
        assertEquals("alterada-durante-envio",estudantes.findAll().get(0).getSenha());
    }

    @Test
    void bh003TrocaEmailRevogaValidacaoEResgate() throws Exception {
        String token = solicitar("estudante@example.test");
        editarCredenciais("novo@example.test", null);
        assertThrows(ResponseStatusException.class, () -> service.validarToken(token));
        assertThrows(ResponseStatusException.class, () -> service.redefinir(token, "Intrusa123!"));
        assertEquals("senha-legada", estudantes.findAll().get(0).getSenha());
    }

    @Test
    void bh003TrocaSenhaRevogaValidacaoEResgate() throws Exception {
        var titular = estudantes.findAll().get(0);
        titular.setSenha("{bcrypt}" + encoder.encode("TesteLocal123!")); estudantes.saveAndFlush(titular);
        String token = solicitar("estudante@example.test");
        editarCredenciais(null, "Escolhida123!");
        assertThrows(ResponseStatusException.class, () -> service.validarToken(token));
        assertThrows(ResponseStatusException.class, () -> service.redefinir(token, "Intrusa123!"));
        assertTrue(encoder.matches("Escolhida123!", estudantes.findAll().get(0).getSenha().substring(8)));
    }

    @Test
    void bh004CadastroCruzadoBloqueadoNosDoisSentidos() {
        assertThrows(ResponseStatusException.class, () -> mentoraService.salvar(cadastroMentora("ESTUDANTE@example.test", "outra")));
        assertThrows(ResponseStatusException.class, () -> estudanteService.salvar(cadastroEstudante("MENTORA@example.test", "outro")));
    }

    @Test
    void bh005UsuarioGlobalSemDiferencaDeCaixa() {
        estudanteService.salvar(cadastroEstudante("nova@example.test", "Pessoa"));
        assertThrows(ResponseStatusException.class, () -> mentoraService.salvar(cadastroMentora("outra@example.test", "pEsSoA")));
    }

    @Test
    void bh005EdicaoNaoPodeColidir() {
        estudanteService.salvar(cadastroEstudante("nova@example.test", "TITULAR"));
        assertThrows(ResponseStatusException.class, () -> editarCredenciais(null, null));
    }

    @Test
    void bh006AceiteSeguidoDeTimeoutMantemLinkSemReenvio() throws Exception {
        doThrow(new MailSendException("Resposta perdida", new java.net.SocketTimeoutException()))
            .when(mail).send(any(SimpleMailMessage.class));
        String token = solicitar("estudante@example.test");
        service.validarToken(token);
        service.solicitar("estudante@example.test");
        aguardarProcessamento();
        verify(mail, times(1)).send(any(SimpleMailMessage.class));
        service.redefinir(token, "NovaSenha123!");
        assertEquals(0, tokens.count());
    }

    @Test
    void bh004LoginBloqueiaEmailLegadoCruzado() {
        var conta = estudantes.findAll().get(0);
        conta.setSenha("{bcrypt}" + encoder.encode("TesteLocal123!")); estudantes.save(conta);
        var mentora = mentoras.findAll().get(0);
        mentora.setEmail("ESTUDANTE@example.test"); mentoras.save(mentora);
        assertThrows(ResponseStatusException.class, () -> estudanteService.login("estudante@example.test", "TesteLocal123!"));
    }

    @Test
    void bh005LoginBloqueiaUsuarioLegadoAmbiguoSemEscolha() {
        var a = new com.solucao.hipatec.model.Perfil();
        a.setUsuario("duplicada-a"); a.setId_estudante(estudantes.findAll().get(0).getId()); perfis.save(a);
        var b = new com.solucao.hipatec.model.Perfil();
        b.setUsuario("duplicada-b"); b.setId_mentora(mentoras.findAll().get(0).getId()); perfis.save(b);
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            em.createNativeQuery("update perfil set usuario = 'Duplicada', usuario_identidade = null").executeUpdate();
        });
        var error = assertThrows(ResponseStatusException.class, () -> estudanteService.login("duplicada", "TesteLocal123!"));
        assertEquals(401, error.getStatusCode().value());
        assertEquals(2, perfis.count());
    }

    @jakarta.persistence.PersistenceContext EntityManager em;

    @Test
    void bh004CadastrosConcorrentesMesmoEmailSoUmCommit() throws Exception {
        concorrentes(() -> estudanteService.salvar(cadastroEstudante("concorrente@example.test", "a")),
                     () -> mentoraService.salvar(cadastroMentora("CONCORRENTE@example.test", "b")));
        assertEquals(1, estudantes.findByEmailIgnoreCase("concorrente@example.test").size()
                + mentoras.findByEmailIgnoreCase("concorrente@example.test").size());
    }

    @Test
    void bh005CadastrosConcorrentesMesmoUsuarioSoUmCommit() throws Exception {
        concorrentes(() -> estudanteService.salvar(cadastroEstudante("a@example.test", "Mesma")),
                     () -> mentoraService.salvar(cadastroMentora("b@example.test", "mESMA")));
        assertEquals(1, perfis.buscarUsuarios("mesma").size());
    }

    private void concorrentes(Runnable primeira, Runnable segunda) throws Exception {
        var inicio = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            java.util.function.Function<Runnable, java.util.concurrent.Callable<Boolean>> executar = acao -> () -> {
                assertTrue(inicio.await(10, TimeUnit.SECONDS));
                try { acao.run(); return true; }
                catch (ResponseStatusException | org.springframework.dao.DataIntegrityViolationException esperado) { return false; }
            };
            var a = pool.submit(executar.apply(primeira)); var b = pool.submit(executar.apply(segunda));
            inicio.countDown();
            assertNotEquals(a.get(15, TimeUnit.SECONDS), b.get(15, TimeUnit.SECONDS));
        } finally { pool.shutdownNow(); }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    void indiceUnicoRejeitaPerfilDiretoSemPreChecagem(boolean email) {
        var a = new com.solucao.hipatec.model.Perfil();
        a.setUsuario("Direta"); a.setId_estudante(estudantes.findAll().get(0).getId());
        a.setEmailIdentidade("direta@example.test");
        perfis.saveAndFlush(a);
        var b = new com.solucao.hipatec.model.Perfil();
        b.setUsuario(email ? "outra" : "  dIRETA  ");
        b.setId_mentora(mentoras.findAll().get(0).getId());
        b.setEmailIdentidade(email ? "direta@example.test" : "outra@example.test");
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> perfis.saveAndFlush(b));
        assertEquals(1, perfis.buscarUsuarios("direta").size());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    void edicoesConcorrentesPassamPreChecagemEDisputamIndice(boolean email) throws Exception {
        var a = estudanteService.salvar(cadastroEstudante("edit-a@example.test", "edit-a"));
        var b = mentoraService.salvar(cadastroMentora("edit-b@example.test", "edit-b"));
        var barreira = new java.util.concurrent.CyclicBarrier(2);
        var preChecagens = new java.util.concurrent.atomic.AtomicInteger();
        // A consulta de mentora é a última das duas consultas reais de e-mail.
        var proxy = (org.springframework.aop.framework.Advised) (email ? mentoras : perfis);
        org.aopalliance.intercept.MethodInterceptor sincronizar = invocation -> {
            var resultado = invocation.proceed();
            if (!invocation.getMethod().getName().equals(email ? "findByEmailIgnoreCase" : "buscarUsuarios")
                    || !(email ? "disputa@example.test" : "disputa").equals(invocation.getArguments()[0])) return resultado;
            assertTrue(((java.util.List<?>) resultado).isEmpty());
            preChecagens.incrementAndGet();
            barreira.await(10, TimeUnit.SECONDS);
            return resultado;
        };
        proxy.addAdvice(0, sincronizar);
        var pool = Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Callable<Throwable> primeira = () -> editarDisputa("estudantes", a.getId(), email, "edit-a");
            java.util.concurrent.Callable<Throwable> segunda = () -> editarDisputa("mentoras", b.getId(), email, "edit-b");
            var f1 = pool.submit(primeira); var f2 = pool.submit(segunda);
            var r1 = f1.get(20, TimeUnit.SECONDS); var r2 = f2.get(20, TimeUnit.SECONDS);
            assertEquals(2, preChecagens.get(), "As duas leituras ocorreram antes de qualquer escrita");
            assertTrue((r1 == null) != (r2 == null), "Exatamente um commit");
            assertInstanceOf(org.springframework.dao.DataIntegrityViolationException.class, r1 == null ? r2 : r1);
        } finally {
            pool.shutdownNow();
            proxy.removeAdvice(sincronizar);
        }
        if (email) {
            assertEquals(1, perfis.findAll().stream().filter(p -> "disputa@example.test".equals(p.getEmailIdentidade())).count());
            var estudante = estudantes.findById(a.getId()).orElseThrow();
            var mentora = mentoras.findById(b.getId()).orElseThrow();
            assertEquals(1, java.util.stream.Stream.of(estudante.getEmail(), mentora.getEmail())
                    .filter("disputa@example.test"::equals).count());
            assertEquals(estudante.getEmail(), perfis.buscarPorEstudante(a.getId()).getEmailIdentidade());
            assertEquals(mentora.getEmail(), perfis.buscarPorMentora(b.getId()).getEmailIdentidade());
            assertEquals(1, java.util.stream.Stream.of(estudante.getEmail(), mentora.getEmail())
                    .filter(v -> "edit-a@example.test".equals(v) || "edit-b@example.test".equals(v)).count());
            assertEquals("edit-a", perfis.buscarPorEstudante(a.getId()).getUsuario());
            assertEquals("edit-b", perfis.buscarPorMentora(b.getId()).getUsuario());
        } else {
            assertEquals(1, perfis.buscarUsuarios("disputa").size());
            assertEquals(1, perfis.findAll().stream().filter(p -> "edit-a".equals(p.getUsuario()) || "edit-b".equals(p.getUsuario())).count());
        }
    }

    private Throwable editarDisputa(String role, Integer id, boolean email, String usuario) {
        try {
            perfilService.atualizarPerfil(role, id, "Pessoa", email ? usuario : "disputa", "", email ? "disputa@example.test" : null, null, null, null, null);
            return null;
        } catch (RuntimeException error) { return error; }
    }

    @Test
    void bh003ResgateNaoSobrescreveCredencialAlteradaDuranteTransacao() throws Exception {
        var titular = estudantes.findAll().get(0);
        titular.setSenha("{bcrypt}" + encoder.encode("TesteLocal123!")); estudantes.saveAndFlush(titular);
        String token = solicitar("estudante@example.test");
        var lida = new CountDownLatch(1); var continuar = new CountDownLatch(1);
        var pool = Executors.newSingleThreadExecutor();
        try {
            var resgate = pool.submit(() -> new TransactionTemplate(transactionManager).execute(status -> {
                // Simula a credencial já carregada pela transação do resgate antes do commit concorrente.
                estudantes.findAll(); lida.countDown();
                try { assertTrue(continuar.await(15, TimeUnit.SECONDS)); }
                catch (InterruptedException e) { throw new RuntimeException(e); }
                service.redefinir(token, "Intrusa123!"); return true;
            }));
            assertTrue(lida.await(10, TimeUnit.SECONDS));
            editarCredenciais(null, "Escolhida123!"); continuar.countDown();
            var erro = assertThrows(java.util.concurrent.ExecutionException.class, () -> resgate.get(15, TimeUnit.SECONDS));
            assertTrue(erro.getCause() instanceof org.springframework.dao.OptimisticLockingFailureException
                    || erro.getCause() instanceof ResponseStatusException, erro.toString());
        } finally { continuar.countDown(); pool.shutdownNow(); }
        assertTrue(encoder.matches("Escolhida123!", estudantes.findAll().get(0).getSenha().substring(8)));
        assertThrows(ResponseStatusException.class, () -> service.redefinir(token, "Intrusa123!"));
    }

    @Test
    void bh009ValidacaoNaoConsomeTokenEResgateConsome() throws Exception {
        String token = solicitar("estudante@example.test");
        service.validarToken(token); service.validarToken(token);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/auth/validar-redefinicao")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content("{\"token\":\"" + token + "\"}"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNoContent());
        assertEquals(1, tokens.count());
        service.redefinir(token, "NovaSenha123!");
        assertThrows(ResponseStatusException.class, () -> service.validarToken(token));
    }

    @Test
    void redefineEstudanteEImpedeReusoESenhaAntiga() throws Exception {
        String token = solicitar("ESTUDANTE@example.test");
        assertNotEquals(token, tokens.findAll().get(0).getTokenHash());
        assertEquals(64, tokens.findAll().get(0).getTokenHash().length());
        assertEquals("senha-legada", estudantes.findAll().get(0).getSenha());

        service.redefinir(token, "NovaSenha123!");

        var conta = estudantes.findAll().get(0);
        assertTrue(encoder.matches("NovaSenha123!", conta.getSenha().substring(8)));
        assertEquals(conta.getId(), estudanteService.login(conta.getEmail(), "NovaSenha123!"));
        assertThrows(ResponseStatusException.class, () -> estudanteService.login(conta.getEmail(), "senha-legada"));
        assertThrows(ResponseStatusException.class, () -> service.redefinir(token, "OutraSenha123!"));
        assertEquals(0, tokens.count());
    }

    @Test
    void redefineMentoraSemAlterarEstudante() throws Exception {
        String token = solicitar("mentora@example.test");

        service.redefinir(token, "NovaSenha123!");

        var conta = mentoras.findAll().get(0);
        assertEquals(conta.getId(), mentoraService.login(conta.getEmail(), "NovaSenha123!"));
        assertThrows(ResponseStatusException.class, () -> mentoraService.login(conta.getEmail(), "senha-legada"));
        assertEquals("senha-legada", estudantes.findAll().get(0).getSenha());
    }

    @Test
    void rejeitaLinkExpiradoOuAleatorioSemAlterarSenha() throws Exception {
        String token = solicitar("estudante@example.test");

        var recuperacao = tokens.findAll().get(0);

        recuperacao.setExpiraEm(Instant.now().minusSeconds(1));
        tokens.save(recuperacao);

        assertThrows(ResponseStatusException.class, () -> service.redefinir(token, "NovaSenha123!"));
        assertThrows(ResponseStatusException.class, () -> service.redefinir("z".repeat(43), "NovaSenha123!"));
        assertEquals("senha-legada", estudantes.findAll().get(0).getSenha());
    }

    @Test
    void limitaReenvioESubstituiLinkAnterior() throws Exception {
        String anterior = solicitar("estudante@example.test");

        service.solicitar("estudante@example.test");

        aguardarProcessamento();
        verify(mail, times(1)).send(any(SimpleMailMessage.class));

        var recuperacao = tokens.findAll().get(0);

        recuperacao.setCriadoEm(Instant.now().minusSeconds(61));
        tokens.save(recuperacao);

        String novo = solicitar("estudante@example.test");

        assertNotEquals(anterior, novo);
        assertThrows(ResponseStatusException.class, () -> service.redefinir(anterior, "NovaSenha123!"));

        service.redefinir(novo, "NovaSenha123!");
    }

    @Test
    void falhaNoEnvioPreservaLinkAnterior() throws Exception {
        String anterior = solicitar("estudante@example.test");

        var recuperacao = tokens.findAll().get(0);

        recuperacao.setCriadoEm(Instant.now().minusSeconds(61));
        tokens.save(recuperacao);

        doThrow(new org.springframework.mail.MailAuthenticationException("SMTP local recusou autenticação")).when(mail).send(any(SimpleMailMessage.class));

        service.solicitar("estudante@example.test");

        aguardarProcessamento();
        // O aviso de confirmação também falhará; a senha ainda deve ser alterada.
        service.redefinir(anterior, "NovaSenha123!");
        assertEquals(0, tokens.count());
    }

    @Test
    void respostasIguaisParaContaConhecidaEDesconhecida() throws Exception {
        for (String email : List.of("estudante@example.test", "desconhecida@example.test")) {
            var resposta = mvc.perform(post("/auth/recuperacao-senha").contentType("application/json")
                    .content("{\"email\":\"" + email + "\"}"))
                    .andExpect(status().isAccepted()).andReturn().getResponse();
            assertEquals("", resposta.getContentAsString());
        }
        aguardarProcessamento();
        verify(mail, times(1)).send(any(SimpleMailMessage.class));
    }

    @Test
    void naoEscolheContaQuandoEmailEstaDuplicado() throws Exception {
        var repository = mock(EstudanteRepository.class);
        var conta = estudantes.findAll().get(0);
        when(repository.findByEmailIgnoreCase("estudante@example.test")).thenReturn(List.of(conta, conta));
        var email = mock(EmailService.class);
        var local = new RecuperacaoSenhaService(repository, mentoras, tokens, email, encoder);
        local.solicitar("estudante@example.test");
        verifyNoInteractions(email);
        assertEquals(0, tokens.count());
    }

    @Test
    void naoEscolheContaQuandoEmailExisteNosDoisPerfis() throws Exception {
        var mentora = mentoras.findAll().get(0);
        mentora.setEmail("ESTUDANTE@example.test");
        mentoras.save(mentora);
        mvc.perform(post("/auth/recuperacao-senha").contentType("application/json")
                .content("{\"email\":\"estudante@example.test\"}"))
                .andExpect(status().isAccepted());
        aguardarProcessamento();
        verifyNoInteractions(mail);
        assertEquals(0, tokens.count());
        assertEquals("senha-legada", estudantes.findAll().get(0).getSenha());
        assertEquals("senha-legada", mentoras.findAll().get(0).getSenha());
    }

    @Test
    void validaEntradaELimitaTentativasHttp() throws Exception {
        mvc.perform(post("/auth/recuperacao-senha").contentType("application/json")
                .content("{\"email\":\"inválido\"}"))
                .andExpect(status().isBadRequest());
        for (int i = 0; i < 5; i++) {
            mvc.perform(post("/auth/recuperacao-senha").contentType("application/json")
                    .content("{\"email\":\"nao-existe@example.test\"}"))
                    .andExpect(status().isAccepted());
        }
        mvc.perform(post("/auth/recuperacao-senha").contentType("application/json")
                .content("{\"email\":\"nao-existe@example.test\"}"))
                .andExpect(status().isTooManyRequests());
        aguardarProcessamento();
    }

    @Test
    void redefineViaHttpSemDevolverSenhaOuToken() throws Exception {
        String token = solicitar("estudante@example.test");

        mvc.perform(post("/auth/redefinir-senha").contentType("application/json")
                .content("{\"token\":\"" + token + "\",\"senha\":\"curta\"}"))
                .andExpect(status().is(422));

        String corpo = "{\"token\":\"" + token + "\",\"senha\":\"NovaSenha123!\"}";

        var resposta = mvc.perform(post("/auth/redefinir-senha").contentType("application/json").content(corpo))
                .andExpect(status().isNoContent()).andReturn().getResponse();

        assertEquals("", resposta.getContentAsString());

        mvc.perform(post("/auth/redefinir-senha").contentType("application/json").content(corpo))
                .andExpect(status().isBadRequest());
    }

    @Test
    void naoConsomeTokenQuandoSenhaNaoAtendeLimites() throws Exception {
        String token = solicitar("estudante@example.test");

        for (String senha : List.of("curta", " ".repeat(8), "á".repeat(40))) {
            assertThrows(ResponseStatusException.class, () -> service.redefinir(token, senha));
        }

        assertEquals(1, tokens.count());
        service.redefinir(token, "NovaSenha123!");
    }

    @Test
    void somenteUmaTrocaConcorrentePodeUsarOMesmoLink() throws Exception {
        String token = solicitar("estudante@example.test");

        var inicio = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);

        try {
            var tarefa = (java.util.concurrent.Callable<Boolean>) () -> {
                inicio.await();
                try {
                    service.redefinir(token, "NovaSenha123!");
                    return true;
                } catch (ResponseStatusException error) {
                    return false;
                }
            };
            var primeira = executor.submit(tarefa);
            var segunda = executor.submit(tarefa);
            inicio.countDown();
            assertNotEquals(primeira.get(10, TimeUnit.SECONDS), segunda.get(10, TimeUnit.SECONDS));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void migraHashAposValidarCredencialNoProcedimentoLegado() {
        var em = mock(EntityManager.class);
        var query = mock(StoredProcedureQuery.class);

        when(em.createStoredProcedureQuery(any(String.class))).thenReturn(query);
        when(query.getSingleResult()).thenReturn(estudantes.findAll().get(0).getId(),
                mentoras.findAll().get(0).getId());

        var estudante = new EstudanteService(estudantes, encoder);
        var mentora = new MentoraService(mentoras, encoder);

        ReflectionTestUtils.setField(estudante, "outrasContas", mentoras);
        ReflectionTestUtils.setField(mentora, "outrasContas", estudantes);
        ReflectionTestUtils.setField(estudante, "entityManager", em);
        ReflectionTestUtils.setField(mentora, "entityManager", em);

        assertEquals(estudantes.findAll().get(0).getId(), estudante.login("estudante@example.test", "senha-legada"));
        assertEquals(mentoras.findAll().get(0).getId(), mentora.login("mentora@example.test", "senha-legada"));

        assertTrue(estudantes.findAll().get(0).getSenha().startsWith("{bcrypt}"));
        assertTrue(mentoras.findAll().get(0).getSenha().startsWith("{bcrypt}"));
        verify(em).createStoredProcedureQuery("login_estudante");
        verify(em).createStoredProcedureQuery("login_mentora");
    }

    @Test
    void respostasDeContasNaoExpoemSenha() throws Exception {
        var mapper = new tools.jackson.databind.ObjectMapper();

        assertFalse(mapper.writeValueAsString(estudantes.findAll().get(0)).contains("senha"));
        assertFalse(mapper.writeValueAsString(mentoras.findAll().get(0)).contains("senha"));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "HIPATEC_TEST_SMTP_PORT", matches = "[0-9]+")
    void enviaRecuperacaoParaCaixaSmtpLocal() {
        var smtp = new JavaMailSenderImpl();

        smtp.setHost("127.0.0.1");
        smtp.setPort(Integer.parseInt(System.getenv("HIPATEC_TEST_SMTP_PORT")));

        var email = new EmailService(smtp, org.springframework.web.client.RestClient.builder(), "smtp", "", "");
        var local = new RecuperacaoSenhaService(estudantes, mentoras, tokens, email, encoder);

        ReflectionTestUtils.setField(local, "resetUrl", "http://localhost:8100/redefinir-senha");
        ReflectionTestUtils.setField(local, "remetente", "teste@hipatec.local");

        new TransactionTemplate(transactionManager)
                .executeWithoutResult(status -> local.solicitar("estudante@example.test"));
        assertEquals(1, tokens.count());
    }
}
