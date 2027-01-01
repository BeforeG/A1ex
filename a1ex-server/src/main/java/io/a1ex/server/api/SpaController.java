package io.a1ex.server.api;

import org.springframework.core.io.ClassPathResource;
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

    @GetMapping(value = {"/", "/chat", "/briefings", "/workspace", "/memory", "/rag", "/life", "/settings"})
    public ResponseEntity<String> index() throws IOException {
        var resource = new ClassPathResource("static/index.html");
        if (!resource.exists()) {
            return ResponseEntity.ok()
                    .contentType(MediaType.TEXT_HTML)
                    .body("<!doctype html><html><body><h2>A1ex Backend Running</h2><p>Frontend not bundled. Run <code>npm run build</code> in <code>web/</code> or start Vite dev server.</p></body></html>");
        }
        String html = new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("text/html;charset=UTF-8"))
                .body(html);
    }
}
