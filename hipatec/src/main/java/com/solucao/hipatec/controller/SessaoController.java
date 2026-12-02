package com.solucao.hipatec.controller;

import java.util.*;
import com.solucao.hipatec.config.*;
import com.solucao.hipatec.service.*;
import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.security.web.csrf.CsrfTokenRepository;

@RestController
@RequestMapping("/auth")
public class SessaoController {
    private final EstudanteService estudantes;
    private final MentoraService mentoras;
    private final SecurityContextRepository repository;
    private final Acesso acesso;
    private final CsrfTokenRepository csrfTokenRepository;
    private final AdminService admins;
    private final ContaService contas;
    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder encoder;
    private final LimiteTentativas tentativas = new LimiteTentativas();

    public record Login(@Pattern(regexp = "estudantes|mentoras|administradores") @NotNull String role,
            @NotBlank @Size(max = 254) String email, @NotBlank @Size(max = 72) String senha) {
    }

    public record Conta(Integer id, String role) {
    }

    public SessaoController(
            EstudanteService estudantes,
            MentoraService mentoras,
            SecurityContextRepository repository,
            Acesso acesso,
            CsrfTokenRepository csrfTokenRepository,
            AdminService admins,
            ContaService contas) {
        this.admins = admins;
        this.contas = contas;
        this.estudantes = estudantes;
        this.mentoras = mentoras;
        this.repository = repository;
        this.acesso = acesso;
        this.csrfTokenRepository = csrfTokenRepository;
    }

    @ExceptionHandler(org.springframework.web.bind.MethodArgumentNotValidException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public void entradaInvalida() {
        // Não registrar nem devolver os valores rejeitados de credenciais.
    }

    @GetMapping("/csrf")
    public Map<String, String> csrf(CsrfToken csrf) {
        return Map.of("token", csrf.getToken(), "headerName", csrf.getHeaderName());
    }

    @GetMapping("/session")
    public Conta sessao() {
        var usuario = acesso.atual();
        return new Conta(usuario.id(), usuario.role());
    }

    @PostMapping("/login")
    public Object login(@Valid @RequestBody Login dados, HttpServletRequest request, HttpServletResponse response) {
        tentativas.limitar("login:ip:" + request.getRemoteAddr(),
                "login:identificador:" + dados.email().trim().toLowerCase(Locale.ROOT));
        // Reservar origem/identificador mesmo se a conta já esgotou sua janela.
        // O limite canônico não pode revelar que dois aliases pertencem à mesma pessoa.
        try {
            tentativas.limitar("login:conta:" + acesso.chaveLogin(dados.role(), dados.email()));
        } catch (ResponseStatusException limite) {
            if (limite.getStatusCode() != HttpStatus.TOO_MANY_REQUESTS) throw limite;
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "E-mail, usuário ou senha inválidos.");
        }
        var anterior = request.getSession(false);
        if (anterior != null)
            anterior.invalidate();
        SecurityContextHolder.clearContext();
        Integer id;
        String hash;
        if (dados.role().equals("administradores")) {
            var admin = admins.login(dados.email(), dados.senha());
            id = admin.getId();
            hash = admin.getSenha();
        } else if (dados.role().equals("estudantes")) {
            id = estudantes.login(dados.email(), dados.senha());
            hash = estudantes.buscarPorId(id).getSenha();
        } else {
            id = mentoras.login(dados.email(), dados.senha());
            var mentora = mentoras.buscarPorId(id);
            hash = mentora.getSenha();
        }
        // Uma troca de senha entre a autenticação e a releitura não pode emitir sessão para o hash novo.
        if (!encoder.matches(dados.senha(), hash != null && hash.startsWith("{bcrypt}") ? hash.substring(8) : hash))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "E-mail, usuário ou senha inválidos.");
        var usuario = dados.role().equals("mentoras") ? acesso.emitirMentora(id, hash) : new UsuarioSessao(id, dados.role(), hash);
        var auth = UsernamePasswordAuthenticationToken.authenticated(usuario, null,
                List.of(new SimpleGrantedAuthority(
                        usuario.restrita() ? UsuarioSessao.RESTRITA : switch (dados.role()) {
                            case "mentoras" -> "ROLE_MENTORA";
                            case "administradores" -> "ROLE_ADMIN";
                            default -> "ROLE_ESTUDANTE";
                        })));
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(auth);
        SecurityContextHolder.setContext(context);
        repository.saveContext(context, request, response);
        csrfTokenRepository.saveToken(null, request, response);
        return usuario.restrita() ? estadoRestrito(usuario) : new Conta(id, dados.role());
    }

    public record Exclusao(@Size(max = 72) String senha, @Size(max = 20) String confirmacao) {
    }

    // Somente a titular, com senha atual, CSRF (filtro) e confirmação digitada; a sessão é encerrada no fim.
    @PostMapping("/conta/excluir")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void excluirConta(@Valid @RequestBody Exclusao dados, HttpServletRequest request) {
        tentativas.limitar("exclusao:" + request.getRemoteAddr());
        contas.excluir(dados.senha(), dados.confirmacao());
        var sessao = request.getSession(false);
        if (sessao != null)
            sessao.invalidate();
        SecurityContextHolder.clearContext();
    }

    public record EstadoRestrito(String escopo, String situacao, java.time.Instant expiraEm) {}

    private EstadoRestrito estadoRestrito(UsuarioSessao usuario) {
        return new EstadoRestrito(UsuarioSessao.RESTRITA, usuario.situacao(), usuario.expiraEm());
    }

    @GetMapping("/restrita")
    public EstadoRestrito restrita() { return estadoRestrito(acesso.restrita()); }

    @PostMapping("/restrita/excluir")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void excluirRestrita(@Valid @RequestBody Exclusao dados, HttpServletRequest request, HttpServletResponse response) {
        var usuario = acesso.restrita();
        tentativas.limitar("exclusao:ip:" + request.getRemoteAddr(), "exclusao:conta:" + usuario.role() + ":" + usuario.id());
        contas.excluirRestrita(usuario, dados.senha(), dados.confirmacao());
        csrfTokenRepository.saveToken(null, request, response);
        new org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler()
                .logout(request, response, SecurityContextHolder.getContext().getAuthentication());
    }
}
