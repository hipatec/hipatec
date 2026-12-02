package com.solucao.hipatec.service;

import com.solucao.hipatec.config.*;
import com.solucao.hipatec.model.*;
import com.solucao.hipatec.repository.ModeracaoRepository;
import jakarta.persistence.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import javax.imageio.ImageIO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ComentarioMidiaService {
    @PersistenceContext private EntityManager em;
    private final PostService posts;
    private final CloudinaryService imagens;
    private final Acesso acesso;
    private final ModeracaoRepository moderacoes;
    private final TransactionTemplate tx;
    private final LimiteTentativas taxa = new LimiteTentativas();
    @Value("${hipatec.comentario-midia.quota-autor-bytes:20971520}") private long quotaAutor;
    @Value("${hipatec.comentario-midia.quota-total-bytes:104857600}") private long quotaTotal;
    private static final int MAX = 5 * 1024 * 1024;

    public ComentarioMidiaService(PostService posts, CloudinaryService imagens, Acesso acesso,
            ModeracaoRepository moderacoes, PlatformTransactionManager manager) {
        this.posts=posts; this.imagens=imagens; this.acesso=acesso; this.moderacoes=moderacoes;
        tx=new TransactionTemplate(manager);
    }
    private static ResponseStatusException erro(HttpStatus status,String message) { return new ResponseStatusException(status,message); }
    private static String hash(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    private void moderacao(String post,String comentario) {
        if(moderacoes.findByPostIdAndComentarioId(post,"").isPresent()
                || moderacoes.findByPostIdAndComentarioId(post,comentario).isPresent())
            throw erro(HttpStatus.NOT_FOUND,"Conteúdo indisponível.");
    }
    private Comentario visivel(String post,String comentario) throws Exception {
        var c=posts.comentarioVisivel(post,comentario);
        var atual=c;
        var vistos=new HashSet<String>();
        do {
            if(!vistos.add(atual.getId())) throw erro(HttpStatus.NOT_FOUND,"Conversa indisponível.");
            moderacao(post,atual.getId());
            atual=atual.getComentarioPaiId()==null?null:posts.comentarioVisivel(post,atual.getComentarioPaiId());
        } while(atual!=null);
        return c;
    }
    public void enviar(String post,String texto,String uuid,String pai,MultipartFile arquivo) throws Exception {
        var perfil=acesso.perfil();
        taxa.limitar("autor:"+perfil.getId());
        if(post==null || !post.matches("[A-Za-z0-9_-]{1,150}") || uuid==null
                || !uuid.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
                || texto==null || texto.isBlank() || texto.length()>com.solucao.hipatec.dto.ComentarioDTO.LIMITE_TEXTO)
            throw erro(HttpStatus.BAD_REQUEST,"Comentário ou intenção inválidos.");
        var id=perfil.getId()+"-"+uuid;
        moderacao(post,id); posts.recuperar(post);
        if(pai!=null) visivel(post,pai);
        imagens.validarImagemPost(arquivo);
        // Decode again with declared MIME matching the actual format; encode without input metadata.
        byte[] bytes;
        String mime;
        try(var input=ImageIO.createImageInputStream(arquivo.getInputStream())) {
            var reader=ImageIO.getImageReaders(input).next();
            try {
                reader.setInput(input,true,true);
                String format=reader.getFormatName().toLowerCase(Locale.ROOT);
                mime=format.equals("png")?"image/png":"image/jpeg";
                if(!mime.equals(arquivo.getContentType())) throw new IOException("MIME divergente");
                var output=new ByteArrayOutputStream();
                if(!ImageIO.write(reader.read(0),format,output) || output.size()>MAX) throw new IOException("Imagem processada excede limite");
                bytes=output.toByteArray();
            } finally { reader.dispose(); }
        } catch(IOException e) { throw erro(HttpStatus.BAD_REQUEST,"Envie PNG/JPEG válido até 5 MiB, inclusive após processamento."); }
        String imageHash=hash(arquivo.getBytes());
        String intentHash=hash((post+"\n"+Objects.toString(pai,"")+"\n"+texto.strip()+"\n"+imageHash).getBytes(StandardCharsets.UTF_8));
        reconciliar(); // Bounded lazy maintenance; never deletes a valid RTDB reference.
        tx.executeWithoutResult(status -> {
            // A shared PostgreSQL lock serializes reservations/quotas across application instances.
            em.createNativeQuery("SELECT pg_advisory_xact_lock(6261126)").getSingleResult();
            var previous=em.find(ComentarioMidia.class,post+":"+id);
            if(previous!=null) {
                if(!previous.getIntencaoHash().equals(intentHash) || previous.getBytes()==null)
                    throw erro(HttpStatus.CONFLICT,"Intenção já usada ou encerrada. Confira o envio original.");
                return;
            }
            long total=((Number)em.createNativeQuery("SELECT coalesce(sum(octet_length(bytes)),0) FROM comentario_midia").getSingleResult()).longValue();
            long own=((Number)em.createNativeQuery("SELECT coalesce(sum(octet_length(bytes)),0) FROM comentario_midia WHERE autor_id=:autor")
                .setParameter("autor",perfil.getId()).getSingleResult()).longValue();
            if(quotaAutor<bytes.length || quotaTotal<bytes.length || own>quotaAutor-bytes.length || total>quotaTotal-bytes.length)
                throw erro(HttpStatus.INSUFFICIENT_STORAGE,"Cota de imagens atingida. Envie somente texto ou tente mais tarde.");
            var media=new ComentarioMidia(); media.setId(post+":"+id); media.setPostId(post); media.setComentarioId(id);
            media.setAutorId(perfil.getId()); media.setIntencaoHash(intentHash); media.setImagemHash(imageHash);
            media.setMime(mime); media.setBytes(bytes); media.setCriadoEm(Instant.now()); em.persist(media); em.flush();
        });
        var c=new Comentario(); c.setAutorId(perfil.getId()); c.setAutorNome(perfil.getUsuario()); c.setAutorFoto(perfil.getPfp());
        c.setTexto(texto); c.setPostId(post); c.setComentarioPaiId(pai); c.setRequisicaoId(uuid); c.setImagemHash(imageHash);
        // SQL is committed first. Never delete on timeout: an RTDB transaction may still commit.
        posts.comentar(post,c);
    }
    public ResponseEntity<byte[]> ler(String post,String comentario) throws Exception {
        acesso.perfil();
        var c=visivel(post,comentario);
        var media=tx.execute(status -> em.find(ComentarioMidia.class,post+":"+comentario));
        if(media==null || media.getBytes()==null || !Objects.equals(c.getAutorId(),media.getAutorId())
                || !Objects.equals(c.getImagemHash(),media.getImagemHash())) throw erro(HttpStatus.NOT_FOUND,"Imagem indisponível.");
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(media.getMime())).cacheControl(CacheControl.noStore())
            .header("X-Content-Type-Options","nosniff").header("Content-Disposition","inline").body(media.getBytes());
    }
    /** Explicit bounded maintenance, no cron. Caller schedules only in its authorized environment.
     * RTDB fencing must acknowledge before SQL bytes are released. A failed read keeps the bytes. */
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ComentarioMidiaService.class);
    private final java.util.concurrent.locks.ReentrantLock manutencao = new java.util.concurrent.locks.ReentrantLock();
    private String cursorReconciliacao = "";
    public int reconciliar() {
        // Uploads never queue behind another upload's maintenance.
        if (!manutencao.tryLock()) return 0;
        try {
            var rows=tx.execute(status -> em.createQuery("select m from ComentarioMidia m where m.bytes is not null and m.criadoEm < :antes and m.id > :cursor order by m.id",ComentarioMidia.class)
                .setParameter("antes",Instant.now().minusSeconds(86400)).setParameter("cursor",cursorReconciliacao).setMaxResults(1).getResultList());
            if(rows.isEmpty()) { cursorReconciliacao=""; return 0; }
            var row=rows.get(0);
            try {
                if(!posts.encerrarMidiaSemReferencia(row.getPostId(),row.getComentarioId(),row.getImagemHash())) return 0;
                tx.executeWithoutResult(status -> {
                    em.createNativeQuery("SELECT pg_advisory_xact_lock(6261126)").getSingleResult();
                    em.find(ComentarioMidia.class,row.getId(),LockModeType.PESSIMISTIC_WRITE).setBytes(null);
                });
                return 1;
            } catch(Exception e) {
                log.warn("Manutenção de mídia inconclusiva; bytes preservados, cursor avançado: reserva={}", row.getId(), e);
                return 0;
            } finally { cursorReconciliacao=row.getId(); }
        } catch(RuntimeException e) {
            log.warn("Não foi possível consultar reservas antigas; upload seguirá sem manutenção", e);
            return 0;
        } finally { manutencao.unlock(); }
    }
}
