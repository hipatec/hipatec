package com.solucao.hipatec.dto;
import jakarta.validation.constraints.*;
public record VagaEntrada(
    @NotBlank @Size(max = 255) String empresa,
    @NotBlank @Size(max = 255) String titulo,
    @NotBlank @Size(max = 20000) String descricao,
    @Size(max = 40) String modalidade,
    @Size(max = 255) String local,
    @NotBlank @Size(max = 100) @Pattern(regexp = "[^\\p{Cc}\\p{Cf}]*") String pais,
    @Size(max = 100) @Pattern(regexp = "[^\\p{Cc}\\p{Cf}]*") String estado,
    @NotBlank @Size(max = 100) @Pattern(regexp = "[^\\p{Cc}\\p{Cf}]*") String cidade,
    @Size(max = 100) String area,
    @Size(max = 100) String formacao,
    @Size(max = 50) String senioridade,
    @Size(max = 255) String idiomas,
    @Size(max = 50) String contrato,
    @Size(max = 1000) String url
) {}
