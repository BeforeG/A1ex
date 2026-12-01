package io.github.beforeg.a1ex.app.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.beforeg.a1ex.app.A1exApplication;
import io.github.beforeg.a1ex.core.tool.A1exTool;
import io.github.beforeg.a1ex.core.tool.ToolRegistry;
import io.github.beforeg.a1ex.infra.workspace.WorkspaceFileService;
import java.nio.file.Path;
import java.util.function.Consumer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;

/** 真实上下文里文件工具已经注册；没配置工作区时工具给出可读提示。 */
@DisplayName("文件工具装配")
class FileToolWiringTest {

    private static void withContext(
            Path configDir, Path dataDir, Consumer<ConfigurableApplicationContext> body) {
        SpringApplication application = new SpringApplication(A1exApplication.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        try (ConfigurableApplicationContext context =
                application.run(
                        "--server.port=0",
                        "--a1ex.config-dir=" + configDir,
                        "--data-dir=" + dataDir)) {
            body.accept(context);
        }
    }

    @Test
    @DisplayName("注册表里有五个文件工具，没有工作区时给出提示")
    void registersFileTools(@TempDir Path tempDir) {
        withContext(
                tempDir.resolve(".a1ex"),
                tempDir.resolve("data"),
                context -> {
                    ToolRegistry registry = context.getBean(ToolRegistry.class);
                    assertThat(registry.all())
                            .extracting(A1exTool::name)
                            .containsExactlyInAnyOrder(
                                    "current_time",
                                    "list_files",
                                    "read_file",
                                    "search_files",
                                    "write_file",
                                    "delete_file",
                                    "fetch_web_page");

                    WorkspaceFileService files = context.getBean(WorkspaceFileService.class);
                    assertThatThrownBy(() -> files.list(null)).hasMessageContaining("还没有设置工作区");
                });
    }
}
