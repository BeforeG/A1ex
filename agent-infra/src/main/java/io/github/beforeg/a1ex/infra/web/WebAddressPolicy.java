package io.github.beforeg.a1ex.infra.web;

import java.net.URI;

/**
 * 网页地址的访问策略。
 *
 * <p>抽成接口是为了让抓取逻辑可以单独测试：真实策略只放行公网地址，测试里可以让本机服务器通过。
 */
public interface WebAddressPolicy {

    /**
     * 校验地址，允许访问时返回原地址（方便链式调用）。
     *
     * @throws io.github.beforeg.a1ex.core.tool.ToolException 协议不支持、解析不到、本机或内网地址
     */
    URI check(URI uri);
}
