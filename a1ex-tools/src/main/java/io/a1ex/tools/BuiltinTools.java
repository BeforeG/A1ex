package io.a1ex.tools;

import io.a1ex.common.error.ValidationException;
import io.a1ex.common.model.ToolRiskLevel;
import io.a1ex.common.util.JsonCodec;

import java.io.IOException;
import java.time.ZonedDateTime;
import java.util.*;
import java.util.regex.Pattern;
import static io.a1ex.common.model.ToolRiskLevel.*;

public final class BuiltinTools {
    private BuiltinTools() {}

    @FunctionalInterface
    private interface Operation {
        String run(ToolContext c, Map<String, Object> args) throws Exception;
    }

    private record Builtin(String name, String description, ToolRiskLevel riskLevel, String category,
                           Map<String, Object> parametersSchema, Operation operation) implements A1exTool {
        public String execute(ToolContext c, Map<String, Object> args) throws Exception {
            return operation.run(c, args);
        }
    }

    private static Builtin tool(String name, String description, ToolRiskLevel risk, String parameters, Operation op) {
        Map<String, Object> fields = new LinkedHashMap<>();
        var required = new ArrayList<String>();
        for (String token : parameters.split(" ")) {
            if (token.isEmpty()) continue;
            String field = token.replace("?", "").replace("#", "");
            if (!token.endsWith("?")) required.add(field);
            fields.put(field, Map.of("type", token.startsWith("#") ? "integer" : "string"));
        }
        String category = risk == EXTERNAL ? "web" : name.equals("current_time") ? "system" : "workspace";
        return new Builtin(name, description, risk, category, Map.of("type", "object", "properties", fields,
                "required", required), op);
    }

    private static String string(Map<String, Object> args, String key) {
        if (args.get(key) instanceof String s) return s;
        throw new ValidationException("Missing argument " + key);
    }

    private static int number(Map<String, Object> args, String key, int fallback) {
        return args.get(key) instanceof Number n ? n.intValue() : fallback;
    }

    public static void register(ToolRegistry registry, FileSnapshotManager files) {
        registry.register(tool("list_directory", "List a workspace directory", READ_ONLY, "path? #depth?",
                (c, a) -> JsonCodec.write(files.tree(c.root(), (String) a.getOrDefault("path", ""), number(a, "depth", 1)))));
        registry.register(tool("read_file", "Read UTF-8 text, inclusive 1-based line range", READ_ONLY,
                "path #startLine? #endLine?", (c, a) -> {
                    var text = files.read(c.root(), string(a, "path"));
                    if (!a.containsKey("startLine") && !a.containsKey("endLine")) return text;
                    int from = number(a, "startLine", 1);
                    int to = number(a, "endLine", Integer.MAX_VALUE);
                    if (from < 1 || from > to) throw new ValidationException("Invalid lines");
                    return String.join("\n", text.lines().skip(from - 1).limit((long) to - from + 1).toList());
                }));
        registry.register(tool("write_file", "Write a workspace file with backup", MUTATING, "path content",
                (c, a) -> JsonCodec.write(files.write(c.root(), string(a, "path"), string(a, "content")))));
        registry.register(tool("patch_file", "Replace unique oldText or inclusive startLine..endLine", MUTATING,
                "path oldText? newText #startLine? #endLine?", (c, a) -> JsonCodec.write(files.patch(c.root(),
                        string(a, "path"), (String) a.get("oldText"), string(a, "newText"),
                        number(a, "startLine", 0), number(a, "endLine", 0)))));
        registry.register(tool("search_files", "Search workspace files with a regex", READ_ONLY,
                "pattern path?", (c, a) -> {
                    String regex = string(a, "pattern");
                    if (regex.length() > 256) throw new ValidationException("Pattern too long");
                    var matches = new ArrayList<String>();
                    search(files, c, files.tree(c.root(), (String) a.getOrDefault("path", ""), 12),
                            Pattern.compile(regex), matches);
                    return JsonCodec.write(matches);
                }));
        registry.register(tool("run_workspace_command", "Run a direct command in the workspace (no shell expansion)",
                COMMAND, "command #timeoutSeconds?", (c, a) -> ProcessRunner.run(c.root(),
                        CliToolAdapter.tokenize(string(a, "command")), number(a, "timeoutSeconds", 30))));
        registry.register(tool("fetch_web_page", "Read public HTTP(S) page as untrusted text", EXTERNAL, "url",
                (c, a) -> WebFetch.fetch(string(a, "url"))));
        registry.register(tool("current_time", "Local time including time zone", READ_ONLY, "",
                (c, a) -> ZonedDateTime.now().toString()));
    }

    private static void search(FileSnapshotManager files, ToolContext c, List<FileSnapshotManager.Node> nodes,
                               Pattern pattern, List<String> matches) {
        for (var node : nodes) {
            if (matches.size() >= 100 || Thread.currentThread().isInterrupted()) return;
            if (node.directory()) search(files, c, node.children(), pattern, matches);
            else if (node.size() <= 1024 * 1024) {
                try {
                    var lines = files.read(c.root(), node.path()).lines().iterator();
                    for (int line = 1; lines.hasNext() && matches.size() < 100; line++) {
                        String value = lines.next();
                        if (value.length() <= 4096 && pattern.matcher(new SearchLine(value)).find()) {
                            matches.add(node.path() + ":" + line + ":" + value);
                        }
                    }
                } catch (IOException ignored) {
                    // Ignore binary or unreadable files.
                }
            }
        }
    }

    // Stop expensive backtracking on untrusted patterns, including after run cancellation.
    private static final class SearchLine implements CharSequence {
        private final String line;
        private int remaining = 100_000;

        SearchLine(String line) { this.line = line; }
        public int length() { return line.length(); }
        public char charAt(int index) {
            if (Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException();
            if (--remaining < 0) throw new ValidationException("Search pattern too complex");
            return line.charAt(index);
        }
        public CharSequence subSequence(int start, int end) { return line.subSequence(start, end); }
        public String toString() { return line; }
    }
}
