package io.a1ex.server.api;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import io.a1ex.common.model.*;
import java.util.List;
import io.a1ex.tools.EmailDeliveryService;
import io.a1ex.tools.PriceExtractor;
import java.net.URI;
import io.a1ex.tools.LifeSecretaryService;
import io.a1ex.tools.LifeSecretaryService.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/life")
public class LifeSecretaryController {
    private final LifeSecretaryService life;
    private final EmailDeliveryService email;
    private final PriceExtractor prices;

    public LifeSecretaryController(LifeSecretaryService life, EmailDeliveryService email, PriceExtractor prices) {
        this.prices = prices;
        this.life = life;
        this.email = email;
    }

    @GetMapping("/alarms")
    Items<Alarm> alarms() { return new Items<>(life.alarms()); }

    @PostMapping("/alarms") @ResponseStatus(HttpStatus.CREATED)
    Alarm create(@RequestBody AlarmInput input) { return life.alarm(null, input); }

    @PatchMapping("/alarms/{id}")
    Alarm patch(@PathVariable String id, @RequestBody AlarmInput input) { return life.alarm(id, input); }

    @DeleteMapping("/alarms/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteAlarm(@PathVariable String id) { life.deleteAlarm(id); }

    // The API uses a fraction. Storage and the agent's plan tool use whole percentages.
    public record PlanResponse(@JsonUnwrapped Plan plan, double progress, List<Step> items) {
        static PlanResponse of(PlanView view) {
            var items = view.items();
            double fraction = items.isEmpty() ? 0 : (double) items.stream().filter(Step::done).count() / items.size();
            return new PlanResponse(view.plan(), fraction, items);
        }
    }

    @GetMapping("/plans")
    Items<PlanResponse> plans() { return new Items<>(life.plans().stream().map(PlanResponse::of).toList()); }

    @PostMapping("/plans") @ResponseStatus(HttpStatus.CREATED)
    PlanResponse create(@RequestBody PlanInput input) { return PlanResponse.of(life.plan(null, input)); }

    @PutMapping("/plans/{id}")
    PlanResponse update(@PathVariable String id, @RequestBody PlanInput input) { return PlanResponse.of(life.plan(id, input)); }

    @DeleteMapping("/plans/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    void deletePlan(@PathVariable String id) { life.deletePlan(id); }

    @GetMapping("/prices")
    Items<WatchView> prices() { return new Items<>(life.prices()); }

    @PostMapping("/prices") @ResponseStatus(HttpStatus.CREATED)
    WatchView create(@RequestBody WatchInput input) { return life.track(input); }

    @PostMapping("/prices/{id}/snapshots") @ResponseStatus(HttpStatus.CREATED)
    PriceSnapshot snapshot(@PathVariable String id, @RequestBody Quote input) { return life.quote(id, input); }

    public record FetchInput(String url, String sourceName) {}
    public record FetchedPrice(PriceSnapshot snapshot, String extractedFrom) {}

    @PostMapping("/prices/{id}/fetch")
    FetchedPrice fetchPrice(@PathVariable String id, @RequestBody FetchInput input) {
        life.watch(id);
        var result = prices.fetch(input.url());
        String source = input.sourceName() == null || input.sourceName().isBlank()
                ? URI.create(input.url()).getHost() : input.sourceName().strip();
        var snapshot = life.quote(id, new Quote(source, result.price(), input.url(), true));
        return new FetchedPrice(snapshot, result.extractedFrom());
    }

    @DeleteMapping("/prices/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    void deletePrice(@PathVariable String id) { life.deleteWatch(id); }

    @GetMapping("/email/config")
    EmailDeliveryService.ConfigView config() { return email.config(); }

    @PutMapping("/email/config")
    EmailDeliveryService.ConfigView save(@RequestBody EmailDeliveryService.Input input) { return email.save(input); }

    @GetMapping("/email/drafts")
    Items<DraftView> drafts() { return new Items<>(life.drafts()); }

    @PostMapping("/email/drafts") @ResponseStatus(HttpStatus.CREATED)
    DraftView draft(@RequestBody DraftInput input) { return life.draft(input); }

    @PostMapping("/email/drafts/{id}/send")
    DraftView send(@PathVariable String id) { return email.sendDraft(id); }
}
