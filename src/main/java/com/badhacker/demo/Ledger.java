package com.badhacker.demo;

public interface Ledger {
    enum State { CREATED, ACTIVATED, SUSPENDED, BLOCKED }
    enum Kind { CREDIT, DEBIT }
}
