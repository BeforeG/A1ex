package io.a1ex.llm;

import java.util.function.Consumer;

/** Retain only the suffix that can still become a delimiter in the next chunk. */
public final class ThinkingStreamSplitter {
    private final Consumer<String> text;
    private final Consumer<String> thinking;
    private String pending = "";
    private boolean inside;

    public ThinkingStreamSplitter(Consumer<String> text, Consumer<String> thinking) {
        this.text = text;
        this.thinking = thinking;
    }

    public void accept(String delta) {
        String data = pending + delta;
        pending = "";
        while (!data.isEmpty()) {
            String tag = inside ? "</think>" : "<think>";
            int index = data.indexOf(tag);
            if (index >= 0) {
                emit(data.substring(0, index));
                inside = !inside;
                data = data.substring(index + tag.length());
            } else {
                int keep = Math.min(tag.length() - 1, data.length());
                while (keep > 0 && !data.endsWith(tag.substring(0, keep))) keep--;
                emit(data.substring(0, data.length() - keep));
                pending = data.substring(data.length() - keep);
                break;
            }
        }
    }

    public void finish() {
        if (pending.equals("<")) emit(pending);
        pending = "";
    }

    private void emit(String value) {
        if (!value.isEmpty()) (inside ? thinking : text).accept(value);
    }
}
