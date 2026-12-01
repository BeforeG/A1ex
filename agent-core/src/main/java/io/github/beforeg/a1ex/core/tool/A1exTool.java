package io.github.beforeg.a1ex.core.tool;

import dev.langchain4j.agent.tool.ToolSpecification;
import java.util.Map;

/** 一个可以被模型调用的工具。实现要自己保证参数校验与错误信息可读。 */
public interface A1exTool {

    /** 工具名，模型用它来发起调用。 */
    String name();

    /** 给模型看的说明。 */
    String description();

    /** 风险等级，决定要不要用户确认。 */
    ToolRisk risk();

    /** 参数的 JSON Schema，交给模型理解怎么调用。 */
    ToolSpecification specification();

    /**
     * 执行工具。
     *
     * @param arguments 已经解析好的参数
     * @return 返回给模型的文本结果
     * @throws ToolException 可预期的失败（文件不存在、越界访问等），结果会作为错误回给模型
     */
    String execute(Map<String, Object> arguments);
}
