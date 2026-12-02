package com.solucao.hipatec.repository;

import com.solucao.hipatec.model.Perfil;

// import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
// import org.springframework.data.jpa.repository.query.Procedure;
// import org.springframework.data.repository.query.Param;
// import org.springframework.stereotype.Service;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PerfilRepository extends JpaRepository<Perfil, Integer> {
    @Query("SELECT p FROM Perfil p WHERE p.id_estudante = :id")
    Perfil buscarPorEstudante(Integer id);

    @Query("SELECT p FROM Perfil p WHERE p.id_mentora = :id")
    Perfil buscarPorMentora(Integer id);

    @Query("""
        SELECT p FROM Perfil p WHERE p.id <> :proprio
        AND (EXISTS (SELECT e.id FROM Estudante e WHERE e.id = p.id_estudante)
             OR EXISTS (SELECT m.id FROM Mentora m WHERE m.id = p.id_mentora AND m.aprovada = true))
        AND NOT EXISTS (SELECT s.id FROM Seguimento s WHERE s.seguidorPerfilId = :proprio AND s.seguidoPerfilId = p.id)
        ORDER BY p.id
        """)
    java.util.List<Perfil> sugestoes(@Param("proprio") Integer proprio);

    @Query("SELECT p FROM Perfil p WHERE lower(trim(p.usuario)) = lower(trim(:usuario))")
    java.util.List<Perfil> buscarUsuarios(@Param("usuario") String usuario);

    @Modifying
    @Query("""
            UPDATE Perfil p
            SET p.num_publicacoes =
                p.num_publicacoes + 1
            WHERE p.id = :id
            """)
    void incrementarPublicacoes(
            @Param("id") Integer id);
}