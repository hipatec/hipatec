package com.solucao.hipatec.model;
import jakarta.persistence.*;
import lombok.*;
// Conta administrativa separada; sem endpoint de cadastro. Provisionada por operador (local: fixture TEST).
@Entity @Getter @Setter @NoArgsConstructor
@Table(name="administrador")
public class Administrador {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Integer id;
    @Column(nullable=false,unique=true,length=254) private String email;
    @Column(nullable=false,length=100) private String senha;
    @Column(nullable=false) private Boolean ativo = true;
    @Column(name="criado_em",nullable=false) private java.time.Instant criadoEm = java.time.Instant.now();
}
