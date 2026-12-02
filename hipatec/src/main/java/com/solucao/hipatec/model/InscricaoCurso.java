package com.solucao.hipatec.model;
import jakarta.persistence.*;
import lombok.*;
@Entity @Getter @Setter @NoArgsConstructor
@Table(name="inscricao_curso", uniqueConstraints={@UniqueConstraint(columnNames={"cursoId", "estudanteId"}), @UniqueConstraint(columnNames={"cursoId", "mentoraId"})})
public class InscricaoCurso {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Integer id;
    private Integer cursoId;
    private Integer estudanteId;
    private Integer mentoraId;
    private java.time.Instant criadaEm = java.time.Instant.now();
}
