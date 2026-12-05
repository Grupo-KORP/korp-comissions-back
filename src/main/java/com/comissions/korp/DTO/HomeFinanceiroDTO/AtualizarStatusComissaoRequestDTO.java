package com.comissions.korp.DTO.HomeFinanceiroDTO;

import com.comissions.korp.entity.ENUM.StatusComissao;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record AtualizarStatusComissaoRequestDTO(
        @NotNull StatusComissao status,
        @Size(max = 100) String notaFiscalVendedor
) {
}