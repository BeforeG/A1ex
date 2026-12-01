package io.github.beforeg.a1ex.app.chat;

import static org.assertj.core.api.Assertions.assertThat;

import dev.langchain4j.model.embedding.onnx.bgesmallzhv15q.BgeSmallZhV15QuantizedEmbeddingModel;
import io.github.beforeg.a1ex.infra.knowledge.EmbeddedChunk;
import io.github.beforeg.a1ex.infra.knowledge.EmbeddingIndex;
import io.github.beforeg.a1ex.infra.knowledge.LocalTextEmbedder;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 检索质量基线（M4-3 验收）：固定的 20 条问答集，前 5 条命中率作为后续改动不能退化的门槛。
 *
 * <p>语料是 11 篇关于 A1ex 自己的短文档（与项目文档内容一致），问题各自指向其中一段。命中定义为「期望段落出现在前 5 条检索结果里」。 用真实的本地
 * bge-small-zh-v1.5 量化模型，不联网。
 */
@DisplayName("检索质量基线")
class KnowledgeRetrievalBenchmarkTest {

    /** 20 条问答的基线：实测 20/20（100%）。语料是结构清晰的短文档，所以分数偏高；换成真实文档时命中率会更低，这个数字只用来防止 检索链路改动带来回退。 */
    private static final int BASELINE_HITS = 20;

    private record Doc(String title, List<String> chunks) {}

    private record Question(String question, String expected) {}

    private static final List<Doc> CORPUS =
            List.of(
                    new Doc(
                            "产品定位",
                            List.of(
                                    "A1ex 是一个运行在本机的个人助理桌面应用，基于 Java 21 与 Spring Boot 4 开发，不依赖云端服务。",
                                    "它把对话、工具调用、私有知识库、长期记忆和定时任务整合在一个窗口里。")),
                    new Doc(
                            "安装与启动",
                            List.of(
                                    "Windows 用户解压后双击 A1ex.exe 即可启动，不需要预装 Java 运行时。",
                                    "首次启动会要求选择数据目录，默认放在用户目录下的 .a1ex 文件夹。")),
                    new Doc(
                            "数据目录",
                            List.of(
                                    "数据目录里 agent.db 是 SQLite 数据库，保存会话、消息、知识库索引和设置。",
                                    "换电脑时直接复制整个数据目录即可迁移所有数据。")),
                    new Doc(
                            "本地访问安全",
                            List.of(
                                    "服务只监听 127.0.0.1，启动时生成一次性令牌，浏览器用令牌换取会话 Cookie。",
                                    "所有请求都会校验 Host 和 Origin，防止其它网站跨站调用本地接口。")),
                    new Doc(
                            "模型配置",
                            List.of(
                                    "默认使用 DeepSeek 的 deepseek-chat 模型，需要在设置页填写 API Key。",
                                    "API Key 加密后保存在本机，不会写进日志，也不会出现在代码仓库里。")),
                    new Doc(
                            "工具调用",
                            List.of(
                                    "内置工具包括读取文件、写入文件、搜索文件、抓取网页和查询当前时间。",
                                    "写文件和删除文件属于危险操作，执行前会弹出确认框，显示目标路径和改动差异。")),
                    new Doc(
                            "私有知识库",
                            List.of(
                                    "知识库支持导入 txt、Markdown、PDF 和 Word 四种格式，导入后自动切块并计算向量。",
                                    "检索使用本地 bge-small-zh 模型，断网也能建索引，回答时会标注来源编号。")),
                    new Doc(
                            "上下文管理",
                            List.of(
                                    "对话历史超过预算时会先裁剪旧消息，必要时生成摘要，避免超出模型上下文窗口。",
                                    "工具调用的请求和结果不会被拆散，保证模型看到完整的调用链。")),
                    new Doc(
                            "长期记忆",
                            List.of(
                                    "模型会从对话里提取偏好和事实，作为待确认记忆，用户确认后才生效。",
                                    "记忆会汇总成画像摘要注入到新会话，让助理记住用户的习惯。")),
                    new Doc(
                            "定时任务",
                            List.of(
                                    "可以创建一次性或周期性任务，指定时区和提示词，到点自动执行。",
                                    "应用重启后会恢复未完成的任务，错过的任务最多补执行一次。")),
                    new Doc(
                            "隐私与离线",
                            List.of(
                                    "除了调用模型接口，其它功能全部在本机完成，文档内容不会上传到任何第三方。",
                                    "网络不可用时只能使用本机模型能力，聊天会提示网络错误。")));

    private static final List<Question> QUESTIONS =
            List.of(
                    new Question("A1ex 是什么应用？", "个人助理桌面应用"),
                    new Question("它是用什么语言和框架开发的？", "Java 21 与 Spring Boot 4"),
                    new Question("Windows 上怎么启动 A1ex？", "双击 A1ex.exe"),
                    new Question("首次启动需要做什么？", "选择数据目录"),
                    new Question("数据目录里的数据库文件叫什么？", "agent.db"),
                    new Question("换电脑时怎么迁移数据？", "复制整个数据目录"),
                    new Question("本地服务监听哪个地址？", "127.0.0.1"),
                    new Question("启动时的一次性令牌是干什么的？", "一次性令牌"),
                    new Question("默认使用哪个模型？", "deepseek-chat"),
                    new Question("API Key 保存在哪里？", "加密后保存在本机"),
                    new Question("内置工具包含哪些操作？", "读取文件、写入文件"),
                    new Question("写文件之前会发生什么？", "弹出确认框"),
                    new Question("知识库能导入哪些格式？", "PDF 和 Word"),
                    new Question("知识库检索用什么模型？", "bge-small-zh"),
                    new Question("回答时会标注什么？", "来源编号"),
                    new Question("对话太长时会怎么处理？", "生成摘要"),
                    new Question("工具调用会不会被拆散？", "不会被拆散"),
                    new Question("提取出的记忆什么时候生效？", "用户确认后才生效"),
                    new Question("定时任务能设置成什么样的？", "周期性任务"),
                    new Question("隐私方面对文档内容有什么保证？", "文档内容不会上传"));

    @Test
    @DisplayName("20 条问答里前 5 条命中数不低于基线")
    void reachesTopFiveBaseline() {
        LocalTextEmbedder embedder =
                new LocalTextEmbedder(new BgeSmallZhV15QuantizedEmbeddingModel());
        EmbeddingIndex index = new EmbeddingIndex();
        for (Doc doc : CORPUS) {
            List<float[]> vectors = embedder.embedAll(doc.chunks());
            List<EmbeddedChunk> chunks = new ArrayList<>(doc.chunks().size());
            for (int ordinal = 0; ordinal < doc.chunks().size(); ordinal++) {
                chunks.add(new EmbeddedChunk(doc.chunks().get(ordinal), vectors.get(ordinal)));
            }
            index.add(doc.title(), doc.title(), chunks);
        }

        int hits = 0;
        List<String> misses = new ArrayList<>();
        for (Question question : QUESTIONS) {
            List<EmbeddingIndex.Hit> top = index.search(embedder.embed(question.question()), 5);
            boolean hit =
                    top.stream().anyMatch(item -> item.content().contains(question.expected()));
            if (hit) {
                hits++;
            } else {
                misses.add(question.question() + "（期望：" + question.expected() + "）");
            }
        }

        assertThat(hits)
                .as(
                        "前 5 条命中率 %d/%d = %d%%，未命中：%s",
                        hits, QUESTIONS.size(), hits * 100 / QUESTIONS.size(), misses)
                .isGreaterThanOrEqualTo(BASELINE_HITS);
    }
}
