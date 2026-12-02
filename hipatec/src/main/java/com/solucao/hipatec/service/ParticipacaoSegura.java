package com.solucao.hipatec.service;
import com.solucao.hipatec.config.*;
import com.solucao.hipatec.model.*;
import jakarta.persistence.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.net.URI;

final class ParticipacaoSegura {
    private ParticipacaoSegura() {}
    static void titular(EntityManager em, Acesso acesso) {
        var u = acesso.atual();
        Class<?> tipo = switch(u.role()) { case "estudantes" -> Estudante.class; case "mentoras" -> Mentora.class;
            default -> throw new ResponseStatusException(HttpStatus.FORBIDDEN); };
        Object conta = AdminService.travar(em, tipo, u.id());
        if (conta == null || !acesso.valida(u)) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
    }
    static String link(String valor) {
        if (valor == null || valor.isBlank()) return null;
        try {
            var uri = URI.create(valor.strip());
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null)
                throw new IllegalArgumentException();
            return uri.toString();
        } catch (IllegalArgumentException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use um link HTTPS válido, sem credenciais."); }
    }
}
