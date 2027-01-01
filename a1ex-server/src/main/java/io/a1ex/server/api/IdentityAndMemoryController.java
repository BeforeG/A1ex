package io.a1ex.server.api;

import io.a1ex.common.model.*;
import io.a1ex.memory.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class IdentityAndMemoryController {
    private final IdentityFileManager files;
    private final PersonaService personas;
    private final MemoryService memories;
    private final UserProfileService profile;

    public IdentityAndMemoryController(IdentityFileManager files, PersonaService personas, MemoryService memories,
                                       UserProfileService profile) {
        this.files = files;
        this.personas = personas;
        this.memories = memories;
        this.profile = profile;
    }

    public record Markdown(String content) {}

    @GetMapping("/identity/files")
    IdentityFileManager.IdentityFiles files(@RequestParam(required = false) String workspaceId) {
        return files.get(workspaceId);
    }

    @PutMapping("/identity/files/{kind}")
    IdentityFileManager.IdentityFiles save(@PathVariable String kind, @RequestBody Markdown body,
                                           @RequestParam(required = false) String workspaceId) {
        return files.save(kind, body.content(), workspaceId);
    }

    @GetMapping("/personas")
    Items<Persona> personas() { return new Items<>(personas.list()); }

    @PostMapping("/personas") @ResponseStatus(HttpStatus.CREATED)
    Persona create(@RequestBody PersonaService.Input body) { return personas.save(null, body); }

    @PutMapping("/personas/{id}")
    Persona update(@PathVariable String id, @RequestBody PersonaService.Input body) { return personas.save(id, body); }

    @DeleteMapping("/personas/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    void deletePersona(@PathVariable String id) { personas.delete(id); }

    @GetMapping("/memories")
    Items<MemoryItem> memories(@RequestParam(required = false) MemoryLayer layer, @RequestParam(required = false) String q) {
        return new Items<>(memories.list(layer, q));
    }

    @PostMapping("/memories") @ResponseStatus(HttpStatus.CREATED)
    MemoryItem create(@RequestBody MemoryService.Input body) { return memories.save(null, body); }

    @PutMapping("/memories/{id}")
    MemoryItem update(@PathVariable String id, @RequestBody MemoryService.Input body) { return memories.save(id, body); }

    @DeleteMapping("/memories/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteMemory(@PathVariable String id) { memories.delete(id); }

    @GetMapping("/profile")
    UserProfileService.Profile profile() { return profile.getProfile(); }

    @PostMapping("/profile/traits") @ResponseStatus(HttpStatus.CREATED)
    UserProfileTrait create(@RequestBody UserProfileService.Input body) { return profile.save(null, body); }

    @PutMapping("/profile/traits/{id}")
    UserProfileTrait update(@PathVariable String id, @RequestBody UserProfileService.Input body) {
        return profile.save(id, body);
    }

    @DeleteMapping("/profile/traits/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteTrait(@PathVariable String id) { profile.delete(id); }

    @PostMapping("/profile/refresh")
    UserProfileService.Profile refresh() { return profile.refreshProfile(); }
}
