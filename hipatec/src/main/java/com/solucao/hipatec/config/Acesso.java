package com.solucao.hipatec.config;

import com.solucao.hipatec.model.Perfil;
import com.solucao.hipatec.repository.*;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@Component("acesso")
public class Acesso {
    private final EstudanteRepository estudantes;
    private final MentoraRepository mentoras;
    private final PerfilRepository perfis;
    private final AdministradorRepository admins;

    public Acesso(EstudanteRepository estudantes, MentoraRepository mentoras, PerfilRepository perfis, AdministradorRepository admins) {
        this.estudantes = estudantes; this.mentoras = mentoras; this.perfis = perfis; this.admins = admins;
    }

    @org.springframework.beans.factory.annotation.Autowired
    private DecisaoMentoraRepository decisoes;
    @org.springframework.beans.factory.annotation.Autowired
    @org.springframework.beans.factory.annotation.Qualifier("sessaoClock")
    private java.time.Clock clock;

    public UsuarioSessao principal() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof UsuarioSessao usuario))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        return usuario;
    }

    public UsuarioSessao atual() {
        var usuario = principal();
        if (usuario.restrita()) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return usuario;
    }

    public UsuarioSessao restrita() {
        var usuario = principal();
        if (!usuario.restrita()) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if (!valida(usuario)) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        return usuario;
    }

    /** Chave interna de limite: e-mail e usuário da mesma conta compartilham a janela, mesmo com senha errada. */
    public String chaveLogin(String role, String identificador) {
        String valor = identificador.trim();
        if ("administradores".equals(role)) {
            var contas = admins.findByEmailIgnoreCase(valor);
            if (contas.size() == 1) return role + ":" + contas.get(0).getId();
        } else {
            if ("mentoras".equals(role)) {
                var contas = mentoras.findByEmailIgnoreCase(valor);
                if (contas.size() == 1) return role + ":" + contas.get(0).getId();
            } else {
                var contas = estudantes.findByEmailIgnoreCase(valor);
                if (contas.size() == 1) return role + ":" + contas.get(0).getId();
            }
            var perfisEncontrados = perfis.buscarUsuarios(valor);
            if (perfisEncontrados.size() == 1) {
                var perfil = perfisEncontrados.get(0);
                var id = "mentoras".equals(role) ? perfil.getId_mentora() : perfil.getId_estudante();
                if (id != null) return role + ":" + id;
            }
        }
        return role + ":identificador:" + valor.toLowerCase(java.util.Locale.ROOT);
    }

    public UsuarioSessao emitirMentora(Integer id, String hash) {
        var conta = mentoras.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        if (!java.util.Objects.equals(hash, conta.getSenha())) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        var historico = decisoes.findByMentoraIdOrderByIdDesc(id);
        var situacao = com.solucao.hipatec.service.AdminService.situacao(conta, historico);
        var restrita = !"APROVADA".equals(situacao);
        return new UsuarioSessao(id, "mentoras", hash, restrita ? UsuarioSessao.RESTRITA : "PLENA", situacao,
                historico.isEmpty() ? 0L : historico.get(0).getId(), restrita ? clock.instant().plusSeconds(300) : null);
    }

    public boolean proprio(String role, Integer id) {
        var usuario = atual();
        return usuario.role().equals(role) && usuario.id().equals(id);
    }

    public boolean valida(UsuarioSessao usuario) {
        if (usuario.restrita() && (!"mentoras".equals(usuario.role()) || usuario.expiraEm() == null
                || !clock.instant().isBefore(usuario.expiraEm()))) return false;
        if (usuario.role().equals("estudantes"))
            return estudantes.findById(usuario.id()).map(c -> usuario.senhaHash().equals(c.getSenha())).orElse(false);
        if (usuario.role().equals("administradores"))
            return admins.findById(usuario.id()).map(a -> Boolean.TRUE.equals(a.getAtivo())
                    && usuario.senhaHash().equals(a.getSenha())).orElse(false);
        if (!usuario.role().equals("mentoras") || usuario.decisaoId() == null) return false;
        return mentoras.findById(usuario.id()).map(c -> {
            if (!usuario.senhaHash().equals(c.getSenha())) return false;
            var historico = decisoes.findByMentoraIdOrderByIdDesc(usuario.id());
            long revisao = historico.isEmpty() ? 0L : historico.get(0).getId();
            if (usuario.decisaoId() != null && usuario.decisaoId() != revisao) return false;
            var situacao = com.solucao.hipatec.service.AdminService.situacao(c, historico);
            return usuario.restrita() ? !Boolean.TRUE.equals(c.getAprovada()) && situacao.equals(usuario.situacao())
                    : Boolean.TRUE.equals(c.getAprovada());
        }).orElse(false);
    }

    public Perfil perfil() {
        var usuario = atual();
        // Administração não publica nem interage como pessoa: sem perfil, sem cair no ramo de mentora.
        if (usuario.role().equals("administradores"))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Contas de administração não têm perfil.");
        var perfil = usuario.role().equals("estudantes")
                ? perfis.buscarPorEstudante(usuario.id()) : perfis.buscarPorMentora(usuario.id());
        if (perfil == null) throw new ResponseStatusException(HttpStatus.CONFLICT, "Perfil indisponível.");
        return perfil;
    }
}
