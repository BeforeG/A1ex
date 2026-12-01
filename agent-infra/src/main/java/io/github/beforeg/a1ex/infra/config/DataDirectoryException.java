package io.github.beforeg.a1ex.infra.config;

/** 数据目录或配置文件不可用时的异常，消息要能直接展示给用户。 */
public class DataDirectoryException extends RuntimeException {

    public DataDirectoryException(String message) {
        super(message);
    }

    public DataDirectoryException(String message, Throwable cause) {
        super(message, cause);
    }
}
