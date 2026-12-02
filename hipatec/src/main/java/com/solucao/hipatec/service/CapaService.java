package com.solucao.hipatec.service;

import com.solucao.hipatec.config.Acesso;
import com.solucao.hipatec.model.*;
import jakarta.persistence.*;
import java.io.*;
import java.util.*;
import javax.imageio.ImageIO;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

/** Capas ficam na mesma transação do conteúdo: não há upload externo ou arquivo órfão. */
@Service
public class CapaService {
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    @PersistenceContext private EntityManager em;
    private final Acesso acesso;
    private final CursoService cursos;
    private final MentoriaService mentorias;
    public CapaService(Acesso acesso, CursoService cursos, MentoriaService mentorias) {
        this.acesso=acesso; this.cursos=cursos; this.mentorias=mentorias;
    }
    public record Estado(String capaRevisao, Long versao) {}
    private ResponseStatusException erro(HttpStatus status, String mensagem) { return new ResponseStatusException(status,mensagem); }

    @Transactional(readOnly=true)
    public ResponseEntity<byte[]> ler(String tipo, Integer id) {
        byte[] bytes;
        if (tipo.equals("cursos")) { cursos.apresentacao(id); bytes=em.find(Curso.class,id).getCapa(); }
        else { mentorias.apresentacao(id); bytes=em.find(Mentoria.class,id).getCapa(); }
        if(bytes==null) throw erro(HttpStatus.NOT_FOUND,"Capa não cadastrada.");
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).cacheControl(CacheControl.noStore())
            .header("X-Content-Type-Options","nosniff").body(bytes);
    }

    @Transactional
    public Estado salvar(String tipo,Integer id,Long versao,MultipartFile arquivo) {
        ParticipacaoSegura.titular(em,acesso);
        if(tipo.equals("cursos")) {
            var c=AdminService.travar(em,Curso.class,id);
            if(c==null) throw erro(HttpStatus.NOT_FOUND,"Curso inexistente.");
            conferir(c.getIdMentora(),c.getVersao(),versao);
            c.setCapa(arquivo==null?null:decodificar(arquivo));
            c.setCapaRevisao(arquivo==null?null:UUID.randomUUID().toString());
            c.setVersao(c.getVersao()+1); em.flush();
            return new Estado(c.getCapaRevisao(),c.getVersao());
        }
        var m=AdminService.travar(em,Mentoria.class,id);
        if(m==null) throw erro(HttpStatus.NOT_FOUND,"Mentoria inexistente.");
        conferir(m.getIdMentora(),m.getVersao(),versao);
        m.setCapa(arquivo==null?null:decodificar(arquivo));
        m.setCapaRevisao(arquivo==null?null:UUID.randomUUID().toString());
        em.flush(); return new Estado(m.getCapaRevisao(),m.getVersao());
    }
    private void conferir(Integer autora,Long atual,Long recebida) {
        if(!acesso.proprio("mentoras",autora)) throw erro(HttpStatus.FORBIDDEN,"Somente a autora pode alterar a capa.");
        if(!Objects.equals(atual,recebida)) throw erro(HttpStatus.CONFLICT,"O conteúdo mudou. Reabra o editor antes de alterar a capa.");
    }
    static byte[] decodificar(MultipartFile arquivo) {
        try {
            String mime=Objects.toString(arquivo.getContentType(),"");
            if(arquivo.isEmpty() || arquivo.getSize()>MAX_BYTES || !Set.of("image/png","image/jpeg").contains(mime)) throw new IOException();
            try(var input=ImageIO.createImageInputStream(arquivo.getInputStream())) {
                var leitores=ImageIO.getImageReaders(input);
                if(!leitores.hasNext()) throw new IOException();
                var leitor=leitores.next();
                try {
                    leitor.setInput(input,true,true);
                    String formato=leitor.getFormatName().toLowerCase(Locale.ROOT);
                    if(!(mime.equals("image/png") && formato.equals("png") || mime.equals("image/jpeg") && formato.equals("jpeg"))) throw new IOException();
                    int w=leitor.getWidth(0),h=leitor.getHeight(0);
                    if(w<1 || h<1 || w>4096 || h>4096 || (long)w*h>4_000_000) throw new IOException();
                    var imagem=leitor.read(0);
                    if(imagem==null) throw new IOException();
                    // Reencodificar elimina metadados e qualquer conteúdo anexado ao arquivo recebido.
                    var saida=new ByteArrayOutputStream();
                    if(!ImageIO.write(imagem,"png",saida) || saida.size()>MAX_BYTES) throw new IOException();
                    return saida.toByteArray();
                } finally { leitor.dispose(); }
            }
        } catch(Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Envie PNG ou JPEG válido de até 2 MB, 4096 pixels por lado e 4 milhões de pixels. A imagem processada também deve caber em 2 MB.");
        }
    }
}
