package io.a1ex.tools;

import io.a1ex.common.error.*;
import io.a1ex.common.model.*;
import io.a1ex.storage.*;
import io.a1ex.storage.repo.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class WorkspaceToolsTest {
    @TempDir Path temp;
    Path root;
    FileSnapshotManager files;
    ToolRegistry tools;
    SqliteDatabase db;
    ToolContext context;

    @BeforeEach void setup() throws Exception {
        root = Files.createDirectory(temp.resolve("workspace")).toRealPath();
        var paths = new DataDirectoryLayout(temp.resolve("data"));
        db = new SqliteDatabase(paths);
        new SchemaMigrator(db).migrate();
        files = new FileSnapshotManager(paths, new FileSnapshotRepository(db));
        tools = new ToolRegistry(new ToolSettingsRepository(db));
        BuiltinTools.register(tools, files);
        context = new ToolContext("c", "r", new Workspace("w", "test", root.toString(), null, ApprovalPolicy.ASK_BEFORE_RUN, null));
        new WorkspaceRepository(db).save(context.workspace());
    }

    @AfterEach void close() { db.close(); }

    @Test void rejectsTraversalWindowsPathsAndSymlinks() throws Exception {
        for (String path : List.of("../escape", "..\\escape", "/tmp/out", "C:\\x", "\\\\network\\share", ".vault.key")) {
            assertThatThrownBy(() -> files.write(root, path, "x")).isInstanceOf(SecurityViolationException.class);
        }
        if (root.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            Files.createSymbolicLink(root.resolve("escape"), temp);
            assertThatThrownBy(() -> files.write(root, "escape/bad", "x")).isInstanceOf(SecurityViolationException.class);
        }
        assertThat(temp.resolve("escape")).doesNotExist();
    }

    @Test void snapshotsRestoreOriginalAndPatchesRespectCrLf() throws Exception {
        files.write(root, "sub/f", "a\r\nb\r\nc");
        var change = files.patch(root, "sub/f", null, "new", 2, 2);
        assertThat(change.preview()).contains("- b", "+ new");
        assertThat(files.read(root, "sub/f")).isEqualTo("a\r\nnew\r\nc");
        var original = files.list(root, "./sub/f").getFirst();
        assertThat(original.id()).isEqualTo(change.snapshotId());
        assertThat(original.sizeBytes()).isEqualTo(7);
        var result = files.restore(root, original.id());
        assertThat(files.list(root, null)).extracting(s -> s.id())
                .containsExactly(result.backupSnapshotId(), original.id());
        assertThat(files.read(root, "sub/f")).isEqualTo("a\r\nb\r\nc");
        files.patch(root, "sub/f", "b", "a", 0, 0);
        assertThatThrownBy(() -> files.patch(root, "sub/f", "a", "x", 0, 0)).isInstanceOf(ValidationException.class);
    }

    @Test void refusesTraversalForeignAndDamagedSnapshots() throws Exception {
        files.write(root, "file", "first");
        var id = files.write(root, "file", "second").snapshotId();
        assertThatThrownBy(() -> files.list(root, "..\\outside")).isInstanceOf(SecurityViolationException.class);
        assertThatThrownBy(() -> files.restore(root, "../" + id)).isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> files.restore(temp, id)).isInstanceOf(ResourceNotFoundException.class);
        Files.writeString(temp.resolve("data/snapshots").resolve(id), "shorter?");
        assertThatThrownBy(() -> files.restore(root, id)).isInstanceOf(ValidationException.class);
        assertThat(root.resolve("file")).hasContent("second");
    }

    @Test void builtinRegistryExportsSpecsAndSearchSkipsBuildFolders() throws Exception {
        assertThat(tools.specifications()).hasSize(8);
        tools.require("write_file").execute(context, Map.of("path", "demo", "content", "hello\nworld"));
        files.write(root, "target/build", "hello");
        assertThat(tools.require("read_file").execute(context, Map.of("path", "demo", "startLine", 2))).isEqualTo("world");
        assertThat(tools.require("search_files").execute(context, Map.of("pattern", "h.llo"))).contains("demo:1").doesNotContain("build");
        tools.configure("read_file", false, null, null);
        assertThat(tools.specifications()).hasSize(7);
        assertThatThrownBy(() -> tools.require("read_file")).isInstanceOf(SecurityViolationException.class);
        var copy = new ToolRegistry(new ToolSettingsRepository(db));
        BuiltinTools.register(copy, files);
        assertThat(copy.view("read_file").enabled()).isFalse();
    }

    @Test void modesRespectActionRiskAndExplicitDenials() {
        var policy = new ToolPolicyEngine();
        var read = new ToolContext("c", "r", context.workspace(), RunApprovalPolicy.READ_ONLY);
        var auto = new ToolContext("c", "r", context.workspace(), RunApprovalPolicy.FULL_AUTO);
        var filesOnly = new ToolContext("c", "r", context.workspace(), RunApprovalPolicy.AUTO_APPROVE_WORKSPACE);
        var schedule = new ToolRegistry.View("manage_schedule", "x", "scheduler", ToolRiskLevel.MUTATING, null, Map.of(), true);
        var create = Map.<String, Object>of("action", "create");
        assertThat(policy.decide(read, schedule, Map.of("action", "list"))).isEqualTo(ToolPolicyEngine.Action.ALLOW);
        assertThat(policy.decide(read, schedule, create)).isEqualTo(ToolPolicyEngine.Action.DENY);
        assertThat(policy.decide(filesOnly, schedule, create)).isEqualTo(ToolPolicyEngine.Action.ASK);
        assertThat(policy.decide(auto, schedule, create)).isEqualTo(ToolPolicyEngine.Action.ALLOW);
        assertThat(policy.decide(auto, schedule, Map.of("action", "delete"))).isEqualTo(ToolPolicyEngine.Action.ASK);
        assertThat(policy.decide(auto, schedule, Map.of("action", "run_now"))).isEqualTo(ToolPolicyEngine.Action.ASK);
        var task = Map.<String, Object>of("action", "update", "taskId", "one");
        policy.remember(context, schedule, task);
        assertThat(policy.decide(context, schedule, Map.of("action", "update", "taskId", "one", "name", "new")))
                .isEqualTo(ToolPolicyEngine.Action.ALLOW);
        assertThat(policy.decide(context, schedule, Map.of("action", "update", "taskId", "two")))
                .isEqualTo(ToolPolicyEngine.Action.ASK);
        assertThat(policy.decide(read, schedule, task)).isEqualTo(ToolPolicyEngine.Action.DENY);
        for (var name : List.of("run_workspace_command", "fetch_web_page")) {
            policy.remember(auto, tools.view(name), Map.of());
            assertThat(policy.decide(auto, tools.view(name), Map.of())).isEqualTo(ToolPolicyEngine.Action.ASK);
        }
        var denied = tools.configure("read_file", true, null, ApprovalPolicy.DENY);
        assertThat(policy.decide(auto, denied, Map.of())).isEqualTo(ToolPolicyEngine.Action.DENY);
    }

    @Test void policyScopesRememberedGrantsToExactOperation() {
        var policy = new ToolPolicyEngine();
        var write = tools.view("write_file");
        assertThat(policy.decide(context, write, Map.of("path", "x"))).isEqualTo(ToolPolicyEngine.Action.ASK);
        policy.remember(context, write, Map.of("path", "x"));
        assertThat(policy.decide(context, write, Map.of("path", "x"))).isEqualTo(ToolPolicyEngine.Action.ALLOW);
        assertThat(policy.decide(context, write, Map.of("path", "./x", "content", "different")))
                .isEqualTo(ToolPolicyEngine.Action.ALLOW);
        assertThat(policy.decide(context, write, Map.of("path", "y"))).isEqualTo(ToolPolicyEngine.Action.ASK);
        var auto = new ToolContext("other", "r", new Workspace("w", "name", root.toString(), null, ApprovalPolicy.AUTO_APPROVE_WORKSPACE, null));
        assertThat(policy.decide(auto, write, Map.of("path", "x"))).isEqualTo(ToolPolicyEngine.Action.ALLOW);
        assertThat(policy.decide(auto, tools.view("run_workspace_command"), Map.of("command", "x"))).isEqualTo(ToolPolicyEngine.Action.ASK);
        assertThatThrownBy(() -> tools.configure("run_workspace_command", true, ToolRiskLevel.MUTATING, null))
                .isInstanceOf(ValidationException.class);
    }
}
