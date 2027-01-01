package io.a1ex.storage.repo;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Only repository-owned constants form SQL identifiers. All row values are bound. */
final class JdbcTable<T> {
    private final Jdbc jdbc;
    private final String table;
    private final Jdbc.Mapper<T> mapper;
    private final Function<T, Object[]> values;
    private final String insert;
    private final String upsert;

    JdbcTable(Jdbc jdbc, String table, String columns, Jdbc.Mapper<T> mapper, Function<T, Object[]> values) {
        this.jdbc = jdbc;
        this.table = table;
        this.mapper = mapper;
        this.values = values;
        var names = columns.split(",\\s*");
        var params = String.join(", ", Collections.nCopies(names.length, "?"));
        insert = "INSERT INTO " + table + " (" + columns + ") VALUES (" + params + ")";
        var assignments = Arrays.stream(names).skip(1).map(n -> n + "=excluded." + n)
                .collect(Collectors.joining(", "));
        upsert = insert + " ON CONFLICT(id) DO UPDATE SET " + assignments;
    }

    void save(T value) {
        jdbc.update(upsert, values.apply(value));
    }

    void insertIfAbsent(T value) {
        jdbc.update(insert + " ON CONFLICT(id) DO NOTHING", values.apply(value));
    }

    Optional<T> find(String id) {
        return list("WHERE id = ?", id).stream().findFirst();
    }

    List<T> list(String clause, Object... args) {
        return jdbc.query("SELECT * FROM " + table + " " + clause, mapper, args);
    }

    boolean delete(String id) {
        return jdbc.update("DELETE FROM " + table + " WHERE id = ?", id) > 0;
    }
}
