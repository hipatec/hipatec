package com.solucao.hipatec.dto;
import java.util.List;
public record CursoDetalhe(Integer id, Integer idMentora, String titulo, String descricao,
 String instituicao, String formato, String requisicaoId, Long versao, boolean publicado, boolean dona,
 boolean inscrita, int totalAulas, int concluidas, Integer continuarAulaId, List<Modulo> modulos,String capaRevisao) {
 public record Modulo(Integer id, String titulo, int ordem, List<Aula> aulas) {}
 public record Aula(Integer id, String titulo, int ordem, String tipo, String texto, String link, boolean concluida) {}
}
