package com.solucao.hipatec.dto;
import jakarta.validation.constraints.*;
public record ParticipacaoEntrada(@NotNull @Pattern(regexp="ATIVA|CANCELADA") String status) {}
