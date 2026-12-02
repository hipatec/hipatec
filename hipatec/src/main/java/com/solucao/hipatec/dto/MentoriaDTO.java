package com.solucao.hipatec.dto;
import java.time.LocalDateTime;
public record MentoriaDTO(Integer id, Integer idMentora, String titulo, String descricao, String area,
 String formato, Integer capacidade, long participantes, String estado, Long versao, String participacao,
 boolean minha, LocalDateTime encontro, String linkEncontro, String linkGravacao,String capaRevisao) {}
