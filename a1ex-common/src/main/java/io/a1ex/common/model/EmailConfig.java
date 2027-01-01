package io.a1ex.common.model;

public record EmailConfig(
        String id,
        String host,
        int port,
        String username,
        String fromAddress,
        boolean startTls) {
}
