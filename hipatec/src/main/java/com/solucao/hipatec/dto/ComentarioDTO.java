package com.solucao.hipatec.dto;

import lombok.Data;

@Data
public class ComentarioDTO {

    // Contrato UTF-16 usado por comentário e republicação comentada; PostContratoTests verifica o frontend.
    public static final int LIMITE_TEXTO = 500;
    private String comentarioPaiId;
    private Integer autorId;

    private Integer usuarioId;

    private String autorNome;

    private String autorFoto;

    private String texto;
    private String requisicaoId;

    private String postId;
    
}
