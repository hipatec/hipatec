package com.solucao.hipatec.dto;
import jakarta.validation.constraints.*;
public record EventoCapacidade(@Min(0) @Max(10000) java.math.BigDecimal capacidade, @NotNull Long versao, String modoCapacidade) {}
