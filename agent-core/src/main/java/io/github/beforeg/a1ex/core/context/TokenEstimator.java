package io.github.beforeg.a1ex.core.context;

/**
 * 粗略估算 token 数。
 *
 * <p>不引入分词器：中文按「一个字约一个 token」，其余字符按「4 个字符约一个 token」。用在上下文预算上足够，宁可估多 不可估少，所以结果再乘 1.1 的系数。
 */
public final class TokenEstimator {

    private static final double SAFETY_FACTOR = 1.1;

    private TokenEstimator() {}

    /** 估算一段文字的 token 数。 */
    public static int estimate(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        int cjk = 0;
        int other = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (isCjk(c)) {
                cjk++;
            } else {
                other++;
            }
        }
        double tokens = cjk + other / 4.0;
        return (int) Math.ceil(tokens * SAFETY_FACTOR);
    }

    private static boolean isCjk(char c) {
        return (c >= 0x4E00 && c <= 0x9FFF)
                || (c >= 0x3400 && c <= 0x4DBF)
                || (c >= 0xF900 && c <= 0xFAFF)
                || (c >= 0x3000 && c <= 0x303F);
    }
}
