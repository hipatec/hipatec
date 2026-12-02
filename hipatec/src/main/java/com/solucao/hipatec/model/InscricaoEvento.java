package com.solucao.hipatec.model;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
@Entity @Table(name="inscricao_evento", uniqueConstraints=@UniqueConstraint(columnNames={"evento_id","perfil_id"}))
@Getter @Setter
public class InscricaoEvento {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @Column(name="evento_id",nullable=false) private Long eventoId;
    @Column(name="perfil_id",nullable=false) private Integer perfilId;
    @Column(nullable=false,length=30) private String status="ATIVA";
    @Column(nullable=false) private java.time.Instant criadaEm=java.time.Instant.now();
}
