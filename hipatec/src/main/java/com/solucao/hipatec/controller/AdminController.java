package com.solucao.hipatec.controller;

import com.solucao.hipatec.model.*;
import com.solucao.hipatec.service.AdminService;
import java.util.List;
import org.springframework.web.bind.annotation.*;

// /admin/** exige ROLE_ADMIN no SecurityConfig; o serviço revalida o papel da sessão.
@RestController
@RequestMapping("/admin")
public class AdminController {
    private final AdminService service;
    public AdminController(AdminService service) { this.service = service; }

    public record Decisao(String acao, String motivo) {}
    public record DecisaoDenuncia(String decisao, String justificativa) {}
    public record Remocao(String postId, String comentarioId, String motivo) {}

    @GetMapping("/mentoras")
    public List<AdminService.MentoraAdmin> mentoras() { return service.mentoras(); }

    @PostMapping("/mentoras/{id}/decisoes")
    public AdminService.MentoraAdmin decidir(@PathVariable Integer id, @RequestBody Decisao entrada) {
        return service.decidirMentora(id, entrada.acao(), entrada.motivo());
    }

    @GetMapping("/denuncias")
    public List<Denuncia> denuncias() { return service.denuncias(); }

    @PostMapping("/denuncias/{id}/decisao")
    public Denuncia decidirDenuncia(@PathVariable Long id, @RequestBody DecisaoDenuncia entrada) {
        return service.decidirDenuncia(id, entrada.decisao(), entrada.justificativa());
    }

    @GetMapping("/moderacoes")
    public List<Moderacao> moderacoes() { return service.moderacoes(); }

    @PostMapping("/moderacoes")
    public Moderacao moderar(@RequestBody Remocao entrada) {
        return service.moderar(entrada.postId(), entrada.comentarioId(), entrada.motivo());
    }
}
