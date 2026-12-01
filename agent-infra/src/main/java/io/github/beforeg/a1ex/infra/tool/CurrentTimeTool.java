package io.github.beforeg.a1ex.infra.tool;

import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.model.chat.request.json.JsonObjectSchema;
import io.github.beforeg.a1ex.core.tool.A1exTool;
import io.github.beforeg.a1ex.core.tool.ToolRisk;
import java.time.Clock;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;

/** 当前时间工具：只读，不需要确认。 */
public final class CurrentTimeTool implements A1exTool {

    /** 工具名。 */
    public static final String NAME = "current_time";

    private final Clock clock;

    public CurrentTimeTool() {
        this(Clock.systemDefaultZone());
    }

    public CurrentTimeTool(Clock clock) {
        this.clock = clock;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String description() {
        return "返回本机当前的日期、时间与时区，可以用来看「今天几号」。";
    }

    @Override
    public ToolRisk risk() {
        return ToolRisk.READ;
    }

    @Override
    public ToolSpecification specification() {
        return ToolSpecification.builder()
                .name(NAME)
                .description(description())
                .parameters(JsonObjectSchema.builder().build())
                .build();
    }

    @Override
    public String execute(Map<String, Object> arguments) {
        ZonedDateTime now = ZonedDateTime.now(clock.withZone(ZoneId.systemDefault()));
        return now.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss EEEE"))
                + "（时区 "
                + now.getZone()
                + "）";
    }
}
