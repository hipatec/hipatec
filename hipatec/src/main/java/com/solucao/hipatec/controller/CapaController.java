package com.solucao.hipatec.controller;

import com.solucao.hipatec.service.CapaService;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.http.ResponseEntity;

@RestController
public class CapaController {
    private final CapaService service;
    public CapaController(CapaService service) { this.service=service; }
    @GetMapping("/{tipo:cursos|mentorias}/{id}/capa")
    public ResponseEntity<byte[]> ler(@PathVariable String tipo,@PathVariable Integer id) { return service.ler(tipo,id); }
    @PutMapping(value="/{tipo:cursos|mentorias}/{id}/capa",consumes="multipart/form-data")
    public CapaService.Estado salvar(@PathVariable String tipo,@PathVariable Integer id,@RequestParam Long versao,@RequestPart MultipartFile arquivo) {
        return service.salvar(tipo,id,versao,arquivo);
    }
    @DeleteMapping("/{tipo:cursos|mentorias}/{id}/capa")
    public CapaService.Estado remover(@PathVariable String tipo,@PathVariable Integer id,@RequestParam Long versao) {
        return service.salvar(tipo,id,versao,null);
    }
}
