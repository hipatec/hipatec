package com.solucao.hipatec;

import com.solucao.hipatec.config.LimiteTentativas;
import java.time.*;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class LimiteTentativasTests {
    private static class Relogio extends Clock {
        Instant agora = Instant.parse("2026-01-01T00:00:00Z");
        public ZoneId getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId zone) { return this; }
        public Instant instant() { return agora; }
    }
    private static void bloqueado(Runnable pedido) {
        assertEquals(429, assertThrows(ResponseStatusException.class, pedido::run).getStatusCode().value());
    }

    @Test
    void vigesimaPermitidaVigesimaPrimeiraBloqueadaEAJanelaNaoDesliza() {
        var clock = new Relogio(); var limite = new LimiteTentativas(clock);
        limite.limitar("ip:1", "conta:estudantes:1");
        clock.agora = clock.agora.plusSeconds(899);
        for (int i = 1; i < 20; i++) limite.limitar("ip:1", "conta:estudantes:1");
        bloqueado(() -> limite.limitar("ip:1", "conta:estudantes:1"));
        clock.agora = clock.agora.plusSeconds(1);
        // Preserva a fronteira estrita do limitador original de SessaoController.
        bloqueado(() -> limite.limitar("ip:1", "conta:estudantes:1"));
        clock.agora = clock.agora.plusNanos(1);
        assertDoesNotThrow(() -> limite.limitar("ip:1", "conta:estudantes:1"));
    }

    @Test
    void contaEIpSaoIndependentesEPapeisNaoColidem() {
        var limite = new LimiteTentativas(new Relogio());
        for (int i = 0; i < 20; i++) limite.limitar("ip:a", "conta:estudantes:1");
        bloqueado(() -> limite.limitar("ip:b", "conta:estudantes:1"));
        bloqueado(() -> limite.limitar("ip:a", "conta:mentoras:1"));
        for (int i = 0; i < 20; i++) limite.limitar("ip:b", "conta:mentoras:1");
        bloqueado(() -> limite.limitar("ip:b", "conta:mentoras:1"));
        // As rejeições anteriores não consumiram a cota da outra chave.
        assertDoesNotThrow(() -> limite.limitar("ip:c", "conta:estudantes:2"));
    }

    @Test
    void capacidadeLimitadaNaoExpulsaBloqueadosELimpaJanelasExpiradas() {
        var clock = new Relogio(); var limite = new LimiteTentativas(clock);
        for (int i = 0; i < 10000; i++) limite.limitar("ip:" + i);
        bloqueado(() -> limite.limitar("novo"));
        for (int i = 1; i < 20; i++) limite.limitar("ip:0");
        bloqueado(() -> limite.limitar("ip:0"));
        clock.agora = clock.agora.plusSeconds(901);
        assertDoesNotThrow(() -> limite.limitar("novo", "conta:estudantes:1"));
        assertDoesNotThrow(() -> limite.limitar("ip:0"));
    }

    @Test
    void reservaDeDuasChavesNaoExcedeCapacidadeNemConsomeParcialmente() {
        var limite = new LimiteTentativas(new Relogio());
        for (int i = 0; i < 9999; i++) limite.limitar("ip:" + i);
        bloqueado(() -> limite.limitar("novoIp", "novaConta"));
        for (int i = 0; i < 20; i++) limite.limitar("novoIp");
        bloqueado(() -> limite.limitar("novoIp"));
    }
}
