package com.solucao.hipatec.model;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Getter @Setter @NoArgsConstructor
@Table(name="curso", uniqueConstraints=@UniqueConstraint(columnNames={"idMentora", "requisicaoId"}))
public class Curso {
    @com.fasterxml.jackson.annotation.JsonIgnore
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.VARBINARY)
    @jakarta.persistence.Column(length=2097152)
    private byte[] capa;
    private String capaRevisao;

    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Integer id;
    private Integer idMentora;
    private String titulo;
    @Column(length=4000) private String descricao;
    private String instituicao;
    private String formato;
    private String requisicaoId;
    private boolean publicado;
    private Long versao = 0L;
}
