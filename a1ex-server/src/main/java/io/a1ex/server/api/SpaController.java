package io.a1ex.server.api;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Serves the bundled React SPA entry point for client-side routes without shadowing /api/** or static assets.
 */
@Controller
public class SpaController {
    private final Resource resource;

    public SpaController(@Value("classpath:static/index.html") Resource resource) {
        this.resource = resource;
    }

    @GetMapping(value = {"/", "/chat", "/briefings", "/workspace", "/memory", "/rag", "/life", "/settings"})
    public ResponseEntity<String> index() throws IOException {
        if (!resource.exists()) return ResponseEntity.notFound().build();
        try (var in = resource.getInputStream()) {
            return ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType("text/html;charset=UTF-8"))
                    .body(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }
}
