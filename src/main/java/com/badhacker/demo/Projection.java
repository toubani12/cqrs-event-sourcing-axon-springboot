package com.badhacker.demo;

import org.axonframework.eventhandling.*;
import org.axonframework.config.ProcessingGroup;
import org.axonframework.queryhandling.QueryUpdateEmitter;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional
@ProcessingGroup("statements")
public class Projection implements Views {
    private final Balances balances;
    private final Movements movements;
    private final QueryUpdateEmitter updates;

    public Projection(Balances balances, Movements movements, QueryUpdateEmitter updates) {
        this.balances = balances;
        this.movements = movements;
        this.updates = updates;
    }

    @EventHandler public void open(Opened e) {
        Balance row = new Balance();
        row.id = e.id();
        row.currency = e.currency();
        row.balance = e.initialBalance();
        row.status = State.CREATED;
        balances.save(row);
    }

    private Balance row(String id) { return balances.findById(id).orElseThrow(); }
    @EventHandler public void activate(Activated e) { row(e.id()).status = State.ACTIVATED; }
    @EventHandler public void change(Changed e) { row(e.id()).status = e.status(); }

    @EventHandler public void post(Posted e, EventMessage<?> message) {
        Balance account = row(e.id());
        account.balance = account.balance.add(e.delta());
        Movement line = new Movement();
        line.eventId = message.getIdentifier();
        line.bookedAt = message.getTimestamp();
        line.accountId = e.id();
        line.amount = e.amount();
        line.kind = e.kind();
        movements.save(line);
        if (!ReplayToken.isReplay(message))
            updates.emit(Watch.class, query -> query.id().equals(e.id()), line);
    }

    @ResetHandler public void clear() {
        movements.deleteAllInBatch();
        balances.deleteAllInBatch();
    }
}
