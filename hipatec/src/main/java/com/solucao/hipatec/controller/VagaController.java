package com.solucao.hipatec.controller;
import com.solucao.hipatec.dto.*;
import com.solucao.hipatec.service.VagaService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/vagas")
public class VagaController {
    private final VagaService service;
    public VagaController(VagaService service) { this.service = service; }
    @GetMapping public List<VagaDTO> listar() { return service.listar(); }
    @GetMapping("/{id}") public VagaDTO recuperar(@PathVariable Long id) { return service.recuperar(id); }
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    public VagaDTO criar(@Valid @RequestBody VagaEntrada e) { return service.criar(e); }
    @PutMapping("/{id}") public VagaDTO editar(@PathVariable Long id, @Valid @RequestBody VagaEntrada e) { return service.editar(id, e); }
}
