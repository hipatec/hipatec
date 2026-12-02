package com.solucao.hipatec.service;
import com.solucao.hipatec.config.*;
import com.solucao.hipatec.dto.*;
import com.solucao.hipatec.model.Vaga;
import com.solucao.hipatec.repository.VagaRepository;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional
public class VagaService {
    private final VagaRepository repository;
    private final Acesso acesso;
    public VagaService(VagaRepository repository, Acesso acesso) { this.repository = repository; this.acesso = acesso; }
    private UsuarioSessao escritor() {
        var u = acesso.atual();
        if (!List.of("mentoras", "administradores").contains(u.role())) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return u;
    }
    private boolean editavel(Vaga v) {
        var u = acesso.atual();
        return List.of("mentoras", "administradores").contains(u.role()) && u.id().equals(v.getAutorId()) && u.role().equals(v.getAutorRole());
    }
    private Vaga obter(Long id) { return repository.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND)); }
    @Transactional(readOnly = true)
    public List<VagaDTO> listar() { acesso.atual(); return repository.findByAtivaTrueOrderByPublicadaEmDesc().stream().map(v -> VagaDTO.de(v, editavel(v))).toList(); }
    @Transactional(readOnly = true)
    public VagaDTO recuperar(Long id) { acesso.atual(); var v = obter(id); return VagaDTO.de(v, editavel(v)); }
    public VagaDTO criar(VagaEntrada e) {
        var u = escritor(); var v = new Vaga();
        v.setAutorId(u.id()); v.setAutorRole(u.role()); v.setPublicadaEm(LocalDateTime.now());
        aplicar(v, e); return VagaDTO.de(repository.save(v), true);
    }
    public VagaDTO editar(Long id, VagaEntrada e) {
        escritor(); var v = obter(id);
        if (!editavel(v)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        aplicar(v, e); return VagaDTO.de(repository.save(v), true);
    }
    private void aplicar(Vaga v, VagaEntrada e) {
        if (!VagaUrl.valida(e.url())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Link de candidatura HTTPS inválido.");
        v.setUrl(e.url() == null || e.url().isEmpty() ? null : e.url());
        v.setEmpresa(e.empresa());
        v.setTitulo(e.titulo());
        v.setDescricao(e.descricao());
        v.setModalidade(e.modalidade());
        v.setLocal(e.local());
        v.setPais(e.pais());
        v.setEstado(e.estado());
        v.setCidade(e.cidade());
        v.setArea(e.area());
        v.setFormacao(e.formacao());
        v.setSenioridade(e.senioridade());
        v.setIdiomas(e.idiomas());
        v.setContrato(e.contrato());
    }
}
