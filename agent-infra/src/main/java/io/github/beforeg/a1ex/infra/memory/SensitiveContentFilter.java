package io.github.beforeg.a1ex.infra.memory;

import java.util.regex.Pattern;

/**
 * 记忆内容的敏感信息过滤。
 *
 * <p>模型可能把用户贴过的 API Key、密码、身份证号之类提炼成「事实」，这些一旦存进记忆就会被注入后续每一次对话。
 * 所以入库前先过一遍：命中任何一条规则就整条丢弃（不做脱敏改写，避免残留半截秘密）。
 *
 * <p>规则按「能认出来就别漏」设计，宁可多拦一点：记忆不是必须的，漏掉一条影响很小，误存一条密钥影响很大。
 */
public final class SensitiveContentFilter {

    /** 常见密钥前缀或形态。 */
    private static final Pattern[] SECRET_PATTERNS = {
        // OpenAI / DeepSeek 一类：sk- 开头的长串
        Pattern.compile("(?i)\\bsk-[a-z0-9_-]{16,}"),
        // GitHub token
        Pattern.compile("(?i)\\bgh[pousr]_[a-z0-9]{20,}"),
        // Google API Key
        Pattern.compile("\\bAIza[0-9A-Za-z_-]{30,}"),
        // Slack token
        Pattern.compile("(?i)\\bxox[baprs]-[a-z0-9-]{10,}"),
        // AWS Access Key
        Pattern.compile("\\b(AKIA|ASIA)[0-9A-Z]{16}\\b"),
        // Bearer 后面的令牌
        Pattern.compile("(?i)bearer\\s+[a-z0-9._-]{16,}"),
        // 明文的密码 / 令牌字段
        Pattern.compile("(?i)(password|passwd|pwd|secret|token|api[_-]?key)\\s*[:=：]\\s*\\S{6,}"),
        Pattern.compile("密码\\s*(是|为|[:：])\\s*\\S{4,}"),
    };

    /** 中国身份证号（18 位，最后一位可能是 X）。 */
    private static final Pattern ID_CARD = Pattern.compile("\\b\\d{17}[\\dXx]\\b");

    /** 银行卡号：16~19 位连续数字。 */
    private static final Pattern BANK_CARD = Pattern.compile("\\b\\d{16,19}\\b");

    /** 手机号。 */
    private static final Pattern PHONE = Pattern.compile("(?<!\\d)1[3-9]\\d{9}(?!\\d)");

    private SensitiveContentFilter() {}

    /**
     * 判断一段文本是否包含敏感信息。
     *
     * @param text 待检查文本；{@code null} 视为不含敏感信息
     * @return 命中任一规则返回 {@code true}
     */
    public static boolean isSensitive(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        for (Pattern pattern : SECRET_PATTERNS) {
            if (pattern.matcher(text).find()) {
                return true;
            }
        }
        return ID_CARD.matcher(text).find()
                || BANK_CARD.matcher(text).find()
                || PHONE.matcher(text).find();
    }
}
