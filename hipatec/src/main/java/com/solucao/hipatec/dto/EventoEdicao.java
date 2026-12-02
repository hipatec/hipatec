package com.solucao.hipatec.dto;

public record EventoEdicao(String titulo, String data, String horario, String local,
        String descricao, String visibilidade, String modoCapacidade,
        java.math.BigDecimal capacidade, Long versao) {}
