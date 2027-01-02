package io.a1ex.rag;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import io.a1ex.common.error.*;
import io.a1ex.common.model.*;
import io.a1ex.common.util.*;
import io.a1ex.storage.SqliteDatabase;
import io.a1ex.storage.repo.*;

import java.io.IOException;
import java.nio.file.*;
import java.security.*;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

public final class HybridRagService {
    public record CollectionView(@JsonUnwrapped RagCollection collection, int documentCount, int chunkCount) {}
    public record DocumentView(String id, String collectionId, String fileName, String sourcePath, String mediaType,
                               int charCount, int chunkCount, Instant createdAt) {}
    public record Hit(String chunkId, String docId, String docName, int chunkIndex, String content,
                      double rrfScore, double vectorScore, double lexicalScore, Integer page, String section) {
        public Hit(String chunkId, String docId, String docName, int chunkIndex, String content,
                   double rrfScore, double vectorScore, double lexicalScore) {
            this(chunkId, docId, docName, chunkIndex, content, rrfScore, vectorScore, lexicalScore, null, null);
        }
    }

    private final SqliteDatabase db;
    private final RagRepository repo;
    private final WorkspaceRepository workspaces;
    private final EmbeddingProvider encoder;
    private final DocumentParser parser = new DocumentParser();
    private final DocumentChunker chunker = new DocumentChunker();

    public HybridRagService(SqliteDatabase db, EmbeddingProvider encoder) {
        this.db = db;
        this.repo = new RagRepository(db);
        this.workspaces = new WorkspaceRepository(db);
        this.encoder = encoder;
        db.transaction(() -> {
            repo.unindexed().forEach(this::index);
            return null;
        });
    }

    private void index(RagChunk chunk) {
        repo.index(chunk.id(), String.join(" ", CjkTokenizer.terms(chunk.content())));
    }

    public List<CollectionView> listCollections() {
        return repo.listCollections().stream().map(c -> {
            var counts = repo.counts(c.id());
            return new CollectionView(c, counts.documentCount(), counts.chunkCount());
        }).toList();
    }

    public CollectionView create(String name, String description, String workspaceId) {
        if (name == null || name.isBlank()) throw new ValidationException("Expected collection name");
        if (workspaceId != null && workspaces.find(workspaceId).isEmpty()) throw new ValidationException("Unknown workspace");
        var c = new RagCollection(Ids.next(), name.strip(), description, workspaceId, Instant.now());
        repo.saveCollection(c);
        return new CollectionView(c, 0, 0);
    }

    public void deleteCollection(String id) {
        if (!repo.deleteCollection(id)) throw new ResourceNotFoundException("Collection not found");
    }

    private RagCollection collection(String id) {
        return repo.findCollection(id).orElseThrow(() -> new ResourceNotFoundException("Collection not found"));
    }

    private DocumentView view(RagDocument d) {
        var stats = repo.documentStats(d.id());
        return new DocumentView(d.id(), d.collectionId(), d.name(), d.sourcePath(), DocumentParser.mediaType(d.name()),
                stats[0], stats[1], d.createdAt());
    }

    public List<DocumentView> documents(String id) {
        collection(id);
        return repo.documents(id).stream().map(this::view).toList();
    }

    public void deleteDocument(String id) {
        if (!repo.deleteDocument(id)) throw new ResourceNotFoundException("Document not found");
    }

    public synchronized DocumentView upload(String collectionId, String name, String path, byte[] bytes) {
        collection(collectionId);
        if (!DocumentParser.supports(name) || name.contains("/") || name.contains("\\") || name.contains("\0")) {
            throw new ValidationException("Unsupported document");
        }
        String hash;
        try {
            hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        var existing = repo.byHash(collectionId, hash);
        if (existing.isPresent()) return view(existing.get());
        var pages = parser.parse(name, bytes);
        var slices = chunker.split(pages);
        if (slices.size() > 5000) throw new ValidationException("Too many chunks");
        var doc = new RagDocument(Ids.next(), collectionId, name, path, hash, Instant.now());
        var chunks = new ArrayList<RagChunk>();
        for (var slice : slices) {
            chunks.add(new RagChunk(Ids.next(), doc.id(), chunks.size(), slice.content(), slice.page(), slice.section(),
                    encoder.embed(slice.content())));
        }
        return db.transaction(() -> {
            repo.saveDocument(doc);
            repo.characterCount(doc.id(), pages.stream().mapToInt(p -> p.content().length()).sum());
            for (var chunk : chunks) {
                repo.saveChunk(chunk);
                index(chunk);
            }
            return view(doc);
        });
    }

    public List<DocumentView> importPath(String id, String input, boolean recursive) {
        var collection = collection(id);
        if (input == null || input.isBlank() || input.startsWith("\\\\")) throw new ValidationException("Invalid path");
        try {
            Path path = Path.of(input);
            Path root = collection.workspaceId() == null ? null :
                    Path.of(workspaces.find(collection.workspaceId()).orElseThrow().rootPath());
            if (root != null) {
                String relative = path.isAbsolute() ? root.relativize(path.normalize()).toString() : input;
                path = WorkspacePathGuard.resolve(root, relative);
            } else {
                path = path.toAbsolutePath().normalize();
                root = path.getRoot();
                WorkspacePathGuard.resolve(root, root.relativize(path).toString());
            }
            var candidates = new ArrayList<Path>();
            if (!Files.isDirectory(path) && !Files.isRegularFile(path)) throw new ValidationException("Invalid path");
            if (Files.isRegularFile(path) && !DocumentParser.supports(path.getFileName().toString())) {
                throw new ValidationException("Unsupported document");
            }
            collect(root, path, recursive ? 32 : 1, candidates);
            var result = new LinkedHashMap<String, DocumentView>();
            for (Path file : candidates) {
                WorkspacePathGuard.resolve(root, root.relativize(file).toString());
                if (Files.size(file) > DocumentParser.MAX_BYTES) throw new ValidationException("File too large");
                try (var stream = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
                    var document = upload(id, file.getFileName().toString(), file.toString(),
                            stream.readNBytes(DocumentParser.MAX_BYTES + 1));
                    result.put(document.id(), document);
                }
            }
            return List.copyOf(result.values());
        } catch (IOException | IllegalArgumentException e) {
            throw new ValidationException("Document path inaccessible");
        }
    }

    private void collect(Path root, Path path, int depth, List<Path> files) throws IOException {
        WorkspacePathGuard.resolve(root, root.relativize(path).toString());
        if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            if (DocumentParser.supports(path.getFileName().toString())) files.add(path);
            if (files.size() > 500) throw new ValidationException("Import limited to 500 files");
        } else if (depth > 0 && Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            try (var children = Files.newDirectoryStream(path)) {
                for (var child : children) {
                    if (Set.of(".git", "target", "node_modules", ".a1ex").contains(child.getFileName().toString())) continue;
                    collect(root, child, depth - 1, files);
                }
            }
        }
    }

    public List<Hit> search(String query, List<String> collectionIds, int topK) {
        return search(query, collectionIds, List.of(), topK);
    }

    public List<Hit> search(String query, List<String> collectionIds, List<String> attachments, int topK) {
        if (query == null || query.isBlank() || topK < 1 || topK > 100) throw new ValidationException("Invalid query or topK");
        var docs = repo.listDocuments().stream().filter(d ->
                (collectionIds == null || collectionIds.isEmpty()) && attachments.isEmpty()
                || collectionIds != null && collectionIds.contains(d.collectionId()) || attachments.contains(d.id()))
                .collect(Collectors.toMap(RagDocument::id, Function.identity()));
        if (docs.isEmpty()) return List.of();
        var ids = List.copyOf(docs.keySet());
        var chunks = repo.forDocuments(ids);
        var scores = new HashMap<String, Double>();
        var lexical = new HashMap<String, Double>();
        var vector = new HashMap<String, Double>();
        var target = encoder.embed(query);
        String terms = CjkTokenizer.query(query);
        int candidates = Math.max(50, topK * 4);
        int rank = 0;
        if (!terms.isEmpty()) {
            for (var match : repo.lexical(terms, ids, candidates)) {
                lexical.put(match.id(), match.score());
                scores.put(match.id(), 1.0 / (60 + ++rank));
            }
        }
        for (var c : chunks) {
            float[] embedding = c.embedding();
            if (embedding == null || embedding.length != target.length) embedding = encoder.embed(c.content());
            double norm = Math.sqrt(LexicalVectors.dot(embedding, embedding) * LexicalVectors.dot(target, target));
            double similarity = norm == 0 ? 0 : LexicalVectors.dot(target, embedding) / norm;
            vector.put(c.id(), similarity);
        }
        var ranked = chunks.stream().filter(c -> vector.get(c.id()) > .03)
                .sorted(Comparator.<RagChunk>comparingDouble(c -> vector.get(c.id())).reversed().thenComparing(RagChunk::id))
                .limit(candidates).toList();
        rank = 0;
        for (var chunk : ranked) scores.merge(chunk.id(), 1.0 / (60 + ++rank), Double::sum);
        return chunks.stream().filter(c -> scores.containsKey(c.id()))
                .map(c -> new Hit(c.id(), c.docId(), docs.get(c.docId()).name(), c.chunkIndex(), c.content(),
                        scores.get(c.id()), vector.get(c.id()), lexical.getOrDefault(c.id(), 0.0), c.page(), c.section()))
                .sorted(Comparator.comparingDouble(Hit::rrfScore).reversed().thenComparing(Hit::chunkId))
                .limit(topK).toList();
    }
}
