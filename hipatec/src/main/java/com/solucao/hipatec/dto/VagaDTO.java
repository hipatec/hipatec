package com.solucao.hipatec.dto;
import com.solucao.hipatec.model.Vaga;
import java.time.LocalDateTime;
public record VagaDTO(Long id, String empresa, String titulo, String descricao, String modalidade, String local, String pais, String estado, String cidade, String area, String formacao, String senioridade, String idiomas, String contrato, String url, LocalDateTime publicadaEm, boolean editavel) {
    public static VagaDTO de(Vaga v, boolean editavel) {
        return new VagaDTO(v.getId(), v.getEmpresa(), v.getTitulo(), v.getDescricao(), v.getModalidade(), v.getLocal(), v.getPais(), v.getEstado(), v.getCidade(), v.getArea(), v.getFormacao(), v.getSenioridade(), v.getIdiomas(), v.getContrato(), com.solucao.hipatec.service.VagaUrl.paraLeitura(v.getUrl()), v.getPublicadaEm(), editavel);
    }
}
