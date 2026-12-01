package io.github.beforeg.a1ex.infra.workspace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.beforeg.a1ex.core.tool.ToolException;
import io.github.beforeg.a1ex.core.tool.ToolPreview;
import io.github.beforeg.a1ex.infra.config.DataDirectory;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 文件工具实现：读写、搜索、删除到回收目录，以及大小/二进制/越界的拒绝分支。 */
@DisplayName("工作区文件操作")
class WorkspaceFileServiceTest {

    @TempDir Path tempDir;

    private Path workspace;
    private Path dataDir;
    private WorkspaceFileService service;

    @BeforeEach
    void setUp() throws IOException {
        workspace = Files.createDirectories(tempDir.resolve("workspace"));
        dataDir = Files.createDirectories(tempDir.resolve("data"));
        WorkspacePathGuard guard =
                new WorkspacePathGuard(
                        () -> List.of(workspace),
                        tempDir.resolve("config"),
                        DataDirectory.of(dataDir));
        service = new WorkspaceFileService(guard, DataDirectory.of(dataDir));
    }

    @Test
    @DisplayName("列目录：区分目录与文件并带大小")
    void listsDirectory() throws IOException {
        Files.createDirectories(workspace.resolve("sub"));
        Files.writeString(workspace.resolve("a.txt"), "hello");

        String listing = service.list(null);

        assertThat(listing).contains("目录：").contains("[目录] ").contains("[文件] ");
        assertThat(listing).contains("sub").contains("a.txt");
    }

    @Test
    @DisplayName("列目录：可以指定子目录")
    void listsNestedDirectory() throws IOException {
        Path sub = Files.createDirectories(workspace.resolve("sub"));
        Files.writeString(sub.resolve("n.txt"), "x");

        assertThat(service.list("sub")).contains("n.txt").doesNotContain("a.txt");
    }

    @Test
    @DisplayName("列目录：空目录如实说明")
    void listsEmptyDirectory() {
        assertThat(service.list(null)).contains("空目录");
    }

    @Test
    @DisplayName("列目录：越界路径被拒绝")
    void listRejectsOutsidePath() throws IOException {
        Files.writeString(tempDir.resolve("outside.txt"), "x");

        assertThatThrownBy(() -> service.list("../outside.txt"))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("越界");
    }

    @Test
    @DisplayName("读文本：带文件头部信息与内容")
    void readsText() throws IOException {
        Files.writeString(workspace.resolve("a.txt"), "第一行\n第二行\n");

        String text = service.read("a.txt");

        assertThat(text).contains("文件：").contains("共 2 行").contains("第一行").contains("第二行");
    }

    @Test
    @DisplayName("读文本：超大文件被拒绝")
    void rejectsOversizeFile() throws IOException {
        Files.writeString(
                workspace.resolve("big.txt"),
                "x".repeat((int) WorkspaceFileService.MAX_READ_BYTES + 1));

        assertThatThrownBy(() -> service.read("big.txt"))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("文件太大");
    }

    @Test
    @DisplayName("读文本：二进制文件被拒绝")
    void rejectsBinaryFile() throws IOException {
        Files.write(workspace.resolve("bin.dat"), new byte[] {0x41, 0x00, 0x42});

        assertThatThrownBy(() -> service.read("bin.dat"))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("二进制");
    }

    @Test
    @DisplayName("读文本：不是 UTF-8 的字节被拒绝")
    void rejectsNonUtf8File() throws IOException {
        Files.write(
                workspace.resolve("gbk.txt"),
                new byte[] {(byte) 0xC4, (byte) 0xE3, (byte) 0xBA, (byte) 0xC3});

        assertThatThrownBy(() -> service.read("gbk.txt"))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("UTF-8");
    }

    @Test
    @DisplayName("读文本：超长文件只显示前 2000 行")
    void truncatesLongFile() throws IOException {
        StringBuilder content = new StringBuilder();
        for (int i = 1; i <= 2500; i++) {
            content.append("line ").append(i).append('\n');
        }
        Files.writeString(workspace.resolve("long.txt"), content.toString());

        String text = service.read("long.txt");

        assertThat(text).contains("只显示前 2000 行").contains("line 2000").doesNotContain("line 2001");
    }

    @Test
    @DisplayName("读文本：不存在、目录、越界都报可读错误")
    void readRejectsInvalidTargets() throws IOException {
        Files.createDirectories(workspace.resolve("sub"));
        Files.writeString(tempDir.resolve("outside.txt"), "x");

        assertThatThrownBy(() -> service.read("missing.txt")).hasMessageContaining("不存在");
        assertThatThrownBy(() -> service.read("sub")).hasMessageContaining("不是普通文件");
        assertThatThrownBy(() -> service.read("../outside.txt")).hasMessageContaining("越界");
    }

    @Test
    @DisplayName("搜索：不区分大小写，返回文件与行号")
    void searchesText() throws IOException {
        Files.writeString(workspace.resolve("a.txt"), "hello\nneedle here\n");
        Files.writeString(workspace.resolve("b.md"), "NEEDLE upper\n");

        String result = service.search(null, "needle");

        assertThat(result).contains("a.txt:2:").contains("needle here");
        assertThat(result).contains("b.md:1:").contains("NEEDLE upper");
    }

    @Test
    @DisplayName("搜索：可以限定目录")
    void searchesRestrictedPath() throws IOException {
        Path docs = Files.createDirectories(workspace.resolve("docs"));
        Files.writeString(docs.resolve("a.txt"), "needle\n");
        Files.writeString(workspace.resolve("b.txt"), "needle\n");

        String result = service.search("docs", "needle");

        assertThat(result).contains("docs").doesNotContain("b.txt");
    }

    @Test
    @DisplayName("搜索：跳过 .git、node_modules 等目录")
    void searchSkipsNoisyDirectories() throws IOException {
        Path git = Files.createDirectories(workspace.resolve(".git"));
        Path modules = Files.createDirectories(workspace.resolve("node_modules"));
        Files.writeString(git.resolve("config"), "needle\n");
        Files.writeString(modules.resolve("index.js"), "needle\n");
        Files.writeString(workspace.resolve("a.txt"), "needle\n");

        String result = service.search(null, "needle");

        assertThat(result).contains("a.txt").doesNotContain(".git").doesNotContain("node_modules");
    }

    @Test
    @DisplayName("搜索：最多 50 条并说明截断")
    void searchLimitsHits() throws IOException {
        StringBuilder content = new StringBuilder();
        for (int i = 0; i < 60; i++) {
            content.append("needle ").append(i).append('\n');
        }
        Files.writeString(workspace.resolve("many.txt"), content.toString());

        String result = service.search(null, "needle");

        assertThat(result).contains("50 处上限").contains("needle 49").doesNotContain("needle 59");
    }

    @Test
    @DisplayName("搜索：没有结果时如实说明")
    void searchWithoutHits() throws IOException {
        Files.writeString(workspace.resolve("a.txt"), "hello\n");

        assertThat(service.search(null, "nothing")).contains("没有找到");
    }

    @Test
    @DisplayName("搜索：空关键字被拒绝")
    void searchRejectsBlankQuery() {
        assertThatThrownBy(() -> service.search(null, "  "))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("不能为空");
    }

    @Test
    @DisplayName("写入：新建、覆盖、追加")
    void writesFile() throws IOException {
        assertThat(service.write("a.txt", "hello", false)).contains("已新建");
        assertThat(Files.readString(workspace.resolve("a.txt"))).isEqualTo("hello");

        assertThat(service.write("a.txt", "new", false)).contains("已覆盖");
        assertThat(Files.readString(workspace.resolve("a.txt"))).isEqualTo("new");

        assertThat(service.write("a.txt", "+more", true)).contains("已追加");
        assertThat(Files.readString(workspace.resolve("a.txt"))).isEqualTo("new+more");
    }

    @Test
    @DisplayName("写入：空内容也能建空文件")
    void writesEmptyFile() throws IOException {
        assertThat(service.write("empty.txt", null, false)).contains("已新建");
        assertThat(Files.size(workspace.resolve("empty.txt"))).isZero();
    }

    @Test
    @DisplayName("写入：内容保留前后空白")
    void writeKeepsWhitespace() throws IOException {
        service.write("a.txt", "  indented\n", false);

        assertThat(Files.readString(workspace.resolve("a.txt"))).isEqualTo("  indented\n");
    }

    @Test
    @DisplayName("写入：超 2 MB 被拒绝")
    void writeRejectsOversizeContent() {
        String content = "x".repeat((int) WorkspaceFileService.MAX_WRITE_BYTES + 1);

        assertThatThrownBy(() -> service.write("big.txt", content, false))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("内容太大");
    }

    @Test
    @DisplayName("写入：越界、父目录不存在、目标是目录都拒绝")
    void writeRejectsInvalidTargets() throws IOException {
        Files.createDirectories(workspace.resolve("sub"));
        Files.writeString(tempDir.resolve("outside.txt"), "x");

        assertThatThrownBy(() -> service.write("../outside.txt", "x", false))
                .hasMessageContaining("越界");
        assertThatThrownBy(() -> service.write("missing/new.txt", "x", false))
                .hasMessageContaining("父目录不存在");
        assertThatThrownBy(() -> service.write("sub", "x", false)).hasMessageContaining("目标是目录");
    }

    @Test
    @DisplayName("删除：移到回收目录，原文件不见了")
    void deleteMovesToTrash() throws IOException {
        Files.writeString(workspace.resolve("a.txt"), "hello");

        String result = service.delete("a.txt");

        assertThat(result).contains("回收目录");
        assertThat(workspace.resolve("a.txt")).doesNotExist();
        Path trash = dataDir.resolve(DataDirectory.TRASH_DIR_NAME);
        try (Stream<Path> entries = Files.list(trash)) {
            List<Path> files = entries.toList();
            assertThat(files).hasSize(1);
            assertThat(files.get(0).getFileName().toString()).matches(".*-a\\.txt");
            assertThat(Files.readString(files.get(0), StandardCharsets.UTF_8)).isEqualTo("hello");
        }
    }

    @Test
    @DisplayName("删除：文件不存在、目录、越界都拒绝")
    void deleteRejectsInvalidTargets() throws IOException {
        Files.createDirectories(workspace.resolve("sub"));
        Files.writeString(tempDir.resolve("outside.txt"), "x");

        assertThatThrownBy(() -> service.delete("missing.txt")).hasMessageContaining("不存在");
        assertThatThrownBy(() -> service.delete("sub")).hasMessageContaining("只能删除普通文件");
        assertThatThrownBy(() -> service.delete("../outside.txt")).hasMessageContaining("越界");
    }

    @Test
    @DisplayName("写入预览：新建文件时全部是新增行")
    void previewsNewFile() {
        ToolPreview preview = service.previewWrite("a.txt", "hello\nworld", false);

        assertThat(preview.summary()).contains("新建文件").contains("a.txt");
        assertThat(preview.target()).endsWith("a.txt");
        assertThat(preview.detail()).contains("+hello").contains("+world");
    }

    @Test
    @DisplayName("写入预览：覆盖时给出逐行差异")
    void previewsOverwrite() throws IOException {
        Files.writeString(workspace.resolve("a.txt"), "a\nb\nc\n");

        ToolPreview preview = service.previewWrite("a.txt", "a\nB\nc\n", false);

        assertThat(preview.summary()).contains("覆盖文件").contains("a.txt");
        assertThat(preview.detail()).contains(" a").contains("-b").contains("+B").contains(" c");
    }

    @Test
    @DisplayName("写入预览：追加只有新增行")
    void previewsAppend() throws IOException {
        Files.writeString(workspace.resolve("a.txt"), "old\n");

        ToolPreview preview = service.previewWrite("a.txt", "more\n", true);

        assertThat(preview.summary()).contains("追加到文件");
        assertThat(preview.detail()).isEqualTo("+more");
    }

    @Test
    @DisplayName("写入预览：内容过大直接拒绝")
    void previewRejectsOversize() {
        String content = "x".repeat((int) WorkspaceFileService.MAX_WRITE_BYTES + 1);

        assertThatThrownBy(() -> service.previewWrite("big.txt", content, false))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("内容太大");
    }

    @Test
    @DisplayName("删除预览：说明目标与回收目录")
    void previewsDelete() throws IOException {
        Files.writeString(workspace.resolve("a.txt"), "hello");

        ToolPreview preview = service.previewDelete("a.txt");

        assertThat(preview.summary()).contains("删除文件").contains("回收目录");
        assertThat(preview.target()).endsWith("a.txt");
        assertThat(preview.detail()).isNull();
    }

    @Test
    @DisplayName("删除预览：文件不存在时报错")
    void previewDeleteRejectsMissing() {
        assertThatThrownBy(() -> service.previewDelete("missing.txt"))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("不存在");
    }
}
