package com.comissions.korp.service;

import com.comissions.korp.DTO.HomeVendedorDTO.FiltroStatusVenda;
import com.comissions.korp.DTO.HomeVendedorDTO.FiltroStatusVenda.LinhasTabela;
import com.comissions.korp.DTO.HomeVendedorDTO.HomeVendedorPainelDTO;
import com.comissions.korp.DTO.HomeVendedorDTO.HomeVendedorPainelDTO.LinhaPainelDTO;
import com.comissions.korp.DTO.HomeVendedorDTO.HomeVendedorPainelDTO.ResumoDTO;
import com.comissions.korp.DTO.HomeVendedorDTO.HomeVendedorResponseDTO.DetalheVendaDTO;
import com.comissions.korp.DTO.HomeVendedorDTO.HomeVendedorResponseDTO.ParcelaDTO;
import com.comissions.korp.DTO.HomeVendedorDTO.HomeVendedorResponseDTO.PedidoVendaDTO;
import com.comissions.korp.DTO.HomeVendedorDTO.HomeVendedorResponseDTO.PessoaDTO;
import com.comissions.korp.DTO.HomeVendedorDTO.HomeVendedorResponseDTO.ProdutoVendaDTO;
import com.comissions.korp.DTO.HomeVendedorDTO.HomeVendedorResponseDTO.VendaResumoDTO;
import com.comissions.korp.DTO.HomeVendedorDTO.ResumoStatusDTO;
import com.comissions.korp.DTO.PaginaDTO;
import com.comissions.korp.config.CacheConfig;
import com.comissions.korp.entity.Cliente;
import com.comissions.korp.entity.Comissao;
import com.comissions.korp.entity.Contato;
import com.comissions.korp.entity.Distribuidor;
import com.comissions.korp.entity.ENUM.MetodoPagamento;
import com.comissions.korp.entity.ENUM.StatusComissao;
import com.comissions.korp.entity.ENUM.StatusParcela;
import com.comissions.korp.entity.Endereco;
import com.comissions.korp.entity.ItemPedido;
import com.comissions.korp.entity.Pagamento;
import com.comissions.korp.entity.Parcela;
import com.comissions.korp.entity.Pedido;
import com.comissions.korp.exception.RecursoNaoEncontrado;
import com.comissions.korp.repository.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class HomeVendedorService {

    private static final Logger log = LoggerFactory.getLogger(HomeVendedorService.class);

    private static final Locale LOCALE_BR = Locale.forLanguageTag("pt-BR");
    private static final String[] MESES = {
            "Janeiro", "Fevereiro", "Março", "Abril", "Maio", "Junho",
            "Julho", "Agosto", "Setembro", "Outubro", "Novembro", "Dezembro"
    };

    /** Teto de linhas por página (o front usa 5; o PDF pede páginas maiores). */
    private static final int TAMANHO_MAXIMO_PAGINA = 100;
    /** Ordenação fixa: o cliente não escolhe o campo, só a página e o tamanho. */
    private static final Sort ORDENACAO_VENDAS = Sort.by(Sort.Direction.DESC, "dataPedido", "idPedido");

    private static final List<StatusComissao> STATUS_PARCELAS_DO_PERIODO = FiltroStatusVenda.TODAS.getStatusComissoes();
    private static final String TENDENCIA_SEM_BASE = "Novo";

    private final PedidoRepository pedidoPainelRepository;
    private final ItemPedidoRepository itemPedidoRepository;
    private final ComissaoRepository comissaoRepository;
    private final EnderecoRepository enderecoRepository;
    private final ContatoRepository contatoRepository;
    private final PagamentoRepository pagamentoRepository;

    public HomeVendedorService(
            PedidoRepository pedidoPainelRepository,
            ItemPedidoRepository itemPedidoRepository,
            ComissaoRepository comissaoRepository,
            EnderecoRepository enderecoRepository,
            ContatoRepository contatoRepository,
            PagamentoRepository pagamentoRepository
    ) {
        this.pedidoPainelRepository = pedidoPainelRepository;
        this.itemPedidoRepository = itemPedidoRepository;
        this.comissaoRepository = comissaoRepository;
        this.enderecoRepository = enderecoRepository;
        this.contatoRepository = contatoRepository;
        this.pagamentoRepository = pagamentoRepository;
    }

    private record Intervalo(LocalDate inicio, LocalDate fim) {
    }

    private record VendaDoPainel(Pedido pedido, List<Comissao> doPainel, List<Comissao> todas) {
    }

    /** comissao == null: linha VENDA; caso contrário, linha PAGAMENTO daquela parcela. */
    private record LinhaPedido(VendaDoPainel venda, Comissao comissao) {
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Painel (listagem paginada + resumo)
    // ═══════════════════════════════════════════════════════════════════════════

    /**
     * Cache (Redis): a 1ª chamada com a mesma chave (vendedor + período + filtro + página) monta o
     * painel a partir do banco e guarda o resultado; as seguintes devolvem o que está no Redis,
     * sem rodar este método, até expirar (TTL) ou até uma escrita apagar o cache (PainelVendedorCache,
     * chamado em PedidoService, ItemPedidoService e ComissoesFinanceiroService). Ver CacheConfig.
     */
    @Cacheable(cacheNames = CacheConfig.PAINEL_VENDEDOR, keyGenerator = CacheConfig.CHAVE_PAINEL_VENDEDOR)
    @Transactional(readOnly = true)
    public HomeVendedorPainelDTO buscarPainel(
            Integer idVendedor,
            Integer ano,
            Integer mes,
            Integer dia,
            FiltroStatusVenda filtro,
            Pageable pageable
    ) {
        log.info("Painel do vendedor {} montado a partir do banco (cache miss): ano={}, mes={}, dia={}, filtro={}, pagina={}",
                idVendedor, ano, mes, dia, filtro, pageable.getPageNumber());
        YearMonth periodo = resolverPeriodo(ano, mes);
        Intervalo intervalo = resolverIntervalo(periodo, dia);

        Pageable paginacao = PageRequest.of(
                Math.max(pageable.getPageNumber(), 0),
                Math.min(Math.max(pageable.getPageSize(), 1), TAMANHO_MAXIMO_PAGINA),
                ORDENACAO_VENDAS
        );

        // 1 query: pedidos que geram linhas no filtro (a paginação é por linha, feita em memória).
        // VENDAS lista só as vendas feitas no período; os demais filtros incluem pedidos de outros
        // meses quando eles têm parcelas no período.
        List<Pedido> pedidos = filtro == FiltroStatusVenda.VENDAS
                ? pedidoPainelRepository.listarVendasDoPeriodo(
                        idVendedor, intervalo.inicio(), intervalo.fim(), ORDENACAO_VENDAS)
                : pedidoPainelRepository.listarPedidosDoPainel(
                        idVendedor,
                        intervalo.inicio(),
                        intervalo.fim(),
                        filtro.getStatusComissoes(),
                        StatusParcela.CANCELADO,
                        filtro.isIncluiEmAndamento(),
                        filtro.isIncluiVendaDoPeriodo(),
                        ORDENACAO_VENDAS
                );

        // 1 query: comissões/parcelas desses pedidos (necessárias para saber quantas linhas cada um gera)
        Map<Integer, List<Comissao>> comissoesPorPedido = buscarComissoesPorPedido(idVendedor, pedidos);

        List<LinhaPedido> linhas = montarLinhas(pedidos, comissoesPorPedido, intervalo, filtro);
        Page<LinhaPainelDTO> paginaLinhas = paginarLinhas(linhas, paginacao);

        ResumoDTO resumo = montarResumo(idVendedor, periodo, dia, intervalo);

        List<ParcelaDTO> parcelasDoPeriodo = comissaoRepository
                .buscarComissoesPorStatusNoPeriodo(
                        idVendedor,
                        STATUS_PARCELAS_DO_PERIODO,
                        intervalo.inicio(),
                        intervalo.fim(),
                        StatusParcela.CANCELADO
                )
                .stream()
                .map(this::criarParcela)
                .toList();

        return new HomeVendedorPainelDTO(
                periodo.getYear(),
                periodo.getMonthValue(),
                nomeMes(periodo),
                resumo,
                parcelasDoPeriodo,
                PaginaDTO.de(paginaLinhas)
        );
    }

    /**
     * Achata cada pedido em linhas, na ordem da tabela, conforme o filtro:
     * <ul>
     *   <li>VENDAS_E_PARCELAS: linha VENDA (só se o pedido foi feito no período) seguida de uma
     *   linha PAGAMENTO por parcela de comissão do painel</li>
     *   <li>SOMENTE_VENDAS: uma linha VENDA por pedido listado (o mesmo conjunto contado no card)</li>
     *   <li>SOMENTE_PARCELAS: só as linhas PAGAMENTO</li>
     * </ul>
     */
    private List<LinhaPedido> montarLinhas(
            List<Pedido> pedidos,
            Map<Integer, List<Comissao>> comissoesPorPedido,
            Intervalo intervalo,
            FiltroStatusVenda filtro
    ) {
        LinhasTabela tipoLinhas = filtro.getLinhasTabela();
        List<LinhaPedido> linhas = new ArrayList<>();
        for (Pedido pedido : pedidos) {
            List<Comissao> todasDoPedido = comissoesPorPedido.getOrDefault(pedido.getIdPedido(), List.of());
            List<Comissao> doPainel = todasDoPedido.stream()
                    .filter(comissao -> comissaoEntraNoPainel(comissao, intervalo, filtro))
                    .sorted(Comparator.comparing(comissao -> comissao.getParcela().getNumeroParcela()))
                    .toList();
            VendaDoPainel venda = new VendaDoPainel(pedido, doPainel, todasDoPedido);

            boolean exibeVenda = switch (tipoLinhas) {
                case SOMENTE_VENDAS -> true;
                case VENDAS_E_PARCELAS -> dentroDoIntervalo(pedido.getDataPedido(), intervalo);
                case SOMENTE_PARCELAS -> false;
            };
            if (exibeVenda) {
                linhas.add(new LinhaPedido(venda, null));
            }
            if (tipoLinhas != LinhasTabela.SOMENTE_VENDAS) {
                doPainel.forEach(comissao -> linhas.add(new LinhaPedido(venda, comissao)));
            }
        }
        return linhas;
    }

    /** Monta os DTOs só das linhas da página (cada venda é montada uma vez, mesmo com várias linhas). */
    private Page<LinhaPainelDTO> paginarLinhas(List<LinhaPedido> linhas, Pageable paginacao) {
        int inicio = (int) Math.min(paginacao.getOffset(), linhas.size());
        int fim = Math.min(inicio + paginacao.getPageSize(), linhas.size());

        Map<Integer, VendaResumoDTO> vendasDaPagina = new HashMap<>();
        List<LinhaPainelDTO> conteudo = linhas.subList(inicio, fim).stream()
                .map(linha -> {
                    VendaDoPainel venda = linha.venda();
                    VendaResumoDTO vendaDTO = vendasDaPagina.computeIfAbsent(
                            venda.pedido().getIdPedido(),
                            id -> criarVendaResumo(venda.pedido(), venda.doPainel(), venda.todas())
                    );
                    return linha.comissao() == null
                            ? LinhaPainelDTO.venda(vendaDTO)
                            : LinhaPainelDTO.pagamento(vendaDTO, criarParcela(linha.comissao()));
                })
                .toList();

        return new PageImpl<>(conteudo, paginacao, linhas.size());
    }

    private boolean dentroDoIntervalo(LocalDate data, Intervalo intervalo) {
        return data != null && !data.isBefore(intervalo.inicio()) && !data.isAfter(intervalo.fim());
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Detalhe de uma venda (carregado só ao abrir o modal)
    // ═══════════════════════════════════════════════════════════════════════════

    @Transactional(readOnly = true)
    public DetalheVendaDTO buscarDetalheVenda(Integer idVendedor, Integer idPedido) {
        boolean pertenceAoVendedor = pedidoPainelRepository.existsByIdPedidoAndUsuario_IdUsuario(idPedido, idVendedor)
                || comissaoRepository.existsByPedido_IdPedidoAndUsuario_IdUsuario(idPedido, idVendedor);

        // 404 também quando a venda é de outro vendedor, para não expor que ela existe
        Pedido pedido = pedidoPainelRepository.findByIdPedidoAndAtivoTrue(idPedido)
                .filter(p -> pertenceAoVendedor)
                .orElseThrow(() -> new RecursoNaoEncontrado("Venda não encontrada com ID: " + idPedido));

        return montarDetalheVenda(pedido, idVendedor);
    }

    /** Mesmo detalhe, sem conferir o dono: usado pelo financeiro, que vê os pedidos de todos os vendedores. */
    @Transactional(readOnly = true)
    public DetalheVendaDTO buscarDetalheVendaFinanceiro(Integer idPedido) {
        Pedido pedido = pedidoPainelRepository.findByIdPedidoAndAtivoTrue(idPedido)
                .orElseThrow(() -> new RecursoNaoEncontrado("Venda não encontrada com ID: " + idPedido));
        return montarDetalheVenda(pedido, pedido.getUsuario().getIdUsuario());
    }

    private DetalheVendaDTO montarDetalheVenda(Pedido pedido, Integer idVendedor) {
        List<ItemPedido> itens = itemPedidoRepository.findByPedido(pedido);
        List<Comissao> comissoes = comissaoRepository.buscarComissoesDosPedidos(List.of(pedido.getIdPedido()), idVendedor);
        return criarDetalheVenda(pedido, itens, comissoes);
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Período e filtros
    // ═══════════════════════════════════════════════════════════════════════════

    private YearMonth resolverPeriodo(Integer ano, Integer mes) {
        LocalDate hoje = LocalDate.now();
        int anoResolvido = ano == null ? hoje.getYear() : ano;
        int mesResolvido = mes == null ? hoje.getMonthValue() : mes;

        if (mesResolvido < 1 || mesResolvido > 12) {
            throw new IllegalArgumentException("Mês inválido: informe um valor entre 1 e 12.");
        }

        return YearMonth.of(anoResolvido, mesResolvido);
    }

    private Intervalo resolverIntervalo(YearMonth periodo, Integer dia) {
        if (dia == null) {
            return new Intervalo(periodo.atDay(1), periodo.atEndOfMonth());
        }
        if (dia < 1 || dia > periodo.lengthOfMonth()) {
            throw new IllegalArgumentException("Dia inválido: informe um valor entre 1 e " + periodo.lengthOfMonth() + ".");
        }
        LocalDate data = periodo.atDay(dia);
        return new Intervalo(data, data);
    }

    private Map<Integer, List<Comissao>> buscarComissoesPorPedido(Integer idVendedor, List<Pedido> pedidos) {
        if (pedidos.isEmpty()) {
            return Map.of();
        }
        List<Integer> ids = pedidos.stream().map(Pedido::getIdPedido).toList();
        return comissaoRepository.buscarComissoesDosPedidos(ids, idVendedor).stream()
                .collect(Collectors.groupingBy(comissao -> comissao.getPedido().getIdPedido()));
    }

    /** Mesma regra do EXISTS da query do painel, aplicada em memória às comissões dos pedidos listados. */
    private boolean comissaoEntraNoPainel(Comissao comissao, Intervalo intervalo, FiltroStatusVenda filtro) {
        Parcela parcela = comissao.getParcela();
        LocalDate vencimento = parcela.getDataVencimento();
        return !vencimento.isBefore(intervalo.inicio())
                && !vencimento.isAfter(intervalo.fim())
                && parcela.getStatusParcela() != StatusParcela.CANCELADO
                && filtro.getStatusComissoes().contains(comissao.getStatusComissao());
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Resumo (cards / projeção / tendência) — agregado no banco, sem carregar entidades
    // ═══════════════════════════════════════════════════════════════════════════

    /**
     * Cada tendência compara o indicador do próprio card com o mesmo período do mês anterior:
     * vendas (pela data do pedido) x vendas, comissões liberadas x liberadas (pelo vencimento da
     * parcela) e comissão bruta (todas as parcelas não canceladas, de qualquer status) x comissão bruta.
     */
    private ResumoDTO montarResumo(Integer idVendedor, YearMonth periodo, Integer dia, Intervalo intervalo) {
        Intervalo intervaloAnterior = resolverIntervaloMesAnterior(periodo, dia);

        Map<StatusComissao, ResumoStatusDTO> atual = resumirPorStatus(idVendedor, intervalo);
        Map<StatusComissao, ResumoStatusDTO> mesAnterior = resumirPorStatus(idVendedor, intervaloAnterior);
        long totalVendas = contarVendas(idVendedor, intervalo);
        long totalVendasMesAnterior = contarVendas(idVendedor, intervaloAnterior);

        BigDecimal projecao = totalGeral(atual);
        BigDecimal projecaoMesAnterior = totalGeral(mesAnterior);
        long liberadas = quantidadeLiberadas(atual);
        long liberadasMesAnterior = quantidadeLiberadas(mesAnterior);

        return new ResumoDTO(
                (int) totalVendas,
                (int) liberadas,
                (int) quantidade(atual, StatusComissao.PENDENTE),
                projecao,
                (int) quantidade(atual, StatusComissao.PAGA),
                (int) quantidadeGeral(atual),
                calcularTendencia(projecao, projecaoMesAnterior),
                calcularTendencia(BigDecimal.valueOf(totalVendas), BigDecimal.valueOf(totalVendasMesAnterior)),
                calcularTendencia(BigDecimal.valueOf(liberadas), BigDecimal.valueOf(liberadasMesAnterior))
        );
    }

    /** Mesmo recorte do período atual, um mês antes (mês inteiro ou o mesmo dia, limitado ao fim do mês). */
    private Intervalo resolverIntervaloMesAnterior(YearMonth periodo, Integer dia) {
        YearMonth anterior = periodo.minusMonths(1);
        if (dia == null) {
            return new Intervalo(anterior.atDay(1), anterior.atEndOfMonth());
        }
        LocalDate data = anterior.atDay(Math.min(dia, anterior.lengthOfMonth()));
        return new Intervalo(data, data);
    }

    private long contarVendas(Integer idVendedor, Intervalo intervalo) {
        return pedidoPainelRepository.contarVendasDoPeriodo(idVendedor, intervalo.inicio(), intervalo.fim());
    }

    private long quantidadeLiberadas(Map<StatusComissao, ResumoStatusDTO> resumo) {
        return quantidade(resumo, StatusComissao.LIBERADA) + quantidade(resumo, StatusComissao.PAGA);
    }

    private long quantidadeGeral(Map<StatusComissao, ResumoStatusDTO> resumo) {
        return resumo.keySet().stream().mapToLong(status -> quantidade(resumo, status)).sum();
    }

    private BigDecimal totalGeral(Map<StatusComissao, ResumoStatusDTO> resumo) {
        return resumo.keySet().stream()
                .map(status -> total(resumo, status))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /**
     * Quantidade e soma por status no período. Comissões CANCELADA ficam de fora: não entram na
     * projeção ("comissão bruta a receber"), no total de parcelas nem na tendência.
     */
    private Map<StatusComissao, ResumoStatusDTO> resumirPorStatus(Integer idVendedor, Intervalo intervalo) {
        return comissaoRepository
                .resumirPorStatus(idVendedor, intervalo.inicio(), intervalo.fim(), StatusParcela.CANCELADO)
                .stream()
                .filter(linha -> linha.status() != StatusComissao.CANCELADA)
                .collect(Collectors.toMap(ResumoStatusDTO::status, Function.identity()));
    }

    private long quantidade(Map<StatusComissao, ResumoStatusDTO> resumo, StatusComissao status) {
        ResumoStatusDTO linha = resumo.get(status);
        return linha == null || linha.quantidade() == null ? 0L : linha.quantidade();
    }

    private BigDecimal total(Map<StatusComissao, ResumoStatusDTO> resumo, StatusComissao status) {
        ResumoStatusDTO linha = resumo.get(status);
        return linha == null || linha.total() == null ? BigDecimal.ZERO : linha.total();
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Montagem de DTOs
    // ═══════════════════════════════════════════════════════════════════════════

    private VendaResumoDTO criarVendaResumo(Pedido pedido, List<Comissao> comissoes, List<Comissao> todasComissoesDoPedido) {
        BigDecimal totalComissao = somarComissoes(comissoes);

        VendaResumoDTO venda = new VendaResumoDTO();
        // id e nome usam o código do pedido (ex.: 251126-P03); idPedido segue sendo o id técnico.
        venda.setId(pedido.getCodigo());
        venda.setIdPedido(pedido.getIdPedido());
        venda.setNome(pedido.getCodigo());
        venda.setCliente(criarNomeClienteTabela(pedido.getCliente()));
        venda.setValorComissao(totalComissao);
        // A linha "Venda" mostra o total do período; o detalhamento por parcela agora é
        // uma linha "Pagamento" própria no front (ver criarParcelas/criarParcela abaixo).
        venda.setComissao(formatarMoeda(totalComissao));
        // Status da linha "Venda" reflete o pedido em si, não mais o status das comissões
        // (isso agora aparece separado, em cada linha "Pagamento").
        venda.setStatus(statusPedidoLabel(pedido));
        venda.setTipo(tipoPedido(pedido));
        venda.setDataVenda(pedido.getDataPedido());
        venda.setParcelas(criarParcelas(comissoes));
        venda.setParcelasDaVenda(criarParcelas(todasComissoesDoPedido));
        return venda;
    }

    /**
     * PedidoService só atribui dois valores a statusPedido: "EM_ANDAMENTO" na criação
     * (criarPedidoFromRequest) e "APROVADO" quando a comissão é criada (criarComissao /
     * editarPedidoFromPedidoEditRequest). O default 'PENDENTE' do banco nunca é usado na
     * prática, pois o service sempre sobrescreve para EM_ANDAMENTO. Por isso o fallback
     * abaixo cobre diretamente o caso APROVADO.
     */
    private String statusPedidoLabel(Pedido pedido) {
        return isEmAndamento(pedido) ? "Em andamento" : "Aprovada";
    }

    private String tipoPedido(Pedido pedido) {
        return isEmAndamento(pedido) ? "andamento" : "aprovada";
    }

    private boolean isEmAndamento(Pedido pedido) {
        return "EM_ANDAMENTO".equalsIgnoreCase(pedido.getStatusPedido());
    }

    private DetalheVendaDTO criarDetalheVenda(Pedido pedido, List<ItemPedido> itens, List<Comissao> comissoes) {
        DetalheVendaDTO detalhe = new DetalheVendaDTO();
        detalhe.setCliente(criarPessoaCliente(pedido.getCliente()));
        detalhe.setDistribuidor(criarPessoaDistribuidor(pedido.getDistribuidor()));
        detalhe.setProduto(criarProdutoVenda(pedido, itens));
        detalhe.setProdutos(itens.stream()
                .sorted(Comparator.comparing(ItemPedido::getIdItemPedido))
                .map(item -> criarProdutoVenda(pedido, item))
                .toList());
        detalhe.setPedido(criarPedidoVenda(pedido, comissoes));
        return detalhe;
    }

    private PedidoVendaDTO criarPedidoVenda(Pedido pedido, List<Comissao> comissoes) {
        PedidoVendaDTO dto = new PedidoVendaDTO();
        dto.setIdPedido(pedido.getIdPedido());
        dto.setStatusPedido(pedido.getStatusPedido());
        dto.setNumeroNotaDistribuidor(pedido.getNumeroNotaDistribuidor());
        dto.setObservacoes(pedido.getObservacoes());
        dto.setEntrega(pedido.getEntrega());
        dto.setDatasPagamento(List.of());

        if (pedido.getMetodoPagamento() != null) {
            dto.setMetodoPagamento(pedido.getMetodoPagamento().name());
        }

        pagamentoRepository.findByPedido_IdPedido(pedido.getIdPedido()).ifPresent(pagamento -> {
            dto.setMetodoPagamento(pagamento.getMetodoPagamento().name());
            dto.setParcelado(pagamento.getParcelado());
            dto.setQuantidadeParcelas(pagamento.getQuantidadeParcelas());
            dto.setDatasPagamento(comissoes.stream()
                    .map(Comissao::getParcela)
                    .sorted(Comparator.comparing(Parcela::getNumeroParcela))
                    .map(Parcela::getPrazoDias)
                    .filter(Objects::nonNull)
                    .toList());
        });

        return dto;
    }

    private PessoaDTO criarPessoaCliente(Cliente cliente) {
        PessoaDTO pessoa = new PessoaDTO();
        pessoa.setId(cliente.getIdCliente());
        pessoa.setRazaoSocial(cliente.getRazaoSocial());
        pessoa.setNomeFantasia(cliente.getNomeFantasia());
        pessoa.setCnpj(cliente.getCnpj());
        pessoa.setInscricaoEstadual(cliente.getInscricaoEstadual());
        pessoa.setTelefone(cliente.getTelefone());
        pessoa.setEmail(cliente.getEmail());

        enderecoRepository.findFirstByCliente_IdCliente(cliente.getIdCliente())
                .ifPresent(endereco -> preencherEndereco(pessoa, endereco));
        contatoRepository.findByClienteAndAtivoTrue(cliente).stream()
                .findFirst()
                .ifPresent(contato -> preencherContato(pessoa, contato));

        return pessoa;
    }

    private PessoaDTO criarPessoaDistribuidor(Distribuidor distribuidor) {
        PessoaDTO pessoa = new PessoaDTO();
        pessoa.setId(distribuidor.getIdDistribuidor());
        pessoa.setRazaoSocial(distribuidor.getRazaoSocial());
        pessoa.setNomeFantasia(distribuidor.getNomeFantasia());
        pessoa.setCnpj(distribuidor.getCnpj());
        pessoa.setInscricaoEstadual(distribuidor.getInscricaoEstadual());
        pessoa.setTelefone(distribuidor.getTelefone());
        pessoa.setEmail(distribuidor.getEmail());

        enderecoRepository.findFirstByDistribuidor_IdDistribuidor(distribuidor.getIdDistribuidor())
                .ifPresent(endereco -> preencherEndereco(pessoa, endereco));
        contatoRepository.findByDistribuidorAndAtivoTrue(distribuidor).stream()
                .findFirst()
                .ifPresent(contato -> preencherContato(pessoa, contato));

        return pessoa;
    }

    private ProdutoVendaDTO criarProdutoVenda(Pedido pedido, List<ItemPedido> itens) {
        Optional<ItemPedido> primeiroItem = itens.stream()
                .min(Comparator.comparing(ItemPedido::getIdItemPedido));

        ProdutoVendaDTO produto = new ProdutoVendaDTO();
        produto.setEntrega(pedido.getEntrega());

        if (primeiroItem.isEmpty()) {
            produto.setValorTotal(pedido.getValorTotalDistr());
            produto.setTotalFaturado(pedido.getValorTotalCliente());
            return produto;
        }

        return criarProdutoVenda(pedido, primeiroItem.get());
    }

    private ProdutoVendaDTO criarProdutoVenda(Pedido pedido, ItemPedido item) {
        ProdutoVendaDTO produto = new ProdutoVendaDTO();
        produto.setEntrega(pedido.getEntrega());
        produto.setIdItemPedido(item.getIdItemPedido());
        produto.setIdProduto(item.getProduto().getIdProduto());
        produto.setDescricao(item.getProduto().getNome());
        produto.setPn(item.getProduto().getPartNumber());
        produto.setQuantidade(item.getQuantidade());
        produto.setValorUnitario(item.getVlrUnitDistr());
        produto.setValorTotal(item.getVlrTotalDistr());
        produto.setValorUnitarioFaturado(item.getVlrUnitCliente());
        produto.setTotalFaturado(item.getVlrTotalCliente());
        return produto;
    }

    private List<ParcelaDTO> criarParcelas(List<Comissao> comissoes) {
        return comissoes.stream()
                .sorted(Comparator.comparing(comissao -> comissao.getParcela().getNumeroParcela()))
                .map(this::criarParcela)
                .toList();
    }

    private ParcelaDTO criarParcela(Comissao comissao) {
        Parcela parcela = comissao.getParcela();
        Pagamento pagamento = parcela.getPagamento();
        Integer totalParcelas = pagamento.getQuantidadeParcelas();

        ParcelaDTO dto = new ParcelaDTO();
        dto.setIdParcela(parcela.getId());
        dto.setPedidoId(comissao.getPedido().getIdPedido());
        dto.setCodigoPedido(comissao.getPedido().getCodigo());
        dto.setCliente(nomeEmpresa(comissao.getPedido().getCliente()));
        dto.setNumeroParcela(parcela.getNumeroParcela());
        dto.setTotalParcelas(totalParcelas);
        dto.setLabel(totalParcelas == null || (totalParcelas <= 1 && pagamento.getMetodoPagamento() != MetodoPagamento.BOLETO)
                ? "À vista"
                : "Parcela " + parcela.getNumeroParcela() + "/" + totalParcelas);
        dto.setValor(comissao.getValorComissao());
        // Status bruto do enum (PENDENTE/LIBERADA/PAGA); o rótulo em português
        // e a cor de cada linha "Pagamento" ficam a cargo do front.
        dto.setStatus(comissao.getStatusComissao().name());
        dto.setDataVencimento(parcela.getDataVencimento());
        return dto;
    }

    private String criarNomeClienteTabela(Cliente cliente) {
        String contato = contatoRepository.findByClienteAndAtivoTrue(cliente).stream()
                .findFirst()
                .map(Contato::getNome)
                .orElse(cliente.getNomeFantasia());
        String empresa = nomeEmpresa(cliente);

        if (contato == null || contato.isBlank()) {
            return empresa;
        }

        return contato + " - " + empresa;
    }

    private String nomeEmpresa(Cliente cliente) {
        if (cliente == null) {
            return null;
        }
        return cliente.getNomeFantasia() != null && !cliente.getNomeFantasia().isBlank()
                ? cliente.getNomeFantasia()
                : cliente.getRazaoSocial();
    }

    private void preencherEndereco(PessoaDTO pessoa, Endereco endereco) {
        pessoa.setCep(endereco.getCep());
        pessoa.setEndereco(formatarEndereco(endereco));
        pessoa.setCidade(endereco.getCidade());
        pessoa.setUf(endereco.getEstado());
    }

    private void preencherContato(PessoaDTO pessoa, Contato contato) {
        pessoa.setContato(contato.getNome());
        if (contato.getEmail() != null && !contato.getEmail().isBlank()) {
            pessoa.setEmail(contato.getEmail());
        }
        if (contato.getTelefone() != null && !contato.getTelefone().isBlank()) {
            pessoa.setTelefone(contato.getTelefone());
        }
    }

    private String formatarEndereco(Endereco endereco) {
        List<String> partes = new ArrayList<>();
        partes.add(endereco.getLogradouro());
        if (endereco.getNumero() != null && !endereco.getNumero().isBlank()) {
            partes.add(endereco.getNumero());
        }
        if (endereco.getComplemento() != null && !endereco.getComplemento().isBlank()) {
            partes.add(endereco.getComplemento());
        }
        if (endereco.getBairro() != null && !endereco.getBairro().isBlank()) {
            partes.add(endereco.getBairro());
        }
        return partes.stream()
                .filter(parte -> parte != null && !parte.isBlank())
                .collect(Collectors.joining(", "));
    }

    private BigDecimal somarComissoes(List<Comissao> comissoes) {
        return comissoes.stream()
                .map(Comissao::getValorComissao)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Sem base no mês anterior a variação percentual não existe: devolve "Novo" em vez de inventar +100%. */
    private String calcularTendencia(BigDecimal atual, BigDecimal anterior) {
        if (anterior == null || BigDecimal.ZERO.compareTo(anterior) == 0) {
            return atual.compareTo(BigDecimal.ZERO) > 0 ? TENDENCIA_SEM_BASE : "0%";
        }

        BigDecimal variacao = atual.subtract(anterior)
                .multiply(BigDecimal.valueOf(100))
                .divide(anterior, 0, RoundingMode.HALF_UP);

        return variacao.compareTo(BigDecimal.ZERO) > 0 ? "+" + variacao + "%" : variacao + "%";
    }

    private String formatarMoeda(BigDecimal valor) {
        return NumberFormat.getCurrencyInstance(LOCALE_BR).format(valor == null ? BigDecimal.ZERO : valor);
    }

    private String nomeMes(YearMonth periodo) {
        return MESES[periodo.getMonthValue() - 1];
    }
}