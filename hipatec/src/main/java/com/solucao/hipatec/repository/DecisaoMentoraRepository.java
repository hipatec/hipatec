package com.solucao.hipatec.repository;
import com.solucao.hipatec.model.DecisaoMentora;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface DecisaoMentoraRepository extends JpaRepository<DecisaoMentora,Long> {
    List<DecisaoMentora> findByMentoraIdOrderByIdDesc(Integer mentoraId);
    List<DecisaoMentora> findAllByOrderByIdDesc();
}
