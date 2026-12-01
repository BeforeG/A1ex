package io.github.beforeg.a1ex.core.model;

/**
 * 模型能力标记。界面按这些标记决定功能是否可用（例如没有图片能力的模型禁用粘贴图片）。
 *
 * @param tools 是否支持工具调用
 * @param images 是否支持图片输入
 * @param thinking 是否返回思考内容
 * @param contextWindowTokens 上下文窗口（token），用于上下文预算
 */
public record ModelCapabilities(
        boolean tools, boolean images, boolean thinking, int contextWindowTokens) {}
