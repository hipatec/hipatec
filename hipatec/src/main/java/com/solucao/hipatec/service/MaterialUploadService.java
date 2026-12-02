package com.solucao.hipatec.service;

import com.solucao.hipatec.config.*;
import com.solucao.hipatec.model.*;
import jakarta.persistence.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
public class MaterialUploadService {
    @PersistenceContext private EntityManager em;
    private final Acesso acesso;
    private final MaterialUploadStorage storage;
    private final LimiteTentativas rate=new LimiteTentativas();
    public MaterialUploadService(Acesso acesso,MaterialUploadStorage storage){this.acesso=acesso;this.storage=storage;}
    private Curso owner(int course) {
        acesso.perfil();var c=em.find(Curso.class,course);
        if(c==null)throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if(!acesso.proprio("mentoras",c.getIdMentora()))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return c;
    }
    @Transactional(readOnly=true) public void authorize(int course,long version,boolean attempt) {
        var c=owner(course);
        if(c.getVersao()!=version)throw new ResponseStatusException(HttpStatus.CONFLICT,"Curso alterado. Confira a versão salva.");
        if(attempt)rate.limitar("upload:"+acesso.atual().id());
    }
    @Transactional(readOnly=true) public MaterialUploadStorage.Receipt status(int course,String intention){owner(course);return storage.status(course,acesso.atual().id(),intention);}
    public record Reconciliation(int removidos,long bytesReservados,int carenciaHoras) {}
    @Transactional public Reconciliation reconcile(int course) {
        ParticipacaoSegura.titular(em,acesso);var c=AdminService.travar(em,Curso.class,course);
        if(c==null || !acesso.proprio("mentoras",c.getIdMentora()))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var links=new java.util.HashSet<>(em.createQuery("select a.link from AulaCurso a where a.moduloId in (select m.id from ModuloCurso m where m.cursoId=:c)",String.class).setParameter("c",course).getResultList());
        int removed=storage.reconcile(course,links);
        return new Reconciliation(removed,storage.reservedBytes(course),24);
    }
    @Transactional public MaterialUploadStorage.Receipt upload(int course,long version,String intention,String type,String hash,byte[] bytes) {
        ParticipacaoSegura.titular(em,acesso);
        var c=AdminService.travar(em,Curso.class,course);
        if(c==null || !acesso.proprio("mentoras",c.getIdMentora()))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var old=storage.status(course,acesso.atual().id(),intention);
        if(old==null && c.getVersao()!=version)throw new ResponseStatusException(HttpStatus.CONFLICT,"Curso alterado. Preserve o arquivo.");
        return storage.store(course,acesso.atual().id(),version,intention,type,hash,bytes);
    }
}
