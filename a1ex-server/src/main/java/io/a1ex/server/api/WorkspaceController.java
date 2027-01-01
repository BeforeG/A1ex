package io.a1ex.server.api;

import io.a1ex.common.error.*;
import io.a1ex.common.model.ApprovalPolicy;
import io.a1ex.common.model.Workspace;
import io.a1ex.common.util.Ids;
import io.a1ex.storage.repo.WorkspaceRepository;
import io.a1ex.storage.repo.FileSnapshotRepository.Snapshot;
import io.a1ex.tools.FileSnapshotManager;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.nio.file.*;
import java.time.Instant;

@RestController
@RequestMapping("/api/v1/workspaces")
public class WorkspaceController {
    private final WorkspaceRepository workspaces;

    private final FileSnapshotManager files;

    public WorkspaceController(WorkspaceRepository workspaces, FileSnapshotManager files) {
        this.workspaces = workspaces;
        this.files = files;
    }

    public record FileBody(String path, String content) {}

    private Path root(String id) {
        return Path.of(workspaces.find(id).orElseThrow(() -> new ResourceNotFoundException("Workspace not found")).rootPath());
    }

    @GetMapping("/{id}/tree")
    Items<FileSnapshotManager.Node> tree(@PathVariable String id, @RequestParam(defaultValue = "") String path,
                                         @RequestParam(defaultValue = "2") int depth) throws IOException {
        return new Items<>(files.tree(root(id), path, depth));
    }

    @GetMapping("/{id}/file")
    FileBody file(@PathVariable String id, @RequestParam String path) throws IOException {
        return new FileBody(path, files.read(root(id), path));
    }

    @PutMapping("/{id}/file")
    FileSnapshotManager.Change save(@PathVariable String id, @RequestBody FileBody body) throws IOException {
        return files.write(root(id), body.path(), body.content());
    }

    @GetMapping("/{id}/snapshots")
    Items<Snapshot> snapshots(@PathVariable String id, @RequestParam(required = false) String path) {
        return new Items<>(files.list(root(id), path));
    }

    @PostMapping("/{id}/snapshots/{snapshotId}/restore")
    FileSnapshotManager.Restoration restore(@PathVariable String id, @PathVariable String snapshotId) throws IOException {
        return files.restore(root(id), snapshotId);
    }

    public record Input(String name, String rootPath, String description, ApprovalPolicy approvalPolicy) {}

    @GetMapping
    Items<Workspace> list() {
        return new Items<>(workspaces.list());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Workspace create(@RequestBody Input body) {
        var value = new Workspace(Ids.next(), name(body.name()), canonical(body.rootPath()), body.description(),
                body.approvalPolicy() == null ? ApprovalPolicy.ASK_BEFORE_RUN : body.approvalPolicy(), Instant.now());
        workspaces.save(value);
        return value;
    }

    @PutMapping("/{id}")
    Workspace update(@PathVariable String id, @RequestBody Input body) {
        var old = workspaces.find(id).orElseThrow(() -> new ResourceNotFoundException("Workspace not found"));
        String root = canonical(body.rootPath() == null ? old.rootPath() : body.rootPath());
        if (!root.equals(old.rootPath())) throw new ValidationException("Register a new workspace to change the root");
        var value = new Workspace(id, body.name() == null ? old.name() : name(body.name()), root,
                body.description() == null ? old.description() : body.description(),
                body.approvalPolicy() == null ? old.approvalPolicy() : body.approvalPolicy(), old.lastOpenedAt());
        workspaces.save(value);
        return value;
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable String id) {
        if (!workspaces.delete(id)) throw new ResourceNotFoundException("Workspace not found");
    }

    private static String name(String value) {
        if (value == null || value.isBlank()) throw new ValidationException("Workspace name required");
        return value.strip();
    }

    private static String canonical(String input) {
        if (input == null || input.isBlank()) throw new ValidationException("Workspace directory required");
        try {
            Path path = Path.of(input).toAbsolutePath().normalize();
            Path real = path.toRealPath();
            if (!real.equals(path) || Files.isSymbolicLink(path)) {
                throw new SecurityViolationException("Workspace root cannot traverse a symbolic link");
            }
            if (!Files.isDirectory(real)) throw new ValidationException("Workspace root must be a directory");
            return real.toString();
        } catch (IOException | InvalidPathException e) {
            throw new ValidationException("Workspace directory is inaccessible");
        }
    }
}
