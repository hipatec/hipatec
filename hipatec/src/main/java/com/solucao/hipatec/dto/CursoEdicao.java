package com.solucao.hipatec.dto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
public record CursoEdicao(@NotNull @PositiveOrZero Long versao,
    @NotBlank @Size(max=160) String titulo, @Size(max=4000) String descricao,
    @NotNull Boolean publicado, @NotNull @Size(max=30) List<@Valid Modulo> modulos) {
    public record Modulo(Integer id, @NotBlank @Size(max=160) String titulo,
        @NotNull @Size(max=100) List<@Valid Aula> aulas) {}
    public record Aula(Integer id, @NotBlank @Size(max=160) String titulo,
        @NotNull @Pattern(regexp="TEXTO|PDF|VIDEO|LEGADO") String tipo,
        @Size(max=20000) String texto, @Size(max=2000) String link) {}
}
