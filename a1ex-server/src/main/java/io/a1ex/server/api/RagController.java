package io.a1ex.server.api;

import io.a1ex.rag.HybridRagService;
import io.a1ex.rag.HybridRagService.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import java.util.List;

@RestController
@RequestMapping("/api/v1/rag")
public class RagController {
    private final HybridRagService rag;

    public RagController(HybridRagService rag) { this.rag = rag; }

    public record CollectionInput(String name, String description, String workspaceId) {}
    public record Import(String path, boolean recursive) {}
    public record Query(String query, List<String> collectionIds, Integer topK) {}

    @GetMapping("/collections")
    Items<CollectionView> collections() { return new Items<>(rag.listCollections()); }

    @PostMapping("/collections") @ResponseStatus(HttpStatus.CREATED)
    CollectionView create(@RequestBody CollectionInput input) {
        return rag.create(input.name(), input.description(), input.workspaceId());
    }

    @DeleteMapping("/collections/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable String id) { rag.deleteCollection(id); }

    @GetMapping("/collections/{id}/documents")
    Items<DocumentView> documents(@PathVariable String id) { return new Items<>(rag.documents(id)); }

    @PostMapping("/collections/{id}/documents/upload") @ResponseStatus(HttpStatus.CREATED)
    DocumentView upload(@PathVariable String id, @RequestParam MultipartFile file) throws IOException {
        return rag.upload(id, file.getOriginalFilename(), null, file.getBytes());
    }

    @PostMapping("/collections/{id}/documents/import-path")
    Items<DocumentView> importPath(@PathVariable String id, @RequestBody Import input) {
        return new Items<>(rag.importPath(id, input.path(), input.recursive()));
    }

    @DeleteMapping("/documents/{docId}") @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteDocument(@PathVariable String docId) { rag.deleteDocument(docId); }

    @PostMapping("/search")
    Items<Hit> search(@RequestBody Query input) {
        return new Items<>(rag.search(input.query(), input.collectionIds(), input.topK() == null ? 5 : input.topK()));
    }
}
