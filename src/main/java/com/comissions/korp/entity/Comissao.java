package com.comissions.korp.entity;


import com.comissions.korp.entity.ENUM.StatusComissao;
import jakarta.persistence.*;

import java.time.LocalDate;
import java.math.BigDecimal;

@Entity
@Table(name = "comissao")
public class Comissao {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id_comissao")
    private Integer id;

    @Column(name = "valor_comissao", nullable = false, precision = 10, scale = 2)
    private BigDecimal valorComissao;

    @Enumerated(EnumType.STRING)
    @Column(name = "status_comissao", nullable = false, columnDefinition = "VARCHAR(20) DEFAULT 'PENDENTE'")
    private StatusComissao statusComissao;

    @Column(name = "data_pagamento")
    private LocalDate dataPagamento;

    @Column(name = "nota_fiscal_vendedor", length = 100)
    private String notaFiscalVendedor;

    @ManyToOne
    @JoinColumn(name = "fk_pedido", nullable = false)
    private Pedido pedido;

    @ManyToOne
    @JoinColumn(name = "fk_parcela", nullable = false)
    private Parcela parcela;

    @ManyToOne
    @JoinColumn(name = "fk_vendedor", nullable = false)
    private Usuario usuario;

    public Integer getId() {
        return id;
    }

    public void setId(Integer id) {
        this.id = id;
    }

    public BigDecimal getValorComissao() {
        return valorComissao;
    }

    public void setValorComissao(BigDecimal valorComissao) {
        this.valorComissao = valorComissao;
    }

    public StatusComissao getStatusComissao() {
        return statusComissao;
    }

    public void setStatusComissao(StatusComissao statusComissao) {
        this.statusComissao = statusComissao;
    }

    public LocalDate getDataPagamento() {
        return dataPagamento;
    }

    public void setDataPagamento(LocalDate dataPagamento) {
        this.dataPagamento = dataPagamento;
    }

    public String getNotaFiscalVendedor() {
        return notaFiscalVendedor;
    }

    public void setNotaFiscalVendedor(String notaFiscalVendedor) {
        this.notaFiscalVendedor = notaFiscalVendedor;
    }

    public Pedido getPedido() {
        return pedido;
    }

    public void setPedido(Pedido pedido) {
        this.pedido = pedido;
    }

    public Parcela getParcela() {
        return parcela;
    }

    public void setParcela(Parcela parcela) {
        this.parcela = parcela;
    }

    public Usuario getUsuario() {
        return usuario;
    }

    public void setUsuario(Usuario usuario) {
        this.usuario = usuario;
    }
}
