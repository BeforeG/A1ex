package io.a1ex.server;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.a1ex.storage.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "a1ex.rag.embedding=hashed")
@AutoConfigureMockMvc
@DirtiesContext
class ProviderAndWorkspaceApiTest {
    @TempDir static Path root;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired ProviderCredentials credentials;
    @Autowired SqliteDatabase db;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("a1ex.data-dir", () -> root.toString());
    }

    @Test
    void catalogIncludesAllSeedModels() throws Exception {
        mvc.perform(get("/api/v1/providers/models")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].modelId", hasItems("deepseek-chat", "qwen3:8b",
                        "kimi-k2-0905-preview", "gpt-4.1")))
                .andExpect(jsonPath("$.items[0].displayName").isString())
                .andExpect(jsonPath("$.items[?(@.modelId == 'gpt-4o')].supportsVision", contains(true)))
                .andExpect(jsonPath("$.items[0].compactionRatio").value(.72));
        mvc.perform(get("/api/v1/providers")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].id", hasItems("deepseek", "ollama", "kimi", "openai")));
    }

    @Test
    void providerUpdatePreservesOmittedKeyAndMasksSecretsEverywhere() throws Exception {
        var input = json.createObjectNode().put("displayName", "Test").put("providerType", "CUSTOM")
                .put("authMode", "API_KEY").put("defaultModel", "model").put("baseUrl", "https://example.org/v1")
                .put("apiKey", "sk-sensitive1234").put("isDefault", true);
        input.putObject("extraHeaders").put("X-Auth", "header-sensitive4567");
        for (int i = 0; i < 2; i++) {
            mvc.perform(put("/api/v1/providers/custom").contentType(APPLICATION_JSON).content(input.toString()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.isDefault").value(true))
                    .andExpect(jsonPath("$.apiKeyMasked").value("sk-****1234"))
                    .andExpect(jsonPath("$.hasApiKey").value(true)).andExpect(jsonPath("$.apiKey").doesNotExist())
                    .andExpect(content().string(not(containsString("sensitive"))));
            input.remove("apiKey");
            input.remove("extraHeaders");
        }
        mvc.perform(get("/api/v1/providers")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.isDefault == true)].id", contains("custom")))
                .andExpect(content().string(not(containsString("sensitive"))));
        assertThat(credentials.get("custom").headers()).containsEntry("X-Auth", "header-sensitive4567");
        assertThat(credentials.get("custom").apiKey()).isEqualTo("sk-sensitive1234");
        db.checkpoint();
        for (String file : new String[]{"a1ex.db", "vault.enc"}) {
            assertThat(Files.readString(root.resolve(file), StandardCharsets.ISO_8859_1)).doesNotContain("sensitive");
        }
        input.put("apiKey", "");
        mvc.perform(put("/api/v1/providers/custom").contentType(APPLICATION_JSON).content(input.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.hasApiKey").value(false));
    }

    @Test
    void invalidRequestsNeverEchoCredentials() throws Exception {
        for (String body : new String[]{"{", "{\"apiKey\":\"sk-sensitive\"}", "{\"providerType\":\"sensitive\"}"}) {
            mvc.perform(put("/api/v1/providers/custom").contentType(APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                    .andExpect(content().string(not(containsString("sensitive"))));
        }
    }

    @Test
    void workspaceLifecycleDoesNotDeleteFiles(@TempDir Path folder) throws Exception {
        var file = Files.writeString(folder.resolve("keep.txt"), "keep");
        String request = json.writeValueAsString(Map.of("name", "demo", "rootPath", folder.resolve(".").toString()));
        var result = mvc.perform(post("/api/v1/workspaces").contentType(APPLICATION_JSON).content(request))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.rootPath").value(folder.toRealPath().toString()))
                .andExpect(jsonPath("$.approvalPolicy").value("ASK_BEFORE_RUN")).andReturn();
        String id = json.readTree(result.getResponse().getContentAsByteArray()).get("id").asText();
        mvc.perform(post("/api/v1/workspaces").contentType(APPLICATION_JSON).content(request))
                .andExpect(status().isConflict());
        String route = "/api/v1/workspaces/" + id;
        mvc.perform(put(route).contentType(APPLICATION_JSON).content("{\"approvalPolicy\":\"DENY\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.approvalPolicy").value("DENY"));
        mvc.perform(get("/api/v1/workspaces")).andExpect(jsonPath("$.items[0].id").value(id));
        mvc.perform(delete(route)).andExpect(status().isNoContent());
        mvc.perform(delete(route)).andExpect(status().isNotFound());
        assertThat(file).hasContent("keep");
    }

    @Test
    void registrationCannotRedirectAnExistingApprovalPolicy(@TempDir Path folder) throws Exception {
        var original = Files.createDirectory(folder.resolve("original"));
        var other = Files.createDirectory(folder.resolve("other"));
        String body = json.writeValueAsString(Map.of("name", "original", "rootPath", original.toString(),
                "approvalPolicy", "AUTO_APPROVE_WORKSPACE"));
        var response = mvc.perform(post("/api/v1/workspaces").contentType(APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse();
        String route = "/api/v1/workspaces/" + json.readTree(response.getContentAsByteArray()).get("id").asText();
        var redirect = json.writeValueAsString(Map.of("rootPath", other.toString()));
        mvc.perform(put(route).contentType(APPLICATION_JSON).content(redirect)).andExpect(status().isBadRequest());
        if (folder.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            Files.delete(original);
            Files.createSymbolicLink(original, other);
            mvc.perform(put(route).contentType(APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
            mvc.perform(post("/api/v1/workspaces").contentType(APPLICATION_JSON).content(body))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(delete(route)).andExpect(status().isNoContent());
        assertThat(other).isDirectory();
    }

    @Test
    void rejectsFilesAndMissingDirectories() throws Exception {
        for (var path : new Path[]{root.resolve("missing"), root.resolve("a1ex.db")}) {
            var body = json.writeValueAsString(Map.of("name", "demo", "rootPath", path.toString()));
            mvc.perform(post("/api/v1/workspaces").contentType(APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.details").isMap());
        }
    }
}
