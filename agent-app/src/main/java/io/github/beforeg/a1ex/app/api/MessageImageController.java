package io.github.beforeg.a1ex.app.api;

import io.github.beforeg.a1ex.app.image.ImageStore;
import io.github.beforeg.a1ex.infra.image.MessageImage;
import io.github.beforeg.a1ex.infra.image.MessageImageRepository;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** 聊天图片：按会话列出元数据、按 id 取图片字节。 */
@RestController
public class MessageImageController {

    private final MessageImageRepository images;
    private final ImageStore store;

    public MessageImageController(MessageImageRepository images, ImageStore store) {
        this.images = images;
        this.store = store;
    }

    /** 某个会话里每条消息附带的图片（key 是 messageId），历史消息渲染用。 */
    @GetMapping("/api/conversations/{id}/images")
    public Map<String, List<ImageView>> list(@PathVariable String id) {
        Map<String, List<ImageView>> result = new LinkedHashMap<>();
        images.listByConversation(id)
                .forEach((messageId, messageImages) ->
                        result.put(
                                messageId,
                                messageImages.stream().map(MessageImageController::view).toList()));
        return result;
    }

    /** 取图片字节；需要会话 Cookie（浏览器 img 同源请求会自动带上）。 */
    @GetMapping("/api/message-images/{id}")
    public ResponseEntity<byte[]> bytes(@PathVariable String id) {
        MessageImage image =
                images.find(id).orElseThrow(() -> new IllegalArgumentException("图片不存在：" + id));
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(image.mimeType()))
                .body(store.read(image.fileName()));
    }

    private static ImageView view(MessageImage image) {
        return new ImageView(image.id(), image.ordinal(), image.mimeType(), image.sizeBytes());
    }

    /**
     * 图片元数据。
     *
     * @param id 图片 id
     * @param ordinal 序号
     * @param mimeType MIME 类型
     * @param sizeBytes 字节数
     */
    public record ImageView(String id, int ordinal, String mimeType, long sizeBytes) {}
}
