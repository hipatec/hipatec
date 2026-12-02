package com.solucao.hipatec.service;

import com.solucao.hipatec.config.Acesso;
import com.solucao.hipatec.model.*;
import com.solucao.hipatec.repository.PerfilRepository;
import jakarta.persistence.*;
import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

// Contrato local (docs/ADMIN-EXCLUSAO-LOCAL.md): remove credenciais/dados privados e vínculos; mantém o perfil
// anonimizado porque publicações, denúncias e vagas apontam para ele. Tombstone gravado por trigger no banco.
@Service
public class ContaService {
    private final Acesso acesso;
    private final PerfilRepository perfis;
    private final BCryptPasswordEncoder encoder;
    @PersistenceContext private EntityManager em;

    public ContaService(Acesso acesso, PerfilRepository perfis, BCryptPasswordEncoder encoder) {
        this.acesso = acesso; this.perfis = perfis; this.encoder = encoder;
    }

    /** Titular com sessão ativa. */
    @Transactional
    public void excluir(String senha, String confirmacao) {
        var usuario = acesso.atual();
        if (!"estudantes".equals(usuario.role()) && !"mentoras".equals(usuario.role()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Esta conta não pode ser excluída por aqui.");
        excluir(usuario.role(), usuario.id(), senha, confirmacao);
    }

    @Transactional
    public void excluirRestrita(com.solucao.hipatec.config.UsuarioSessao usuario, String senha, String confirmacao) {
        if (!usuario.equals(acesso.restrita())) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        // Mesma trava usada pelas decisões administrativas; revalidar DEPOIS de obtê-la.
        var conta = AdminService.travar(em, Mentora.class, usuario.id());
        if (conta == null || !acesso.valida(usuario)) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        excluir(usuario.role(), usuario.id(), senha, confirmacao);
    }

    /** Uso interno após autenticação da titular; não expor identidade informada pelo corpo em endpoint público. */
    @Transactional
    public void excluir(String role, Integer id, String senha, String confirmacao) {
        boolean estudante = "estudantes".equals(role);
        if (!"EXCLUIR".equals(confirmacao))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Digite EXCLUIR para confirmar.");
        // Trava a conta: duas exclusões simultâneas não passam juntas; a segunda encontra a conta já removida.
        Class<?> tipo = estudante ? Estudante.class : Mentora.class;
        Object conta = AdminService.travar(em, tipo, id);
        if (conta == null) throw new ResponseStatusException(HttpStatus.GONE, "Conta já excluída.");
        String hash = conta instanceof Estudante e ? e.getSenha() : ((Mentora) conta).getSenha();
        if (senha == null || senha.isEmpty() || senha.getBytes(StandardCharsets.UTF_8).length > 72 || !encoder.matches(senha, AdminService.hash(hash)))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Senha atual incorreta.");
        if (!estudante) {
            executar("DELETE FROM progresso_curso WHERE mentora_id = ?1", id);
            executar("DELETE FROM inscricao_curso WHERE mentora_id = ?1", id);
            // Mentorias e cursos não têm outra responsável: são encerrados junto com a conta (decisão local revisável).
            executar("DELETE FROM evento_mentoria WHERE mentoria_id IN (SELECT id FROM mentoria WHERE id_mentora = ?1)", id);
            executar("DELETE FROM inscricao_mentoria WHERE mentoria_id IN (SELECT id FROM mentoria WHERE id_mentora = ?1)", id);
            executar("DELETE FROM mentoria WHERE id_mentora = ?1", id);
            executar("DELETE FROM progresso_curso WHERE aula_id IN (SELECT a.id FROM aula_curso a JOIN modulo_curso m ON m.id=a.modulo_id JOIN curso c ON c.id=m.curso_id WHERE c.id_mentora=?1)", id);
            executar("DELETE FROM aula_curso WHERE modulo_id IN (SELECT m.id FROM modulo_curso m JOIN curso c ON c.id=m.curso_id WHERE c.id_mentora=?1)", id);
            executar("DELETE FROM modulo_curso WHERE curso_id IN (SELECT id FROM curso WHERE id_mentora=?1)", id);
            executar("DELETE FROM inscricao_curso WHERE curso_id IN (SELECT id FROM curso WHERE id_mentora=?1)", id);
            executar("DELETE FROM curso WHERE id_mentora = ?1", id);
        }

        var perfil = estudante ? perfis.buscarPorEstudante(id) : perfis.buscarPorMentora(id);
        if (perfil != null) {
            executar("DELETE FROM seguimento WHERE seguidor_perfil_id = ?1 OR seguido_perfil_id = ?1", perfil.getId());
            executar("DELETE FROM inscricao_evento WHERE perfil_id = ?1 OR evento_id IN (SELECT id FROM evento WHERE proprietario_perfil_id = ?1)", perfil.getId());
            executar("DELETE FROM evento WHERE proprietario_perfil_id = ?1", perfil.getId());
            // Perfil estável e anônimo: nenhum dado pessoal, sem vínculo com a conta removida.
            perfil.setId_estudante(null); perfil.setId_mentora(null); perfil.setBiografia(null);
            perfil.setPfp(null); perfil.setBackground(null); perfil.setUsuario("conta-excluida-" + perfil.getId());
        }
        if (estudante) {
            executar("DELETE FROM progresso_curso WHERE estudante_id = ?1", id);
            executar("DELETE FROM inscricao_curso WHERE estudante_id = ?1", id);
            executar("DELETE FROM inscricao_mentoria WHERE estudante_id = ?1", id);
            executar("DELETE FROM onboarding_respostas WHERE estudante_id = ?1", id);
        }
        em.createNativeQuery("DELETE FROM recuperacao_senha WHERE perfil = ?1 AND conta_id = ?2")
                .setParameter(1, role).setParameter(2, id).executeUpdate();
        em.flush();
        em.remove(conta);
        em.flush();
        // Sem tombstone (trigger ausente/desativada), a conta não some: a exceção desfaz toda a transação.
        if (contar("SELECT count(*) FROM conta_excluida WHERE origem = '" + (estudante ? "estudante" : "mentora") + "' AND origem_id = ?1", id) != 1)
            throw new IllegalStateException("Registro de exclusão ausente; exclusão desfeita.");
    }

    private long contar(String sql, Integer id) {
        return ((Number) em.createNativeQuery(sql).setParameter(1, id).getSingleResult()).longValue();
    }

    private void executar(String sql, Integer id) {
        em.createNativeQuery(sql).setParameter(1, id).executeUpdate();
    }
}
