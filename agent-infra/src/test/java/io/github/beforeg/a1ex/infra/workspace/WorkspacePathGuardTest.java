package io.github.beforeg.a1ex.infra.workspace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.beforeg.a1ex.core.tool.ToolException;
import io.github.beforeg.a1ex.infra.config.DataDirectory;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 路径防护：越界、符号链接、Windows 特殊路径都必须被拒绝。 */
@DisplayName("工作区路径防护")
class WorkspacePathGuardTest {

    private static final boolean WINDOWS = File.separatorChar == '\\';

    @TempDir Path tempDir;

    private Path workspace;
    private Path outside;
    private List<Path> workspaces;
    private WorkspacePathGuard guard;

    @BeforeEach
    void setUp() throws IOException {
        workspace = Files.createDirectories(tempDir.resolve("workspace"));
        outside = Files.createDirectories(tempDir.resolve("outside"));
        workspaces = new ArrayList<>(List.of(workspace));
        guard =
                new WorkspacePathGuard(
                        () -> workspaces,
                        tempDir.resolve("config"),
                        DataDirectory.of(tempDir.resolve("data")));
    }

    @Test
    @DisplayName("工作区里的相对路径可以解析成真实绝对路径")
    void resolvesRelativePathInsideWorkspace() throws IOException {
        Files.writeString(workspace.resolve("a.txt"), "hello");

        Path resolved = guard.resolve("a.txt");

        assertThat(resolved).isEqualTo(workspace.toRealPath().resolve("a.txt"));
        assertThat(guard.resolve("a.txt")).isEqualTo(resolved);
    }

    @Test
    @DisplayName("工作区里的绝对路径可以解析")
    void resolvesAbsolutePathInsideWorkspace() throws IOException {
        Files.writeString(workspace.resolve("a.txt"), "hello");

        assertThat(guard.resolve(workspace.resolve("a.txt").toString()))
                .isEqualTo(workspace.toRealPath().resolve("a.txt"));
    }

    @Test
    @DisplayName("Windows 路径大小写不同也能解析")
    void resolvesAbsolutePathIgnoringCase() throws IOException {
        Assumptions.assumeTrue(WINDOWS);
        Files.writeString(workspace.resolve("a.txt"), "hello");

        String upper = workspace.toRealPath().toString().toUpperCase();
        assertThat(guard.resolve(upper + "\\A.TXT"))
                .isEqualTo(workspace.toRealPath().resolve("a.txt"));
    }

    @Test
    @DisplayName("../ 越界被拒绝")
    void rejectsParentTraversal() throws IOException {
        Files.writeString(outside.resolve("secret.txt"), "secret");

        assertThatThrownBy(() -> guard.resolve("../outside/secret.txt"))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("越界");
    }

    @Test
    @DisplayName("绝对路径在工区外被拒绝")
    void rejectsAbsoluteOutside() throws IOException {
        Files.writeString(outside.resolve("secret.txt"), "secret");

        assertThatThrownBy(() -> guard.resolve(outside.resolve("secret.txt").toString()))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("越界");
    }

    @Test
    @DisplayName("没有工作区时拒绝一切路径")
    void rejectsWhenNoWorkspace() {
        workspaces.clear();

        assertThatThrownBy(() -> guard.resolve("a.txt"))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("还没有设置工作区");
        assertThat(guard.roots()).isEmpty();
    }

    @Test
    @DisplayName("工作区被删掉后自动跳过")
    void skipsDeletedWorkspace() throws IOException {
        Path deleted = tempDir.resolve("gone");
        workspaces.add(deleted);

        assertThat(guard.roots()).containsExactly(workspace.toRealPath());
    }

    @Test
    @DisplayName("空路径被拒绝")
    void rejectsBlankPath() {
        assertThatThrownBy(() -> guard.resolve("  "))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("不能为空");
    }

    @Test
    @DisplayName("控制字符被拒绝")
    void rejectsControlCharacters() {
        assertThatThrownBy(() -> guard.resolve("a\u0000b"))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("控制字符");
    }

    @Test
    @DisplayName("Windows 保留设备名被拒绝")
    void rejectsReservedDeviceNames() {
        Assumptions.assumeTrue(WINDOWS);

        for (String name : List.of("CON", "nul", "aux.txt", "sub/COM1", "LPT9")) {
            assertThatThrownBy(() -> guard.resolve(name))
                    .as("保留名 %s", name)
                    .isInstanceOf(ToolException.class)
                    .hasMessageContaining("保留设备名");
        }
    }

    @Test
    @DisplayName("备用数据流（冒号）被拒绝")
    void rejectsAlternateDataStream() {
        Assumptions.assumeTrue(WINDOWS);

        assertThatThrownBy(() -> guard.resolve("a.txt:evil"))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("冒号");
    }

    @Test
    @DisplayName("网络共享（UNC）路径被拒绝")
    void rejectsUncPath() {
        Assumptions.assumeTrue(WINDOWS);

        assertThatThrownBy(() -> guard.resolve("\\\\server\\share\\a.txt"))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("网络共享");
    }

    @Test
    @DisplayName("根相对路径被拒绝")
    void rejectsRootRelativePath() {
        Assumptions.assumeTrue(WINDOWS);

        assertThatThrownBy(() -> guard.resolve("\\a.txt"))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("带盘符");
    }

    @Test
    @DisplayName("以点或空格结尾的名字被拒绝")
    void rejectsTrailingDotName() {
        Assumptions.assumeTrue(WINDOWS);

        assertThatThrownBy(() -> guard.resolve("a."))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("点或空格结尾");
    }

    @Test
    @DisplayName("符号链接指向工区外时被拒绝")
    void rejectsSymlinkEscape() throws IOException {
        Files.writeString(outside.resolve("secret.txt"), "secret");
        Assumptions.assumeTrue(
                createDirectoryLink(outside, workspace.resolve("link")), "本机不能创建目录链接");

        assertThatThrownBy(() -> guard.resolve("link/secret.txt"))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("越界");
    }

    @Test
    @DisplayName("符号链接外面新建文件也被拒绝")
    void rejectsWriteThroughSymlinkEscape() throws IOException {
        Assumptions.assumeTrue(
                createDirectoryLink(outside, workspace.resolve("link")), "本机不能创建目录链接");

        assertThatThrownBy(() -> guard.resolveForWrite("link/new.txt"))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("越界");
    }

    @Test
    @DisplayName("符号链接指向工区内时允许访问")
    void allowsSymlinkInsideWorkspace() throws IOException {
        Path real = Files.createDirectories(workspace.resolve("real"));
        Files.writeString(real.resolve("a.txt"), "hello");
        Assumptions.assumeTrue(createDirectoryLink(real, workspace.resolve("alias")), "本机不能创建目录链接");

        assertThat(guard.resolve("alias/a.txt")).isEqualTo(real.toRealPath().resolve("a.txt"));
    }

    @Test
    @DisplayName("配置目录与数据目录不能被访问（第二道防线）")
    void rejectsPrivateDirectoriesInsideWorkspace() throws IOException {
        Path config = Files.createDirectories(tempDir.resolve("config"));
        Path data = Files.createDirectories(tempDir.resolve("data"));
        Files.writeString(config.resolve("secrets.json"), "{}");
        Files.writeString(data.resolve("agent.db"), "");
        WorkspacePathGuard broad =
                new WorkspacePathGuard(() -> List.of(tempDir), config, DataDirectory.of(data));

        assertThatThrownBy(() -> broad.resolve("config/secrets.json"))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("配置目录");
        assertThatThrownBy(() -> broad.resolve("data/agent.db"))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("数据目录");
    }

    @Test
    @DisplayName("写入目标可以还不存在，但父目录必须存在")
    void resolvesWriteTarget() throws IOException {
        Path target = guard.resolveForWrite("new.txt");
        assertThat(target).isEqualTo(workspace.toRealPath().resolve("new.txt"));

        assertThatThrownBy(() -> guard.resolveForWrite("missing/new.txt"))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("父目录不存在");
    }

    @Test
    @DisplayName("写入目标是目录时拒绝")
    void rejectsWritingToDirectory() throws IOException {
        Files.createDirectories(workspace.resolve("sub"));

        assertThatThrownBy(() -> guard.resolveForWrite("sub"))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("目标是目录");
    }

    @Test
    @DisplayName("不存在的文件与不是目录的路径")
    void rejectsMissingFileAndNonDirectory() throws IOException {
        Files.writeString(workspace.resolve("a.txt"), "hello");

        assertThatThrownBy(() -> guard.resolveExisting("missing.txt"))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("不存在");
        assertThatThrownBy(() -> guard.resolveDirectory("a.txt"))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("不是目录");
    }

    /** 先试符号链接，失败再试目录联接（Windows 上目录联接不需要管理员权限）。 */
    static boolean createDirectoryLink(Path target, Path link) {
        try {
            Files.createSymbolicLink(link, target.toRealPath());
            return true;
        } catch (IOException | UnsupportedOperationException e) {
            // 继续试目录联接
        }
        try {
            Process process =
                    new ProcessBuilder(
                                    "cmd", "/c", "mklink", "/J", link.toString(), target.toString())
                            .redirectErrorStream(true)
                            .start();
            boolean finished = process.waitFor(10, TimeUnit.SECONDS);
            return finished && process.exitValue() == 0 && Files.isDirectory(link);
        } catch (IOException | InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
