package com.solucao.hipatec.controller;

import com.solucao.hipatec.dto.*;
import com.solucao.hipatec.service.EventoService;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/eventos")
public class EventoController {
    private final EventoService service;
    public EventoController(EventoService service) { this.service = service; }
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    public EventoDTO criar(@RequestBody EventoEntrada entrada) { return service.criar(entrada); }
    @GetMapping
    public List<EventoDTO> listar(@RequestParam String de, @RequestParam String ate) { return service.listar(de, ate); }
    @PutMapping("/{id}") public EventoDTO editar(@PathVariable Long id, @RequestBody EventoEdicao entrada) { return service.editar(id, entrada); }
    @PutMapping("/{id}/capacidade") public EventoDTO capacidade(@PathVariable Long id, @jakarta.validation.Valid @RequestBody EventoCapacidade e) { return service.capacidade(id,e); }
    @PostMapping("/{id}/cancelar") public EventoDTO cancelar(@PathVariable Long id) { return service.cancelar(id); }
    @PutMapping("/{id}/participacao") public EventoDTO participar(@PathVariable Long id, @jakarta.validation.Valid @RequestBody ParticipacaoEntrada e) { return service.participar(id,e.status()); }
    @GetMapping("/intencoes/{chave}")
    public EventoDTO intencao(@PathVariable String chave) { return service.intencao(chave); }
    @GetMapping("/{id}")
    public EventoDTO recuperar(@PathVariable Long id) { return service.recuperar(id); }
    @ExceptionHandler(EventoService.ConflitoEdicao.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public Map<String, Object> conflitoEdicao(EventoService.ConflitoEdicao e) {
        return Map.of("codigo", e.codigo, "mensagem", e.getReason());
    }
    @ExceptionHandler(EventoService.EntradaInvalida.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, Object> invalido(EventoService.EntradaInvalida e) {
        return Map.of("mensagem", "Revise os dados do evento.", "campos", Map.of(e.campo, e.getMessage()));
    }
}
