package io.a1ex.memory;

import io.a1ex.common.error.*;
import io.a1ex.common.model.Persona;
import io.a1ex.common.util.Ids;
import io.a1ex.storage.SqliteDatabase;
import io.a1ex.storage.repo.PersonaRepository;
import java.util.*;

public final class PersonaService {
    public record Input(String name, String tagline, String avatarKey, String soulMarkdown,
                        String agentMarkdown, Double temperature, Boolean isDefault) {}
    private final PersonaRepository repo;
    private final SqliteDatabase db;

    public PersonaService(SqliteDatabase db) {
        this.db = db;
        this.repo = new PersonaRepository(db);
    }

    public List<Persona> list() { return repo.list(); }

    private Persona find(String id) {
        return repo.find(id).orElseThrow(() -> new ResourceNotFoundException("Persona not found"));
    }

    public synchronized Persona save(String id, Input input) {
        return db.transaction(() -> {
            var old = id == null ? new Persona(Ids.next(), "", "", "custom", "", "", .7, false, false) : find(id);
            var p = new Persona(old.id(), Objects.requireNonNullElse(input.name(), old.name()),
                    Objects.requireNonNullElse(input.tagline(), old.tagline()),
                    Objects.requireNonNullElse(input.avatarKey(), old.avatarKey()),
                    Objects.requireNonNullElse(input.soulMarkdown(), old.soulMarkdown()),
                    Objects.requireNonNullElse(input.agentMarkdown(), old.agentMarkdown()),
                    input.temperature() == null ? old.temperature() : input.temperature(), old.builtIn(),
                    old.isDefault() || Boolean.TRUE.equals(input.isDefault()) || repo.findDefault().isEmpty());
            if (p.name().isBlank() || p.temperature() < 0 || p.temperature() > 2) throw new ValidationException("Invalid persona");
            repo.save(p);
            return p;
        });
    }

    public synchronized void delete(String id) {
        db.transaction(() -> {
            var p = find(id);
            if (p.builtIn()) throw new SecurityViolationException("Built-in personas cannot be deleted");
            repo.delete(id);
            if (p.isDefault()) {
                var warm = find("a1ex-warm");
                repo.save(new Persona(warm.id(), warm.name(), warm.tagline(), warm.avatarKey(), warm.soulMarkdown(),
                        warm.agentMarkdown(), warm.temperature(), true, true));
            }
            return null;
        });
    }
}
