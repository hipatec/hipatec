package com.solucao.hipatec;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

import com.solucao.hipatec.service.EmailService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class EmailServiceTests {
    private final JavaMailSender smtp = mock(JavaMailSender.class);
    private final String appId = "cc0a54d1-66a8-4d9d-a18a-6874c88aa231";

    private SimpleMailMessage mensagem() {
        var message = new SimpleMailMessage();
        message.setFrom("teste@hipatec.example");
        message.setTo("estudante@example.test");
        message.setSubject("Hipatec — recuperação de senha");
        message.setText("Abra <este> link:\nhttps://hipatec.example/redefinir-senha#token=teste");
        return message;
    }

    @Test
    void smtpLocalNaoPrecisaDeCredenciaisOneSignal() {
        var service = new EmailService(smtp, RestClient.builder(), "smtp", "", "");
        var message = mensagem();
        service.send(message);
        verify(smtp).send(message);
    }

    @Test
    void enviaPelaApiERejeitaFalhasSemExporDadosOuUsarSmtp() {
        var builder = RestClient.builder();
        var service = new EmailService(smtp, builder, "onesignal", appId, "chave-ficticia");
        var server = MockRestServiceServer.bindTo(builder).build();
        ReflectionTestUtils.setField(service, "client", builder.build());

        server.expect(requestTo("https://api.onesignal.com/notifications?c=email"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Key chave-ficticia"))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(content().json("""
                        {
                          "app_id": "cc0a54d1-66a8-4d9d-a18a-6874c88aa231",
                          "email_to": ["estudante@example.test"],
                          "email_from_address": "teste@hipatec.example",
                          "email_subject": "Hipatec — recuperação de senha",
                          "email_body": "<p>Abra &lt;este&gt; link:<br><a href=\\\"https://hipatec.example/redefinir-senha#token=teste\\\">Redefinir senha</a></p>",
                          "include_unsubscribed": true,
                          "disable_email_click_tracking": true
                        }
                        """))
                .andRespond(withSuccess("{\"id\":\"aceito\"}", MediaType.APPLICATION_JSON));
        service.send(mensagem(), "https://hipatec.example/redefinir-senha#token=teste");
        server.verify();

        for (String body : new String[]{"{\"id\":\"\",\"errors\":[\"dado privado\"]}", "{}", "invalid-json"}) {
            server.reset();
            server.expect(requestTo("https://api.onesignal.com/notifications?c=email"))
                    .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
            var error = assertThrowsExactly(EmailService.EntregaIncerta.class, () -> service.send(mensagem()));
            assertFalse(error.getMessage().contains("dado privado"));
            assertNull(error.getCause());
            server.verify();
        }
        for (HttpStatus status : new HttpStatus[]{HttpStatus.UNAUTHORIZED, HttpStatus.TOO_MANY_REQUESTS,
                HttpStatus.INTERNAL_SERVER_ERROR}) {
            server.reset();
            server.expect(requestTo("https://api.onesignal.com/notifications?c=email"))
                    .andRespond(withStatus(status).body("dado privado"));
            Class<? extends MailSendException> expected = status.is4xxClientError() ? MailSendException.class : EmailService.EntregaIncerta.class;
        var error = assertThrowsExactly(expected, () -> service.send(mensagem()));
            assertFalse(error.getMessage().contains("dado privado"));
            assertNull(error.getCause());
            server.verify();
        }
        verifyNoInteractions(smtp);
    }

    @Test
    void enviaPelaApiDoMailgunComoFormularioERejeitaRespostaSemId() {
        var builder = RestClient.builder();
        var service = new EmailService(smtp, builder, "mailgun", "", "",
                "hipatec.app", "key-ficticia", "https://api.mailgun.net/v3");
        var server = MockRestServiceServer.bindTo(builder).build();
        ReflectionTestUtils.setField(service, "client", builder.build());

        server.expect(requestTo("https://api.mailgun.net/v3/hipatec.app/messages"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_FORM_URLENCODED))
                .andExpect(content().string(org.hamcrest.Matchers.allOf(
                        org.hamcrest.Matchers.containsString("from=teste%40hipatec.example"),
                        org.hamcrest.Matchers.containsString("to=estudante%40example.test"),
                        org.hamcrest.Matchers.containsString("subject=Hipatec"))))
                .andRespond(withSuccess("{\"id\":\"queued\",\"message\":\"Queued\"}", MediaType.APPLICATION_JSON));
        service.send(mensagem());
        server.verify();
        verifyNoInteractions(smtp);

        String html = ReflectionTestUtils.invokeMethod(service, "renderMailgunHtml",
                mensagem(), "https://hipatec.example/redefinir-senha#token=teste");
        assertTrue(html.contains("logo_hipatec_roxo.png"));
        assertTrue(html.contains("Redefinir minha senha"));
        assertTrue(html.contains("© 2025–2026 Hipatec. Todos os direitos reservados."));
        assertFalse(html.contains("Projeto iniciado em 2025"));
        assertFalse(html.contains("—"));

        server.reset();
        server.expect(requestTo("https://api.mailgun.net/v3/hipatec.app/messages"))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        assertThrowsExactly(EmailService.EntregaIncerta.class, () -> service.send(mensagem()));
        server.verify();
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"onesignal", "mailgun", "brevo"})
    void classificacaoHttpExataParaTodosOsProvedores(String provider) {
        var builder = RestClient.builder();
        var service = new EmailService(smtp, builder, provider, appId, "synthetic-key",
                "example.test", "synthetic-key", "https://mail.invalid", "synthetic-key", "https://brevo.invalid");
        var server = MockRestServiceServer.bindTo(builder).build();
        ReflectionTestUtils.setField(service, "client", builder.build());
        for (int code : new int[]{400, 401, 403, 404, 408, 422, 429, 500, 502, 503, 504}) {
            server.reset();
            server.expect(anything()).andRespond(withStatus(HttpStatus.valueOf(code)).body("synthetic-private"));
            Class<? extends MailSendException> expected = code < 500 && code != 408 ? MailSendException.class : EmailService.EntregaIncerta.class;
        var error = assertThrowsExactly(expected,
                    () -> service.send(mensagem()));
            assertNull(error.getCause());
            assertFalse(error.toString().contains("synthetic-private"));
            server.verify();
        }
        server.reset();
        server.expect(anything()).andRespond(withException(new java.net.SocketTimeoutException("synthetic-private")));
        var timeout = assertThrowsExactly(EmailService.EntregaIncerta.class, () -> service.send(mensagem()));
        assertNull(timeout.getCause());
        assertFalse(timeout.toString().contains("synthetic-private"));
        server.verify();
        server.reset();
        server.expect(anything()).andRespond(withStatus(provider.equals("brevo") ? HttpStatus.CREATED : HttpStatus.OK)
                .contentType(MediaType.APPLICATION_JSON).body("{}"));
        assertThrowsExactly(EmailService.EntregaIncerta.class, () -> service.send(mensagem()));
        server.verify();
        verifyNoInteractions(smtp);
    }

    // Caracterização conservadora: exceção genérica não comprova a fase nem ausência de aceite parcial.
    @Test
    void smtpClassificaRecusaDnsEDestinatarioSemDescartarEntregaPossivel() throws Exception {
        var service = new EmailService(smtp, RestClient.builder(), "smtp", "", "");
        for (Exception cause : new Exception[]{new java.net.ConnectException("synthetic-private"),
                new java.net.UnknownHostException("synthetic-private"),
                new jakarta.mail.SendFailedException("synthetic-private", null, null, null,
                    new jakarta.mail.Address[]{new jakarta.mail.internet.InternetAddress("recusado@example.test")}),
                new jakarta.mail.SendFailedException("synthetic-private", null,
                    new jakarta.mail.Address[]{new jakarta.mail.internet.InternetAddress("aceito@example.test")}, null,
                    new jakarta.mail.Address[]{new jakarta.mail.internet.InternetAddress("recusado@example.test")})}) {
            reset(smtp);
            doThrow(new MailSendException("synthetic-private", cause)).when(smtp).send(any(SimpleMailMessage.class));
            var error = assertThrowsExactly(EmailService.EntregaIncerta.class, () -> service.send(mensagem()));
            assertNull(error.getCause()); assertFalse(error.toString().contains("synthetic-private"));
            verify(smtp,times(1)).send(any(SimpleMailMessage.class));
        }
        for (var rejection : new org.springframework.mail.MailException[]{
                new org.springframework.mail.MailAuthenticationException("synthetic-private"),
                new org.springframework.mail.MailParseException("synthetic-private")}) {
            reset(smtp); doThrow(rejection).when(smtp).send(any(SimpleMailMessage.class));
            assertThrowsExactly(MailSendException.class, () -> service.send(mensagem()));
        }
    }

    @Test
    void exigeConfiguracaoExplicitaAntesDeEnviar() {
        assertThrows(IllegalArgumentException.class,
                () -> new EmailService(smtp, RestClient.builder(), "invalido", "", ""));
        assertThrows(IllegalArgumentException.class,
                () -> new EmailService(smtp, RestClient.builder(), "onesignal", "", ""));
        assertThrows(IllegalArgumentException.class,
                () -> new EmailService(smtp, RestClient.builder(), "onesignal", appId, ""));
        verifyNoInteractions(smtp);
    }
    @Test
    void rendererCompartilhadoMantemCartaoBrancoConteudoEEscaping() {
        var service = new EmailService(smtp, RestClient.builder(), "smtp", "", "");
        var message = mensagem();
        String link = "https://hipatec.invalid/redefinir#token=sintetico&x=\"<tag>";
        message.setText("Olá <script> & \"pessoa\".\n\n" + link + "\n\nIgnore se não solicitou.");
        String html = ReflectionTestUtils.invokeMethod(service, "renderHtml", message, link);
        String escapedLink = org.springframework.web.util.HtmlUtils.htmlEscape(link, "UTF-8");
        assertAll(
            () -> assertTrue(html.matches("(?s).*<table[^>]*bgcolor=\"#ffffff\"[^>]*style=\"[^\"]*background-color:#ffffff[^>]*>.*"), "tabela branca"),
            () -> assertTrue(html.matches("(?s).*<td[^>]*class=\"pad\"[^>]*bgcolor=\"#ffffff\"[^>]*style=\"[^\"]*background-color:#ffffff[^>]*>.*"), "célula branca"),
            () -> assertTrue(html.matches("(?s).*<p[^>]*style=\"[^\"]*background-color:#ffffff[^>]*><img.*"), "bloco do logo branco"),
            () -> assertTrue(html.matches("(?s).*<img[^>]*style=\"[^\"]*background-color:#ffffff[^>]*>.*"), "logo branco"));
        assertEstruturaCartao(html);
        assertTrue(html.matches("(?s).*<td bgcolor=\"#472b7a\" style=\"[^\"]*background-color:#472b7a;[^\"]*\"><a href=\"[^\"]*\" style=\"[^\"]*color:#ffffff;[^\"]*\">Redefinir minha senha</a></td>.*"), "CTA: célula roxa inline e texto branco no link");
        assertTrue(html.contains("Olá &lt;script&gt; &amp; &quot;pessoa&quot;."));
        assertFalse(html.contains("<script>"));
        assertTrue(html.contains("href=\"" + escapedLink + "\""));
        assertTrue(html.contains(">" + escapedLink + "</a>"));
        assertTrue(html.contains("Recupere o acesso à sua conta"));
        assertTrue(html.contains("Recebemos uma solicitação para redefinir sua senha na Hipatec."));
        assertTrue(html.contains("Ignore se não solicitou."));
        assertTrue(html.contains("Redefinir minha senha"));
        assertTrue(html.contains("https://hipatec.app/assets/logo_hipatec_roxo.png"));
        assertTrue(html.contains("Equipe Hipatec<br>© 2025–2026 Hipatec. Todos os direitos reservados."));
        assertEquals(html, ReflectionTestUtils.invokeMethod(service, "renderMailgunHtml", message, link));
        verifyNoInteractions(smtp);
    }

    private void assertEstruturaCartao(String html) {
        assertFalse(html.matches("(?s).*<(?:p|img)\\b[^>]*\\bbgcolor=.*"), "bgcolor só em tags válidas");
        assertTrue(html.matches("(?s).*<td class=\"pad\" bgcolor=\"#ffffff\" style=\"[^\"]*background-color:#ffffff;color:#3f3b46;[^\"]*\">.*"));
        assertTrue(html.matches("(?s).*<h1 style=\"[^\"]*color:#472b7a;[^\"]*\">[^<]+</h1><p style=\"[^\"]*color:#3f3b46\">[^<]+</p>.*"));
        assertTrue(html.matches("(?s).*<p style=\"[^\"]*color:#3f3b46;\">Olá .*?</p>.*"));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.NullAndEmptySource
    void rendererSenhaAlteradaSemLink(String link) {
        var service = new EmailService(smtp, RestClient.builder(), "smtp", "", "");
        var message = mensagem(); message.setText("Olá <pessoa> & equipe.");
        String html = ReflectionTestUtils.invokeMethod(service, "renderHtml", message, link);
        assertEstruturaCartao(html);
        assertTrue(html.contains("Sua senha foi alterada</h1>"));
        assertTrue(html.contains("Sua senha da Hipatec foi alterada com sucesso.</p>"));
        assertTrue(html.contains("Olá &lt;pessoa&gt; &amp; equipe.</p>"));
        assertTrue(html.contains("Se você não fez essa alteração, entre em contato com a equipe da Hipatec.</p>"));
        assertFalse(html.contains("<a ")); assertFalse(html.contains("Redefinir minha senha"));
        assertTrue(html.contains("logo_hipatec_roxo.png"));
        assertTrue(html.contains("Equipe Hipatec<br>© 2025–2026 Hipatec. Todos os direitos reservados."));
        verifyNoInteractions(smtp);
    }

}
