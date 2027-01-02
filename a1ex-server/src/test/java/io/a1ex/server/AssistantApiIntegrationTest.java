package io.a1ex.server;

import com.fasterxml.jackson.databind.*;
import dev.langchain4j.data.message.AiMessage;
import io.a1ex.agent.NotificationBus;
import io.a1ex.llm.LlmClient;
import io.a1ex.tools.MailTransport;
import io.a1ex.tools.PriceExtractor;
import io.a1ex.tools.WebFetch;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.*;
import org.springframework.context.annotation.*;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.http.MediaType.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"a1ex.scheduler.interval=0s", "a1ex.rag.embedding=hashed"})
@AutoConfigureMockMvc
@DirtiesContext
class AssistantApiIntegrationTest {
    static final String API = "/api/v1/";
    static final AtomicReference<String> prompt = new AtomicReference<>();
    @TempDir static Path root;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired NotificationBus bus;

    @TestConfiguration
    static class Offline {
        @Bean @Primary LlmClient stubModel() {
            return (request, token, thought) -> {
                prompt.set(request.messages().getFirst().toString());
                token.accept("answer");
                return new LlmClient.Result(AiMessage.from("answer"), 5, 2);
            };
        }

        @Bean @Primary PriceExtractor offlinePrices() {
            return new PriceExtractor(url -> switch (url) {
                case "https://shop.example/item" -> Jsoup.parse("<meta property='og:price:amount' content='19.99'>");
                case "https://shop.example/login" -> Jsoup.parse("<title>请登录</title>¥8");
                default -> WebFetch.document(url);
            });
        }

        @Bean @Primary MailTransport stubTransport() {
            return (config, password, draft) -> assertThat(password).isEqualTo("private-secret");
        }
    }

    @DynamicPropertySource
    static void paths(DynamicPropertyRegistry registry) {
        registry.add("a1ex.data-dir", () -> root.toString());
    }

    JsonNode call(MockHttpServletRequestBuilder request, Object body, int status) throws Exception {
        if (body != null) request.contentType(APPLICATION_JSON).content(json.writeValueAsBytes(body));
        var res = mvc.perform(request).andExpect(status().is(status)).andReturn().getResponse();
        return json.readTree(res.getContentAsByteArray());
    }

    JsonNode read(String route) throws Exception { return call(get(API + route), null, 200); }
    JsonNode create(String route, Object body) throws Exception { return call(post(API + route), body, 201); }
    void remove(String route) throws Exception { mvc.perform(delete(API + route)).andExpect(status().isNoContent()); }

    @Test void identityFilesPersonasAndWorkspaceOverride(@TempDir Path workspace) throws Exception {
        var id = create("workspaces", Map.of("name", "space", "rootPath", workspace.toString())).get("id").asText();
        assertThat(read("identity/files").get("soulMarkdown").asText()).isNotBlank();
        var local = call(put(API + "identity/files/agent").param("workspaceId", id), Map.of("content", "local"), 200);
        assertThat(local.get("workspaceAgentMarkdown").asText()).isEqualTo("local");
        assertThat(workspace.resolve("AGENT.md")).hasContent("local");
        var persona = create("personas", Map.of("name", "teacher"));
        var route = "personas/" + persona.get("id").asText();
        call(put(API + route), Map.of("isDefault", true), 200);
        assertThat(read("personas").get("total").asInt()).isEqualTo(5);
        remove(route);
        mvc.perform(delete(API + "personas/a1ex-warm")).andExpect(status().isForbidden());
    }

    @Test void memoryAndProfileCrudAndMarkdownSync() throws Exception {
        var memory = create("memories", Map.of("layer", "PROCEDURAL", "content", "格式要求", "importance", 4));
        assertThat(memory.has("embedding")).isFalse();
        assertThat(memory.get("lastAccessedAt").isTextual()).isTrue();
        String route = "memories/" + memory.get("id").asText();
        call(put(API + route), Map.of("pinned", true), 200);
        assertThat(read("memories?layer=PROCEDURAL&q=格式").at("/items/0/pinned").asBoolean()).isTrue();
        var trait = create("profile/traits", Map.of("category", "WORK_STYLE", "traitKey", "格式", "traitValue", "短段落"));
        String key = "profile/traits/" + trait.get("id").asText();
        call(put(API + key), Map.of("userVerified", true), 200);
        assertThat(read("profile").at("/grouped/WORK_STYLE/0/traitValue").asText()).isEqualTo("短段落");
        var profile = call(post(API + "profile/refresh"), null, 200);
        assertThat(profile.get("summaryMarkdown").asText()).contains("格式要求", "短段落");
        assertThat(root.resolve("identity/USER.md")).hasContent(profile.get("summaryMarkdown").asText());
        remove(key);
        remove(route);
    }

    @Test void ragAndPostTurnMemoryFlowThroughSse(@TempDir Path folder) throws Exception {
        var collection = create("rag/collections", Map.of("name", "诗选")).get("id").asText();
        String base = "rag/collections/" + collection;
        var upload = new MockMultipartFile("file", "book.md", "text/markdown",
                "# 阅读入门\n学习唐诗可以从杜甫开始。".getBytes(StandardCharsets.UTF_8));
        var file = call(multipart(API + base + "/documents/upload").file(upload), null, 201);
        assertThat(file.get("fileName").asText()).isEqualTo("book.md");
        Files.writeString(folder.resolve("second.txt"), "生活与旅行");
        call(post(API + base + "/documents/import-path"), Map.of("path", folder.toString(), "recursive", true), 200);
        assertThat(read(base + "/documents").get("total").asInt()).isEqualTo(2);
        assertThat(read("rag/collections").at("/items/0/chunkCount").asInt()).isEqualTo(2);
        var ids = List.of(collection);
        var hits = call(post(API + "rag/search"), Map.of("query", "唐诗", "collectionIds", ids), 200);
        assertThat(hits.at("/items/0/lexicalScore").asDouble()).isPositive();
        assertThat(hits.at("/items/0/page").asInt()).isOne();
        assertThat(hits.at("/items/0/section").asText()).isEqualTo("阅读入门");
        var chat = create("conversations", Map.of("ragCollectionIds", ids));
        String route = "conversations/" + chat.get("id").asText();
        var stream = mvc.perform(post(API + route + "/messages/stream").accept(TEXT_EVENT_STREAM).contentType(APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("content", "我喜欢学习唐诗", "enableRag", true, "enableTools", false))))
                .andExpect(request().asyncStarted()).andReturn();
        stream.getAsyncResult(5000);
        var response = mvc.perform(asyncDispatch(stream)).andExpect(status().isOk()).andReturn().getResponse();
        assertThat(response.getContentAsString(StandardCharsets.UTF_8)).contains("event:rag_citations",
                "\"page\":1", "\"section\":\"阅读入门\"", "event:memory_extracted", "event:done");
        assertThat(prompt.get()).contains("杜甫", "协作习惯");
        var citation = read(route).at("/messages/1/citations/0");
        assertThat(citation.get("docName").asText()).isEqualTo("book.md");
        assertThat(citation.get("page").asInt()).isOne();
        assertThat(citation.get("section").asText()).isEqualTo("阅读入门");
        assertThat(read("memories?q=唐诗").get("total").asInt()).isOne();
        remove("rag/documents/" + file.get("id").asText());
        remove(base);
    }

    @Test void schedulesBriefingInboxAndNotifications() throws Exception {
        var res = mvc.perform(get(API + "events/notifications").accept(TEXT_EVENT_STREAM))
                .andExpect(request().asyncStarted()).andReturn();
        var task = create("schedules", Map.of("name", "Morning", "scheduleType", "CRON",
                "cronExpression", "0 8 * * *", "prompt", "Today"));
        assertThat(task.get("cronExpression").asText()).isEqualTo("0 0 8 * * *");
        String route = "schedules/" + task.get("id").asText();
        assertThat(read("schedules").get("total").asInt()).isOne();
        call(put(API + route), Map.of("enabled", false), 200);
        var briefing = call(post(API + route + "/run-now"), null, 200);
        assertThat(read("schedules").at("/items/0/lastStatus").asText()).isEqualTo("LOCAL_FALLBACK");
        assertThat(briefing.get("contentMarkdown").asText()).contains("Today");
        String card = "briefings/" + briefing.get("id").asText();
        assertThat(read("briefings?unreadOnly=true").get("total").asInt()).isOne();
        assertThat(call(patch(API + card), Map.of("pinned", true, "unread", false), 200).get("pinned").asBoolean()).isTrue();
        bus.publish("alarm", "test");
        bus.publish("approval", "test");
        assertThat(res.getResponse().getContentAsString()).contains("event:briefing", "event:alarm", "event:approval");
        res.getRequest().getAsyncContext().complete();
        remove(card);
        remove(route);
    }

    @Test void alarmsPlansAndPrices() throws Exception {
        var alarm = create("life/alarms", Map.of("title", "meeting", "triggerAt", "2030-10-01T00:00:00Z"));
        String path = "life/alarms/" + alarm.get("id").asText();
        assertThat(read("life/alarms").get("total").asInt()).isOne();
        assertThat(call(patch(API + path), Map.of("snoozeMinutes", 5), 200).get("status").asText()).isEqualTo("SNOOZED");
        remove(path);
        var plan = create("life/plans", Map.of("title", "study", "items", List.of(Map.of("title", "read"))));
        path = "life/plans/" + plan.get("id").asText();
        var item = Map.of("title", "read", "id", plan.at("/items/0/id").asText(), "done", true);
        call(put(API + path), Map.of("items", List.of(item)), 200);
        assertThat(read("life/plans").at("/items/0/progress").asDouble()).isOne();
        var half = call(put(API + path), Map.of("items", List.of(item, Map.of("title", "write"))), 200);
        assertThat(half.get("progress").asDouble()).isEqualTo(.5);
        assertThat(half.at("/items/1/sortOrder").asInt()).isOne();
        remove(path);
        var watch = create("life/prices", Map.of("productName", "book", "targetPrice", 25));
        path = "life/prices/" + watch.get("id").asText();
        create(path + "/snapshots", Map.of("sourceName", "local", "price", 22));
        assertThat(read("life/prices").at("/items/0/lowestPrice").asInt()).isEqualTo(22);
        remove(path);
    }

    @Test void priceFetchPersistsOnlySuccessfulPublicQuotes() throws Exception {
        var watch = create("life/prices", Map.of("productName", "test", "targetPrice", 25));
        String path = "life/prices/" + watch.get("id").asText();
        String route = API + path + "/fetch";
        call(post(route), Map.of("url", "http://127.0.0.1/secret"), 403);
        var error = call(post(route), Map.of("url", "https://shop.example/login"), 400);
        assertThat(error.get("message").asText()).contains("手动录入");
        String url = "https://shop.example/item";
        var result = call(post(route), Map.of("url", url), 200);
        assertThat(result.get("extractedFrom").asText()).isEqualTo("meta");
        assertThat(result.at("/snapshot/sourceName").asText()).isEqualTo("shop.example");
        assertThat(result.at("/snapshot/price").decimalValue()).isEqualByComparingTo("19.99");
        var history = read("life/prices").at("/items/0/snapshots");
        assertThat(history.size()).isOne();
        assertThat(history.get(0)).isEqualTo(result.get("snapshot"));
        var named = call(post(route), Map.of("url", url, "sourceName", "商店"), 200);
        assertThat(named.at("/snapshot/sourceName").asText()).isEqualTo("商店");
        remove(path);
    }

    @Test void mailRequiresReviewAndDoesNotExposePassword() throws Exception {
        assertThat(read("life/email/config").get("enabled").asBoolean()).isFalse();
        var config = call(put(API + "life/email/config"), Map.of("host", "smtp.example.org", "port", 587,
                "username", "me", "fromAddress", "me@example.org", "useTls", true, "password", "private-secret"), 200);
        assertThat(config.toString()).doesNotContain("private-secret");
        assertThat(config.get("hasPassword").asBoolean()).isTrue();
        var draft = create("life/email/drafts", Map.of("toAddress", "you@example.org", "subject", "test", "bodyMarkdown", "hi"));
        assertThat(read("life/email/drafts").at("/items/0/status").asText()).isEqualTo("DRAFT");
        var path = API + "life/email/drafts/" + draft.get("id").asText() + "/send";
        assertThat(call(post(path), null, 200).get("status").asText()).isEqualTo("SENT");
        mvc.perform(post(path)).andExpect(status().isConflict());
    }
}
