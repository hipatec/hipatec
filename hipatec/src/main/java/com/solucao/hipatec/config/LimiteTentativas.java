package com.solucao.hipatec.config;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Contadores locais de 20 tentativas por 15 minutos, com reserva atômica das chaves. */
public final class LimiteTentativas {
    // shortcut: limite por instância da API; usar contador compartilhado antes de escalar horizontalmente.
    private final Map<String, Janela> tentativas = new LinkedHashMap<>();
    private final Clock clock;
    private record Janela(Instant inicio, int quantidade) {}

    public LimiteTentativas() { this(Clock.systemUTC()); }
    public LimiteTentativas(Clock clock) { this.clock = clock; }

    public synchronized void limitar(String... chaves) {
        var agora = clock.instant();
        tentativas.values().removeIf(j -> j.inicio().plusSeconds(900).isBefore(agora));
        var distintas = Set.of(chaves);
        int novas = 0;
        for (var chave : distintas) {
            var janela = tentativas.get(chave);
            if (janela == null) novas++;
            else if (janela.quantidade() >= 20) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        }
        if (tentativas.size() + novas > 10000) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        for (var chave : distintas) {
            var janela = tentativas.getOrDefault(chave, new Janela(agora, 0));
            tentativas.put(chave, new Janela(janela.inicio(), janela.quantidade() + 1));
        }
    }
}
