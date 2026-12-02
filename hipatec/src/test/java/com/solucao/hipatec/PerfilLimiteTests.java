package com.solucao.hipatec;

import com.solucao.hipatec.controller.PerfilController;
import com.solucao.hipatec.service.PerfilService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PerfilLimiteTests {
    private static final String BODY = "{\"senhaAtual\":\"Atual123!\",\"novaSenha\":\"Nova123!\",\"confirmacao\":\"Nova123!\"}";

    @ParameterizedTest
    @ValueSource(strings = {"estudantes", "mentoras"})
    void contaBloqueiaVigesimaPrimeiraMesmoTrocandoIpAntesDeChamarServico(String role) throws Exception {
        var service = mock(PerfilService.class);
        var mvc = MockMvcBuilders.standaloneSetup(new PerfilController(service)).build();
        for (int n = 1; n <= 21; n++) {
            String ip = "192.0.2." + n;
            mvc.perform(post("/perfil/" + role + "/1").with(r -> { r.setRemoteAddr(ip); return r; })
                .contentType("application/json").content(BODY))
                .andExpect(n <= 20 ? status().isNoContent() : status().isTooManyRequests());
        }
        verify(service, times(20)).alterarSenha(role, 1, "Atual123!", "Nova123!", "Nova123!");
        verifyNoMoreInteractions(service);
    }

    @ParameterizedTest
    @ValueSource(strings = {"estudantes", "mentoras"})
    void ipBloqueiaVigesimaPrimeiraMesmoTrocandoContaAntesDeChamarServico(String role) throws Exception {
        var service = mock(PerfilService.class);
        var mvc = MockMvcBuilders.standaloneSetup(new PerfilController(service)).build();
        for (int n = 1; n <= 21; n++) {
            mvc.perform(post("/perfil/" + role + "/" + n).with(r -> { r.setRemoteAddr("198.51.100.1"); return r; })
                .contentType("application/json").content(BODY))
                .andExpect(n <= 20 ? status().isNoContent() : status().isTooManyRequests());
        }
        verify(service, never()).alterarSenha(eq(role), eq(21), anyString(), anyString(), anyString());
        verify(service, times(20)).alterarSenha(eq(role), anyInt(), anyString(), anyString(), anyString());
    }
}
