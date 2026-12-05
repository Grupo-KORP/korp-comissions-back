package com.comissions.korp.service.financeiro;

import com.comissions.korp.config.PainelVendedorCache;
import com.comissions.korp.DTO.HomeFinanceiroDTO.ComissaoParcelaDTO;
import com.comissions.korp.DTO.HomeFinanceiroDTO.ComissoesPainelDTO;
import com.comissions.korp.entity.Comissao;
import com.comissions.korp.entity.ENUM.StatusComissao;
import com.comissions.korp.entity.ENUM.StatusParcela;
import com.comissions.korp.entity.Parcela;
import com.comissions.korp.exception.OperacaoNaoPermitida;
import com.comissions.korp.exception.RecursoNaoEncontrado;
import com.comissions.korp.repository.FinanceiroRepository;
import com.comissions.korp.repository.ItemPedidoRepository;
import com.comissions.korp.repository.ComissaoRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class ComissoesFinanceiroService {

    private static final int LIMITE_PROXIMAS_LIBERACOES = 5;
        private static final int TAMANHO_MAXIMO_PAGINA = 100;

    private final FinanceiroRepository financeiroRepository;
    private final ItemPedidoRepository itemPedidoRepository;
        private final ComissaoRepository comissaoRepository;
    private final PainelVendedorCache painelVendedorCache;

    public ComissoesFinanceiroService(
            FinanceiroRepository financeiroRepository,
                        ItemPedidoRepository itemPedidoRepository,
                        ComissaoRepository comissaoRepository,
            PainelVendedorCache painelVendedorCache
    ) {
        this.financeiroRepository = financeiroRepository;
        this.itemPedidoRepository = itemPedidoRepository;
                this.comissaoRepository = comissaoRepository;
        this.painelVendedorCache = painelVendedorCache;
    }

        @Transactional
        public StatusComissao atualizarStatus(Integer idComissao, StatusComissao novoStatus, String notaFiscalVendedor) {
                // Painel do vendedor muda com esta escrita: apaga o cache depois do commit
                painelVendedorCache.invalidarAposCommit();

                Comissao comissao = comissaoRepository.findById(idComissao)
                                .orElseThrow(() -> new RecursoNaoEncontrado("Comissão não encontrada com ID: " + idComissao));
                if (comissao.getStatusComissao() == StatusComissao.CANCELADA && novoStatus != StatusComissao.CANCELADA) {
                        throw new OperacaoNaoPermitida("Comissão cancelada não pode ser alterada.");
                }
                comissao.setStatusComissao(novoStatus);
                atualizarParcelaDoPedido(comissao.getParcela(), novoStatus);
                if (novoStatus != StatusComissao.PAGA) {
                        comissao.setDataPagamento(null);
                } else if (comissao.getDataPagamento() == null) {
                        comissao.setDataPagamento(LocalDate.now());
                }
                if (notaFiscalVendedor != null) {
                        String notaNormalizada = notaFiscalVendedor.trim();
                        comissao.setNotaFiscalVendedor(notaNormalizada.isEmpty() ? null : notaNormalizada);
                }
                return comissaoRepository.save(comissao).getStatusComissao();
        }

    /**
     * O financeiro controla só as comissões, e a parcela do pedido acompanha: comissão paga quer dizer
     * parcela paga, e comissão cancelada quer dizer parcela cancelada.
     */
    private void atualizarParcelaDoPedido(Parcela parcela, StatusComissao statusComissao) {
        if (parcela.getStatusParcela() == StatusParcela.CANCELADO) {
            return;
        }
        boolean paga = statusComissao == StatusComissao.PAGA;
        if (!paga) {
            parcela.setDataPagamento(null);
        } else if (parcela.getDataPagamento() == null) {
            parcela.setDataPagamento(LocalDate.now());
        }
        parcela.setStatusParcela(switch (statusComissao) {
            case PAGA -> StatusParcela.PAGO;
            case CANCELADA -> StatusParcela.CANCELADO;
            default -> StatusParcela.PENDENTE;
        });
    }

    @Transactional(readOnly = true)
    public ComissoesPainelDTO buscarPainel(
            PeriodoFinanceiro periodo,
            Integer dia,
            String busca,
            StatusComissao status,
            int pagina,
            int tamanho
    ) {
        LocalDate inicioPeriodo = dia == null ? periodo.inicio() : periodo.dia(dia);
        LocalDate fimPeriodo = dia == null ? periodo.fim() : inicioPeriodo;
        List<ComissaoParcelaDTO> todas = paraDTOs(financeiroRepository.buscarComissoesDoPeriodo(
                inicioPeriodo, fimPeriodo, StatusComissao.CANCELADA, StatusParcela.CANCELADO));

        List<ComissaoParcelaDTO> filtradas = todas.stream()
                .filter(linha -> status == null || linha.status() == status)
                .filter(linha -> correspondeBusca(linha, busca))
                .toList();
        int paginaResolvida = Math.max(pagina, 0);
        int tamanhoResolvido = Math.min(Math.max(tamanho, 1), TAMANHO_MAXIMO_PAGINA);
        long inicio = (long) paginaResolvida * tamanhoResolvido;
        List<ComissaoParcelaDTO> pagamentosPagina = inicio >= filtradas.size()
                ? List.of()
                : filtradas.subList((int) inicio, (int) Math.min(inicio + tamanhoResolvido, filtradas.size()));
        int totalPaginas = (int) Math.ceil((double) filtradas.size() / tamanhoResolvido);

        return new ComissoesPainelDTO(
                contar(todas, StatusComissao.PAGA),
                contar(todas, StatusComissao.LIBERADA),
                contar(todas, StatusComissao.PENDENTE),
                paginaResolvida,
                tamanhoResolvido,
                filtradas.size(),
                totalPaginas,
                pagamentosPagina,
                todas.stream()
                        .filter(linha -> linha.status() == StatusComissao.PENDENTE)
                        .limit(LIMITE_PROXIMAS_LIBERACOES)
                        .toList()
        );
    }

    /** Todas as parcelas de comissão do pedido, de qualquer mês e status (modal de detalhe). */
    @Transactional(readOnly = true)
    public List<ComissaoParcelaDTO> buscarParcelasDoPedido(Integer idPedido) {
        return paraDTOs(financeiroRepository.buscarComissoesDoPedido(idPedido));
    }

    private long contar(List<ComissaoParcelaDTO> linhas, StatusComissao status) {
        return linhas.stream().filter(linha -> linha.status() == status).count();
    }

    private boolean correspondeBusca(ComissaoParcelaDTO linha, String busca) {
        if (busca == null || busca.isBlank()) {
            return true;
        }

        String termo = busca.trim().toLowerCase(Locale.ROOT);

        return contem(linha.vendedor(), termo)
                || contem(linha.cliente(), termo)
                || correspondeCodigo(linha.codigoPedido(), termo)
                || contem(linha.produto(), termo);
    }

    /**
     * Busca por pedaços do código (ex.: 251126-P03): aceita "P03" ou "P3", só a data ("251126")
     * e a data digitada com barras ("25/11/26" ou "25/11").
     */
    private boolean correspondeCodigo(String codigo, String termo) {
        if (codigo == null) {
            return false;
        }
        String termoCodigo = termo.replace("/", "").replace(" ", "");
        if (termoCodigo.isEmpty()) {
            return false;
        }
        String completo = codigo.toLowerCase(Locale.ROOT);
        String semZerosAEsquerda = completo.replaceFirst("-p0*(\\d+)$", "-p$1");
        return completo.contains(termoCodigo) || semZerosAEsquerda.contains(termoCodigo);
    }

    private boolean contem(String valor, String termo) {
        return valor != null && valor.toLowerCase(Locale.ROOT).contains(termo);
    }

    private List<ComissaoParcelaDTO> paraDTOs(List<Comissao> comissoes) {
        List<Integer> idsPedido = comissoes.stream()
                .map(comissao -> comissao.getPedido().getIdPedido())
                .distinct()
                .toList();
        Map<Integer, String> produtosPorPedido = idsPedido.isEmpty()
                ? Map.of()
                : itemPedidoRepository.buscarItensDosPedidos(idsPedido).stream()
                        .collect(Collectors.groupingBy(
                                item -> item.getPedido().getIdPedido(),
                                Collectors.mapping(item -> item.getProduto().getNome(), Collectors.joining(", "))
                        ));
        return comissoes.stream()
                .map(comissao -> paraDTO(comissao, produtosPorPedido))
                .toList();
    }

    private ComissaoParcelaDTO paraDTO(Comissao comissao, Map<Integer, String> produtosPorPedido) {
        var pedido = comissao.getPedido();
        var parcela = comissao.getParcela();
        var cliente = pedido.getCliente();
        String nomeCliente = cliente.getNomeFantasia() == null || cliente.getNomeFantasia().isBlank()
                ? cliente.getRazaoSocial()
                : cliente.getNomeFantasia();

        return new ComissaoParcelaDTO(
                comissao.getId(),
                pedido.getIdPedido(),
                pedido.getCodigo(),
                produtosPorPedido.get(pedido.getIdPedido()),
                nomeCliente,
                comissao.getUsuario().getNome(),
                comissao.getValorComissao(),
                parcela.getNumeroParcela(),
                parcela.getPagamento().getQuantidadeParcelas(),
                parcela.getDataVencimento(),
                comissao.getStatusComissao(),
                comissao.getNotaFiscalVendedor()
        );
    }
}