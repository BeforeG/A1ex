package io.github.beforeg.a1ex.infra.image;

/** 图片读写失败时抛出。 */
public class ImageException extends RuntimeException {

    public ImageException(String message, Throwable cause) {
        super(message, cause);
    }

    public ImageException(String message) {
        super(message);
    }
}
