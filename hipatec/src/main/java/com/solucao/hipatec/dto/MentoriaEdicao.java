package com.solucao.hipatec.dto;
import jakarta.validation.constraints.*;
import java.time.LocalDateTime;
public record MentoriaEdicao(@NotBlank @Size(max=160) String titulo, @Size(max=4000) String descricao,
    @Size(max=160) String area, @NotNull @Pattern(regexp="Online|Presencial|Híbrido") String formato,
    @NotNull @Min(0) @Max(10000) Integer capacidade, @NotNull Long versao,
    LocalDateTime encontro, @Size(max=1000) String linkEncontro, @Size(max=1000) String linkGravacao) {}
