package com.solucao.hipatec.controller;

import com.solucao.hipatec.model.Mentoria;
import com.solucao.hipatec.service.MentoriaService;
import com.solucao.hipatec.dto.*;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import java.util.List;

@RestController
@RequestMapping("/mentorias")
public class MentoriaController {
    private final MentoriaService service;
    public MentoriaController(MentoriaService service) { this.service=service; }
    @GetMapping public List<MentoriaResumo> listar() { return service.listar(); }
    @GetMapping("/minhas") public List<MentoriaResumo> minhas() { return service.minhas(); }
    @GetMapping({"/{id}","/{id}/apresentacao"}) public MentoriaResumo apresentacao(@PathVariable Integer id) { return service.apresentacao(id); }
    @GetMapping("/{id}/conteudo") public MentoriaDTO detalhe(@PathVariable Integer id) { return service.detalhe(id); }
    @PutMapping("/{id}") public MentoriaDTO editar(@PathVariable Integer id, @Valid @RequestBody MentoriaEdicao e) { return service.editar(id,e); }
    @PostMapping("/{id}/encerrar") public MentoriaDTO encerrar(@PathVariable Integer id) { return service.encerrar(id); }
    @PutMapping("/{id}/participacao") public MentoriaResumo participar(@PathVariable Integer id, @Valid @RequestBody ParticipacaoEntrada e) { service.participar(id,e.status()); return service.apresentacao(id); }
    @GetMapping("/intencoes/{chave}") public Mentoria intencao(@PathVariable String chave) { return service.intencao(chave); }
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    public Mentoria criar(@Valid @RequestBody ConteudoEntrada entrada) { return service.criar(entrada); }
}
