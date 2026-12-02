package com.solucao.hipatec.controller;

import com.solucao.hipatec.model.Curso;
import com.solucao.hipatec.service.CursoService;
import com.solucao.hipatec.dto.ConteudoEntrada;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import java.util.List;

@org.springframework.context.annotation.Import(com.solucao.hipatec.config.MaterialUploadConfig.class)
@RestController
@RequestMapping("/cursos")
public class CursoController {
    private final CursoService service;
    public CursoController(CursoService service) { this.service=service; }
    @GetMapping public List<com.solucao.hipatec.dto.CursoResumo> listar() { return service.listar(); }
    @GetMapping("/minhas") public Object minhas() { return service.minhas(); }
    @GetMapping("/{id}") public Object detalhe(@PathVariable Integer id) { return service.detalhe(id); }
    @GetMapping("/{id}/apresentacao") public Object apresentacao(@PathVariable Integer id) { return service.apresentacao(id); }
    @DeleteMapping("/{id}/inscricao") public void cancelar(@PathVariable Integer id) { service.cancelar(id); }
    @PutMapping("/{id}") public Object editar(@PathVariable Integer id, @Valid @RequestBody com.solucao.hipatec.dto.CursoEdicao entrada) { return service.editar(id,entrada); }
    @GetMapping("/{id}/aulas/{aulaId}/material") public void material(@PathVariable Integer id,@PathVariable Integer aulaId,
            jakarta.servlet.http.HttpServletRequest request,jakarta.servlet.http.HttpServletResponse response) throws java.io.IOException {
        var result=service.material(id,aulaId);var resource=result.getBody();
        try(var in=resource.getInputStream()) {
            long length=resource.contentLength(),start=0,end=length-1;
            result.getHeaders().forEach((k,v)->v.forEach(value->response.addHeader(k,value)));
            response.setHeader("Accept-Ranges","bytes");
            String range=request.getHeader("Range");
            if(range!=null) {
                try {
                    if(!range.matches("bytes=[0-9]*-[0-9]*"))throw new IllegalArgumentException();
                    String[] values=range.substring(6).split("-",-1);
                    if(values[0].isEmpty()) {long suffix=Long.parseLong(values[1]);if(suffix<=0)throw new IllegalArgumentException();start=Math.max(0,length-suffix);}
                    else {start=Long.parseLong(values[0]);if(!values[1].isEmpty())end=Math.min(end,Long.parseLong(values[1]));}
                    if(start<0 || start>=length || end<start)throw new IllegalArgumentException();
                } catch(IllegalArgumentException e){response.setStatus(416);response.setHeader("Content-Range","bytes */"+length);response.setContentLengthLong(0);return;}
                response.setStatus(206);response.setHeader("Content-Range","bytes "+start+"-"+end+"/"+length);
            }
            long remaining=end-start+1;response.setContentLengthLong(remaining);
            if(request.getMethod().equals("HEAD"))return;
            in.skipNBytes(start);byte[] buffer=new byte[64*1024];
            while(remaining>0){int n=in.read(buffer,0,(int)Math.min(buffer.length,remaining));if(n<0)throw new java.io.EOFException();response.getOutputStream().write(buffer,0,n);remaining-=n;}
        }
    }
    @PutMapping("/{id}/inscricao") public Object inscrever(@PathVariable Integer id) { service.inscrever(id); return service.apresentacao(id); }
    public record ConclusaoEntrada(@jakarta.validation.constraints.NotNull @jakarta.validation.constraints.PositiveOrZero Long versao, Boolean conteudoConferido) {}
    @PutMapping("/{id}/aulas/{aulaId}/conclusao") public Object concluir(@PathVariable Integer id,@PathVariable Integer aulaId,
            @Valid @RequestBody ConclusaoEntrada entrada) { return service.concluir(id,aulaId,entrada.versao(),Boolean.TRUE.equals(entrada.conteudoConferido())); }
    @GetMapping("/intencoes/{chave}") public Curso intencao(@PathVariable String chave) { return service.intencao(chave); }
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    public Curso criar(@Valid @RequestBody ConteudoEntrada entrada) { return service.criar(entrada); }
}
