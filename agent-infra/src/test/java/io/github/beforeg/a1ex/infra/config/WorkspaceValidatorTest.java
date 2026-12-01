package io.github.beforeg.a1ex.infra.config;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@DisplayName("工作区校验")
class WorkspaceValidatorTest {

    private static WorkspaceValidator validator(Path tempDir) {
        Path configDir = tempDir.resolve(".a1ex");
        return new WorkspaceValidator(configDir, DataDirectory.of(configDir.resolve("data")));
    }

    @Test
    @DisplayName("普通目录可以当工作区")
    void acceptsPlainDirectory(@TempDir Path tempDir) throws Exception {
        Path workspace = Files.createDirectories(tempDir.resolve("项目 目录"));

        assertThatCode(() -> validator(tempDir).validate(workspace)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("不存在的目录直接拒绝")
    void rejectsMissingDirectory(@TempDir Path tempDir) {
        assertThatThrownBy(() -> validator(tempDir).validate(tempDir.resolve("不存在")))
                .isInstanceOf(DataDirectoryException.class)
                .hasMessageContaining("已经存在的目录");
    }

    @Test
    @DisplayName("配置目录与数据目录本身、以及它们的子目录都拒绝")
    void rejectsAppDirectories(@TempDir Path tempDir) throws Exception {
        WorkspaceValidator validator = validator(tempDir);
        Path configDir = Files.createDirectories(tempDir.resolve(".a1ex"));
        Path dataDir = Files.createDirectories(configDir.resolve("data"));
        Path dataSubDir = Files.createDirectories(dataDir.resolve("files"));

        assertThatThrownBy(() -> validator.validate(configDir)).hasMessageContaining("配置目录");
        assertThatThrownBy(() -> validator.validate(dataDir)).hasMessageContaining("数据目录");
        assertThatThrownBy(() -> validator.validate(dataSubDir)).hasMessageContaining("数据目录");
    }

    @Test
    @DisplayName("工作区不能包含配置目录或数据目录")
    void rejectsParentOfAppDirectories(@TempDir Path tempDir) {
        assertThatThrownBy(() -> validator(tempDir).validate(tempDir))
                .isInstanceOf(DataDirectoryException.class)
                .hasMessageContaining("不能位于工作区内");
    }

    @Test
    @DisplayName("大小写不同的同一路径也要拦住")
    void respectsWindowsCaseInsensitivity(@TempDir Path tempDir) throws Exception {
        Path workspace = Files.createDirectories(tempDir.resolve("Projects"));
        WorkspaceValidator validator =
                new WorkspaceValidator(
                        tempDir.resolve("projects"), DataDirectory.of(tempDir.resolve("data")));

        assertThatThrownBy(() -> validator.validate(workspace))
                .isInstanceOf(DataDirectoryException.class)
                .hasMessageContaining("配置目录");
    }
}
