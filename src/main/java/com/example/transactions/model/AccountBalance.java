package com.example.transactions.model;

import jakarta.persistence.*;
import java.math.BigDecimal;

@Entity
@Table(name = "account_balances")
public class AccountBalance {
    @Id
    private String accountId;
    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal balance = BigDecimal.ZERO;
    @Column(nullable = false, length = 3)
    private String currency;

    protected AccountBalance() {}
    public AccountBalance(String accountId, String currency) {
        this.accountId = accountId; this.currency = currency; this.balance = BigDecimal.ZERO;
    }
    public void apply(BigDecimal delta) { this.balance = this.balance.add(delta); }
    public String getAccountId() { return accountId; }
    public BigDecimal getBalance() { return balance; }
    public String getCurrency() { return currency; }
}
