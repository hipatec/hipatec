package com.solucao.hipatec.controller;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.solucao.hipatec.service.PostService;
import com.solucao.hipatec.model.Post;
import com.solucao.hipatec.dto.ComentarioDTO;
import com.solucao.hipatec.model.Comentario;

// import io.swagger.v3.oas.annotations.parameters.RequestBody;
import org.springframework.web.bind.annotation.RequestBody;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/posts")
@RequiredArgsConstructor
public class PostController {

    private final PostService service;
    private final com.solucao.hipatec.repository.PerfilRepository perfis;
    private final com.solucao.hipatec.repository.ModeracaoRepository moderacoes;
    private final com.solucao.hipatec.service.CloudinaryService imagens;
    private final com.solucao.hipatec.config.Acesso acesso;

    @PostMapping(consumes="application/json")
    public ResponseEntity<Void> criar(
            @RequestBody Post post) throws Exception {

        post.setImagemUrl(null); post.setImagemHash(null);
        var perfil = acesso.perfil();
        post.setAutorId(perfil.getId());
        post.setAutorFoto(perfil.getPfp());

        service.criar(post);

        return ResponseEntity.ok().build();
    }

    @GetMapping("/intencoes/{uuid}")
    public PostService.Intencao intencao(@PathVariable String uuid) throws Exception {
        return service.consultarIntencao(acesso.perfil().getId(), uuid, null);
    }

    @GetMapping("/{id}/intencoes/{uuid}")
    public PostService.Intencao intencaoComentario(@PathVariable String id, @PathVariable String uuid) throws Exception {
        var perfil = acesso.perfil();
        var estado = service.consultarIntencao(perfil.getId(), uuid, id);
        if ("AUSENTE".equals(estado.status()) && moderacoes.findByPostIdAndComentarioId(id, perfil.getId() + "-" + uuid).isPresent())
            return new PostService.Intencao("REMOVIDA");
        return estado;
    }

    @GetMapping
    public ResponseEntity<List<Post>> listarTodos() throws Exception {

        return ResponseEntity.ok(
                identidadesPublicas(service.listarTodos()));
    }

    @GetMapping("/autor/{autorId}")
    public ResponseEntity<List<Post>> listarPorAutor(
            @PathVariable Integer autorId)
            throws Exception {

        return ResponseEntity.ok(
                identidadesPublicas(service.listarPorAutor(autorId)));
    }

    @GetMapping("/{id}/interacoes")
    public com.solucao.hipatec.dto.InteracoesDTO interacoes(@PathVariable String id) throws Exception {
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        Integer perfilId = auth != null && auth.getPrincipal() instanceof com.solucao.hipatec.config.UsuarioSessao
                ? acesso.perfil().getId() : null;
        return service.interacoes(id, perfilId);
    }

    @PostMapping("/{id}/like")
    public ResponseEntity<Void> curtir(
            @PathVariable String id,
            @RequestParam(required = false) Integer usuarioId) throws Exception {

        service.curtir(id, acesso.perfil().getId());

        return ResponseEntity.ok().build();
    }

    @DeleteMapping("/{id}/like")
    public ResponseEntity<Void> descurtir(
            @PathVariable String id,
            @RequestParam(required = false) Integer usuarioId) throws Exception {

        service.descurtir(id, acesso.perfil().getId());

        return ResponseEntity.ok().build();
    }

    @GetMapping("/{id}/comments")
    public ResponseEntity<List<Comentario>> listarComentarios(
            @PathVariable String id) throws Exception {
        var comentarios = service.listarComentarios(id);
        var autores = perfisPublicos(comentarios.stream().map(Comentario::getAutorId).toList());
        for (var c : comentarios) {
            var perfil = autores.get(c.getAutorId());
            c.setAutorNome(perfil == null ? "conta-excluida-" + c.getAutorId() : perfil.getUsuario());
            c.setAutorFoto(perfil == null ? null : perfil.getPfp());
        }
        return ResponseEntity.ok(comentarios);
    }

    @PostMapping(value="/{id}/comment",consumes="application/json")
    public ResponseEntity<Void> comentar(
            @PathVariable String id,
            @RequestBody ComentarioDTO dto) throws Exception {

        if (dto.getTexto() == null || dto.getTexto().isBlank() || dto.getTexto().length() > ComentarioDTO.LIMITE_TEXTO)
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "Comentário deve ter entre 1 e " + ComentarioDTO.LIMITE_TEXTO + " caracteres.");
        Comentario comentario = new Comentario();

        var perfil = acesso.perfil();
        if ((dto.getUsuarioId() != null && !dto.getUsuarioId().equals(perfil.getId()))
                || (dto.getAutorId() != null && !dto.getAutorId().equals(perfil.getId()))
                || (dto.getAutorNome() != null && !dto.getAutorNome().equals(perfil.getUsuario()))
                || (dto.getAutorFoto() != null && !java.util.Objects.equals(dto.getAutorFoto(), perfil.getPfp())))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN, "Autoria deve corresponder à sessão.");
        if (dto.getPostId() != null && !dto.getPostId().equals(id))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "Publicação divergente.");
        comentario.setPostId(id);
        comentario.setComentarioPaiId(dto.getComentarioPaiId());
        // Cobre também intenções antigas, anteriores ao marcador RTDB, e remoções ainda pendentes.
        if (dto.getRequisicaoId() != null && moderacoes.findByPostIdAndComentarioId(id, perfil.getId() + "-" + dto.getRequisicaoId()).isPresent())
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT, "Comentário removido pela moderação.");
        comentario.setAutorId(perfil.getId());
        comentario.setAutorNome(perfil.getUsuario());
        comentario.setAutorFoto(perfil.getPfp());
        comentario.setTexto(dto.getTexto());
        comentario.setRequisicaoId(dto.getRequisicaoId());

        service.comentar(id, comentario);

        return ResponseEntity.ok().build();
    }

    @PostMapping("/{id}/repost")
    public ResponseEntity<Void> repostar(
            @PathVariable String id,
            @RequestParam(required = false) Integer usuarioId) throws Exception {

        service.repostar(id, acesso.perfil().getId());

        return ResponseEntity.ok().build();
    }

    @PostMapping(consumes="multipart/form-data")
    public ResponseEntity<Void> criarComImagem(@RequestParam String conteudo, @RequestParam String requisicaoId,
            @RequestParam org.springframework.web.multipart.MultipartFile imagem) throws Exception {
        var perfil=acesso.perfil();
        if(conteudo.isBlank() || conteudo.length()>5000 || !requisicaoId.matches("[0-9a-f-]{36}"))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST);
        var post=new Post(); post.setConteudo(conteudo); post.setRequisicaoId(requisicaoId);
        post.setAutorId(perfil.getId()); post.setAutorFoto(perfil.getPfp());
        // Valida os bytes também antes de reconhecer um retry; extensão e MIME declarado não bastam.
        imagens.validarImagemPost(imagem);
        post.setImagemHash(java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(imagem.getBytes())));
        try {
            var anterior=service.recuperar(perfil.getId()+"-"+requisicaoId);
            if(java.util.Objects.equals(anterior.getImagemHash(),post.getImagemHash()) && java.util.Objects.equals(anterior.getConteudo(),conteudo.strip())) return ResponseEntity.ok().build();
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT);
        } catch(org.springframework.web.server.ResponseStatusException e) { if(e.getStatusCode().value()!=404) throw e; }
        post.setImagemUrl(imagens.uploadFile(imagem)); service.criar(post);
        return ResponseEntity.ok().build();
    }
    @GetMapping("/republicados/{perfilId}")
    public List<Post> republicados(@PathVariable Integer perfilId) throws Exception { return identidadesPublicas(service.republicados(perfilId)); }
    @org.springframework.web.bind.annotation.PutMapping("/{id}")
    public void editar(@PathVariable String id,@RequestBody Post entrada) throws Exception { service.editar(id,acesso.perfil().getId(),entrada.getConteudo(),entrada.getVersao()); }
    @DeleteMapping("/{id}")
    public void excluir(@PathVariable String id) throws Exception { service.excluir(id,acesso.perfil().getId()); }
    @DeleteMapping("/{id}/repost")
    public void removerRepost(@PathVariable String id) throws Exception { service.removerRepost(id,acesso.perfil().getId()); }
    @PostMapping("/{id}/repost-comentario")
    public void comentarRepost(@PathVariable String id,@RequestBody Post entrada) throws Exception {
        var perfil=acesso.perfil(); entrada.setAutorId(perfil.getId()); entrada.setAutorFoto(perfil.getPfp());
        service.comentarRepost(id,entrada);
    }
    // RTDB guarda cópias históricas; respostas públicas sempre projetam a identidade SQL atual.
    // Uma consulta em lote cobre também os originais aninhados de republicações. Falha SQL não usa cópia antiga.
    private java.util.Map<Integer, com.solucao.hipatec.model.Perfil> perfisPublicos(List<Integer> ids) {
        var resultado = new java.util.HashMap<Integer, com.solucao.hipatec.model.Perfil>();
        perfis.findAllById(ids.stream().filter(java.util.Objects::nonNull).distinct().toList())
                .forEach(p -> resultado.put(p.getId(), p));
        return resultado;
    }

    private List<Post> identidadesPublicas(List<Post> posts) {
        var todos = new java.util.ArrayList<Post>();
        for (var p : posts) {
            todos.add(p);
            if (p.getRepostOriginal() != null) todos.add(p.getRepostOriginal());
        }
        var autores = perfisPublicos(todos.stream().map(Post::getAutorId).toList());
        for (var p : todos) {
            var perfil = autores.get(p.getAutorId());
            p.setAutorFoto(perfil == null ? null : perfil.getPfp());
        }
        return posts;
    }

}
