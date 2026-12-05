package com.comissions.korp.service;

import com.comissions.korp.DTO.*;
import com.comissions.korp.config.utils.SecurityUtils;
import com.comissions.korp.entity.ENUM.Roles;
import com.comissions.korp.entity.Role;
import com.comissions.korp.entity.Usuario;
import com.comissions.korp.exception.OperacaoNaoPermitida;
import com.comissions.korp.exception.RecursoNaoEncontrado;
import com.comissions.korp.exception.RequisicaoInvalida;
import com.comissions.korp.exception.UsuarioJaExistente;
import com.comissions.korp.repository.PedidoRepository;
import com.comissions.korp.repository.RoleRepository;
import com.comissions.korp.repository.UsuarioRepository;
import com.comissions.korp.service.Email.EmailService;
import jakarta.transaction.Transactional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;


import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
public class UsuarioService {

    private static final BigDecimal PERCENTUAL_MAXIMO = BigDecimal.valueOf(100);

    @Autowired
    private UsuarioRepository usuarioRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private PedidoRepository pedidoRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private EmailService emailService;

    @Autowired
    private SecurityUtils securityUtils;

    /**
     * Cria um novo Usuario
     */
    public UsuarioResponseDTO criar(UsuarioRequestDTO requestDTO) {
        // Verifica se já existe usuário com mesmo email
        if (usuarioRepository.existsByEmail(requestDTO.getEmail())) {
            throw new UsuarioJaExistente("Já existe um usuário com este email: " + requestDTO.getEmail());
        }

        // Verifica se já existe usuário com mesmo nome
        if (usuarioRepository.existsByNome(requestDTO.getNome())) {
            throw new UsuarioJaExistente("Já existe um usuário com este nome: " + requestDTO.getNome());
        }

        if (usuarioRepository.existsByTelefone((requestDTO.getTelefone()))) {
            throw new UsuarioJaExistente("Já existe um usuário com este telefone: " + requestDTO.getTelefone());
        }

        if (requestDTO.getRole() == null) {
            throw new RequisicaoInvalida("Informe o perfil do usuário.");
        }
        Optional<Role> role = roleRepository.findById(requestDTO.getRole());
        Role roleUsuario = role.orElseThrow(() ->
                new RequisicaoInvalida("Perfil de usuário inválido."));
        exigirAdminParaAlterarAdmin(roleUsuario);
        validarPercentualComissao(requestDTO.getPercentualComissao());

        Usuario geradorDeSenha = new Usuario();
        String senhaAleatoria = geradorDeSenha.gerarSenha();

        String senhaEncriptada = passwordEncoder.encode(senhaAleatoria);

        Usuario usuario = convertToEntity(requestDTO,roleUsuario, senhaEncriptada);
        Usuario usuarioSalvo = usuarioRepository.save(usuario);
        emailService.enviarEmailSenhaProvisoria(usuario, senhaAleatoria);
        return convertToResponseDTO(usuarioSalvo);
    }

    /**
     * Lista todos os Usuarios
     */
    public List<UsuarioResponseDTO> listarTodos() {
        return usuarioRepository.findAll()
                .stream()
                .map(this::convertToResponseDTO)
                .collect(Collectors.toList());
    }

    /**
     * Busca Usuario por ID
     */
    public UsuarioResponseDTO buscarDtoPorId(Integer id) {
        Usuario usuario = buscarUsuarioPorId(id);
        return convertToResponseDTO(usuario);
    }

    public Usuario buscarUsuarioPorId(Integer id) {
        return usuarioRepository.findById(id)
                .orElseThrow(() -> new RecursoNaoEncontrado("Usuário não encontrado com ID: " + id));
    }

    /**
     * Atualiza Usuario existente
     */
    public UsuarioResponseDTO atualizar(Integer id, UsuarioRequestDTO requestDTO) {
        Usuario usuarioExistente = usuarioRepository.findById(id)
                .orElseThrow(() -> new RecursoNaoEncontrado("Usuário não encontrado com ID: " + id));

        exigirAdminParaAlterarAdmin(usuarioExistente.getRoles());

        Boolean ativoSolicitado = requestDTO.ativoParaAtualizacao();
        if (Boolean.FALSE.equals(usuarioExistente.getAtivo()) && Boolean.TRUE.equals(ativoSolicitado)) {
            throw new OperacaoNaoPermitida("Não é permitido reativar um usuário inativo.");
        }

        // Verifica conflito de email com OUTRO usuário
        if (requestDTO.getEmail() != null &&
                !usuarioExistente.getEmail().equalsIgnoreCase(requestDTO.getEmail()) &&
                usuarioRepository.existsByEmail(requestDTO.getEmail())) {
            throw new UsuarioJaExistente("Já existe um usuário com este email: " + requestDTO.getEmail());
        }

        // Verifica conflito de nome com OUTRO usuário
        if (requestDTO.getNome() != null &&
                !usuarioExistente.getNome().equalsIgnoreCase(requestDTO.getNome()) &&
                usuarioRepository.existsByNome(requestDTO.getNome())) {
            throw new UsuarioJaExistente("Já existe um usuário com este nome: " + requestDTO.getNome());
        }

        // Verifica conflito de telefone com OUTRO usuário
        if (requestDTO.getTelefone() != null &&
                !requestDTO.getTelefone().equals(usuarioExistente.getTelefone()) &&
                usuarioRepository.existsByTelefone(requestDTO.getTelefone())) {
            throw new UsuarioJaExistente("Já existe um usuário com este telefone: " + requestDTO.getTelefone());
        }

        validarPercentualComissao(requestDTO.getPercentualComissao());

        if (requestDTO.getNome() != null) {
            usuarioExistente.setNome(requestDTO.getNome());
        }
        if (requestDTO.getEmail() != null) {
            usuarioExistente.setEmail(requestDTO.getEmail());
        }
        if (requestDTO.getTelefone() != null) {
            usuarioExistente.setTelefone(requestDTO.getTelefone());
        }
        // Vale para os próximos pedidos finalizados; comissões já geradas não mudam
        if (requestDTO.getPercentualComissao() != null) {
            usuarioExistente.setPercentualComissao(requestDTO.getPercentualComissao());
        }
        if (ativoSolicitado != null) {
            usuarioExistente.setAtivo(ativoSolicitado);
        }

        Usuario usuarioAtualizado = usuarioRepository.save(usuarioExistente);
        return convertToResponseDTO(usuarioAtualizado);
    }

    /**
     * Lista todos os Vendedores com paginação
     */
    public Page<ListarVendedoresResponseDTO> listarTodosVendedores(String busca, Pageable pageable) {

        String filtro = (busca != null && !busca.isBlank()) ? busca : null;

        Page<Usuario> paginaVendedores = usuarioRepository.findVendedoresComFiltro(filtro, pageable);


        // COUNT retorna Long — cast correto
        List<Object[]> pedidosPorVendedor = pedidoRepository.contarPedidosPorVendedor();

        Map<Integer, Integer> mapaPedidos = pedidosPorVendedor.stream()
                .collect(Collectors.toMap(
                        obj -> (Integer) obj[0],
                        obj -> ((Long) obj[1]).intValue() // <-- era Integer, explode em runtime
                ));

        return paginaVendedores.map(vendedor -> new ListarVendedoresResponseDTO(
                vendedor.getIdUsuario(),
                vendedor.getNome(),
                vendedor.getEmail(),
                vendedor.getTelefone(),
                vendedor.getPercentualComissao(),
                mapaPedidos.getOrDefault(vendedor.getIdUsuario(), 0),
                0, // vendasEfetivadas — implementar quando tiver status de pedido
                vendedor.getAtivo()
        ));
    }

    public Page<ListarFinanceirosResponseDTO> listarTodosFinanceiros(String busca, Pageable pageable) {
        String filtro = (busca != null && !busca.isBlank()) ? busca : null;
        return usuarioRepository.findFinanceirosComFiltro(filtro, pageable)
                .map(usuario -> new ListarFinanceirosResponseDTO(
                        usuario.getIdUsuario(),
                        usuario.getNome(),
                        usuario.getEmail(),
                        usuario.getTelefone(),
                        usuario.getAtivo()
                ));
    }

    /**
     * Deleta Usuario por ID
     */
    public void deletar(Integer id) {
        Usuario usuarioDeletar = buscarUsuarioPorId(id);
        exigirAdminParaAlterarAdmin(usuarioDeletar.getRoles());
        if (usuarioDeletar.getAtivo() == false){
             throw new OperacaoNaoPermitida("O usuário: "  + usuarioDeletar.getNome() + " já foi deletado!");
        }
        usuarioDeletar.setAtivo(false);
        usuarioRepository.save(usuarioDeletar);
    }

    public void retornoDoPrimeiroAcesso(UsuarioTrocarSenhaReqDTO usuarioTrocarSenhaReqDTO){
        Integer idUsuario = securityUtils.getUsuarioIdAutenticado();

        Usuario usuarioTrocarSenha = buscarUsuarioPorId(idUsuario);

        usuarioTrocarSenha.setSenha(passwordEncoder.encode(usuarioTrocarSenhaReqDTO.getNovaSenha()));

        usuarioTrocarSenha.setPrimeiroAcesso(false);

        usuarioRepository.save(usuarioTrocarSenha);
    }

    @Transactional
    public void solicitacaoTrocaSenha(String email) {

        Optional<Usuario> userFound = usuarioRepository.findByEmail(email);

        if (userFound.isEmpty()) {
            return;
        }

        Usuario usuario = userFound.get();

        usuario.gerarToken();

        usuarioRepository.save(usuario);

        emailService.enviarEmailTrocaSenha(usuario);
    }

    @Transactional
    public void trocaSenha(String token, UsuarioEsqueciSenhaRequestDTO password) {
        Usuario userFound = usuarioRepository.findUsuarioByToken(token);

        if (userFound == null || userFound.getExpiracaoToken() == null
                || LocalDateTime.now().isAfter(userFound.getExpiracaoToken())) {
            throw new RequisicaoInvalida("Link de redefinição inválido ou expirado. Solicite um novo.");
        }

        if (password.getNovaSenha().equals(password.getConfirmaSenha())) {
                String encryptedPassword = passwordEncoder.encode(password.getNovaSenha());
                userFound.setSenha(encryptedPassword);
                userFound.invalidarToken();
        } else {
            throw new RequisicaoInvalida("As senhas não coincidem.");
        }
    }


    /** Só um ADMIN cadastra, edita ou desativa outro ADMIN. O financeiro cuida de vendedores e financeiros. */
    private void exigirAdminParaAlterarAdmin(Role roleDoUsuario) {
        if (roleDoUsuario != null && roleDoUsuario.getRole() == Roles.ADMIN
                && !securityUtils.usuarioPossuiAlgumPerfil(Roles.ADMIN.name())) {
            throw new AccessDeniedException("Somente um administrador pode alterar outro administrador.");
        }
    }

    private void validarPercentualComissao(BigDecimal percentual) {
        if (percentual != null && (percentual.signum() < 0 || percentual.compareTo(PERCENTUAL_MAXIMO) > 0)) {
            throw new RequisicaoInvalida("O percentual de comissão deve estar entre 0 e 100.");
        }
    }

    /**
     * Converte UsuarioRequestDTO para Entity
     */
    private Usuario convertToEntity(UsuarioRequestDTO dto, Role role, String senha) {
        Usuario usuario = new Usuario();
        usuario.setNome(dto.getNome());
        usuario.setEmail(dto.getEmail());
        usuario.setSenha(senha);
        usuario.setTelefone(dto.getTelefone());
        usuario.setPrimeiroAcesso(true);
        usuario.setAtivo(dto.ativoParaAtualizacao() != null
                ? dto.ativoParaAtualizacao()
                : true);
        usuario.setExpiracaoToken(null);
        usuario.setToken(null);
        usuario.setPercentualComissao(dto.getPercentualComissao());
        usuario.setDtCriacao(LocalDateTime.now());
        usuario.setRoles(role);
        return usuario;
    }

    /**
     * Converte Entity para UsuarioResponseDTO
     */
    private UsuarioResponseDTO convertToResponseDTO(Usuario usuario) {
        return new UsuarioResponseDTO(
                usuario.getIdUsuario(),
                usuario.getNome(),
                usuario.getEmail(),
                usuario.getTelefone(),
                usuario.getPercentualComissao(),
                usuario.getPrimeiroAcesso(),
                usuario.getAtivo(),
                usuario.getDtCriacao()
        );
    }

}