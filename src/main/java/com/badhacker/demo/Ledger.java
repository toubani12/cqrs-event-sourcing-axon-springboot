package com.badhacker.demo;

import java.math.BigDecimal;
import org.axonframework.modelling.command.TargetAggregateIdentifier;

public interface Ledger {
    enum State { CREATED, ACTIVATED, SUSPENDED, BLOCKED }
    enum Kind { CREDIT, DEBIT }
    record Open(String id, BigDecimal initialBalance, String currency) {}
    record Post(@TargetAggregateIdentifier String id, Kind kind, BigDecimal amount, String currency) {}
    record Change(@TargetAggregateIdentifier String id, State status) {}

    record Opened(String id, BigDecimal initialBalance, String currency) {}
    record Activated(String id) {}
    record Posted(String id, Kind kind, BigDecimal amount) {
        BigDecimal delta() { return kind == Kind.CREDIT ? amount : amount.negate(); }
    }
    record Changed(String id, State status) {}
}
