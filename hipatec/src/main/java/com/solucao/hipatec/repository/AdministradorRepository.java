package com.solucao.hipatec.repository;
import com.solucao.hipatec.model.Administrador;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface AdministradorRepository extends JpaRepository<Administrador,Integer> {
    List<Administrador> findByEmailIgnoreCase(String email);
}
