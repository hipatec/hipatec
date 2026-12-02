package com.solucao.hipatec.service;

import com.solucao.hipatec.config.Acesso;
import com.solucao.hipatec.model.*;
import com.solucao.hipatec.repository.*;
import jakarta.persistence.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

@Service
public class AdminService {
    public record Historico(String acao, String motivo, Integer administradorId, Instant em) {}
    public record MentoraAdmin(Integer id, String nome, String email, String situacao, Instant dataCadastro, List<Historico> historico) {}

    private final Acesso acesso;
    private final AdministradorRepository admins;
    private final MentoraRepository mentoras;
    private final DecisaoMentoraRepository decisoes;
    private final DenunciaRepository denuncias;
    private final ModeracaoRepository moderacoes;
    private final ObjectProvider<PostService> posts;
    private final BCryptPasswordEncoder encoder;
    private final org.springframework.transaction.support.TransactionTemplate tx;
    @PersistenceContext private EntityManager em;

    public AdminService(Acesso acesso, AdministradorRepository admins, MentoraRepository mentoras, DecisaoMentoraRepository decisoes,
            DenunciaRepository denuncias, ModeracaoRepository moderacoes, ObjectProvider<PostService> posts, BCryptPasswordEncoder encoder,
            org.springframework.transaction.PlatformTransactionManager transacoes) {
        this.tx = new org.springframework.transaction.support.TransactionTemplate(transacoes);
        this.tx.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.acesso = acesso; this.admins = admins; this.mentoras = mentoras; this.decisoes = decisoes;
        this.denuncias = denuncias; this.moderacoes = moderacoes; this.posts = posts; this.encoder = encoder;
    }

    static String hash(String armazenado) {
        return armazenado != null && armazenado.startsWith("{bcrypt}") ? armazenado.substring(8) : armazenado;
    }

    public Administrador login(String email, String senha) {
        var contas = admins.findByEmailIgnoreCase(email == null ? "" : email.trim());
        if (contas.size() != 1 || !Boolean.TRUE.equals(contas.get(0).getAtivo()) || senha == null
                || senha.getBytes(StandardCharsets.UTF_8).length > 72 || !encoder.matches(senha, hash(contas.get(0).getSenha())))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "E-mail, usuário ou senha inválidos.");
        return contas.get(0);
    }

    // Segunda barreira além do filtro /admin/** (ROLE_ADMIN): papel e conta ativa vêm da sessão revalidada.
    private Integer ator() {
        var usuario = acesso.atual();
        if (!"administradores".equals(usuario.role())) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return usuario.id();
    }

    private static String motivo(String valor, boolean obrigatorio) {
        var texto = valor == null ? "" : valor.trim();
        if ((obrigatorio && texto.isEmpty()) || texto.length() > 500)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Informe um motivo de até 500 caracteres.");
        return texto.isEmpty() ? null : texto;
    }

    public static String situacao(Mentora mentora, List<DecisaoMentora> historico) {
        if (Boolean.TRUE.equals(mentora.getAprovada())) return "APROVADA";
        if (historico.isEmpty()) return "PENDENTE";
        return switch (historico.get(0).getAcao()) {
            case "RECUSAR" -> "RECUSADA";
            default -> "REVOGADA"; // REVOGAR, ou APROVAR desfeito fora da aplicação
        };
    }

    // shortcut: carrega mentoras e trilha inteiras; paginar quando passar de alguns milhares de cadastros.
    @Transactional(readOnly = true)
    public List<MentoraAdmin> mentoras() {
        ator();
        var porMentora = decisoes.findAllByOrderByIdDesc().stream()
                .collect(Collectors.groupingBy(DecisaoMentora::getMentoraId, LinkedHashMap::new, Collectors.toList()));
        return mentoras.findAll().stream().map(m -> {
            var historico = porMentora.getOrDefault(m.getId(), List.of());
            return new MentoraAdmin(m.getId(), m.getNome(), m.getEmail(), situacao(m, historico), m.getDataCadastro(),
                    historico.stream().map(d -> new Historico(d.getAcao(), d.getMotivo(), d.getAdministradorId(), d.getCriadoEm())).toList());
        }).sorted(Comparator.comparing((MentoraAdmin m) -> !"PENDENTE".equals(m.situacao())).thenComparing(MentoraAdmin::id)).toList();
    }

    @Transactional
    public MentoraAdmin decidirMentora(Integer id, String acao, String motivoInformado) {
        var admin = ator();
        if (!Set.of("APROVAR", "RECUSAR", "REVOGAR").contains(Objects.toString(acao, "")))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ação inválida.");
        var texto = motivo(motivoInformado, !"APROVAR".equals(acao));
        // Trava a conta: decisões concorrentes são serializadas e cada uma revalida o estado já gravado.
        var mentora = travar(em, Mentora.class, id);
        if (mentora == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Mentora não encontrada.");
        var atual = situacao(mentora, decisoes.findByMentoraIdOrderByIdDesc(id));
        var destino = switch (acao) { case "APROVAR" -> "APROVADA"; case "RECUSAR" -> "RECUSADA"; default -> "REVOGADA"; };
        if (!atual.equals(destino)) {
            boolean permitido = switch (acao) {
                case "APROVAR" -> true;
                case "RECUSAR" -> atual.equals("PENDENTE");
                default -> atual.equals("APROVADA");
            };
            if (!permitido)
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Situação atual: " + atual + ". Atualize a lista antes de decidir.");
            mentora.setAprovada("APROVAR".equals(acao)); // revogar/recusar invalida sessões abertas na próxima requisição
            var decisao = new DecisaoMentora();
            decisao.setMentoraId(id); decisao.setAdministradorId(admin); decisao.setAcao(acao); decisao.setMotivo(texto);
            decisoes.saveAndFlush(decisao);
        }
        // Mesmo destino já gravado: idempotente, sem nova linha na trilha.
        var historico = decisoes.findByMentoraIdOrderByIdDesc(id);
        return new MentoraAdmin(mentora.getId(), mentora.getNome(), mentora.getEmail(), situacao(mentora, historico), mentora.getDataCadastro(),
                historico.stream().map(d -> new Historico(d.getAcao(), d.getMotivo(), d.getAdministradorId(), d.getCriadoEm())).toList());
    }

    @Transactional(readOnly = true)
    public List<Denuncia> denuncias() {
        ator();
        return denuncias.findAllByOrderByIdDesc();
    }

    @Transactional(readOnly = true)
    public List<Moderacao> moderacoes() {
        ator();
        return moderacoes.findAllByOrderByIdDesc();
    }

    /*
     * Remoção em etapas, cada uma com sua própria transação SQL curta:
     * 1) intenção + evidência confirmadas (status PENDENTE) ANTES de tocar o RTDB;
     * 2) remoção no RTDB (idempotente; 404 = já não publicado);
     * 3) conclusão (CONCLUIDA e decisão da denúncia).
     * Falha em 2 ou 3 deixa a intenção PENDENTE e durável; repetir o mesmo pedido retoma de 2.
     */
    public Denuncia decidirDenuncia(Long id, String decisao, String justificativa) {
        var admin = ator();
        var resultado = "REMOVER".equals(decisao) ? "REMOVIDO" : "MANTER".equals(decisao) ? "MANTIDO" : null;
        if (resultado == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Decisão inválida.");
        var texto = motivo(justificativa, true);
        if (resultado.equals("MANTIDO")) return tx.execute(st -> {
            var d = travarDenuncia(id);
            if (!"PENDENTE".equals(d.getStatus())) return jaDecidida(d, resultado);
            if (moderacoes.findByPostIdAndComentarioId(d.getPostId(), d.getComentarioId()).isPresent())
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Este conteúdo tem uma intenção de remoção registrada. Retome a remoção para concluir.");
            decidir(d, resultado, admin, texto);
            return d;
        });
        var lida = denuncias.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Denúncia não encontrada."));
        var evidencia = lida.getEvidencia();
        var autor = lida.getAutorPerfilId();
        if (evidenciaIncompleta(evidencia) && "PENDENTE".equals(lida.getStatus()) && moderacoes.findByPostIdAndComentarioId(lida.getPostId(), lida.getComentarioId()).isEmpty()) { // denúncia antiga sem cópia: captura antes de remover
            var copia = capturar(lida.getPostId(), lida.getComentarioId());
            evidencia = copia.evidencia(); autor = copia.autor();
        }
        final String ev = evidencia; final Integer au = autor;
        var intencao = repetirSeConcorrente(() -> tx.execute(st -> {
            // Ordem única: moderação antes das denúncias, também na conclusão.
            // A transação inteira reverte se a denúncia já tiver decisão incompatível.
            var m = intencao(admin, lida.getPostId(), lida.getComentarioId(), texto, id, ev, au);
            m = travar(em, Moderacao.class, m.getId());
            var d = travarDenuncia(id);
            if (!"PENDENTE".equals(d.getStatus())) { jaDecidida(d, resultado); return null; }
            if (d.getRemocaoModeracaoId() == null) {
                d.setRemocaoModeracaoId(m.getId());
                d.setRemocaoSolicitadaPor(admin); d.setRemocaoSolicitadaEm(Instant.now());
                d.setRemocaoJustificativa(texto);
                if (d.getEvidencia() == null) { d.setEvidencia(ev); d.setAutorPerfilId(au); }
            }
            // Uma nova decisão precisa continuar visível para retomada mesmo se M já concluiu.
            m.setStatus("PENDENTE");
            return m;
        }));
        if (intencao == null) return denuncias.findById(id).orElseThrow();
        remover(intencao);
        return tx.execute(st -> {
            concluir(intencao.getId());
            // A conclusão já travou/alterou a entidade; refresh aqui descartaria o estado não flushado.
            return denuncias.findById(id).orElseThrow();
        });
    }

    public Moderacao moderar(String postId, String comentarioId, String motivoInformado) {
        var admin = ator();
        var texto = motivo(motivoInformado, true);
        var comentario = comentarioId == null ? "" : comentarioId.trim();
        if (postId == null || !postId.matches("[A-Za-z0-9_-]{1,150}") || (!comentario.isEmpty() && !comentario.matches("[A-Za-z0-9_-]{1,150}")))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Alvo inválido.");
        var anterior = moderacoes.findByPostIdAndComentarioId(postId, comentario);
        Moderacao intencao;
        if (anterior.isPresent()) intencao = anterior.get(); // retry: mantém evidência, ator e motivo originais
        else {
            Copia copia;
            try { copia = capturar(postId, comentario); }
            catch (ResponseStatusException e) {
                // Outro pedido pode ter confirmado a intenção e removido enquanto este lia o conteúdo.
                if (e.getStatusCode().value() != 404) throw e;
                var concorrente = moderacoes.findByPostIdAndComentarioId(postId, comentario);
                if (concorrente.isEmpty()) throw e;
                return moderar(postId, comentario, motivoInformado);
            }
            final Copia capturada = copia;
            intencao = repetirSeConcorrente(() -> tx.execute(st -> intencao(admin, postId, comentario, texto, null, capturada.evidencia(), capturada.autor())));
        }
        // Reaplicar também CONCLUIDA repara estados deixados por versões antigas
        // (comentário ressuscitado ou denúncia ainda pendente), sem substituir a evidência.
        remover(intencao);
        final Long idIntencao = intencao.getId();
        return tx.execute(st -> concluir(idIntencao));
    }

    private Denuncia travarDenuncia(Long id) {
        var d = travar(em, Denuncia.class, id);
        if (d == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Denúncia não encontrada.");
        return d;
    }

    // Open-in-view mantém um contexto JPA por requisição: find(..., LOCK) sobre entidade já carregada trava a linha
    // mas devolve o estado antigo. refresh com trava relê o valor confirmado depois de obter a trava.
    static <T> T travar(EntityManager em, Class<T> tipo, Object id) {
        var entidade = em.find(tipo, id);
        if (entidade != null) {
            try { em.refresh(entidade, LockModeType.PESSIMISTIC_WRITE); }
            catch (EntityNotFoundException e) { return null; } // outra exclusão confirmou enquanto aguardava a trava
        }
        return entidade;
    }

    private static Denuncia jaDecidida(Denuncia d, String resultado) {
        if (resultado.equals(d.getDecisao())) return d;
        throw new ResponseStatusException(HttpStatus.CONFLICT, "Denúncia já decidida.");
    }

    private static void decidir(Denuncia d, String resultado, Integer admin, String texto) {
        d.setStatus("ANALISADA"); d.setDecisao(resultado); d.setDecididoPor(admin);
        d.setDecididoEm(Instant.now()); d.setJustificativa(texto);
    }

    private Moderacao intencao(Integer admin, String postId, String comentario, String motivo, Long denuncia, String evidencia, Integer autor) {
        var anterior = moderacoes.findByPostIdAndComentarioId(postId, comentario);
        if (anterior.isPresent()) return anterior.get();
        var registro = new Moderacao();
        registro.setAdministradorId(admin); registro.setPostId(postId); registro.setComentarioId(comentario); registro.setDenunciaId(denuncia);
        registro.setMotivo(motivo); registro.setEvidencia(evidencia); registro.setAutorPerfilId(autor);
        return moderacoes.saveAndFlush(registro);
    }

    // Dois pedidos simultâneos para o mesmo alvo: o segundo esbarra no UNIQUE e reaproveita a intenção do primeiro.
    private <T> T repetirSeConcorrente(java.util.function.Supplier<T> etapa) {
        try { return etapa.get(); }
        catch (org.springframework.dao.DataIntegrityViolationException e) { return etapa.get(); }
    }

    private Moderacao concluir(Long id) {
        var m = travar(em, Moderacao.class, id);
        // Compatibilidade com intenções anteriores à migração: somente o vínculo conhecido,
        // nunca inferir que outras denúncias do alvo tenham recebido uma decisão.
        if (m.getDenunciaId() != null) {
            var antiga = travarDenuncia(m.getDenunciaId());
            if (antiga.getRemocaoModeracaoId() == null) {
                antiga.setRemocaoModeracaoId(id);
                antiga.setRemocaoSolicitadaPor(m.getAdministradorId());
                antiga.setRemocaoSolicitadaEm(m.getCriadoEm());
                antiga.setRemocaoJustificativa(m.getMotivo());
            }
        }
        for (var vinculada : denuncias.findByRemocaoModeracaoIdOrderByIdAsc(id)) {
            var d = travarDenuncia(vinculada.getId());
            if ("PENDENTE".equals(d.getStatus()))
                decidir(d, "REMOVIDO", d.getRemocaoSolicitadaPor(), d.getRemocaoJustificativa());
            else jaDecidida(d, "REMOVIDO");
        }
        m.setStatus("CONCLUIDA");
        if (m.getConcluidoEm() == null) m.setConcluidoEm(Instant.now());
        return m;
    }

    private PostService servico() {
        var servico = posts.getIfAvailable();
        if (servico == null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Publicações indisponíveis.");
        return servico;
    }

    private void remover(Moderacao m) {
        // Intenções antigas podem conter apenas trecho+hash. Preserve esse histórico e confirme
        // uma captura integral suplementar no SQL antes de repetir qualquer remoção.
        if (evidenciaIncompleta(m.getEvidencia()) && evidenciaIncompleta(m.getEvidenciaIntegral())) {
            Copia copia;
            try { copia = capturar(m.getPostId(), m.getComentarioId()); }
            catch (ResponseStatusException e) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Evidência histórica incompleta. Não foi possível recuperar a cópia integral; remoção bloqueada.", e);
            }
            tx.executeWithoutResult(st -> {
                var registro = travar(em, Moderacao.class, m.getId());
                if (evidenciaIncompleta(registro.getEvidenciaIntegral())) registro.setEvidenciaIntegral(copia.evidencia());
                em.flush();
            });
        }
        try {
            if (m.getComentarioId().isEmpty()) servico().moderarPost(m.getPostId());
            else servico().moderarComentario(m.getPostId(), m.getComentarioId());
        } catch (ResponseStatusException e) {
            if (e.getStatusCode().value() != 404) throw e; // 404: já não está publicado; a evidência está guardada
        } catch (Exception e) { // inclui ExecutionException/TimeoutException/InterruptedException do SDK
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Remoção não confirmada pelo provedor. A evidência ficou registrada; repita a ação para concluir.", e);
        }
    }

    private boolean evidenciaIncompleta(String evidencia) {
        if (evidencia == null) return true;
        try { return new ObjectMapper().readTree(evidencia).findValues("conteudoTruncado").stream().anyMatch(n -> n.asBoolean()); }
        catch (Exception e) { return true; }
    }

    private record Copia(String evidencia, Integer autor) {}

    private Copia capturar(String postId, String comentario) {
        try {
            var servico = servico();
            var post = servico.recuperar(postId);
            var copia = new LinkedHashMap<String, Object>();
            copia.put("versao", 1); copia.put("postId", post.getId());
            Integer autor = post.getAutorId();
            String conteudo = post.getConteudo();
            if (!comentario.isEmpty()) {
                var alvo = servico.listarComentarios(postId).stream().filter(c -> comentario.equals(c.getId())).findFirst()
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Comentário não encontrado."));
                copia.put("comentarioId", alvo.getId()); autor = alvo.getAutorId(); conteudo = alvo.getTexto();
                copia.put("dataCriacao", alvo.getDataCriacao());
            } else {
                copia.put("dataCriacao", post.getDataCriacao()); copia.put("imagemUrl", post.getImagemUrl());
                copia.put("imagemHash", post.getImagemHash()); copia.put("repostOriginalId", post.getRepostOriginalId());
            }
            copia.put("autorId", autor);
            copia.put("conteudo", conteudo);
            var mapper = new ObjectMapper();
            String json = mapper.writeValueAsString(copia);
            // TEXT preserva o JSON integral, inclusive escapes e mídia. Falha SQL impede a remoção.
            return new Copia(json, autor);
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Não foi possível ler o conteúdo para registrar a evidência. Nada foi removido.", e);
        }
    }
}
