package com.comissions.korp.DTO;

public class ListarFinanceirosResponseDTO {
    private Integer idUsuario;
    private String nome;
    private String email;
    private String telefone;
    private Boolean ativo;

    public ListarFinanceirosResponseDTO() {
    }

    public ListarFinanceirosResponseDTO(Integer idUsuario, String nome, String email, String telefone, Boolean ativo) {
        this.idUsuario = idUsuario;
        this.nome = nome;
        this.email = email;
        this.telefone = telefone;
        this.ativo = ativo;
    }

    public Integer getIdUsuario() {
        return idUsuario;
    }

    public String getNome() {
        return nome;
    }

    public String getEmail() {
        return email;
    }

    public String getTelefone() {
        return telefone;
    }

    public Boolean getAtivo() {
        return ativo;
    }
}
