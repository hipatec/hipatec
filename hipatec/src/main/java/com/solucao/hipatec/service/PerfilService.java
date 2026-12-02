package com.solucao.hipatec.service;

import com.solucao.hipatec.model.Perfil;
import com.solucao.hipatec.repository.EstudanteRepository;
import com.solucao.hipatec.repository.MentoraRepository;
import com.solucao.hipatec.repository.PerfilRepository;
import com.solucao.hipatec.dto.PerfilDTO;
import com.solucao.hipatec.model.Estudante;
import com.solucao.hipatec.model.Mentora;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
// import jakarta.persistence.StoredProcedureQuery;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@Service
public class PerfilService {

    private final PerfilRepository repository;

    public PerfilService(PerfilRepository repository) {
        this.repository = repository;
    }

    @Autowired
    private com.solucao.hipatec.repository.SeguimentoRepository seguimentos;

    @Autowired
    private org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder encoder;

    @Autowired private org.springframework.beans.factory.ObjectProvider<PostService> posts;
    private int publicacoes(Integer perfil) {
        var provider=posts.getIfAvailable();
        if(provider==null) return 0;
        try { return provider.listarPorAutor(perfil).size(); }
        catch(Exception e) { throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,"Não foi possível carregar publicações.",e); }
    }
    public List<Perfil> listar() {
        var perfis = repository.findAll();
        perfis.forEach(p -> {
            p.setNum_seguidores(seguimentos.countBySeguidoPerfilId(p.getId()));
            p.setNum_seguindo(seguimentos.countBySeguidorPerfilId(p.getId()));
        });
        return perfis;
    }

    public List<Perfil> sugestoes() {
        return repository.sugestoes(acesso.perfil().getId());
    }

    public Perfil salvar(Perfil perfil) {
        return repository.save(perfil);
    }

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    private CloudinaryService cloudinaryService;

    @Autowired
    private PerfilRepository perfilRepository;

    @Autowired
    private EstudanteRepository estudanteRepository;

    @Autowired
    private MentoraRepository mentoraRepository;

    @Autowired
    private com.solucao.hipatec.config.Acesso acesso;

    public PerfilDTO buscarPerfil(String role, Integer id) {

        if (!"estudantes".equals(role) && !"mentoras".equals(role))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST);
        Perfil perfil;
        PerfilDTO dto = acesso.proprio(role, id)
                ? new com.solucao.hipatec.dto.PerfilConfiguracoesDTO() : new PerfilDTO();

        if ("estudantes".equals(role)) {

            perfil = perfilRepository.buscarPorEstudante(id);

            Estudante estudante = estudanteRepository.findById(id).orElseThrow();

            dto.setNome(estudante.getNome());
            if (dto instanceof com.solucao.hipatec.dto.PerfilConfiguracoesDTO configuracoes) {
                configuracoes.setEmail(estudante.getEmail());
                configuracoes.setDataNascimento(estudante.getDataNascimento());
            }

        } else {

            perfil = perfilRepository.buscarPorMentora(id);

            Mentora mentora = mentoraRepository.findById(id).orElseThrow();

            dto.setNome(mentora.getNome());
            if (dto instanceof com.solucao.hipatec.dto.PerfilConfiguracoesDTO configuracoes) {
                configuracoes.setEmail(mentora.getEmail());
                configuracoes.setDataNascimento(mentora.getDataNascimento());
            }
        }

        dto.setId(perfil.getId());
        dto.setRole(role);
        dto.setUsuario(perfil.getUsuario());
        dto.setBiografia(perfil.getBiografia());
        dto.setNum_seguidores(seguimentos.countBySeguidoPerfilId(perfil.getId()));
        dto.setNum_seguindo(seguimentos.countBySeguidorPerfilId(perfil.getId()));
        dto.setNum_publicacoes(publicacoes(perfil.getId()));
        dto.setPfp(perfil.getPfp());
        dto.setBackground(perfil.getBackground());
        dto.setVersao(versao(dto));

        return dto;
    }

    static String versao(PerfilDTO p) {
        String campos = java.util.stream.Stream.of(p.getNome(), p.getUsuario(), p.getBiografia(), p.getPfp(), p.getBackground())
                .map(v -> v == null ? "" : v).collect(java.util.stream.Collectors.joining("\u0000"));
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(campos.getBytes(java.nio.charset.StandardCharsets.UTF_8))).substring(0, 16);
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    @jakarta.transaction.Transactional
    public PerfilDTO atualizarPerfil(
            String role,
            Integer id,
            String nome,
            String usuario,
            String biografia,
            String email,
            String novaSenha,
            MultipartFile pfp,
            MultipartFile background,
            String versaoBase
        ) {

        if (!"estudantes".equals(role) && !"mentoras".equals(role))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST);
        if (email != null && (email.length() > 254 || !email.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "E-mail inválido.");
        if (novaSenha != null && !novaSenha.isEmpty())
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "Use a alteração de senha separada dos dados pessoais.");
        if (versaoBase != null) {
            // Trava a linha do perfil até o commit e confere a versão ANTES de qualquer upload: um envio atrasado
            // (ex.: o original de um "salvar de novo" após prazo esgotado) não sobrescreve o mais novo nem envia arquivo.
            entityManager.createQuery("select p from Perfil p where " + ("estudantes".equals(role) ? "p.id_estudante" : "p.id_mentora") + " = :id", Perfil.class)
                    .setParameter("id", id).setLockMode(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
                    .getResultStream().findFirst()
                    .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND));
            if (!versaoBase.equals(buscarPerfil(role, id).getVersao()))
                throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT, "Perfil alterado por outra operação. Releia antes de salvar.");
        }
        var colisaoUsuario = perfilRepository.buscarUsuarios(usuario).stream().anyMatch(p ->
                !("estudantes".equals(role) ? id.equals(p.getId_estudante()) : id.equals(p.getId_mentora())));
        if (colisaoUsuario)
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT, "Usuário indisponível.");
        if (email != null) {
            boolean estudanteDuplicado = estudanteRepository.findByEmailIgnoreCase(email).stream()
                    .anyMatch(c -> !"estudantes".equals(role) || !c.getId().equals(id));
            boolean mentoraDuplicada = mentoraRepository.findByEmailIgnoreCase(email).stream()
                    .anyMatch(c -> !"mentoras".equals(role) || !c.getId().equals(id));
            if (estudanteDuplicado || mentoraDuplicada)
                throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT, "E-mail indisponível.");
        }
        Perfil perfil;

        if ("estudantes".equals(role)) {

            perfil = perfilRepository.buscarPorEstudante(id);

            Estudante estudante = estudanteRepository.findById(id)
                    .orElseThrow();

            estudante.setNome(nome);
            if (email != null) estudante.setEmail(email.trim().toLowerCase(java.util.Locale.ROOT));


            estudanteRepository.save(estudante);

        } else {

            perfil = perfilRepository.buscarPorMentora(id);

            Mentora mentora = mentoraRepository.findById(id)
                    .orElseThrow();

            mentora.setNome(nome);
            if (email != null) mentora.setEmail(email.trim().toLowerCase(java.util.Locale.ROOT));


            mentoraRepository.save(mentora);
        }

        if (nome == null || nome.isBlank() || nome.length() > 100 || usuario == null || usuario.isBlank()
                || usuario.length() > 100 || biografia == null || biografia.length() > 255)
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "Dados de perfil inválidos.");
        perfil.setUsuario(usuario.trim());
        if (email != null) perfil.setEmailIdentidade(email.trim().toLowerCase(java.util.Locale.ROOT));
        perfil.setBiografia(biografia);

        if (pfp != null && !pfp.isEmpty()) {

            String urlImagem = cloudinaryService.uploadFile(pfp);

            perfil.setPfp(urlImagem);
        }

        if (background != null && !background.isEmpty()) {

            String urlImagem = cloudinaryService.uploadFile(background);

            perfil.setBackground(urlImagem);
        }

        perfilRepository.save(perfil);

        return buscarPerfil(role, id);
    }

    @jakarta.transaction.Transactional
    public void alterarSenha(String role, Integer id, String senhaAtual, String novaSenha, String confirmacao) {
        if (!acesso.proprio(role, id) || !("estudantes".equals(role) || "mentoras".equals(role)))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN);
        if (senhaAtual == null || senhaAtual.isBlank() || senhaAtual.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72
                || novaSenha == null || novaSenha.isBlank() || novaSenha.length() < 8
                || novaSenha.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72 || !novaSenha.equals(confirmacao))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "Confira os campos de senha.");
        // A versão de credenciais impede duas alterações concorrentes de vencerem com a mesma senha atual.
        if ("estudantes".equals(role)) {
            var conta = estudanteRepository.findById(id).orElseThrow();
            conferirSenha(senhaAtual, conta.getSenha());
            conta.setSenha("{bcrypt}" + encoder.encode(novaSenha));
            estudanteRepository.saveAndFlush(conta);
        } else {
            var conta = mentoraRepository.findById(id).orElseThrow();
            conferirSenha(senhaAtual, conta.getSenha());
            conta.setSenha("{bcrypt}" + encoder.encode(novaSenha));
            mentoraRepository.saveAndFlush(conta);
        }
    }

    private void conferirSenha(String senhaAtual, String hash) {
        if (hash == null || !hash.startsWith("{bcrypt}") || !encoder.matches(senhaAtual, hash.substring(8)))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN, "Não foi possível autorizar a alteração.");
    }

}
