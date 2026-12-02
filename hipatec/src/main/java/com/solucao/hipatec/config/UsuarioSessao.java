package com.solucao.hipatec.config;

import java.io.Serializable;
import java.time.Instant;

// Credencial e trilha administrativa ficam somente no servidor; nunca serializar este principal na API.
public record UsuarioSessao(Integer id, String role, String senhaHash, String escopo,
        String situacao, Long decisaoId, Instant expiraEm) implements Serializable {
    public static final String RESTRITA = "EXCLUSAO_RESTRITA";
    public UsuarioSessao(Integer id, String role, String senhaHash) {
        this(id, role, senhaHash, "PLENA", null, null, null);
    }
    public boolean restrita() { return RESTRITA.equals(escopo); }
}
