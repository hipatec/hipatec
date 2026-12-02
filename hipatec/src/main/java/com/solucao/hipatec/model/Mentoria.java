package com.solucao.hipatec.model;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "mentoria")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class Mentoria {
    @com.fasterxml.jackson.annotation.JsonIgnore
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.VARBINARY)
    @jakarta.persistence.Column(length=2097152)
    private byte[] capa;
    private String capaRevisao;


    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    private String titulo;

    @jakarta.persistence.Column(length=4000)
    private String descricao;

    private Integer progresso;

    private String area;
    private String formato;
    private String requisicaoId;

    private Integer idMentora;
    @jakarta.persistence.Column(nullable=false)
    private Integer capacidade = 0;
    @jakarta.persistence.Column(nullable=false)
    private String estado = "ABERTA";
    @jakarta.persistence.Version
    private Long versao = 0L;
    private java.time.LocalDateTime encontro;
    @jakarta.persistence.Column(length=1000)
    private String linkEncontro;
    @jakarta.persistence.Column(length=1000)
    private String linkGravacao;



}