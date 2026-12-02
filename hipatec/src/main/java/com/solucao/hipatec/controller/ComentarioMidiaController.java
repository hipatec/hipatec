package com.solucao.hipatec.controller;

import com.solucao.hipatec.service.ComentarioMidiaService;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import lombok.RequiredArgsConstructor;

@RestController @RequestMapping("/posts") @RequiredArgsConstructor
public class ComentarioMidiaController {
    private final ComentarioMidiaService service;
    @PostMapping(value="/{id}/comment",consumes="multipart/form-data")
    public void enviar(@PathVariable String id,@RequestParam String texto,@RequestParam String requisicaoId,
            @RequestParam(required=false) String comentarioPaiId,@RequestParam MultipartFile imagem,
            @RequestParam java.util.Map<String,String> campos, jakarta.servlet.http.HttpServletRequest request) throws Exception {
        if(!java.util.Set.of("texto","requisicaoId","comentarioPaiId").containsAll(campos.keySet())
                || request.getParts().stream().filter(p->p.getSubmittedFileName()!=null).count()!=1)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Envie somente texto, intenção, pai e uma imagem.");
        service.enviar(id,texto,requisicaoId,comentarioPaiId,imagem);
    }
    @GetMapping("/{id}/comments/{comentario}/imagem")
    public ResponseEntity<byte[]> ler(@PathVariable String id,@PathVariable String comentario) throws Exception {
        return service.ler(id,comentario);
    }
}
