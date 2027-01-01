package io.a1ex.server.api;

import io.a1ex.common.model.*;
import io.a1ex.tools.EmailDeliveryService;
import io.a1ex.tools.LifeSecretaryService;
import io.a1ex.tools.LifeSecretaryService.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/life")
public class LifeSecretaryController {
    private final LifeSecretaryService life;
    private final EmailDeliveryService email;

    public LifeSecretaryController(LifeSecretaryService life, EmailDeliveryService email) {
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

    @GetMapping("/plans")
    Items<PlanView> plans() { return new Items<>(life.plans()); }

    @PostMapping("/plans") @ResponseStatus(HttpStatus.CREATED)
    PlanView create(@RequestBody PlanInput input) { return life.plan(null, input); }

    @PutMapping("/plans/{id}")
    PlanView update(@PathVariable String id, @RequestBody PlanInput input) { return life.plan(id, input); }

    @DeleteMapping("/plans/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    void deletePlan(@PathVariable String id) { life.deletePlan(id); }

    @GetMapping("/prices")
    Items<WatchView> prices() { return new Items<>(life.prices()); }

    @PostMapping("/prices") @ResponseStatus(HttpStatus.CREATED)
    WatchView create(@RequestBody WatchInput input) { return life.track(input); }

    @PostMapping("/prices/{id}/snapshots") @ResponseStatus(HttpStatus.CREATED)
    PriceSnapshot snapshot(@PathVariable String id, @RequestBody Quote input) { return life.quote(id, input); }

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
