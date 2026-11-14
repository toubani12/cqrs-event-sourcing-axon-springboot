package com.badhacker.demo;

import java.util.List;
import org.axonframework.queryhandling.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.MediaType;
import reactor.core.publisher.Flux;
import static org.axonframework.messaging.responsetypes.ResponseTypes.*;

@RestController
@RequestMapping("/query/accounts")
public class Queries implements Views {
    private final QueryGateway bus;
    private final Balances balances;
    private final Movements movements;

    public Queries(QueryGateway bus, Balances balances, Movements movements) {
        this.bus = bus;
        this.balances = balances;
        this.movements = movements;
    }

    @QueryHandler public List<Balance> list(ListAccounts q) { return balances.findAll(); }
    @QueryHandler public Report read(Statement q) {
        return new Report(balances.findById(q.id()).orElseThrow(),
            movements.findByAccountIdOrderByBookedAtAsc(q.id()));
    }
    @QueryHandler public Balance current(Watch q) { return balances.findById(q.id()).orElseThrow(); }

    @GetMapping("/all")
    public List<Balance> all() {
        return bus.query(new ListAccounts(), multipleInstancesOf(Balance.class)).join();
    }

    @GetMapping("/{id}/statement")
    public Report statement(@PathVariable String id) {
        return bus.query(new Statement(id), Report.class).join();
    }

    @GetMapping(value="/watch/{id}", produces=MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<Object> watch(@PathVariable String id) {
        return Flux.using(
            () -> bus.subscriptionQuery(new Watch(id), instanceOf(Balance.class), instanceOf(Movement.class)),
            sub -> Flux.concat(sub.initialResult().cast(Object.class), sub.updates().cast(Object.class)),
            sub -> sub.close());
    }
}
