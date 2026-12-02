package com.solucao.hipatec.model;
import java.time.LocalDate;
import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "mentora")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class Mentora {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    private Boolean aprovada = false;

    @jakarta.persistence.Version
    @com.fasterxml.jackson.annotation.JsonIgnore
    private Long versaoCredenciais;

    // Gerada pelo banco somente no INSERT. Legado desconhecido permanece null.
    @jakarta.persistence.Column(name = "data_cadastro", insertable = false, updatable = false)
    @org.hibernate.annotations.ColumnDefault("CURRENT_TIMESTAMP")
    @org.hibernate.annotations.Generated(event = org.hibernate.generator.EventType.INSERT)
    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    @Setter(lombok.AccessLevel.NONE)
    private java.time.Instant dataCadastro;

    private String nome;

    @jakarta.persistence.Column(unique = true)
    private String email;

    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    private String senha;

    @jakarta.persistence.Column(updatable = false)
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    private LocalDate dataNascimento;

    @Transient
    private String usuario;

}