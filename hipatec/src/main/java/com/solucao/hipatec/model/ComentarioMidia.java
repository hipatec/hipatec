package com.solucao.hipatec.model;

import jakarta.persistence.*;
import lombok.*;

/** Durable upload intent. Released rows retain their identity/hash to reject changed retries. */
@Entity @Getter @Setter @NoArgsConstructor
@Table(name="comentario_midia")
public class ComentarioMidia {
    @Id @Column(length=302) private String id;
    @Column(name="post_id",nullable=false,length=150) private String postId;
    @Column(name="comentario_id",nullable=false,length=150) private String comentarioId;
    @Column(name="autor_id",nullable=false) private Integer autorId;
    @Column(name="intencao_hash",nullable=false,length=64) private String intencaoHash;
    @Column(name="imagem_hash",nullable=false,length=64) private String imagemHash;
    @Column(nullable=false,length=10) private String mime;
    @Column(columnDefinition="bytea") private byte[] bytes;
    @Column(name="criado_em",nullable=false) private java.time.Instant criadoEm;
}
