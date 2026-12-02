package com.solucao.hipatec.service;

import com.solucao.hipatec.config.Acesso;
import com.solucao.hipatec.dto.*;
import com.solucao.hipatec.model.*;
import com.solucao.hipatec.repository.MentoriaRepository;
import jakarta.persistence.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
public class MentoriaService {
    private final MentoriaRepository repository;
    private final Acesso acesso;
    @PersistenceContext private EntityManager em;
    public MentoriaService(MentoriaRepository repository, Acesso acesso) { this.repository=repository; this.acesso=acesso; }
    @Transactional(readOnly=true)
    public List<MentoriaResumo> listar() { acesso.perfil(); return resumos(null); }
    @Transactional(readOnly=true)
    public MentoriaResumo apresentacao(Integer id) {
        acesso.perfil(); return resumos(id).stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
    private List<MentoriaResumo> resumos(Integer id) {
        var q=em.createQuery("select m.id,m.idMentora,m.titulo,m.descricao,m.area,m.formato,m.capacidade,m.estado,m.versao,m.encontro,m.capaRevisao from Mentoria m" + (id==null ? "" : " where m.id=:id"),Object[].class);
        if(id!=null) q.setParameter("id",id);
        return q.getResultList().stream().map(a -> {
            var lista=inscricoes((Integer)a[0]);
            var i=lista.stream().filter(this::propriaInscricao).findFirst().orElse(null);
            String estado=(String)a[7],status=i==null?null:i.getStatus();
            return new MentoriaResumo((Integer)a[0],(Integer)a[1],(String)a[2],(String)a[3],(String)a[4],(String)a[5],(Integer)a[6],lista.stream().filter(x -> "ATIVA".equals(x.getStatus())).count(),estado,(Long)a[8],status,acesso.proprio("mentoras",(Integer)a[1]),(java.time.LocalDateTime)a[9],(String)a[10]);
        }).toList();
    }
    @Transactional(readOnly=true)
    public MentoriaDTO detalhe(Integer id) {
        acesso.perfil();
        var m=repository.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        boolean ativa=inscricoes(id).stream().anyMatch(i -> propriaInscricao(i) && "ATIVA".equals(i.getStatus()));
        if(!acesso.proprio("mentoras",m.getIdMentora()) && !ativa) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return dto(m);
    }
    private boolean aprendiz() { return Set.of("estudantes", "mentoras").contains(acesso.atual().role()); }
    private boolean propriaInscricao(InscricaoMentoria i) {
        var u=acesso.atual();
        return aprendiz() && u.id().equals("mentoras".equals(u.role()) ? i.getMentoraId() : i.getEstudanteId());
    }
    private InscricaoMentoria novaInscricao(Integer id) {
        var i=new InscricaoMentoria(); i.setMentoriaId(id);
        var u=acesso.atual();
        if ("mentoras".equals(u.role())) i.setMentoraId(u.id()); else i.setEstudanteId(u.id());
        i.setDataInscricao(java.time.LocalDateTime.now(java.time.ZoneOffset.UTC));
        return i;
    }
    @Transactional(readOnly=true)
    public List<MentoriaResumo> minhas() {
        acesso.perfil(); return resumos(null).stream().filter(m -> m.minha() || m.participacao()!=null).toList();
    }
    private List<InscricaoMentoria> inscricoes(Integer id) {
        return em.createQuery("from InscricaoMentoria where mentoriaId = :id", InscricaoMentoria.class).setParameter("id",id).getResultList();
    }
    private long ocupadas(Integer id) { return inscricoes(id).stream().filter(i -> "ATIVA".equals(i.getStatus())).count(); }
    private MentoriaDTO dto(Mentoria m) { return dto(m,inscricoes(m.getId())); }
    private MentoriaDTO dto(Mentoria m, List<InscricaoMentoria> lista) {
        var u=acesso.atual();
        boolean dona="mentoras".equals(u.role()) && u.id().equals(m.getIdMentora());
        var inscricao=lista.stream().filter(this::propriaInscricao).findFirst().orElse(null);
        String status=inscricao == null ? null : inscricao.getStatus();
        boolean acessoLinks=dona || "ATIVA".equals(status);
        return new MentoriaDTO(m.getId(),m.getIdMentora(),m.getTitulo(),m.getDescricao(),m.getArea(),m.getFormato(),
            m.getCapacidade(),lista.stream().filter(i -> "ATIVA".equals(i.getStatus())).count(),m.getEstado(),m.getVersao(),status,dona,m.getEncontro(),
            (dona || (acessoLinks && "ABERTA".equals(m.getEstado()))) ? m.getLinkEncontro() : null, acessoLinks ? m.getLinkGravacao() : null,m.getCapaRevisao());
    }
    private Mentoria travar(Integer id) {
        ParticipacaoSegura.titular(em, acesso);
        var m=AdminService.travar(em, Mentoria.class, id);
        if(m == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return m;
    }
    private void dona(Mentoria m) {
        if (!acesso.proprio("mentoras",m.getIdMentora())) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
    }
    @Transactional
    public MentoriaDTO editar(Integer id, MentoriaEdicao e) {
        var m=travar(id); dona(m);
        if(!Objects.equals(m.getVersao(),e.versao())) throw new ResponseStatusException(HttpStatus.CONFLICT,"A mentoria mudou. Atualize antes de editar.");
        if(e.capacidade() < ocupadas(id)) throw new ResponseStatusException(HttpStatus.CONFLICT,"Capacidade menor que as inscrições ativas.");
        var linkEncontro=ParticipacaoSegura.link(e.linkEncontro());
        validarEncontro(m, e, linkEncontro);
        m.setTitulo(e.titulo().strip()); m.setDescricao(e.descricao()==null ? "" : e.descricao().strip());
        m.setArea(e.area()==null ? "" : e.area().strip()); m.setFormato(e.formato()); m.setCapacidade(e.capacidade());
        m.setEncontro(e.encontro()); m.setLinkEncontro(linkEncontro); m.setLinkGravacao(ParticipacaoSegura.link(e.linkGravacao()));
        em.flush(); return dto(m);
    }
    private static final java.util.regex.Pattern MEET=java.util.regex.Pattern.compile("/[a-z]{3}-[a-z]{4}-[a-z]{3}");
    /** Mentoria ao vivo: encontro externo no Google Meet fornecido pela mentora (sem integração Calendar/OAuth). */
    private static void validarEncontro(Mentoria m, MentoriaEdicao e, String link) {
        // Transição: link gravado pelo contrato anterior (qualquer HTTPS) continua válido enquanto link e formato não mudarem.
        boolean legado=link != null && link.equals(m.getLinkEncontro()) && Objects.equals(e.formato(), m.getFormato());
        if(link != null && !legado) {
            if("Presencial".equals(e.formato())) throw invalido("Mentoria presencial não usa link de reunião online. Remova o link ou escolha Online ou Híbrido.");
            var uri=java.net.URI.create(link);
            if(!"meet.google.com".equalsIgnoreCase(uri.getHost()) || uri.getPort() != -1 || uri.getRawQuery() != null
                || uri.getRawFragment() != null || uri.getPath() == null || !MEET.matcher(uri.getPath()).matches())
                throw invalido("Use o link de uma reunião do Google Meet, como https://meet.google.com/abc-defg-hij, sem parâmetros.");
        }
        // Só um registro anterior que já estava sem data mantém link sem data; apagar a data é sempre recusado.
        if(link != null && e.encontro() == null && !(legado && m.getEncontro() == null))
            throw invalido("Informe a data e o horário do encontro junto com o link.");
        // Encontro já registrado pode ficar no passado (ex.: corrigir descrição depois); novo horário precisa ser futuro.
        if(e.encontro() != null && !e.encontro().equals(m.getEncontro())
            && !e.encontro().isAfter(java.time.LocalDateTime.now(java.time.ZoneId.of("America/Sao_Paulo"))))
            throw invalido("Escolha uma data e um horário futuros para o encontro (America/Sao_Paulo).");
    }
    private static ResponseStatusException invalido(String motivo) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, motivo); }
    @Transactional
    public MentoriaDTO encerrar(Integer id) {
        var m=travar(id); dona(m); m.setEstado("ENCERRADA"); em.flush(); return dto(m);
    }
    @Transactional
    public MentoriaDTO participar(Integer id, String status) {
        var m=travar(id); var u=acesso.atual();
        if(!aprendiz() || acesso.proprio("mentoras",m.getIdMentora())) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var existente=inscricoes(id).stream().filter(this::propriaInscricao).findFirst().orElse(null);
        if(existente != null && existente.getStatus().equals(status)) return dto(m);
        if("CANCELADA".equals(status)) {
            // Tombstone inclusive quando o cancelamento chega antes da inscrição atrasada.
            if(existente == null) { existente=novaInscricao(id); em.persist(existente); }
            existente.setStatus("CANCELADA"); em.flush(); return dto(m);
        }
        if(existente != null || !"ABERTA".equals(m.getEstado()) || ocupadas(id)>=m.getCapacidade())
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Inscrição indisponível: cancelada, encerrada ou sem vagas.");
        var i=novaInscricao(id); em.persist(i); em.flush(); return dto(m);
    }
    @Transactional(readOnly=true)
    public Mentoria intencao(String chave) {
        acesso.perfil();
        if (!"mentoras".equals(acesso.atual().role())) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return repository.findByIdMentoraAndRequisicaoId(acesso.atual().id(), chave).orElse(null);
    }

    @Transactional
    public Mentoria criar(ConteudoEntrada entrada) {
        ParticipacaoSegura.titular(em, acesso);
        var usuario=acesso.atual();
        if (!usuario.role().equals("mentoras")) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        em.find(Perfil.class, acesso.perfil().getId(), LockModeType.PESSIMISTIC_WRITE);
        var anterior=repository.findByIdMentoraAndRequisicaoId(usuario.id(), entrada.requisicaoId());
        var titulo=entrada.titulo().strip();
        var descricao=entrada.descricaoNormalizada();
        var especifico=entrada.area() == null ? "" : entrada.area().strip();
        if (anterior.isPresent()) {
            var item=anterior.get();
            if (!Objects.equals(item.getTitulo(),titulo) || !Objects.equals(item.getDescricao(),descricao)
                || !Objects.equals(item.getFormato(),entrada.formato()) || !Objects.equals(item.getArea(),especifico))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Envio já gravado com outros dados. Consulte a lista.");
            return item;
        }
        var item=new Mentoria();
        item.setIdMentora(usuario.id()); item.setRequisicaoId(entrada.requisicaoId());
        item.setTitulo(titulo); item.setDescricao(descricao); item.setFormato(entrada.formato()); item.setArea(especifico);
        item.setProgresso(0);
        return repository.saveAndFlush(item);
    }
}
