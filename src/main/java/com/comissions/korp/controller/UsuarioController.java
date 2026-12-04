package com.comissions.korp.controller;

import com.comissions.korp.DTO.*;
import com.comissions.korp.service.UsuarioService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/usuario")
public class UsuarioController {

    @Autowired
    private UsuarioService usuarioService;

    /**
     * Cria um novo Usuário
     * POST /usuarios
     */
    @PostMapping
    @Operation(summary = "Criar usuário", description = "Cria um novo usuário com os dados informados.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "Usuário criado com sucesso"),
            @ApiResponse(responseCode = "400", description = "Requisição inválida"),
            @ApiResponse(responseCode = "500", description = "Erro interno do servidor")
    })
    public ResponseEntity<UsuarioResponseDTO> criar(@RequestBody UsuarioRequestDTO requestDTO) {
        UsuarioResponseDTO responseDTO = usuarioService.criar(requestDTO);
        return ResponseEntity.status(HttpStatus.CREATED).body(responseDTO);
    }

    /**
     * Lista todos os Usuários
     * GET /usuario
     */
    @GetMapping
    @Operation(summary = "Listar usuários", description = "Retorna todos os usuários cadastrados.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Usuários listados com sucesso"),
            @ApiResponse(responseCode = "500", description = "Erro interno do servidor")
    })
    public ResponseEntity<List<UsuarioResponseDTO>> listarTodos() {
        List<UsuarioResponseDTO> usuarios = usuarioService.listarTodos();
        return ResponseEntity.ok(usuarios);
    }

    /**
     * Busca um Usuário por ID
     * GET /usuario/{id}
     */
    @GetMapping("/{id}")
    @Operation(summary = "Buscar usuário por ID", description = "Retorna os dados de um usuário a partir do ID informado.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Usuário encontrado com sucesso"),
            @ApiResponse(responseCode = "400", description = "ID inválido"),
            @ApiResponse(responseCode = "404", description = "Usuário não encontrado"),
            @ApiResponse(responseCode = "500", description = "Erro interno do servidor")
    })
    public ResponseEntity<UsuarioResponseDTO> buscarPorId(@PathVariable Integer id) {
        UsuarioResponseDTO responseDTO = usuarioService.buscarDtoPorId(id);
        return ResponseEntity.ok(responseDTO);
    }

    /**
     * Atualiza um Usuário existente
     * PUT /usuario/{id}
     */
    @PutMapping("/{id}")
    @Operation(summary = "Atualizar usuário", description = "Atualiza os dados de um usuário existente pelo ID.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Usuário atualizado com sucesso"),
            @ApiResponse(responseCode = "400", description = "Requisição inválida"),
            @ApiResponse(responseCode = "404", description = "Usuário não encontrado"),
            @ApiResponse(responseCode = "500", description = "Erro interno do servidor")
    })
    public ResponseEntity<UsuarioResponseDTO> atualizar(
            @PathVariable Integer id,
            @RequestBody UsuarioRequestDTO requestDTO) {
        UsuarioResponseDTO responseDTO = usuarioService.atualizar(id, requestDTO);
        return ResponseEntity.ok(responseDTO);
    }

    /**
     * Deleta um Usuário
     * DELETE /usuario/{id}
     */
    @DeleteMapping("/{id}")
    @Operation(summary = "Remover usuário", description = "Remove um usuário cadastrado pelo ID informado.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "Usuário removido com sucesso"),
            @ApiResponse(responseCode = "400", description = "ID inválido"),
            @ApiResponse(responseCode = "404", description = "Usuário não encontrado"),
            @ApiResponse(responseCode = "500", description = "Erro interno do servidor")
    })
    public ResponseEntity<Void> deletar(@PathVariable Integer id) {
        usuarioService.deletar(id);
        return ResponseEntity.noContent().build();
    }

    /**
     * Lista todos os Vendedores
     * GET /usuarioo
     */
    @GetMapping("/vendedores")
    @Operation(summary = "Listar todos os vendedores", description = "Retorna todos os Vendedores cadastrados com paginação.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Vendedores listados com sucesso"),
            @ApiResponse(responseCode = "500", description = "Erro interno do servidor")
    })
    public ResponseEntity<Page<ListarVendedoresResponseDTO>> listarVendedores(
            @RequestParam(required = false) String busca,
            @PageableDefault(size = 5, sort = "nome") Pageable pageable) {
        return ResponseEntity.ok(usuarioService.listarTodosVendedores(busca, pageable));
    }

    @GetMapping("/financeiros")
    @Operation(summary = "Listar usuários do financeiro", description = "Retorna usuários com perfil financeiro com paginação.")
    public ResponseEntity<Page<ListarFinanceirosResponseDTO>> listarFinanceiros(
            @RequestParam(required = false) String busca,
            @PageableDefault(size = 5, sort = "nome") Pageable pageable) {
        return ResponseEntity.ok(usuarioService.listarTodosFinanceiros(busca, pageable));
    }

    /**
     * Trocar senha no primeiro acesso
     * POST /usuario/trocar-senha-primeiro-acesso
     */
    @PostMapping("/trocar-senha-primeiro-acesso")
    @Operation(summary = "Trocar senha no primeiro acesso", description = "Permite ao usuário trocar sua senha provisória na primeira autenticação.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "Senha alterada com sucesso"),
            @ApiResponse(responseCode = "400", description = "Requisição inválida ou senha antiga incorreta"),
            @ApiResponse(responseCode = "401", description = "Não autorizado"),
            @ApiResponse(responseCode = "500", description = "Erro interno do servidor")
    })
    public ResponseEntity<Void> trocarSenhaPrimeiroAcesso(
            @RequestBody UsuarioTrocarSenhaReqDTO usuarioTrocarSenhaReqDTO) {
        usuarioService.retornoDoPrimeiroAcesso(usuarioTrocarSenhaReqDTO);
        return ResponseEntity.noContent().build();
    }


    @PostMapping("/esqueci-senha")
    public ResponseEntity resquestChangePassword(@Valid @RequestBody UsuarioEmailEsqueciSenhaRequestDTO requestDTO){

        usuarioService.solicitacaoTrocaSenha(requestDTO.getEmail());

        return ResponseEntity.noContent().build();

    }

    @PatchMapping("/troca-senha")
    public ResponseEntity<String> resetPassword(
            @RequestParam String token,
            @RequestBody @Valid UsuarioEsqueciSenhaRequestDTO password
    ) {
        usuarioService.trocaSenha(token, password);

        return ResponseEntity.ok("Senha alterada com sucesso");
    }
}
