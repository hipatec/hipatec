package com.solucao.hipatec.model;
import jakarta.persistence.*;
import lombok.*;
@Entity @Getter @Setter @NoArgsConstructor
@Table(name="decisao_mentora")
public class DecisaoMentora {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @Column(name="mentora_id",nullable=false) private Integer mentoraId;
    @Column(name="administrador_id",nullable=false) private Integer administradorId;
    @Column(nullable=false,length=10) private String acao;
    @Column(length=500) private String motivo;
    @Column(name="criado_em",nullable=false) private java.time.Instant criadoEm = java.time.Instant.now();
}
