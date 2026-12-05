package io.github.beforeg.a1ex.infra.auth;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.spec.InvalidKeySpecException;
import java.util.Base64;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * 密码哈希：PBKDF2-HMAC-SHA512 + 每账号随机盐，只用 JDK，不引入额外依赖。
 *
 * <p>存储格式：{@code pbkdf2$sha512$210000$saltBase64$hashBase64}。迭代次数写进哈希里，以后调高也能兼容旧密码。
 */
public final class PasswordHasher {

    /** 迭代次数（OWASP 对 PBKDF2-SHA512 的建议值）。 */
    static final int ITERATIONS = 210_000;

    /** 盐与哈希的字节数。 */
    private static final int SALT_BYTES = 16;

    private static final int HASH_BYTES = 32;

    private static final String ALGORITHM = "PBKDF2WithHmacSHA512";

    private static final SecureRandom RANDOM = new SecureRandom();

    private PasswordHasher() {}

    /**
     * 为新密码生成哈希。
     *
     * @param password 明文密码
     * @return 可入库的哈希字符串
     */
    public static String hash(String password) {
        if (password == null || password.isBlank()) {
            throw new IllegalArgumentException("密码不能为空");
        }
        byte[] salt = new byte[SALT_BYTES];
        RANDOM.nextBytes(salt);
        byte[] derived = derive(password, salt, ITERATIONS);
        return "pbkdf2$sha512$"
                + ITERATIONS
                + "$"
                + Base64.getEncoder().encodeToString(salt)
                + "$"
                + Base64.getEncoder().encodeToString(derived);
    }

    /**
     * 校验密码。
     *
     * @param password 明文密码
     * @param stored 数据库里的哈希
     * @return 是否匹配；哈希格式不对返回 {@code false}
     */
    public static boolean matches(String password, String stored) {
        if (password == null || stored == null) {
            return false;
        }
        String[] parts = stored.split("\\$");
        if (parts.length != 5 || !"pbkdf2".equals(parts[0])) {
            return false;
        }
        try {
            int iterations = Integer.parseInt(parts[2]);
            byte[] salt = Base64.getDecoder().decode(parts[3]);
            byte[] expected = Base64.getDecoder().decode(parts[4]);
            byte[] actual = derive(password, salt, iterations);
            return MessageDigest.isEqual(expected, actual);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static byte[] derive(String password, byte[] salt, int iterations) {
        PBEKeySpec spec =
                new PBEKeySpec(password.toCharArray(), salt, iterations, HASH_BYTES * Byte.SIZE);
        try {
            return SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).getEncoded();
        } catch (NoSuchAlgorithmException | InvalidKeySpecException e) {
            throw new IllegalStateException("当前 JDK 不支持 PBKDF2WithHmacSHA512", e);
        } finally {
            spec.clearPassword();
        }
    }
}
