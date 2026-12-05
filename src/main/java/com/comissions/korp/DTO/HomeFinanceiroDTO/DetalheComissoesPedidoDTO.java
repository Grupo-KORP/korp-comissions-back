package com.comissions.korp.DTO.HomeFinanceiroDTO;

import com.comissions.korp.DTO.HomeVendedorDTO.HomeVendedorResponseDTO.DetalheVendaDTO;

import java.util.List;

/** Modal da tela de Comissões: dados do pedido e todas as suas parcelas de comissão. */
public record DetalheComissoesPedidoDTO(
        DetalheVendaDTO detalhe,
        List<ComissaoParcelaDTO> parcelas
) {
}
