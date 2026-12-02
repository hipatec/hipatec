package com.solucao.hipatec.repository;
import com.solucao.hipatec.model.Moderacao;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
public interface ModeracaoRepository extends JpaRepository<Moderacao,Long> {
    java.util.List<Moderacao> findAllByOrderByIdDesc();
    Optional<Moderacao> findByDenunciaIdAndStatus(Long denunciaId,String status);
    Optional<Moderacao> findByPostIdAndComentarioId(String postId,String comentarioId);
}
