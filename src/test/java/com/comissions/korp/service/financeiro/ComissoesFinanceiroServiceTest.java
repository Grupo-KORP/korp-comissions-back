package com.comissions.korp.service.financeiro;

import com.comissions.korp.entity.Comissao;
import com.comissions.korp.entity.ENUM.StatusComissao;
import com.comissions.korp.entity.Parcela;
import com.comissions.korp.config.PainelVendedorCache;
import com.comissions.korp.repository.ComissaoRepository;
import com.comissions.korp.repository.FinanceiroRepository;
import com.comissions.korp.repository.ItemPedidoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ComissoesFinanceiroServiceTest {

    @Mock
    private FinanceiroRepository financeiroRepository;
    @Mock
    private ItemPedidoRepository itemPedidoRepository;
    @Mock
    private ComissaoRepository comissaoRepository;
    @Mock
    private PainelVendedorCache painelVendedorCache;

    private ComissoesFinanceiroService service;

    @BeforeEach
    void setUp() {
        service = new ComissoesFinanceiroService(
                financeiroRepository,
                itemPedidoRepository,
                comissaoRepository,
                painelVendedorCache
        );
    }

    @Test
    void atualizarStatus_persisteNotaFiscalNormalizada() {
        Comissao comissao = new Comissao();
        comissao.setParcela(new Parcela());
        when(comissaoRepository.findById(10)).thenReturn(Optional.of(comissao));
        when(comissaoRepository.save(comissao)).thenReturn(comissao);

        StatusComissao resultado = service.atualizarStatus(10, StatusComissao.PAGA, " NF-123 ");

        assertThat(resultado).isEqualTo(StatusComissao.PAGA);
        assertThat(comissao.getStatusComissao()).isEqualTo(StatusComissao.PAGA);
        assertThat(comissao.getNotaFiscalVendedor()).isEqualTo("NF-123");
        verify(comissaoRepository).save(comissao);
    }

    @Test
    void atualizarStatus_notaOmitidaPreservaValorExistente() {
        Comissao comissao = new Comissao();
        comissao.setParcela(new Parcela());
        comissao.setNotaFiscalVendedor("NF-ANTIGA");
        when(comissaoRepository.findById(10)).thenReturn(Optional.of(comissao));
        when(comissaoRepository.save(comissao)).thenReturn(comissao);

        service.atualizarStatus(10, StatusComissao.PAGA, null);

        assertThat(comissao.getNotaFiscalVendedor()).isEqualTo("NF-ANTIGA");
    }

    @Test
    void atualizarStatus_notaEmBrancoLimpaValorExistente() {
        Comissao comissao = new Comissao();
        comissao.setParcela(new Parcela());
        comissao.setNotaFiscalVendedor("NF-ANTIGA");
        when(comissaoRepository.findById(10)).thenReturn(Optional.of(comissao));
        when(comissaoRepository.save(comissao)).thenReturn(comissao);

        service.atualizarStatus(10, StatusComissao.PENDENTE, "  ");

        assertThat(comissao.getNotaFiscalVendedor()).isNull();
    }
}
