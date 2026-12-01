package io.github.beforeg.a1ex.infra.tool;

import io.github.beforeg.a1ex.core.tool.ToolException;
import java.util.Map;

/** 工具参数的读取与校验：模型给的参数都在一个 Map 里，这里统一做类型转换和可读报错。 */
public final class ToolArguments {

    private ToolArguments() {}

    /** 必填字符串参数。 */
    public static String requireString(Map<String, Object> arguments, String name) {
        Object value = arguments.get(name);
        if (value == null) {
            throw new ToolException("缺少参数：" + name);
        }
        String text = String.valueOf(value).trim();
        if (text.isEmpty()) {
            throw new ToolException("参数不能为空：" + name);
        }
        return text;
    }

    /** 选填字符串参数，没给时返回 {@code fallback}。 */
    public static String optionalString(
            Map<String, Object> arguments, String name, String fallback) {
        Object value = arguments.get(name);
        if (value == null) {
            return fallback;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? fallback : text;
    }

    /** 选填布尔参数。模型可能给 true/false，也可能给 "true" 字符串。 */
    public static boolean optionalBoolean(
            Map<String, Object> arguments, String name, boolean fallback) {
        Object value = arguments.get(name);
        if (value == null) {
            return fallback;
        }
        if (value instanceof Boolean bool) {
            return bool;
        }
        return Boolean.parseBoolean(String.valueOf(value).trim());
    }

    /** 选填的原文内容：不做 trim，保留前导与结尾空白（写文件时空白也算内容）。 */
    public static String optionalText(Map<String, Object> arguments, String name) {
        Object value = arguments.get(name);
        return value == null ? "" : String.valueOf(value);
    }
}
