package com.solucao.hipatec.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class Comentario {

    private String id;
    // Null identifica comentários raiz anteriores e novos. O post é também o nó proprietário no RTDB.
    private String comentarioPaiId;
    private String postId;

    private Integer autorId;

    private String autorNome;

    private String autorFoto;

    private String texto;
    private String requisicaoId;

    private Long dataCriacao;
    private String imagemHash;
}
