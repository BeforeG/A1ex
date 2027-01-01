package io.a1ex.agent;

import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;

public final class NotificationBus {
    private final CopyOnWriteArrayList<BiConsumer<String, Object>> subscribers = new CopyOnWriteArrayList<>();

    public Runnable subscribe(BiConsumer<String, Object> listener) {
        subscribers.add(listener);
        return () -> subscribers.remove(listener);
    }

    public void publish(String event, Object data) {
        for (var listener : subscribers) {
            try {
                listener.accept(event, data);
            } catch (RuntimeException failure) {
                subscribers.remove(listener);
            }
        }
    }
}
