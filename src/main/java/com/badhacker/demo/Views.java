package com.badhacker.demo;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface Views extends Ledger {
    @Entity
    class Balance {
        @Id public String id;
        public String currency;
        @Column(precision=30, scale=4) public BigDecimal balance;
        @Enumerated(EnumType.STRING) public State status;
    }
    @Entity
    class Movement {
        @Id public String eventId;
        public String accountId;
        public Instant bookedAt;
        @Enumerated(EnumType.STRING) public Kind kind;
        @Column(precision=30, scale=4) public BigDecimal amount;
    }
    record ListAccounts() {}
    record Statement(String id) {}
    record Watch(String id) {}
    record Report(Balance account, List<Movement> transactions) {}
}

interface Balances extends JpaRepository<Views.Balance,String> {}
interface Movements extends JpaRepository<Views.Movement,String> {
    List<Views.Movement> findByAccountIdOrderByBookedAtAsc(String accountId);
}
