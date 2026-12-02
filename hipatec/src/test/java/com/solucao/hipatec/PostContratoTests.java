package com.solucao.hipatec;

import com.solucao.hipatec.dto.ComentarioDTO;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.util.regex.Pattern;
import static org.junit.jupiter.api.Assertions.*;

class PostContratoTests {
    @Test void frontendEBackendCompartilhamLimiteUtf16() throws Exception {
        String fonte=System.getenv("HIPATEC_FRONTEND_SOURCE");
        assertNotNull(fonte,"Defina HIPATEC_FRONTEND_SOURCE para verificar o contrato entre repositórios; ausência não é skip.");
        var arquivo=Path.of(fonte).resolve("src/app/services/posts.service.ts");
        var matcher=Pattern.compile("export const LIMITE_COMENTARIO = (\\d+);").matcher(Files.readString(arquivo));
        assertTrue(matcher.find(),"Constante frontend verificável ausente");
        assertEquals(ComentarioDTO.LIMITE_TEXTO,Integer.parseInt(matcher.group(1)));
    }
}
