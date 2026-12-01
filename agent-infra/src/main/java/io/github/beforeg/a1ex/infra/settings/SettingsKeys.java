package io.github.beforeg.a1ex.infra.settings;

/** 配置项的 key 与默认值。改 key 要同时处理老数据的迁移。 */
public final class SettingsKeys {

    /** 模型接口地址。 */
    public static final String MODEL_BASE_URL = "model.baseUrl";

    /** 模型名。 */
    public static final String MODEL_NAME = "model.name";

    /** 工作区列表（JSON 数组）。 */
    public static final String WORKSPACES = "workspace.list";

    /** 首次启动向导是否已完成。 */
    public static final String WIZARD_COMPLETED = "wizard.completed";

    /** 知识库总开关（回答前是否检索私有知识库）。 */
    public static final String KNOWLEDGE_ENABLED = "knowledge.enabled";

    /** 长期记忆总开关（提取记忆、注入画像）。 */
    public static final String MEMORY_ENABLED = "memory.enabled";

    /** 默认接口地址，见 DeepSeek 文档。 */
    public static final String DEFAULT_BASE_URL = "https://api.deepseek.com";

    /** 默认模型名。 */
    public static final String DEFAULT_MODEL_NAME = "deepseek-flash";

    /** 知识库默认开启：没设置过就当开启。 */
    public static final String DEFAULT_KNOWLEDGE_ENABLED = "true";

    /** 长期记忆默认开启：没设置过就当开启。 */
    public static final String DEFAULT_MEMORY_ENABLED = "true";

    private SettingsKeys() {}
}
