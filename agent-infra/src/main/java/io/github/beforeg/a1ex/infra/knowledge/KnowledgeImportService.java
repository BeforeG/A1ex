package io.github.beforeg.a1ex.infra.knowledge;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * 导入文档：解析 → 切块 → 算向量 → 去重 → 落库 → 写内存索引，后台执行并暴露进度。
 *
 * <p>一个一个文件处理：坏文件只记成它自己的失败原因，同一批里的其它文件照常导入。进度用 {@link #job} 轮询。 去重按文件内容的
 * SHA-256：同一份内容重复导入会标成「已存在，跳过」，不会重复建索引。
 */
public final class KnowledgeImportService {

    /** 内存里最多保留多少个已结束的导入任务（更早的会被清掉，进度页找不到就当过期）。 */
    private static final int MAX_JOBS = 20;

    /** 单个文件的处理结果。 */
    public enum Outcome {
        IMPORTED,
        DUPLICATE,
        FAILED
    }

    /**
     * 单个文件的结果。
     *
     * @param fileName 文件名
     * @param outcome 导入 / 已存在 / 失败
     * @param message 给用户看的说明
     * @param documentId 导入成功时的文档 id
     * @param chunkCount 导入成功时的切块数
     */
    public record FileResult(
            String fileName, Outcome outcome, String message, String documentId, int chunkCount) {}

    /**
     * 一次导入任务的进度快照。
     *
     * @param id 任务 id
     * @param total 文件总数
     * @param processed 已处理数
     * @param current 正在处理的文件名，全部处理完后为 {@code null}
     * @param finished 是否结束
     * @param results 每个文件的结果（按处理顺序）
     */
    public record ImportJob(
            String id,
            int total,
            int processed,
            String current,
            boolean finished,
            List<FileResult> results) {}

    private final DocumentRepository documents;
    private final DocumentTextParser parser;
    private final Supplier<TextEmbedder> embedder;
    private final KnowledgeIndex index;
    private final TextChunker chunker = new TextChunker();
    private final Map<String, JobState> jobs = new ConcurrentHashMap<>();

    public KnowledgeImportService(
            DocumentRepository documents,
            DocumentTextParser parser,
            Supplier<TextEmbedder> embedder,
            KnowledgeIndex index) {
        this.documents = documents;
        this.parser = parser;
        this.embedder = embedder;
        this.index = index;
    }

    /**
     * 开始后台导入，立刻返回任务 id。
     *
     * @param files 已经保存到本地的文件路径
     * @return 任务进度快照
     */
    public ImportJob start(List<Path> files) {
        List<Path> copy = List.copyOf(files);
        String id = UUID.randomUUID().toString();
        JobState state = new JobState(id, copy.size());
        jobs.put(id, state);
        trimOldJobs();
        String userId = io.github.beforeg.a1ex.infra.db.UserContext.current().orElse(null);
        Thread.ofVirtual()
                .name("kb-import-" + id)
                .start(() -> {
                    if (userId == null) {
                        run(state, copy);
                    } else {
                        io.github.beforeg.a1ex.infra.db.UserContext.runAs(
                                userId, () -> run(state, copy));
                    }
                });
        return state.snapshot();
    }

    /** 查进度；任务不存在（或过期清理）返回空。 */
    public Optional<ImportJob> job(String id) {
        JobState state = jobs.get(id);
        return state == null ? Optional.empty() : Optional.of(state.snapshot());
    }

    private void run(JobState state, List<Path> files) {
        try {
            for (Path file : files) {
                state.current = file.getFileName().toString();
                FileResult result = importOne(file);
                state.results.add(result);
                state.processed.incrementAndGet();
            }
        } finally {
            state.current = null;
            state.finished.set(true);
        }
    }

    private FileResult importOne(Path file) {
        String fileName = file.getFileName().toString();
        DocumentFormat format = DocumentFormat.fromFileName(fileName).orElse(null);
        if (format == null) {
            return failed(fileName, "不支持的文件类型（只支持 " + DocumentFormat.supportedExtensions() + "）");
        }
        if (!Files.isRegularFile(file)) {
            return failed(fileName, "文件不存在");
        }
        try {
            String sha256 = sha256(file);
            if (documents.findBySha256(sha256).isPresent()) {
                return new FileResult(fileName, Outcome.DUPLICATE, "已经导入过相同内容的文件，已跳过", null, 0);
            }
            DocumentTextParser.ParsedDocument parsed = parser.parse(file, format);
            List<String> chunks = chunker.chunk(parsed.text());
            if (chunks.isEmpty()) {
                return failed(fileName, "没有可切块的内容");
            }
            List<EmbeddedChunk> embedded = embed(chunks);
            DocumentRepository.DocumentInfo document =
                    documents.save(
                            parsed.title(),
                            file.toAbsolutePath().toString(),
                            format,
                            Files.size(file),
                            sha256,
                            embedded);
            index.documentImported(document.id(), document.title(), embedded);
            return new FileResult(
                    fileName,
                    Outcome.IMPORTED,
                    "已导入 " + chunks.size() + " 块",
                    document.id(),
                    chunks.size());
        } catch (KnowledgeException e) {
            return failed(fileName, e.getMessage());
        } catch (IOException e) {
            return failed(fileName, "读取文件失败：" + e.getMessage());
        } catch (RuntimeException e) {
            return failed(fileName, "导入失败：" + e.getMessage());
        }
    }

    private static FileResult failed(String fileName, String message) {
        return new FileResult(fileName, Outcome.FAILED, message, null, 0);
    }

    /** 把切块交给模型算向量，并配对成 {@link EmbeddedChunk}。模型是懒加载的，第一次导入才真正初始化。 */
    private List<EmbeddedChunk> embed(List<String> chunks) {
        List<float[]> vectors = embedder.get().embedAll(chunks);
        if (vectors.size() != chunks.size()) {
            throw new KnowledgeException("向量数量和切块数量不一致：" + vectors.size() + " / " + chunks.size());
        }
        List<EmbeddedChunk> embedded = new ArrayList<>(chunks.size());
        for (int ordinal = 0; ordinal < chunks.size(); ordinal++) {
            embedded.add(new EmbeddedChunk(chunks.get(ordinal), vectors.get(ordinal)));
        }
        return embedded;
    }

    private void trimOldJobs() {
        if (jobs.size() <= MAX_JOBS) {
            return;
        }
        jobs.entrySet().stream()
                .filter(entry -> entry.getValue().finished.get())
                .sorted((left, right) -> left.getKey().compareTo(right.getKey()))
                .limit(jobs.size() - MAX_JOBS)
                .map(Map.Entry::getKey)
                .toList()
                .forEach(jobs::remove);
    }

    /** 文件内容摘要。 */
    static String sha256(Path file) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("JDK 缺少 SHA-256", e);
        }
        try (var input = new DigestInputStream(Files.newInputStream(file), digest)) {
            byte[] buffer = new byte[8192];
            while (input.read(buffer) >= 0) {
                // 只读取内容，摘要由 DigestInputStream 更新
            }
        }
        return HexFormat.of().formatHex(digest.digest()).toLowerCase(Locale.ROOT);
    }

    /** 一个任务的线程安全状态。 */
    private static final class JobState {
        private final String id;
        private final int total;
        private final AtomicInteger processed = new AtomicInteger();
        private final AtomicBoolean finished = new AtomicBoolean(false);
        private final CopyOnWriteArrayList<FileResult> results = new CopyOnWriteArrayList<>();
        private volatile String current;

        private JobState(String id, int total) {
            this.id = id;
            this.total = total;
        }

        private ImportJob snapshot() {
            return new ImportJob(
                    id, total, processed.get(), current, finished.get(), List.copyOf(results));
        }
    }
}
