package com.comissions.korp.controller;

import com.comissions.korp.config.security.AuthCookieService;
import com.comissions.korp.config.security.JwtService;
import com.comissions.korp.config.security.UsuarioDetailsService;
import com.comissions.korp.entity.Cliente;
import com.comissions.korp.entity.Comissao;
import com.comissions.korp.entity.Distribuidor;
import com.comissions.korp.entity.ENUM.MetodoPagamento;
import com.comissions.korp.entity.ENUM.Roles;
import com.comissions.korp.entity.ENUM.StatusComissao;
import com.comissions.korp.entity.ENUM.StatusParcela;
import com.comissions.korp.entity.Pagamento;
import com.comissions.korp.entity.Parcela;
import com.comissions.korp.entity.Pedido;
import com.comissions.korp.entity.Role;
import com.comissions.korp.entity.Usuario;
import com.comissions.korp.repository.ComissaoRepository;
import com.comissions.korp.repository.UsuarioRepository;
import com.comissions.korp.service.Email.EmailService;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Acesso às áreas de usuários e do financeiro, e regras da tela de Comissões pela API. */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:korp-seguranca-financeiro-it;MODE=MySQL")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class FinanceiroSecurityTest {

    private static final String COMISSOES = "/api/financeiro/home/comissoes";

    @Autowired private MockMvc mvc;
    @Autowired private EntityManager em;
    @Autowired private UsuarioRepository usuarioRepository;
    @Autowired private ComissaoRepository comissaoRepository;
    @Autowired private JwtService jwtService;
    @Autowired private UsuarioDetailsService usuarioDetailsService;

    /** Cadastro e "esqueci a senha" enviam e-mail: aqui ninguém recebe nada. */
    @MockitoBean private EmailService emailService;

    private Usuario usuarioVendedor;
    private Usuario usuarioFinanceiro;
    private Cookie vendedor;
    private Cookie financeiro;

    @BeforeEach
    void criarUsuarios() {
        usuarioVendedor = criarUsuario("vend-fin@korp.com", Roles.VEND);
        usuarioFinanceiro = criarUsuario("fin-fin@korp.com", Roles.FINAN);
        vendedor = cookieDe(usuarioVendedor);
        financeiro = cookieDe(usuarioFinanceiro);
    }

    @Test
    void somenteFinanceiroAcessaOFinanceiroEOsUsuarios() throws Exception {
        for (String url : new String[]{COMISSOES, "/api/financeiro/home/resumo", "/api/usuario", "/api/usuario/vendedores"}) {
            mvc.perform(get(url)).andExpect(status().isUnauthorized());
            mvc.perform(get(url).cookie(vendedor)).andExpect(status().isForbidden());
            mvc.perform(get(url).cookie(financeiro)).andExpect(status().isOk());
        }
        Integer id = criarBoleto().getId();
        String paga = "{\"status\":\"PAGA\"}";
        mvc.perform(escrita(patch(COMISSOES + "/" + id + "/status"), null).content(paga)).andExpect(status().isUnauthorized());
        mvc.perform(escrita(patch(COMISSOES + "/" + id + "/status"), vendedor).content(paga))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Você não tem permissão para acessar este recurso."));
    }

    @Test
    void recuperacaoDeSenhaContinuaPublica_eLinkInvalidoResponde400() throws Exception {
        mvc.perform(escrita(post("/api/usuario/esqueci-senha"), null).content("{\"email\":\"ninguem@korp.com\"}"))
                .andExpect(status().isNoContent());
        mvc.perform(escrita(patch("/api/usuario/troca-senha?token=nao-existe"), null)
                        .content("{\"novaSenha\":\"Abcd1234@\",\"confirmaSenha\":\"Abcd1234@\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").exists());
    }

    @Test
    void primeiroAcesso_vemNaSessao_eOProprioUsuarioTrocaASenha() throws Exception {
        usuarioVendedor.setPrimeiroAcesso(true);
        mvc.perform(get("/api/auth/session").cookie(vendedor))
                .andExpect(jsonPath("$.usuario.primeiroAcesso").value(true));

        mvc.perform(escrita(post("/api/usuario/trocar-senha-primeiro-acesso"), vendedor).content("{\"novaSenha\":\"Abcd1234@\"}"))
                .andExpect(status().isNoContent());

        mvc.perform(get("/api/auth/session").cookie(vendedor))
                .andExpect(jsonPath("$.usuario.primeiroAcesso").value(false));
        mvc.perform(escrita(post("/api/usuario/trocar-senha-primeiro-acesso"), null).content("{\"novaSenha\":\"Abcd1234@\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void respostaDeUsuarioNaoExpoeSenhaNemToken() throws Exception {
        usuarioVendedor.gerarToken();
        mvc.perform(get("/api/usuario/" + usuarioVendedor.getIdUsuario()).cookie(financeiro))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("vend-fin@korp.com"))
                .andExpect(jsonPath("$.senha").doesNotExist())
                .andExpect(jsonPath("$.token").doesNotExist())
                .andExpect(jsonPath("$.expiracaoToken").doesNotExist());
    }

    @Test
    void usuarioDesativadoPerdeOAcessoNaHora() throws Exception {
        mvc.perform(get("/api/vendedor/home").cookie(vendedor)).andExpect(status().isOk());
        usuarioVendedor.setAtivo(false);
        usuarioRepository.saveAndFlush(usuarioVendedor);
        mvc.perform(get("/api/vendedor/home").cookie(vendedor)).andExpect(status().isUnauthorized());
    }

    @Test
    void cadastroIgnoraIdEnviado_eNaoSobrescreveOutroUsuario() throws Exception {
        mvc.perform(escrita(post("/api/usuario"), financeiro).content("""
                        {"idUsuario":%d,"nome":"Novo Vendedor","email":"novo@korp.com","telefone":"11999990001","role":%d}
                        """.formatted(usuarioVendedor.getIdUsuario(), usuarioVendedor.getRoles().getId())))
                .andExpect(status().isCreated());
        em.flush();
        em.clear();
        assertThat(usuarioRepository.findById(usuarioVendedor.getIdUsuario()).orElseThrow().getEmail())
                .isEqualTo("vend-fin@korp.com");
    }

    @Test
    void edicaoGravaOPercentualDeComissao_entre0E100() throws Exception {
        String url = "/api/usuario/" + usuarioVendedor.getIdUsuario();
        mvc.perform(escrita(put(url), financeiro).content("{\"percentualComissao\":45.5}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.percentualComissao").value(45.5));
        mvc.perform(escrita(put(url), financeiro).content("{\"percentualComissao\":101}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void detalheDoPedidoTrazTodasAsParcelas_eAListaRespeitaODia() throws Exception {
        Comissao primeira = criarBoleto();
        LocalDate hoje = LocalDate.now();

        mvc.perform(get(COMISSOES + "/pedidos/" + primeira.getPedido().getIdPedido()).cookie(financeiro))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.parcelas.length()").value(3))
                .andExpect(jsonPath("$.detalhe.pedido.metodoPagamento").value("BOLETO"))
                .andExpect(jsonPath("$.detalhe.cliente.razaoSocial").value("Cliente LTDA"));
        mvc.perform(get(COMISSOES + "/pedidos/999999").cookie(financeiro))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").exists());

        int outroDia = hoje.getDayOfMonth() == 1 ? 2 : 1;
        mvc.perform(get(COMISSOES + "?dia=" + hoje.getDayOfMonth()).cookie(financeiro))
                .andExpect(jsonPath("$.totalPagamentosPeriodo").value(1));
        mvc.perform(get(COMISSOES + "?dia=" + outroDia).cookie(financeiro))
                .andExpect(jsonPath("$.totalPagamentosPeriodo").value(0));
    }

    @Test
    void pagarGravaAData_eTiraDasProximasLiberacoes() throws Exception {
        Comissao comissao = criarBoleto();
        mvc.perform(get(COMISSOES).cookie(financeiro)).andExpect(jsonPath("$.proximasLiberacoes.length()").value(1));

        mvc.perform(escrita(patch(COMISSOES + "/" + comissao.getId() + "/status"), financeiro).content("{\"status\":\"PAGA\"}"))
                .andExpect(status().isOk());

        assertThat(comissaoRepository.findById(comissao.getId()).orElseThrow().getDataPagamento()).isEqualTo(LocalDate.now());
        mvc.perform(get(COMISSOES).cookie(financeiro))
                .andExpect(jsonPath("$.parcelasPagas").value(1))
                .andExpect(jsonPath("$.proximasLiberacoes.length()").value(0));
    }

    @Test
    void pagarAComissaoPagaAParcelaDoPedido_eDesfazerVoltaAPendente() throws Exception {
        Comissao comissao = criarBoleto();
        mudarStatus(comissao, "LIBERADA").andExpect(status().isOk());
        assertThat(comissao.getParcela().getStatusParcela()).isEqualTo(StatusParcela.PENDENTE);

        mudarStatus(comissao, "PAGA").andExpect(status().isOk());
        assertThat(comissao.getParcela().getStatusParcela()).isEqualTo(StatusParcela.PAGO);
        assertThat(comissao.getParcela().getDataPagamento()).isEqualTo(LocalDate.now());

        mudarStatus(comissao, "PENDENTE").andExpect(status().isOk());
        assertThat(comissao.getParcela().getStatusParcela()).isEqualTo(StatusParcela.PENDENTE);
        assertThat(comissao.getParcela().getDataPagamento()).isNull();
    }

    @Test
    void comissaoCanceladaNaoPodeSerReaberta() throws Exception {
        Comissao comissao = criarBoleto();
        mudarStatus(comissao, "CANCELADA").andExpect(status().isOk());
        mudarStatus(comissao, "PENDENTE")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Comissão cancelada não pode ser alterada."));
        assertThat(comissao.getStatusComissao()).isEqualTo(StatusComissao.CANCELADA);
    }

    @Test
    void cancelarAComissaoCancelaAParcela_eElaNaoContaNoStatusDoPedido() throws Exception {
        Comissao primeira = criarBoleto();
        List<Comissao> todas = comissaoRepository.findAll().stream()
                .filter(c -> c.getPedido().getIdPedido().equals(primeira.getPedido().getIdPedido()))
                .toList();
        assertThat(todas).hasSize(3);

        mudarStatus(todas.get(0), "CANCELADA").andExpect(status().isOk());
        assertThat(todas.get(0).getParcela().getStatusParcela()).isEqualTo(StatusParcela.CANCELADO);
        conferirStatusDoPedido("Pendente", 91);

        mudarStatus(todas.get(1), "PAGA").andExpect(status().isOk());
        mudarStatus(todas.get(2), "PAGA").andExpect(status().isOk());
        conferirStatusDoPedido("Pago", 92);

        mudarStatus(todas.get(1), "CANCELADA").andExpect(status().isOk());
        mudarStatus(todas.get(2), "CANCELADA").andExpect(status().isOk());
        conferirStatusDoPedido("Cancelado", 93);
    }

    /** O teste não faz commit, então o cache não é apagado: cada consulta usa um tamanho de página diferente. */
    private void conferirStatusDoPedido(String esperado, int tamanho) throws Exception {
        mvc.perform(get("/api/financeiro/home/pedidos?size=" + tamanho).cookie(financeiro))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].status").value(esperado));
    }

    @Test
    void somenteAdminCadastraEditaEDesativaAdmin() throws Exception {
        Usuario admin = criarUsuario("admin-fin@korp.com", Roles.ADMIN);
        Cookie cookieAdmin = cookieDe(admin);
        Usuario outroAdmin = criarUsuario("admin-outro@korp.com", Roles.ADMIN);
        String url = "/api/usuario/" + outroAdmin.getIdUsuario();
        String novo = """
                {"nome":"Novo Admin","email":"novo-admin@korp.com","telefone":"11999990009","role":%d}
                """.formatted(admin.getRoles().getId());

        mvc.perform(escrita(post("/api/usuario"), financeiro).content(novo)).andExpect(status().isForbidden());
        mvc.perform(escrita(put(url), financeiro).content("{\"nome\":\"X\"}")).andExpect(status().isForbidden());
        mvc.perform(escrita(delete(url), financeiro)).andExpect(status().isForbidden());

        mvc.perform(escrita(post("/api/usuario"), cookieAdmin).content(novo)).andExpect(status().isCreated());
        mvc.perform(escrita(delete(url), cookieAdmin)).andExpect(status().isNoContent());
    }

    private ResultActions mudarStatus(Comissao comissao, String novoStatus) throws Exception {
        return mvc.perform(escrita(patch(COMISSOES + "/" + comissao.getId() + "/status"), financeiro)
                .content("{\"status\":\"" + novoStatus + "\"}"));
    }

    /** Pedido aprovado em boleto de 3 parcelas, uma por mês a partir de hoje; devolve a comissão da primeira. */
    private Comissao criarBoleto() {
        Cliente cliente = new Cliente();
        cliente.setRazaoSocial("Cliente LTDA");
        cliente.setCnpj("11111111000191");
        cliente.setInscricaoEstadual("ISENTO");
        em.persist(cliente);

        Distribuidor distribuidor = new Distribuidor();
        distribuidor.setRazaoSocial("Distribuidor LTDA");
        distribuidor.setCnpj("22222222000191");
        distribuidor.setInscricaoEstadual("ISENTO");
        em.persist(distribuidor);

        Pedido pedido = new Pedido();
        pedido.setDataPedido(LocalDate.now());
        pedido.setNumeroDia(1);
        pedido.setStatusPedido("APROVADO");
        pedido.setValorTotalDistr(new BigDecimal("50.00"));
        pedido.setValorTotalCliente(new BigDecimal("80.00"));
        pedido.setUsuario(usuarioVendedor);
        pedido.setCliente(cliente);
        pedido.setDistribuidor(distribuidor);
        em.persist(pedido);

        Pagamento pagamento = new Pagamento();
        pagamento.setPedido(pedido);
        pagamento.setMetodoPagamento(MetodoPagamento.BOLETO);
        pagamento.setParcelado(true);
        pagamento.setQuantidadeParcelas(3);
        em.persist(pagamento);

        Comissao primeira = null;
        for (int numero = 1; numero <= 3; numero++) {
            Parcela parcela = new Parcela();
            parcela.setPagamento(pagamento);
            parcela.setNumeroParcela(numero);
            parcela.setValorParcela(BigDecimal.TEN);
            parcela.setDataVencimento(LocalDate.now().plusMonths(numero - 1));
            parcela.setStatusParcela(StatusParcela.PENDENTE);
            em.persist(parcela);

            Comissao comissao = new Comissao();
            comissao.setPedido(pedido);
            comissao.setParcela(parcela);
            comissao.setUsuario(usuarioVendedor);
            comissao.setValorComissao(new BigDecimal("3.00"));
            comissao.setStatusComissao(StatusComissao.PENDENTE);
            em.persist(comissao);
            if (primeira == null) {
                primeira = comissao;
            }
        }
        em.flush();
        return primeira;
    }

    private MockHttpServletRequestBuilder escrita(MockHttpServletRequestBuilder builder, Cookie auth) {
        Cookie csrf = new Cookie("XSRF-TOKEN", "teste");
        MockHttpServletRequestBuilder comCsrf = auth == null ? builder.cookie(csrf) : builder.cookie(auth, csrf);
        return comCsrf.header("X-XSRF-TOKEN", "teste").contentType(MediaType.APPLICATION_JSON);
    }

    private Usuario criarUsuario(String email, Roles papel) {
        Role role = new Role();
        role.setRole(papel);
        em.persist(role);

        Usuario usuario = new Usuario();
        usuario.setNome(email);
        usuario.setEmail(email);
        usuario.setSenha("{noop}senha");
        usuario.setPrimeiroAcesso(false);
        usuario.setAtivo(true);
        usuario.setRoles(role);
        return usuarioRepository.saveAndFlush(usuario);
    }

    private Cookie cookieDe(Usuario usuario) {
        String token = jwtService.gerarToken(usuarioDetailsService.loadUserByUsername(usuario.getEmail()));
        return new Cookie(AuthCookieService.AUTH_COOKIE_NAME, token);
    }
}
