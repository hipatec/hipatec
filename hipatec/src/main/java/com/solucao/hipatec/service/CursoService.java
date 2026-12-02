package com.solucao.hipatec.service;

import com.solucao.hipatec.config.Acesso;
import com.solucao.hipatec.dto.*;
import com.solucao.hipatec.model.*;
import com.solucao.hipatec.repository.CursoRepository;
import jakarta.persistence.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@org.springframework.context.annotation.Import(MaterialUploadStorage.class)
@Service
public class CursoService {
    private static final String CATALOGO = "select new com.solucao.hipatec.dto.CursoCatalogo(c.id,c.idMentora,c.titulo,c.descricao,c.instituicao,c.formato,c.requisicaoId,c.versao,c.publicado,c.capaRevisao) from Curso c";
    @org.springframework.beans.factory.annotation.Value("${hipatec.materiais.diretorio:}") private String diretorioMateriais;
    private final CursoRepository repository;
    private final Acesso acesso;
    @org.springframework.beans.factory.annotation.Autowired private MaterialUploadStorage uploads;
    @PersistenceContext private EntityManager em;
    public CursoService(CursoRepository repository, Acesso acesso) { this.repository=repository; this.acesso=acesso; }
    @Transactional(readOnly=true)
    public List<CursoResumo> listar() {
        acesso.perfil(); var u=acesso.atual();
        return em.createQuery(CATALOGO + " where c.publicado=true or (:mentora=true and c.idMentora=:id)",CursoCatalogo.class)
            .setParameter("mentora","mentoras".equals(u.role())).setParameter("id",u.id())
            .getResultList().stream().map(this::resumo).toList();
    }
    @Transactional(readOnly=true)
    public List<CursoResumo> minhas() {
        acesso.perfil(); var u=acesso.atual();
        if (!aprendiz()) return List.of();
        return em.createQuery(CATALOGO + " where c.id in (select cursoId from InscricaoCurso where " + colunaAprendiz() + "=:id)",CursoCatalogo.class)
            .setParameter("id",u.id()).getResultList().stream().map(this::resumo).toList();
    }
    private boolean dona(Curso c) { return acesso.proprio("mentoras",c.getIdMentora()); }
    private boolean aprendiz() { return Set.of("estudantes", "mentoras").contains(acesso.atual().role()); }
    // Coluna escolhida exclusivamente pelo papel autenticado; IDs de tabelas distintas nunca se misturam.
    private String colunaAprendiz() { return "mentoras".equals(acesso.atual().role()) ? "mentoraId" : "estudanteId"; }
    private boolean inscrita(Integer id) {
        return aprendiz() && em.createQuery("select count(i) from InscricaoCurso i where cursoId=:c and " + colunaAprendiz() + "=:e",Long.class)
            .setParameter("c",id).setParameter("e",acesso.atual().id()).getSingleResult()>0;
    }
    private List<ModuloCurso> modulos(Integer id) {
        return em.createQuery("from ModuloCurso where cursoId=:id order by ordem,id",ModuloCurso.class).setParameter("id",id).getResultList();
    }
    private List<AulaCurso> aulas(Integer id) {
        return em.createQuery("from AulaCurso where moduloId=:id order by ordem,id",AulaCurso.class).setParameter("id",id).getResultList();
    }
    private Curso obter(Integer id, boolean trava) {
        if(trava) ParticipacaoSegura.titular(em,acesso); else acesso.perfil();
        var c=trava ? AdminService.travar(em,Curso.class,id) : em.find(Curso.class,id);
        if(c==null || (!c.isPublicado() && !dona(c) && !inscrita(id))) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return c;
    }
    private CursoDetalhe dto(Curso c) {
        boolean dona=dona(c), inscrita=inscrita(c.getId());
        boolean conteudo=dona || (inscrita && c.isPublicado());
        var feitos= aprendiz() ? new HashSet<>(em.createQuery(
            "select p.aulaId from ProgressoCurso p where " + colunaAprendiz() + "=:id",Integer.class).setParameter("id",acesso.atual().id()).getResultList()) : Set.<Integer>of();
        var lista=modulos(c.getId()).stream().map(m -> new CursoDetalhe.Modulo(m.getId(),m.getTitulo(),m.getOrdem(),
            aulas(m.getId()).stream().map(a -> new CursoDetalhe.Aula(a.getId(),a.getTitulo(),a.getOrdem(),a.getTipo(),conteudo ? a.getTexto():null,conteudo ? a.getLink():null,inscrita && feitos.contains(a.getId()))).toList())).toList();
        var todas=lista.stream().flatMap(m -> m.aulas().stream()).toList();
        var continuar=todas.stream().filter(a -> !a.concluida()).map(CursoDetalhe.Aula::id).findFirst().orElse(todas.isEmpty()?null:todas.get(0).id());
        return new CursoDetalhe(c.getId(),c.getIdMentora(),c.getTitulo(),c.getDescricao(),c.getInstituicao(),c.getFormato(),c.getRequisicaoId(),c.getVersao(),c.isPublicado(),dona,inscrita,todas.size(),(int)todas.stream().filter(CursoDetalhe.Aula::concluida).count(),continuar,lista,c.getCapaRevisao());
    }
    @Transactional(readOnly=true) public CursoResumo apresentacao(Integer id) { return resumo(obter(id,false)); }
    @Transactional(readOnly=true) public CursoDetalhe detalhe(Integer id) {
        var c=obter(id,false);
        if(!dona(c) && !(c.isPublicado() && inscrita(id))) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return dto(c);
    }
    private CursoResumo resumo(Curso c) { return resumo(new CursoCatalogo(c)); }
    private CursoResumo resumo(CursoCatalogo c) {
        boolean inscrita=inscrita(c.id());
        var feitos=aprendiz() ? new HashSet<>(em.createQuery("select p.aulaId from ProgressoCurso p where " + colunaAprendiz() + "=:id",Integer.class)
            .setParameter("id",acesso.atual().id()).getResultList()) : Set.<Integer>of();
        var lista=modulos(c.id()).stream().map(m -> new CursoResumo.Modulo(m.getId(),m.getTitulo(),m.getOrdem(),
            em.createQuery("select a.id,a.titulo,a.ordem from AulaCurso a where a.moduloId=:id order by a.ordem,a.id",Object[].class)
                .setParameter("id",m.getId()).getResultList().stream().map(a -> new CursoResumo.Aula((Integer)a[0],(String)a[1],(Integer)a[2],inscrita && feitos.contains(a[0]))).toList())).toList();
        var todas=lista.stream().flatMap(m -> m.aulas().stream()).toList();
        var continuar=todas.stream().filter(a -> !a.concluida()).map(CursoResumo.Aula::id).findFirst().orElse(null);
        return new CursoResumo(c.id(),c.idMentora(),c.titulo(),c.descricao(),c.instituicao(),c.formato(),c.requisicaoId(),c.versao(),c.publicado(),acesso.proprio("mentoras",c.idMentora()),inscrita,todas.size(),(int)todas.stream().filter(CursoResumo.Aula::concluida).count(),continuar,lista,c.capaRevisao());
    }
    /** Remove somente o vínculo da titular. Progresso permanece e volta a valer em nova inscrição explícita. */
    @Transactional public void cancelar(Integer id) {
        ParticipacaoSegura.titular(em,acesso);
        var c=AdminService.travar(em,Curso.class,id);
        if(!aprendiz() || (c!=null && dona(c))) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        em.createQuery("delete from InscricaoCurso where cursoId=:c and " + colunaAprendiz() + "=:id")
            .setParameter("c",id).setParameter("id",acesso.atual().id()).executeUpdate();
    }
    @Transactional(readOnly=true)
    public org.springframework.http.ResponseEntity<org.springframework.core.io.Resource> material(Integer id,Integer aulaId) {
        var c=obter(id,false);
        if(!dona(c) && !(c.isPublicado() && inscrita(id))) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var a=em.find(AulaCurso.class,aulaId);
        var m=a==null?null:em.find(ModuloCurso.class,a.getModuloId());
        if(m==null || !id.equals(m.getCursoId())) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if(MaterialUploadStorage.managed(a.getLink())) return org.springframework.http.ResponseEntity.ok()
            .header("Cache-Control","private, no-store").header("X-Content-Type-Options","nosniff")
            .header("Content-Security-Policy","default-src 'none'; sandbox")
            .header("Content-Disposition","inline; filename=\"aula."+("PDF".equals(a.getTipo())?"pdf":"mp4")+"\"")
            .contentType(org.springframework.http.MediaType.parseMediaType("PDF".equals(a.getTipo())?"application/pdf":"video/mp4"))
            .body(uploads.resource(id,a.getLink()));
        return ConteudoAula.material(a,diretorioMateriais,id);
    }
    @Transactional public CursoResumo inscrever(Integer id) {
        var c=obter(id,true);
        if(!aprendiz() || dona(c)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if(inscrita(id)) return resumo(c);
        if(!c.isPublicado()) throw new ResponseStatusException(HttpStatus.CONFLICT,"Curso indisponível.");
        var i=new InscricaoCurso();i.setCursoId(id);if ("mentoras".equals(acesso.atual().role())) i.setMentoraId(acesso.atual().id()); else i.setEstudanteId(acesso.atual().id());em.persist(i);em.flush();return resumo(c);
    }
    @Transactional public CursoDetalhe concluir(Integer id,Integer aulaId,Long versao,boolean conteudoConferido) {
        var c=obter(id,true);
        if(!inscrita(id)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if(!c.isPublicado()) throw new ResponseStatusException(HttpStatus.CONFLICT,"Curso temporariamente indisponível.");
        if(!Objects.equals(c.getVersao(),versao)) throw new ResponseStatusException(HttpStatus.CONFLICT,"O curso mudou. Recarregue e leia o conteúdo atualizado antes de concluir.");
        var a=em.find(AulaCurso.class,aulaId);
        var m=a==null?null:em.find(ModuloCurso.class,a.getModuloId());
        if(m==null || !id.equals(m.getCursoId())) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        ConteudoAula.validarLeitura(a, conteudoConferido);
        var existe=em.createQuery("select count(p) from ProgressoCurso p where aulaId=:a and " + colunaAprendiz() + "=:e",Long.class)
            .setParameter("a",aulaId).setParameter("e",acesso.atual().id()).getSingleResult()>0;
        if(!existe) { var p=new ProgressoCurso();p.setAulaId(aulaId);if ("mentoras".equals(acesso.atual().role())) p.setMentoraId(acesso.atual().id()); else p.setEstudanteId(acesso.atual().id());em.persist(p); }
        em.flush();return dto(c);
    }
    @Transactional public CursoDetalhe editar(Integer id,CursoEdicao entrada) {
        var c=obter(id,true);
        if(!dona(c)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if(!Objects.equals(c.getVersao(),entrada.versao())) throw new ResponseStatusException(HttpStatus.CONFLICT,"O curso mudou. Reabra antes de editar; preserve seu texto.");
        var antigos=modulos(id); var usados=new HashSet<Integer>(); var aulasUsadas=new HashSet<Integer>(); int ordem=0,total=0;
        for(var me:entrada.modulos()) {
            var m=me.id()==null?new ModuloCurso():antigos.stream().filter(x -> x.getId().equals(me.id())).findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST));
            if(me.id()!=null && !usados.add(me.id())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            m.setCursoId(id);m.setTitulo(me.titulo().strip());m.setOrdem(ordem++);if(m.getId()==null) em.persist(m);
            usados.add(m.getId());var anteriores=aulas(m.getId());int pos=0;
            for(var ae:me.aulas()) {
                var a=ae.id()==null?new AulaCurso():anteriores.stream().filter(x -> x.getId().equals(ae.id())).findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST));
                if(ae.id()!=null && !aulasUsadas.add(ae.id())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
                String texto=ae.texto()==null?"":ae.texto().strip(), link=("LEGADO".equals(ae.tipo()) || ConteudoAula.referencia(ae.tipo(),ae.link())) ? ae.link() : ParticipacaoSegura.link(ae.link());
                // Renomear/reordenar não normaliza campos migrados que não foram editados.
                if (ae.texto()!=null && Objects.equals(ae.texto(),a.getTexto())) texto=ae.texto();
                if (Objects.equals(ae.link(),a.getLink())) link=ae.link();
                // Conteúdo legado não é normalizado por uma edição de título/ordem.
                if ("LEGADO".equals(ae.tipo())) { texto=ae.texto(); link=ae.link(); }
                boolean midiaAnterior=a.getId()!=null && Set.of("PDF","VIDEO").contains(ae.tipo())
                    && Objects.equals(ae.tipo(),a.getTipo()) && Objects.equals(texto,a.getTexto()) && Objects.equals(link,a.getLink());
                if(MaterialUploadStorage.managed(link)) uploads.bind(id,c.getIdMentora(),c.getVersao(),link,Objects.equals(a.getLink(),link));
                if(!midiaAnterior) ConteudoAula.validar(ae.tipo(), texto, link, a);
                if(a.getId()!=null && (!Objects.equals(ae.tipo(),a.getTipo()) || !Objects.equals(texto,a.getTexto()) || !Objects.equals(link,a.getLink()))) limparProgresso(a.getId());
                a.setModuloId(m.getId());a.setTitulo(ae.titulo().strip());a.setTipo(ae.tipo());a.setTexto(texto);a.setLink(link);a.setOrdem(pos++);
                if(a.getId()==null) em.persist(a);aulasUsadas.add(a.getId());total++;
            }
            for(var a:anteriores) if(!aulasUsadas.contains(a.getId())) removerAula(a);
        }
        for(var m:antigos) if(!usados.contains(m.getId())) { for(var a:aulas(m.getId())) removerAula(a);em.remove(m); }
        if(entrada.publicado() && (total==0 || entrada.modulos().stream().anyMatch(m -> m.aulas().isEmpty())))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Publique com ao menos uma aula em cada módulo.");
        c.setTitulo(entrada.titulo().strip());c.setDescricao(entrada.descricao()==null?"":entrada.descricao().strip());c.setPublicado(entrada.publicado());
        // A versão também muda quando apenas a estrutura muda.
        c.setVersao(c.getVersao()+1);em.flush();
        return dto(c);
    }
    private void limparProgresso(Integer id) { em.createQuery("delete from ProgressoCurso where aulaId=:id").setParameter("id",id).executeUpdate(); }
    private void removerAula(AulaCurso a) { limparProgresso(a.getId());em.remove(a); }

    @Transactional(readOnly=true)
    public Curso intencao(String chave) {
        acesso.perfil();
        if (!"mentoras".equals(acesso.atual().role())) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return repository.findByIdMentoraAndRequisicaoId(acesso.atual().id(), chave).orElse(null);
    }

    @Transactional
    public Curso criar(ConteudoEntrada entrada) {
        ParticipacaoSegura.titular(em, acesso);
        var usuario=acesso.atual();
        if (!usuario.role().equals("mentoras")) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        em.find(Perfil.class, acesso.perfil().getId(), LockModeType.PESSIMISTIC_WRITE);
        var anterior=repository.findByIdMentoraAndRequisicaoId(usuario.id(), entrada.requisicaoId());
        var titulo=entrada.titulo().strip();
        var descricao=entrada.descricaoNormalizada();
        var especifico=entrada.instituicao() == null ? "" : entrada.instituicao().strip();
        if (anterior.isPresent()) {
            var item=anterior.get();
            if (!Objects.equals(item.getTitulo(),titulo) || !Objects.equals(item.getDescricao(),descricao)
                || !Objects.equals(item.getFormato(),entrada.formato()) || !Objects.equals(item.getInstituicao(),especifico))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Envio já gravado com outros dados. Consulte a lista.");
            return item;
        }
        var item=new Curso();
        item.setIdMentora(usuario.id()); item.setRequisicaoId(entrada.requisicaoId());
        item.setTitulo(titulo); item.setDescricao(descricao); item.setFormato(entrada.formato()); item.setInstituicao(especifico);

        return repository.saveAndFlush(item);
    }
}
