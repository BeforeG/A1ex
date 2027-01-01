package io.a1ex.server.api;

import java.util.List;

public record Items<T>(List<T> items, int total) {
    public Items(List<T> items) {
        this(items, items.size());
    }
}
