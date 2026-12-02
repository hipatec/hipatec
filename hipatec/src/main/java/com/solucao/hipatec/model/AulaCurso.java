package com.solucao.hipatec.model;
import jakarta.persistence.*;
import lombok.*;
@Entity @Getter @Setter @NoArgsConstructor
@Table(name="aula_curso")
public class AulaCurso {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Integer id;
    private Integer moduloId;
    private String titulo;
    @Column(nullable=false, length=10) private String tipo = "LEGADO";
    private int ordem;
    @Column(length=20000) private String texto;
    @Column(length=2000) private String link;
}
