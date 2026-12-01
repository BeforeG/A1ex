package io.github.beforeg.a1ex.infra.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.langchain4j.model.chat.request.json.JsonObjectSchema;
import io.github.beforeg.a1ex.core.tool.A1exTool;
import io.github.beforeg.a1ex.core.tool.ToolException;
import io.github.beforeg.a1ex.core.tool.ToolRisk;
import io.github.beforeg.a1ex.infra.config.DataDirectory;
import io.github.beforeg.a1ex.infra.workspace.WorkspaceFileService;
import io.github.beforeg.a1ex.infra.workspace.WorkspacePathGuard;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 文件工具作为 A1exTool 的接口：名字、风险等级、参数校验与执行。 */
@DisplayName("文件工具")
class FileToolsTest {

    @TempDir Path tempDir;

    private Path workspace;
    private WorkspaceFileService files;

    @BeforeEach
    void setUp() throws IOException {
        workspace = Files.createDirectories(tempDir.resolve("workspace"));
        Path dataDir = Files.createDirectories(tempDir.resolve("data"));
        WorkspacePathGuard guard =
                new WorkspacePathGuard(
                        () -> List.of(workspace),
                        tempDir.resolve("config"),
                        DataDirectory.of(dataDir));
        files = new WorkspaceFileService(guard, DataDirectory.of(dataDir));
    }

    @Test
    @DisplayName("名字、风险等级与参数定义")
    void exposesNamesRisksAndSpecifications() {
        List<A1exTool> readTools =
                List.of(
                        new ListFilesTool(files),
                        new ReadFileTool(files),
                        new SearchFilesTool(files));
        List<A1exTool> writeTools = List.of(new WriteFileTool(files), new DeleteFileTool(files));

        assertThat(readTools)
                .extracting(A1exTool::name)
                .containsExactly("list_files", "read_file", "search_files");
        assertThat(writeTools)
                .extracting(A1exTool::name)
                .containsExactly("write_file", "delete_file");
        assertThat(readTools)
                .allSatisfy(tool -> {
                    assertThat(tool.risk()).isEqualTo(ToolRisk.READ);
                    assertThat(tool.description()).isNotBlank();
                    assertThat(tool.specification().name()).isEqualTo(tool.name());
                });
        assertThat(new WriteFileTool(files).risk()).isEqualTo(ToolRisk.WRITE);
        assertThat(new DeleteFileTool(files).risk()).isEqualTo(ToolRisk.DELETE);

        JsonObjectSchema writeParameters =
                (JsonObjectSchema) new WriteFileTool(files).specification().parameters();
        assertThat(writeParameters.properties()).containsKeys("path", "content", "append");
        assertThat(writeParameters.required()).containsExactlyInAnyOrder("path", "content");
    }

    @Test
    @DisplayName("list_files 列出目录")
    void listsFiles() throws IOException {
        Files.writeString(workspace.resolve("a.txt"), "hello");

        assertThat(new ListFilesTool(files).execute(Map.of())).contains("a.txt");
    }

    @Test
    @DisplayName("read_file 读取内容")
    void readsFile() throws IOException {
        Files.writeString(workspace.resolve("a.txt"), "hello");

        assertThat(new ReadFileTool(files).execute(Map.of("path", "a.txt"))).contains("hello");
    }

    @Test
    @DisplayName("search_files 搜索内容")
    void searchesFiles() throws IOException {
        Files.writeString(workspace.resolve("a.txt"), "hello needle");

        assertThat(new SearchFilesTool(files).execute(Map.of("query", "needle")))
                .contains("a.txt:1:");
    }

    @Test
    @DisplayName("write_file 写入并支持字符串形式的 append")
    void writesFile() throws IOException {
        Map<String, Object> arguments =
                Map.of("path", "a.txt", "content", "  first", "append", "true");

        assertThat(new WriteFileTool(files).execute(arguments)).contains("已新建");
        assertThat(
                        new WriteFileTool(files)
                                .execute(
                                        Map.of(
                                                "path",
                                                "a.txt",
                                                "content",
                                                "\nsecond",
                                                "append",
                                                true)))
                .contains("已追加");
        assertThat(Files.readString(workspace.resolve("a.txt"))).isEqualTo("  first\nsecond");
    }

    @Test
    @DisplayName("delete_file 删除到回收目录")
    void deletesFile() throws IOException {
        Files.writeString(workspace.resolve("a.txt"), "hello");

        assertThat(new DeleteFileTool(files).execute(Map.of("path", "a.txt"))).contains("回收目录");
        assertThat(workspace.resolve("a.txt")).doesNotExist();
    }

    @Test
    @DisplayName("缺少必填参数时报可读错误")
    void rejectsMissingArguments() {
        assertThatThrownBy(() -> new ReadFileTool(files).execute(Map.of()))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("缺少参数");
        assertThatThrownBy(() -> new WriteFileTool(files).execute(Map.of()))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("缺少参数");
        assertThatThrownBy(() -> new SearchFilesTool(files).execute(Map.of()))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("缺少参数");
    }

    @Test
    @DisplayName("写与删工具提供确认预览")
    void providesPreviews() throws IOException {
        var writePreview =
                new WriteFileTool(files)
                        .preview(Map.of("path", "a.txt", "content", "hi"))
                        .orElseThrow();
        assertThat(writePreview.summary()).contains("新建文件");
        assertThat(writePreview.target()).endsWith("a.txt");
        assertThat(writePreview.detail()).contains("+hi");

        Files.writeString(workspace.resolve("a.txt"), "hi");
        var deletePreview =
                new DeleteFileTool(files).preview(Map.of("path", "a.txt")).orElseThrow();
        assertThat(deletePreview.summary()).contains("删除文件").contains("回收目录");
    }
}
