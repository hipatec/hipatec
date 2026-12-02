package com.solucao.hipatec.service;

import com.solucao.hipatec.model.AulaCurso;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Materiais administrados localmente; nunca busca URLs ou segue redirecionamentos externos. */
final class ConteudoAula {
    private ConteudoAula() {}
    static void validar(String tipo, String texto, String link, AulaCurso anterior) {
        switch (tipo) {
            case "TEXTO" -> { if (texto.isBlank() || (link != null && !link.isBlank())) invalido("Aula de texto exige texto legível e não aceita link no campo de mídia."); }
            case "PDF", "VIDEO" -> {
                if (!texto.isBlank() || !(referencia(tipo, link) || ("VIDEO".equals(tipo) && VagaUrl.paraLeitura(link)!=null))) invalido("Use a referência de um PDF ou MP4 disponibilizado pela equipe, como material:aula.pdf. URLs externas não são incorporadas.");
            }
            case "LEGADO" -> {
                if (anterior.getId() == null || !"LEGADO".equals(anterior.getTipo())
                    || !Objects.equals(texto, anterior.getTexto())
                    || !Objects.equals(link, anterior.getLink()))
                    invalido("Escolha PDF, vídeo ou texto para alterar o conteúdo legado. Preserve uma cópia do material anterior.");
            }
            default -> invalido("Tipo de aula inválido.");
        }
    }
    static void validarLeitura(AulaCurso a, boolean conferido) {
        String tipo=a.getTipo();
        boolean texto=a.getTexto()!=null && !a.getTexto().isBlank();
        boolean link=a.getLink()!=null && !a.getLink().isBlank();
        boolean disponivel=tipo!=null && switch (tipo) {
            case "TEXTO" -> texto && !link;
            case "PDF", "VIDEO" -> link && !texto;
            case "LEGADO" -> texto || link;
            default -> false;
        };
        if (!disponivel) throw new ResponseStatusException(HttpStatus.CONFLICT, "Conteúdo indisponível. Não foi registrada conclusão.");
        if (link) {
            if (!referencia(tipo, a.getLink())) ParticipacaoSegura.link(a.getLink());
            if (!conferido) invalido("Confirme que conseguiu acessar e estudar o material antes de concluir.");
        }
    }
    static boolean referencia(String tipo, String link) {
        String extensao="PDF".equals(tipo) ? "pdf" : "VIDEO".equals(tipo) ? "mp4" : null;
        return extensao!=null && link!=null && link.matches("material:[A-Za-z0-9][A-Za-z0-9_-]{0,100}\\."+extensao);
    }
    static org.springframework.http.ResponseEntity<org.springframework.core.io.Resource> material(AulaCurso aula, String diretorio, Integer cursoId) {
        if (!referencia(aula.getTipo(),aula.getLink())) throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE,"Origem não suportada. Peça à mentora um material interno.");
        if (diretorio.isBlank()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Armazenamento de materiais não configurado.");
        try {
            var root=java.nio.file.Path.of(diretorio).toAbsolutePath().normalize();
            if(!root.equals(root.toRealPath())) throw new java.io.IOException("Raiz simbólica");
            var rootKey=java.nio.file.Files.readAttributes(root,java.nio.file.attribute.BasicFileAttributes.class,java.nio.file.LinkOption.NOFOLLOW_LINKS).fileKey();
            boolean pdf="PDF".equals(aula.getTipo());
            int limite=(pdf?10:32)*1024*1024;
            byte[] bytes;
            try(var directory=java.nio.file.Files.newDirectoryStream(root)) {
                if(!(directory instanceof java.nio.file.SecureDirectoryStream<java.nio.file.Path> secure)
                    || !java.util.Objects.equals(rootKey,secure.getFileAttributeView(java.nio.file.attribute.BasicFileAttributeView.class).readAttributes().fileKey())) throw new java.io.IOException("Raiz substituída");
                // Both course and file are opened relative to pinned descriptors, never following links.
                try(var course=secure.newDirectoryStream(java.nio.file.Path.of(cursoId.toString()),java.nio.file.LinkOption.NOFOLLOW_LINKS);
                    var channel=course.newByteChannel(java.nio.file.Path.of(aula.getLink().substring("material:".length())),java.util.Set.of(java.nio.file.StandardOpenOption.READ,java.nio.file.LinkOption.NOFOLLOW_LINKS));
                    var in=java.nio.channels.Channels.newInputStream(channel)) { bytes=in.readNBytes(limite+1); }
            }
            if(bytes.length>limite) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE,"Material excede o limite.");
            boolean formato=pdf ? bytes.length>=8 && new String(bytes,0,5,java.nio.charset.StandardCharsets.US_ASCII).equals("%PDF-")
                : bytes.length>=24 && new String(bytes,4,4,java.nio.charset.StandardCharsets.US_ASCII).equals("ftyp")
                  && java.util.Set.of("isom","iso2","mp41","mp42","avc1").contains(new String(bytes,8,4,java.nio.charset.StandardCharsets.US_ASCII));
            // Existing library keeps its original read policy; new managed uploads are validated at ingestion.
            if(!formato) throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE,"Conteúdo incompatível com o tipo da aula.");
            return org.springframework.http.ResponseEntity.ok().header("Cache-Control","no-store").header("X-Content-Type-Options","nosniff")
                .header("Content-Security-Policy","default-src 'none'; sandbox").header("Content-Disposition","inline")
                .contentType(org.springframework.http.MediaType.parseMediaType(pdf?"application/pdf":"video/mp4"))
                .body(new org.springframework.core.io.ByteArrayResource(bytes));
        } catch(java.io.IOException ex) { throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Material indisponível."); }
    }
    private static void invalido(String mensagem) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, mensagem); }
}
