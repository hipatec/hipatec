package com.solucao.hipatec.dto;
import java.time.LocalDateTime;
/** Sem links de encontro/gravação, inclusive para a autora. */
public record MentoriaResumo(Integer id,Integer idMentora,String titulo,String descricao,String area,String formato,
 Integer capacidade,long participantes,String estado,Long versao,String participacao,boolean minha,LocalDateTime encontro,String capaRevisao) {}
