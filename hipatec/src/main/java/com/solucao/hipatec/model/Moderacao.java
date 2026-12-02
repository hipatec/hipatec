package com.solucao.hipatec.model;
import jakarta.persistence.*;
import lombok.*;
@Entity @Getter @Setter @NoArgsConstructor
@Table(name="moderacao",uniqueConstraints=@UniqueConstraint(name="uk_moderacao_alvo",columnNames={"post_id","comentario_id"}))
public class Moderacao {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @Column(name="administrador_id",nullable=false) private Integer administradorId;
    @Column(name="post_id",nullable=false,length=150) private String postId;
    @Column(name="comentario_id",nullable=false,length=150) private String comentarioId = "";
    @Column(name="denuncia_id") private Long denunciaId;
    @Column(nullable=false,length=500) private String motivo;
    @Column(columnDefinition="text") private String evidencia;
    @Column(name="evidencia_integral",columnDefinition="text") private String evidenciaIntegral;
    @Column(name="autor_perfil_id") private Integer autorPerfilId;
    @Column(name="criado_em",nullable=false) private java.time.Instant criadoEm = java.time.Instant.now();
    @Column(nullable=false,length=10) private String status = "PENDENTE";
    @Column(name="concluido_em") private java.time.Instant concluidoEm;
}
