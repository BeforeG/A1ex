package io.a1ex.tools;

import io.a1ex.common.error.ValidationException;
import io.a1ex.common.model.*;
import java.util.*;
import java.util.regex.Pattern;

public final class CliToolAdapter implements A1exTool {
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{?([A-Za-z_][A-Za-z0-9_]*)}}?");
    private final CliToolConfig config;
    private final List<String> tokens;
    private final Map<String, Object> fields = new LinkedHashMap<>();

    public CliToolAdapter(CliToolConfig config) {
        this.config = config;
        tokens = tokenize(config.commandTemplate());
        if (tokens.isEmpty() || tokens.getFirst().contains("{") || config.timeoutSeconds() < 1
                || config.timeoutSeconds() > 300) throw new ValidationException("Invalid CLI template");
        for (String token : tokens) {
            var matcher = PLACEHOLDER.matcher(token);
            while (matcher.find()) fields.put(matcher.group(1), Map.of("type", "string"));
        }
        if (!fields.isEmpty() && tokens.getFirst().matches(
                "(?i)(.*[/\\\\])?(cmd|pwsh|powershell|bash|sh|zsh|python[0-9.]*|node|perl|ruby)(\\.exe)?|.*\\.(bat|cmd)")) {
            throw new ValidationException("CLI placeholders require a direct executable");
        }
    }

    static List<String> tokenize(String line) {
        var result = new ArrayList<String>();
        var matcher = Pattern.compile("\\G\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s\"']+))").matcher(line.strip());
        int end = 0;
        while (matcher.find()) {
            result.add(matcher.group(1) != null ? matcher.group(1) :
                    matcher.group(2) != null ? matcher.group(2) : matcher.group(3));
            end = matcher.end();
        }
        if (end != line.strip().length()) throw new ValidationException("Malformed command");
        return result;
    }

    public String name() { return config.name(); }
    public String description() { return Objects.toString(config.description(), config.name()); }
    public ToolRiskLevel riskLevel() { return config.riskLevel(); }
    public String category() { return "cli"; }
    public Map<String, Object> parametersSchema() {
        return Map.of("type", "object", "properties", fields, "required", List.copyOf(fields.keySet()));
    }

    List<String> expand(Map<String, Object> args) {
        return tokens.stream().map(token -> PLACEHOLDER.matcher(token).replaceAll(match -> {
            Object arg = args.get(match.group(1));
            if (!(arg instanceof String s) || !s.matches("[\\p{L}\\p{N}_./: @+][\\p{L}\\p{N}_./: @+-]{0,2047}")
                    || s.stripLeading().startsWith("-")) throw new ValidationException("Unsafe CLI argument");
            return java.util.regex.Matcher.quoteReplacement(s);
        })).toList();
    }

    public String execute(ToolContext c, Map<String, Object> args) throws Exception {
        return ProcessRunner.run(c.root(), expand(args), config.timeoutSeconds());
    }
}
