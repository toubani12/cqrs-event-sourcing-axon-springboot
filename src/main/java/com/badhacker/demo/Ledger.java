package com.badhacker.demo;

import java.math.BigDecimal;

public interface Ledger {
    enum State { CREATED, ACTIVATED, SUSPENDED, BLOCKED }
    enum Kind { CREDIT, DEBIT }

    record Opened(String id, BigDecimal initialBalance, String currency) {}
    record Activated(String id) {}
    record Posted(String id, Kind kind, BigDecimal amount) {
        BigDecimal delta() { return kind == Kind.CREDIT ? amount : amount.negate(); }
    }
    record Changed(String id, State status) {}
}
