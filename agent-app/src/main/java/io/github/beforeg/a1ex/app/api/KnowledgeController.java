package io.github.beforeg.a1ex.app.api;

import io.github.beforeg.a1ex.infra.config.DataDirectory;
import io.github.beforeg.a1ex.infra.knowledge.DocumentRepository;
import io.github.beforeg.a1ex.infra.knowledge.KnowledgeImportService;
import io.github.beforeg.a1ex.infra.knowledge.KnowledgeIndex;
import io.github.beforeg.a1ex.infra.settings.KnowledgeSettings;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** 知识库导入与文档管理接口。导入在后台执行，前端轮询进度。 */
@RestController
@RequestMapping("/api/knowledge")
public class KnowledgeController {

    private final KnowledgeImportService imports;
    private final DocumentRepository documents;
    private final KnowledgeIndex index;
    private final KnowledgeSettings knowledgeSettings;
    private final DataDirectory dataDirectory;

    public KnowledgeController(
            KnowledgeImportService imports,
            DocumentRepository documents,
            KnowledgeIndex index,
            KnowledgeSettings knowledgeSettings,
            DataDirectory dataDirectory) {
        this.imports = imports;
        this.documents = documents;
        this.index = index;
        this.knowledgeSettings = knowledgeSettings;
        this.dataDirectory = dataDirectory;
    }

    /**
     * 上传文件并开始导入。
     *
     * @param files 上传的文件（一次可以多个）
     * @return 任务 id 与文件数
     */
    @PostMapping("/import")
    public Map<String, Object> importDocuments(@RequestParam("files") MultipartFile[] files) {
        if (files == null || files.length == 0) {
            throw new IllegalArgumentException("请选择要导入的文件");
        }
        Path importDirectory = dataDirectory.filesDir().resolve("imports");
        try {
            Files.createDirectories(importDirectory);
        } catch (IOException e) {
            throw new UncheckedIOException("无法创建导入目录：" + importDirectory, e);
        }
        List<Path> saved = new ArrayList<>();
        for (MultipartFile file : files) {
            if (file.isEmpty()) {
                continue;
            }
            Path target = importDirectory.resolve(UUID.randomUUID() + "-" + safeFileName(file));
            try {
                file.transferTo(target);
            } catch (IOException e) {
                throw new UncheckedIOException("保存上传文件失败：" + file.getOriginalFilename(), e);
            }
            saved.add(target);
        }
        if (saved.isEmpty()) {
            throw new IllegalArgumentException("上传的文件都是空的");
        }
        KnowledgeImportService.ImportJob job = imports.start(saved);
        return Map.of("jobId", job.id(), "total", job.total());
    }

    /** 查询导入进度。 */
    @GetMapping("/import/{jobId}")
    public KnowledgeImportService.ImportJob job(@PathVariable String jobId) {
        return imports.job(jobId)
                .orElseThrow(() -> new IllegalArgumentException("导入任务不存在或已过期：" + jobId));
    }

    /** 已导入的文档列表。 */
    @GetMapping("/documents")
    public List<DocumentRepository.DocumentInfo> documents() {
        return documents.list();
    }

    /** 知识库状态：文档数、切块数、已入索引的切块数、缺向量的切块数。 */
    @GetMapping("/status")
    public KnowledgeIndex.Status status() {
        return index.status();
    }

    /** 知识库总开关。 */
    @GetMapping("/settings")
    public Map<String, Object> settings() {
        return Map.of("enabled", knowledgeSettings.isEnabled());
    }

    /** 打开或关闭知识库；关掉后聊天不再检索，但文档和向量都保留。 */
    @PutMapping("/settings")
    public Map<String, Object> saveSettings(@RequestBody SettingsRequest request) {
        if (request == null || request.enabled() == null) {
            throw new IllegalArgumentException("缺少 enabled 字段");
        }
        knowledgeSettings.setEnabled(request.enabled());
        return Map.of("enabled", knowledgeSettings.isEnabled());
    }

    /** 开关请求。 */
    public record SettingsRequest(Boolean enabled) {}

    /** 删除文档（切块一起删），同时从内存索引移除，删完检索不到。 */
    @DeleteMapping("/documents/{id}")
    public Map<String, Object> delete(@PathVariable String id) {
        if (documents.find(id).isEmpty()) {
            throw new IllegalArgumentException("文档不存在：" + id);
        }
        documents.delete(id);
        int removed = index.documentDeleted(id);
        return Map.of("deleted", true, "removedChunks", removed);
    }

    /** 只取原始文件名的最后一段，防止路径穿越；没有名字时用「未命名」。 */
    private static String safeFileName(MultipartFile file) {
        String original = file.getOriginalFilename();
        if (original == null || original.isBlank()) {
            return "未命名";
        }
        Path name = Path.of(original.trim()).getFileName();
        return name == null ? "未命名" : name.toString();
    }
}
