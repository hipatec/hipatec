package com.solucao.hipatec;

import com.solucao.hipatec.controller.PostController;
import com.solucao.hipatec.model.*;
import com.solucao.hipatec.repository.*;
import com.solucao.hipatec.service.*;
import com.solucao.hipatec.config.Acesso;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import java.util.List;

class PostIdentidadePublicaTests {
    @Test void identidadeAtualSubstituiCopiasNoFeedOriginaisAutorERepublicados() throws Exception {
        var posts = mock(PostService.class); var perfis = mock(PerfilRepository.class);
        var controller = new PostController(posts, perfis, mock(ModeracaoRepository.class), mock(CloudinaryService.class), mock(Acesso.class));
        var anonimo = new Perfil(); anonimo.setId(7); anonimo.setUsuario("conta-excluida-7");
        var original = new Post(); original.setAutorId(7); original.setAutorFoto("TEST antiga");
        var repost = new Post(); repost.setAutorId(8); repost.setAutorFoto("TEST outra antiga"); repost.setRepostOriginal(original);
        when(perfis.findAllById(any())).thenReturn(List.of(anonimo));
        when(posts.listarTodos()).thenReturn(List.of(repost));
        when(posts.listarPorAutor(7)).thenReturn(List.of(original));
        when(posts.republicados(8)).thenReturn(List.of(original));
        assertNull(controller.listarTodos().getBody().get(0).getRepostOriginal().getAutorFoto());
        assertNull(repost.getAutorFoto()); // perfil ausente também não expõe cópia
        assertNull(controller.listarPorAutor(7).getBody().get(0).getAutorFoto());
        assertNull(controller.republicados(8).get(0).getAutorFoto());
        assertEquals(7, original.getAutorId());
        verify(perfis, times(3)).findAllById(any());
    }

    @Test void comentarioAnonimoMantemTextoEIdSemNomeOuFotoAntigos() throws Exception {
        var posts = mock(PostService.class); var perfis = mock(PerfilRepository.class);
        var controller = new PostController(posts, perfis, mock(ModeracaoRepository.class), mock(CloudinaryService.class), mock(Acesso.class));
        var c = new Comentario(); c.setId("c"); c.setAutorId(7); c.setTexto("TEST público");
        c.setAutorNome("TEST antigo"); c.setAutorFoto("TEST foto antiga");
        var p = new Perfil(); p.setId(7); p.setUsuario("conta-excluida-7");
        when(posts.listarComentarios("p")).thenReturn(List.of(c)); when(perfis.findAllById(any())).thenReturn(List.of(p));
        var resultado = controller.listarComentarios("p").getBody().get(0);
        assertEquals("conta-excluida-7", resultado.getAutorNome()); assertNull(resultado.getAutorFoto());
        assertEquals("TEST público", resultado.getTexto()); assertEquals("c", resultado.getId());
    }

    @Test void falhaSqlNaoRetornaIdentidadeCopiada() throws Exception {
        var posts = mock(PostService.class); var perfis = mock(PerfilRepository.class);
        var controller = new PostController(posts, perfis, mock(ModeracaoRepository.class), mock(CloudinaryService.class), mock(Acesso.class));
        when(posts.listarTodos()).thenReturn(List.of(new Post()));
        when(perfis.findAllById(any())).thenThrow(new IllegalStateException("TEST indisponível"));
        assertThrows(IllegalStateException.class, controller::listarTodos);
    }
}
