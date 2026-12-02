package com.solucao.hipatec.controller;

import com.solucao.hipatec.model.Perfil;
import com.solucao.hipatec.service.PerfilService;
import com.solucao.hipatec.dto.PerfilDTO;

import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/perfil")
public class PerfilController {

    private final PerfilService service;
    private final com.solucao.hipatec.config.LimiteTentativas tentativasSenha = new com.solucao.hipatec.config.LimiteTentativas();

    public PerfilController(PerfilService service) {
        this.service = service;
    }

    @GetMapping
    public List<Perfil> listar() {
        return service.listar();
    }

    @GetMapping("/sugestoes")
    public List<Perfil> sugestoes() {
        return service.sugestoes();
    }

    @PostMapping
    public Perfil salvar(@RequestBody Perfil perfil) {
        return service.salvar(perfil);
    }

    @GetMapping("/{role}/{id:\\d+}")
    public PerfilDTO getPerfil(
            @PathVariable String role,
            @PathVariable Integer id) {

        return service.buscarPerfil(role, id);
    }

    @org.springframework.security.access.prepost.PreAuthorize("@acesso.proprio(#role, #id)")
    @PutMapping("/{role}/{id}")
    public PerfilDTO atualizarPerfil(

            @PathVariable String role,

            @PathVariable Integer id,

            @RequestParam String nome,

            @RequestParam String usuario,

            @RequestParam String biografia,

            @RequestParam(required = false) String email,

            @RequestParam(required = false) String novaSenha,

            @RequestParam(required = false) MultipartFile pfp,

            @RequestParam(required = false) MultipartFile background,

            @RequestParam(required = false) String versaoBase

    ) {

        return service.atualizarPerfil(
                role,
                id,
                nome,
                usuario,
                biografia,
                email,
                novaSenha,
                pfp,
                background,
                versaoBase);
    }
    public record AlteracaoSenha(String senhaAtual, String novaSenha, String confirmacao) {}

    @org.springframework.security.access.prepost.PreAuthorize("@acesso.proprio(#role, #id)")
    @PostMapping("/{role}/{id}")
    @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void alterarSenha(@PathVariable String role, @PathVariable Integer id, @RequestBody AlteracaoSenha dados,
            jakarta.servlet.http.HttpServletRequest request) {
        tentativasSenha.limitar("ip:" + request.getRemoteAddr(), "conta:" + role + ":" + id);
        service.alterarSenha(role, id, dados.senhaAtual(), dados.novaSenha(), dados.confirmacao());
    }

    @org.springframework.web.bind.annotation.ExceptionHandler({org.springframework.dao.DataIntegrityViolationException.class,
            org.springframework.dao.OptimisticLockingFailureException.class})
    @org.springframework.web.bind.annotation.ResponseStatus(org.springframework.http.HttpStatus.CONFLICT)
    public void conflitoConcorrente() {}
}
