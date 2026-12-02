package com.solucao.hipatec.service;

import com.solucao.hipatec.config.Acesso;
import com.solucao.hipatec.dto.*;
import com.solucao.hipatec.model.*;
import com.solucao.hipatec.repository.EventoRepository;
import jakarta.persistence.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class EventoService {
    private final EventoRepository repository;
    private final Acesso acesso;
    @PersistenceContext private EntityManager em;
    public EventoService(EventoRepository repository, Acesso acesso) {
        this.repository = repository; this.acesso = acesso;
    }
    private Integer dono() {
        if (!Set.of("estudantes", "mentoras").contains(acesso.atual().role()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return acesso.perfil().getId();
    }
    public static class EntradaInvalida extends RuntimeException {
        public final String campo;
        public EntradaInvalida(String campo, String mensagem) { super(mensagem); this.campo = campo; }
    }
    public static class ConflitoEdicao extends ResponseStatusException {
        public final String codigo;
        public ConflitoEdicao(String codigo, String mensagem) {
            super(HttpStatus.CONFLICT, mensagem); this.codigo = codigo;
        }
    }
    private String texto(String valor, String campo, int limite, boolean obrigatorio) {
        String texto = valor == null ? "" : valor.strip();
        if ((obrigatorio && texto.isEmpty()) || texto.length() > limite)
            throw new EntradaInvalida(campo, "Informe " + campo + " com " + (obrigatorio ? "1" : "0") + " a " + limite + " caracteres.");
        return texto;
    }
    private LocalDate data(String valor, String campo) {
        try {
            if (valor == null || !valor.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) throw new IllegalArgumentException();
            LocalDate data = LocalDate.parse(valor);
            if (data.getYear() < 2000 || data.getYear() > 2100) throw new IllegalArgumentException();
            return data;
        } catch (RuntimeException e) { throw new EntradaInvalida(campo, "Informe uma data válida entre 2000 e 2100."); }
    }
    @Transactional
    public EventoDTO criar(EventoEntrada entrada) {
        ParticipacaoSegura.titular(em, acesso);
        Integer dono = dono();
        var evento = new Evento();
        preencher(evento, entrada);
        try {
            if (entrada.requisicaoId() == null || !UUID.fromString(entrada.requisicaoId()).toString().equals(entrada.requisicaoId())) throw new IllegalArgumentException();
        } catch (RuntimeException e) { throw new EntradaInvalida("requisicaoId", "Identificador de envio inválido."); }
        evento.setRequisicaoId(entrada.requisicaoId());
        evento.setProprietarioPerfilId(dono);
        // Serializa retries do mesmo perfil entre processos; a UNIQUE também protege a tabela.
        em.find(Perfil.class, dono, LockModeType.PESSIMISTIC_WRITE);
        var anterior = repository.findByProprietarioPerfilIdAndRequisicaoId(dono, entrada.requisicaoId());
        if (anterior.isPresent()) {
            var existente = anterior.get();
            boolean mesmoConteudo = existente.getTitulo().equals(evento.getTitulo())
                && existente.getData().equals(evento.getData())
                && Objects.equals(existente.getHorario(), evento.getHorario())
                && existente.getLocal().equals(evento.getLocal())
                && existente.getDescricao().equals(evento.getDescricao())
                && existente.getVisibilidade().equals(evento.getVisibilidade())
                && existente.getModoCapacidade().equals(evento.getModoCapacidade())
                && existente.getCapacidade().equals(evento.getCapacidade());
            if (!mesmoConteudo)
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Este envio já foi gravado com outros dados. Consulte a agenda antes de criar outro evento.");
            return dto(existente, dono);
        }
        return dto(repository.saveAndFlush(evento), dono);
    }
    private void preencher(Evento evento, EventoEntrada entrada) {
        evento.setHorario(null);
        evento.setTitulo(texto(entrada.titulo(), "titulo", 160, true));
        evento.setLocal(texto(entrada.local(), "local", 1000, false));
        evento.setDescricao(texto(entrada.descricao(), "descricao", 4000, false));
        evento.setData(data(entrada.data(), "data"));
        if (entrada.horario() != null && !entrada.horario().isEmpty()) {
            try {
                if (!entrada.horario().matches("[0-9]{2}:[0-9]{2}")) throw new IllegalArgumentException();
                evento.setHorario(LocalTime.parse(entrada.horario()));
                if (ZoneId.of(evento.getFuso()).getRules().getValidOffsets(evento.getData().atTime(evento.getHorario())).size() != 1)
                    throw new IllegalArgumentException();
            } catch (RuntimeException e) { throw new EntradaInvalida("horario", "Informe um horário válido e não ambíguo em America/Sao_Paulo (HH:mm)."); }
        }
        if (!Set.of("PRIVADO", "PUBLICO").contains(Objects.toString(entrada.visibilidade(), "")))
            throw new EntradaInvalida("visibilidade", "Escolha Privado ou Público.");
        if (entrada.visibilidade().equals("PUBLICO") && !acesso.atual().role().equals("mentoras"))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Estudantes só podem criar eventos privados.");
        evento.setVisibilidade(entrada.visibilidade());
        definirCapacidade(evento, entrada.modoCapacidade(), entrada.capacidade());
        if ("PRIVADO".equals(evento.getVisibilidade()) && !"FECHADA".equals(evento.getModoCapacidade()))
            throw new EntradaInvalida("modoCapacidade", "Eventos privados não recebem inscrições.");
    }

    @Transactional
    public EventoDTO editar(Long id, EventoEdicao entrada) {
        ParticipacaoSegura.titular(em, acesso);
        var perfil = dono();
        var evento = travar(id, perfil);
        if (!evento.getProprietarioPerfilId().equals(perfil))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if (entrada.versao() == null || !Objects.equals(evento.getVersao(), entrada.versao()))
            throw new ConflitoEdicao("VERSAO_CONCORRENTE", "Evento alterado. Atualize a versão antes de editar.");
        var inscricoes = inscricoes(id);
        long ativas = "CANCELADO".equals(evento.getEstado()) ? 0 : inscricoes.stream().filter(i -> "ATIVA".equals(i.getStatus())).count();
        // Não esconder o evento de quem tem histórico de participação, inclusive cancelada.
        if ("PUBLICO".equals(evento.getVisibilidade()) && "PRIVADO".equals(entrada.visibilidade()) && !inscricoes.isEmpty())
            throw new ConflitoEdicao("VISIBILIDADE_COM_HISTORICO", "Este evento possui participações. Preserve a visibilidade pública.");
        preencher(evento, new EventoEntrada(entrada.titulo(), entrada.data(), entrada.horario(), entrada.local(),
            entrada.descricao(), entrada.visibilidade(), evento.getRequisicaoId(), entrada.modoCapacidade(), entrada.capacidade()));
        if ("LIMITADA".equals(evento.getModoCapacidade()) && evento.getCapacidade() < ativas)
            throw new ConflitoEdicao("CAPACIDADE_INSUFICIENTE", "Capacidade menor que as inscrições. Ninguém foi removido.");
        // Estado, titular, intenção original e inscrições nunca são substituídos pela edição.
        em.flush();
        return dto(evento, perfil);
    }

    @Transactional(readOnly = true)
    public List<EventoDTO> listar(String de, String ate) {
        Integer dono = dono();
        var inicio = data(de, "de"); var fim = data(ate, "ate");
        if (fim.isBefore(inicio) || ChronoUnit.DAYS.between(inicio, fim) > 366)
            throw new EntradaInvalida("ate", "Consulte um intervalo de até 366 dias, com fim igual ou posterior ao início.");
        var lista=repository.listar(dono,inicio,fim);
        if(lista.isEmpty()) return List.of();
        var inscricoes=em.createQuery("from InscricaoEvento where eventoId in :ids",InscricaoEvento.class)
            .setParameter("ids",lista.stream().map(Evento::getId).toList()).getResultList().stream()
            .collect(java.util.stream.Collectors.groupingBy(InscricaoEvento::getEventoId));
        return lista.stream().map(e -> dto(e,dono,inscricoes.getOrDefault(e.getId(),List.of()))).toList();
    }
    @Transactional(readOnly = true)
    public EventoDTO recuperar(Long id) {
        Integer dono = dono();
        var evento = repository.findById(id).filter(e -> e.getProprietarioPerfilId().equals(dono) || e.getVisibilidade().equals("PUBLICO"))
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        return dto(evento, dono);
    }

    private List<InscricaoEvento> inscricoes(Long id) {
        return em.createQuery("from InscricaoEvento where eventoId = :id", InscricaoEvento.class).setParameter("id",id).getResultList();
    }
    private EventoDTO dto(Evento e, Integer perfil) {
        return dto(e,perfil,inscricoes(e.getId()));
    }
    private EventoDTO dto(Evento e, Integer perfil, List<InscricaoEvento> lista) {
        String status=lista.stream().filter(i -> i.getPerfilId().equals(perfil)).map(InscricaoEvento::getStatus).findFirst().orElse(null);
        if("CANCELADO".equals(e.getEstado()) && "ATIVA".equals(status)) status="CANCELADA_PELO_EVENTO";
        return new EventoDTO(e.getId(),e.getTitulo(),e.getData().toString(),e.getHorario()==null ? null : e.getHorario().toString(),
            e.getLocal(),e.getDescricao(),e.getVisibilidade(),e.getFuso(),e.getCapacidade(),e.getEstado(),e.getVersao(),
            ("CANCELADO".equals(e.getEstado()) ? 0 : lista.stream().filter(i -> "ATIVA".equals(i.getStatus())).count()),status,e.getProprietarioPerfilId().equals(perfil),e.getModoCapacidade(),
            "PUBLICO".equals(e.getVisibilidade()) && "ABERTO".equals(e.getEstado()) && futuro(e)
            && !"FECHADA".equals(e.getModoCapacidade())
            && ("SEM_LIMITE".equals(e.getModoCapacidade()) || lista.stream().filter(i -> "ATIVA".equals(i.getStatus())).count() < e.getCapacidade()));
    }
    @Transactional(readOnly = true)
    public EventoDTO intencao(String chave) {
        Integer perfil = dono();
        return repository.findByProprietarioPerfilIdAndRequisicaoId(perfil, chave).map(e -> dto(e, perfil)).orElse(null);
    }
    private boolean futuro(Evento e) {
        return e.getData().atTime(e.getHorario()==null ? LocalTime.MAX : e.getHorario())
            .atZone(ZoneId.of(e.getFuso())).isAfter(ZonedDateTime.now());
    }
    private void definirCapacidade(Evento e, String modo, java.math.BigDecimal valor) {
        Integer quantidade = null;
        try { if (valor != null) quantidade = valor.intValueExact(); }
        catch (ArithmeticException ex) { throw new EntradaInvalida("capacidade", "Informe uma quantidade inteira de vagas."); }
        // Clientes legados: zero/ausência continuam fechados, nunca ilimitados.
        if (modo == null) modo = quantidade == null || quantidade == 0 ? "FECHADA" : "LIMITADA";
        if (!Set.of("LIMITADA", "SEM_LIMITE", "FECHADA").contains(modo))
            throw new EntradaInvalida("modoCapacidade", "Escolha o modo de inscrições.");
        if ("LIMITADA".equals(modo)) {
            if (quantidade == null || quantidade < 1 || quantidade > 10000)
                throw new EntradaInvalida("capacidade", "Informe de 1 a 10000 vagas.");
        } else if (quantidade != null && quantidade != 0) {
            throw new EntradaInvalida("capacidade", "Não informe quantidade para inscrições abertas ou fechadas.");
        }
        e.setModoCapacidade(modo); e.setCapacidade("LIMITADA".equals(modo) ? quantidade : 0);
    }
    private Evento travar(Long id, Integer perfil) {
        var e=AdminService.travar(em, Evento.class,id);
        if(e==null || (!e.getProprietarioPerfilId().equals(perfil) && !"PUBLICO".equals(e.getVisibilidade())))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return e;
    }
    @Transactional
    public EventoDTO capacidade(Long id, EventoCapacidade entrada) {
        ParticipacaoSegura.titular(em, acesso); var perfil=dono(); var e=travar(id,perfil);
        if(!e.getProprietarioPerfilId().equals(perfil)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if(!"PUBLICO".equals(e.getVisibilidade()) || !"ABERTO".equals(e.getEstado())) throw new ResponseStatusException(HttpStatus.CONFLICT);
        if(!Objects.equals(e.getVersao(),entrada.versao())) throw new ResponseStatusException(HttpStatus.CONFLICT,"Evento alterado. Atualize a lista.");
        definirCapacidade(e, entrada.modoCapacidade(), entrada.capacidade());
        if("LIMITADA".equals(e.getModoCapacidade()) && e.getCapacidade()<inscricoes(id).stream().filter(i -> "ATIVA".equals(i.getStatus())).count())
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Capacidade menor que as inscrições ativas. Ninguém foi removido.");
        em.flush(); return dto(e,perfil);
    }
    @Transactional
    public EventoDTO cancelar(Long id) {
        ParticipacaoSegura.titular(em, acesso); var perfil=dono(); var e=travar(id,perfil);
        if(!e.getProprietarioPerfilId().equals(perfil)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        e.setEstado("CANCELADO"); em.flush(); return dto(e,perfil);
    }
    @Transactional
    public EventoDTO participar(Long id, String status) {
        ParticipacaoSegura.titular(em, acesso); var perfil=dono(); var e=travar(id,perfil);
        if(e.getProprietarioPerfilId().equals(perfil) || !"PUBLICO".equals(e.getVisibilidade())) throw new ResponseStatusException(HttpStatus.CONFLICT,"A dona não se inscreve; eventos privados não recebem inscrições.");
        var lista=inscricoes(id);
        var existente=lista.stream().filter(i -> i.getPerfilId().equals(perfil)).findFirst().orElse(null);
        if(existente!=null && existente.getStatus().equals(status)) return dto(e,perfil);
        if("CANCELADA".equals(status)) {
            if(existente==null) { existente=new InscricaoEvento(); existente.setEventoId(id); existente.setPerfilId(perfil); em.persist(existente); }
            existente.setStatus(status); em.flush(); return dto(e,perfil);
        }
        if(existente!=null || !"ABERTO".equals(e.getEstado()) || !futuro(e) || "FECHADA".equals(e.getModoCapacidade())
            || ("LIMITADA".equals(e.getModoCapacidade()) && lista.stream().filter(i -> "ATIVA".equals(i.getStatus())).count()>=e.getCapacidade()))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Inscrição indisponível: cancelada, evento iniciado ou sem vagas.");
        var i=new InscricaoEvento(); i.setEventoId(id); i.setPerfilId(perfil); em.persist(i); em.flush(); return dto(e,perfil);
    }
}
