package com.solucao.hipatec;

import com.solucao.hipatec.controller.PostController;
import com.solucao.hipatec.dto.ComentarioDTO;
import com.solucao.hipatec.model.*;
import com.solucao.hipatec.repository.*;
import com.solucao.hipatec.service.*;
import com.solucao.hipatec.config.Acesso;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanWrapperImpl;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class PostRespostasTests {
    @Test void autoriaForjadaDeveSerRejeitadaAntesDaPersistencia() throws Exception {
        var posts=mock(PostService.class); var acesso=mock(Acesso.class);
        var perfil=new Perfil(); perfil.setId(42); perfil.setUsuario("sintetica");
        when(acesso.perfil()).thenReturn(perfil);
        var controller=new PostController(posts,mock(PerfilRepository.class),mock(ModeracaoRepository.class),mock(CloudinaryService.class),acesso);
        var dto=new ComentarioDTO(); dto.setTexto("Resposta"); dto.setUsuarioId(999);
        var erro=assertThrows(ResponseStatusException.class,()->controller.comentar("post",dto));
        assertEquals(403,erro.getStatusCode().value()); verifyNoInteractions(posts);
    }
    @Test void contratoTransportaPaiEPostAtePersistencia() throws Exception {
        var dto=new ComentarioDTO(); dto.setTexto("Resposta");
        var props=new BeanWrapperImpl(dto);
        assertTrue(props.isWritableProperty("comentarioPaiId"),"DTO deve aceitar referência ao pai");
        props.setPropertyValue("comentarioPaiId","raiz"); dto.setPostId("post");
        var posts=mock(PostService.class); var acesso=mock(Acesso.class);
        var perfil=new Perfil(); perfil.setId(42); perfil.setUsuario("sintetica"); when(acesso.perfil()).thenReturn(perfil);
        var controller=new PostController(posts,mock(PerfilRepository.class),mock(ModeracaoRepository.class),mock(CloudinaryService.class),acesso);
        controller.comentar("post",dto);
        var captor=org.mockito.ArgumentCaptor.forClass(Comentario.class); verify(posts).comentar(eq("post"),captor.capture());
        var salvo=new BeanWrapperImpl(captor.getValue());
        assertEquals("raiz",salvo.getPropertyValue("comentarioPaiId"));
        assertEquals("post",salvo.getPropertyValue("postId")); assertEquals(42,captor.getValue().getAutorId());
    }
}
