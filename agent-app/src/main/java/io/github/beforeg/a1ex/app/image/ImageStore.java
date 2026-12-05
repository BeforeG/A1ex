package io.github.beforeg.a1ex.app.image;

import io.github.beforeg.a1ex.infra.config.DataDirectory;
import io.github.beforeg.a1ex.infra.image.ImageException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * 聊天图片的落盘与读取。
 *
 * <p>只接受 png/jpeg/webp，最多 4 张、每张解码后不超过 4 MB；文件放在数据目录 {@code files/images/}，
 * 数据库里只存元数据。文件名由服务端生成，避免用户控制路径。
 */
@Service
public class ImageStore {

    /** 一条消息最多几张图。 */
    public static final int MAX_IMAGES = 4;

    /** 单张图片最大字节数。 */
    public static final int MAX_BYTES = 4 * 1024 * 1024;

    private static final Set<String> ALLOWED_TYPES =
            Set.of("image/png", "image/jpeg", "image/webp");

    private final Path directory;

    public ImageStore(DataDirectory dataDirectory) {
        this.directory = dataDirectory.filesDir().resolve("images");
    }

    /**
     * 校验并保存一批图片。
     *
     * @param uploads 上传的图片（MIME + base64）
     * @return 落盘结果
     */
    public List<Stored> saveAll(List<Upload> uploads) {
        if (uploads == null || uploads.isEmpty()) {
            return List.of();
        }
        if (uploads.size() > MAX_IMAGES) {
            throw new IllegalArgumentException("一条消息最多附 " + MAX_IMAGES + " 张图片");
        }
        List<Stored> stored = new ArrayList<>(uploads.size());
        for (Upload upload : uploads) {
            stored.add(save(upload));
        }
        return List.copyOf(stored);
    }

    private Stored save(Upload upload) {
        String mimeType =
                upload.mimeType() == null ? "" : upload.mimeType().toLowerCase(Locale.ROOT);
        if (!ALLOWED_TYPES.contains(mimeType)) {
            throw new IllegalArgumentException("不支持的图片类型：" + upload.mimeType());
        }
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(upload.data());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("图片数据不是合法的 base64");
        }
        if (bytes.length == 0) {
            throw new IllegalArgumentException("图片内容为空");
        }
        if (bytes.length > MAX_BYTES) {
            throw new IllegalArgumentException("单张图片不能超过 4 MB");
        }
        String fileName = UUID.randomUUID() + extensionOf(mimeType);
        try {
            Files.createDirectories(directory);
            Files.write(directory.resolve(fileName), bytes);
        } catch (IOException e) {
            throw new ImageException("保存图片失败：" + e.getMessage(), e);
        }
        return new Stored(fileName, mimeType, bytes.length);
    }

    /** 读出图片字节。 */
    public byte[] read(String fileName) {
        Path file = directory.resolve(fileName).normalize();
        if (!file.startsWith(directory) || !Files.isRegularFile(file)) {
            throw new IllegalArgumentException("图片不存在");
        }
        try {
            return Files.readAllBytes(file);
        } catch (IOException e) {
            throw new ImageException("读取图片失败：" + e.getMessage(), e);
        }
    }

    /** 读出图片的 base64（发给模型用）。 */
    public String readBase64(String fileName) {
        return Base64.getEncoder().encodeToString(read(fileName));
    }

    private static String extensionOf(String mimeType) {
        return switch (mimeType) {
            case "image/png" -> ".png";
            case "image/jpeg" -> ".jpg";
            default -> ".webp";
        };
    }

    /**
     * 客户端传给服务端的一张图片。
     *
     * @param mimeType MIME 类型
     * @param data base64 数据
     */
    public record Upload(String mimeType, String data) {}

    /**
     * 已落盘的一张图片。
     *
     * @param fileName 磁盘文件名
     * @param mimeType MIME 类型
     * @param sizeBytes 字节数
     */
    public record Stored(String fileName, String mimeType, long sizeBytes) {}
}
