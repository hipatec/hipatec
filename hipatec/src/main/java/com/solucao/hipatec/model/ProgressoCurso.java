package com.solucao.hipatec.model;
import jakarta.persistence.*;
import lombok.*;
@Entity @Getter @Setter @NoArgsConstructor
@Table(name="progresso_curso", uniqueConstraints={@UniqueConstraint(columnNames={"aulaId", "estudanteId"}), @UniqueConstraint(columnNames={"aulaId", "mentoraId"})})
public class ProgressoCurso {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Integer id;
    private Integer aulaId;
    private Integer estudanteId;
    private Integer mentoraId;
    private java.time.Instant concluidaEm = java.time.Instant.now();
}
