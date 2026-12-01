package io.github.beforeg.a1ex.infra.config;

/** 数据目录的来源，优先级从高到低。 */
public enum DataDirectorySource {

    /** 启动参数 {@code --data-dir}，优先级最高。 */
    COMMAND_LINE("启动参数 --data-dir"),

    /** 配置目录里的 {@code bootstrap.json}。 */
    BOOTSTRAP_FILE("bootstrap.json"),

    /** 都没有配置时用的默认目录 {@code %USERPROFILE%\.a1ex\data}。 */
    DEFAULT("默认位置");

    private final String description;

    DataDirectorySource(String description) {
        this.description = description;
    }

    /** 给人看的来源说明，用于界面和日志。 */
    public String description() {
        return description;
    }
}
