package com.solucao.hipatec.dto;

import com.solucao.hipatec.model.Curso;

/** Projeção interna sem bytes da capa; o contrato público continua CursoResumo. */
public record CursoCatalogo(Integer id, Integer idMentora, String titulo, String descricao,
        String instituicao, String formato, String requisicaoId, Long versao, boolean publicado, String capaRevisao) {
    public CursoCatalogo(Curso c) {
        this(c.getId(),c.getIdMentora(),c.getTitulo(),c.getDescricao(),c.getInstituicao(),c.getFormato(),
            c.getRequisicaoId(),c.getVersao(),c.isPublicado(),c.getCapaRevisao());
    }
}
