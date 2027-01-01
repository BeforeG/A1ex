package io.a1ex.tools;

import io.a1ex.common.model.ToolRiskLevel;
import java.util.Map;

public interface A1exTool {
    String name();
    String description();
    ToolRiskLevel riskLevel();
    String category();
    Map<String, Object> parametersSchema();
    String execute(ToolContext context, Map<String, Object> arguments) throws Exception;
}
