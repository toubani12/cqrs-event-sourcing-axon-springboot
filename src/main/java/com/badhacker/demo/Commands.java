package com.badhacker.demo;

import java.math.BigDecimal;
import java.util.*;
import org.axonframework.commandhandling.gateway.CommandGateway;
import org.axonframework.eventsourcing.eventstore.EventStore;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/commands")
public class Commands implements Ledger {
    private final CommandGateway bus;
    private final EventStore store;

    public Commands(CommandGateway bus, EventStore store) {
        this.bus = bus;
        this.store = store;
    }

    public record Opening(BigDecimal initialBalance, String currency) {}
    public record Transfer(String accountId, BigDecimal amount, String currency) {}
    public record Transition(String accountId, State status) {}

    @PostMapping("/accounts/add")
    public String open(@RequestBody Opening body) {
        String id = UUID.randomUUID().toString();
        bus.sendAndWait(new Open(id, body.initialBalance(), body.currency()));
        return id;
    }

    @PostMapping("/accounts/credit")
    public void credit(@RequestBody Transfer t) { submit(t, Kind.CREDIT); }

    @PostMapping("/accounts/debit")
    public void debit(@RequestBody Transfer t) { submit(t, Kind.DEBIT); }

    private void submit(Transfer t, Kind kind) {
        bus.sendAndWait(new Post(t.accountId(), kind, t.amount(), t.currency()));
    }

    @PostMapping("/accounts/changeStatus")
    public void change(@RequestBody Transition t) {
        bus.sendAndWait(new Change(t.accountId(), t.status()));
    }

    @GetMapping("/event-store/{id}")
    public List<?> history(@PathVariable String id) {
        return store.readEvents(id).asStream().map(e -> Map.of(
            "sequence", e.getSequenceNumber(), "event", e.getPayloadType().getSimpleName(),
            "timestamp", e.getTimestamp(), "data", e.getPayload())).toList();
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(org.springframework.http.HttpStatus.BAD_REQUEST)
    public String reject(IllegalArgumentException e) { return "Invalid account operation"; }
}
