package com.badhacker.demo;

import java.math.BigDecimal;
import java.util.Currency;
import org.axonframework.commandhandling.CommandHandler;
import org.axonframework.eventsourcing.EventSourcingHandler;
import org.axonframework.modelling.command.AggregateIdentifier;
import org.axonframework.spring.stereotype.Aggregate;
import static org.axonframework.modelling.command.AggregateLifecycle.apply;

@Aggregate
public class Account implements Ledger {
    @AggregateIdentifier private String id;
    private State state;
    private BigDecimal balance;
    private String currency;

    protected Account() {}

    private static void check(BigDecimal value, String currency) {
        if (value == null || value.signum() <= 0 || currency == null ||
                value.scale() > Currency.getInstance(currency).getDefaultFractionDigits() ||
                value.precision() - value.scale() > 15)
            throw new IllegalArgumentException("Invalid monetary amount");
    }

    @CommandHandler
    public Account(Open c) {
        check(c.initialBalance(), c.currency());
        apply(new Opened(c.id(), c.initialBalance(), c.currency()));
        apply(new Activated(c.id()));
    }

    @CommandHandler
    public void post(Post c) {
        check(c.amount(), c.currency());
        if (state != State.ACTIVATED || !currency.equals(c.currency()) || c.kind() == null)
            throw new IllegalArgumentException("Inactive account or incompatible operation");
        if (c.kind() == Kind.DEBIT && balance.compareTo(c.amount()) < 0)
            throw new IllegalArgumentException("Insufficient funds");
        apply(new Posted(id, c.kind(), c.amount()));
    }

    @CommandHandler
    public void change(Change c) {
        if (c.status() == null || c.status() == State.CREATED || c.status() == state)
            throw new IllegalArgumentException("Invalid transition");
        apply(new Changed(id, c.status()));
    }

    @EventSourcingHandler void opened(Opened e) {
        id = e.id();
        balance = e.initialBalance();
        currency = e.currency();
        state = State.CREATED;
    }
    @EventSourcingHandler void activated(Activated e) { state = State.ACTIVATED; }
    @EventSourcingHandler void changed(Changed e) { state = e.status(); }
    @EventSourcingHandler void posted(Posted e) { balance = balance.add(e.delta()); }
}
