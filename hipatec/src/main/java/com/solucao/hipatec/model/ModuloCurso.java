package com.solucao.hipatec.model;
import jakarta.persistence.*;
import lombok.*;
@Entity @Getter @Setter @NoArgsConstructor
@Table(name="modulo_curso")
public class ModuloCurso {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Integer id;
    private Integer cursoId;
    private String titulo;
    private int ordem;
}
