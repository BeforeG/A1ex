package io.a1ex.tools;

import io.a1ex.common.error.*;
import io.a1ex.common.model.*;
import io.a1ex.common.util.*;
import io.a1ex.storage.*;
import io.a1ex.storage.repo.EmailRepository;
import java.time.Instant;
import java.util.Objects;

public final class EmailDeliveryService {
    private static final String ID = "smtp";
    public record Input(String host, int port, String username, String fromAddress, boolean useTls,
                        String password, Boolean enabled) {
        @Override public String toString() { return "SMTP settings [redacted]"; }
    }
    public record ConfigView(String id, String host, int port, String username, String fromAddress, boolean useTls,
                             boolean hasPassword, String passwordMasked, boolean enabled) {}

    private final SqliteDatabase db;
    private final EmailRepository repo;
    private final SecretVault vault;
    private final MailTransport transport;

    public EmailDeliveryService(SqliteDatabase db, SecretVault vault, MailTransport transport) {
        this.db = db;
        repo = new EmailRepository(db);
        this.vault = vault;
        this.transport = transport;
    }

    private String password(String ref) {
        return ref == null ? "" : vault.get(ref).orElseThrow(() -> new ValidationException("SMTP password unavailable"));
    }

    public synchronized ConfigView config() {
        var c = repo.findConfig(ID).orElse(new EmailConfig(ID, "", 587, "", "", true));
        var settings = repo.settings(ID);
        var secret = password(settings.secretRef());
        return new ConfigView(ID, c.host(), c.port(), c.username(), c.fromAddress(), c.startTls(),
                !secret.isEmpty(), SecretMasker.mask(secret), settings.enabled());
    }

    public synchronized ConfigView save(Input input) {
        if (input.host() == null || !input.host().matches("[a-zA-Z0-9.-]+") || input.port() < 1 || input.port() > 65535
                || input.fromAddress() == null || !input.fromAddress().matches("[^\\s@,;]+@[^\\s@,;]+")
                || input.username() == null) throw new ValidationException("Invalid SMTP settings");
        var previous = config();
        var old = repo.settings(ID).secretRef();
        boolean sameAccount = previous.host().equalsIgnoreCase(input.host()) && previous.port() == input.port()
                && previous.username().equals(input.username()) && previous.useTls() == input.useTls();
        boolean keep = input.password() == null || input.password().equals(previous.passwordMasked());
        String ref = keep ? (sameAccount ? old : null) : input.password().isEmpty() ? null : "smtp/" + Ids.next();
        if (ref != null && !keep) vault.put(ref, input.password());
        try {
            db.transaction(() -> {
                repo.saveConfig(new EmailConfig(ID, input.host(), input.port(), input.username(), input.fromAddress(), input.useTls()));
                repo.settings(ID, !Boolean.FALSE.equals(input.enabled()), ref);
                return null;
            });
        } catch (RuntimeException e) {
            if (ref != null && !keep) vault.remove(ref);
            throw e;
        }
        if (old != null && !Objects.equals(old, ref)) vault.remove(old);
        return config();
    }

    /** Only the explicit review endpoint can invoke this method. No automatic retries. */
    public synchronized LifeSecretaryService.DraftView sendDraft(String id) {
        if (repo.findDraft(id).isEmpty()) throw new ResourceNotFoundException("Draft not found");
        var settings = repo.settings(ID);
        if (!settings.enabled()) throw new ValidationException("Configure SMTP first");
        var config = repo.findConfig(ID).orElseThrow();
        var secret = password(settings.secretRef());
        if (!repo.claimForDelivery(id, ID)) throw new A1exException(ErrorCode.CONFLICT, "Draft is not sendable");
        String error = null;
        try {
            transport.send(config, secret, repo.findDraft(id).orElseThrow());
        } catch (Exception failure) {
            if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
            error = "SMTP delivery failed. Check the account, TLS settings and recipient before retrying.";
        }
        repo.finishDelivery(id, error == null ? Instant.now() : null, error);
        return new LifeSecretaryService.DraftView(repo.findDraft(id).orElseThrow(), error == null ? "SENT" : "FAILED", error);
    }
}
