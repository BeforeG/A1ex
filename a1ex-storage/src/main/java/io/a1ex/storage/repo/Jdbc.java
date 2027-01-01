package io.a1ex.storage.repo;

import io.a1ex.common.util.JsonCodec;
import io.a1ex.storage.SqliteDatabase;

import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.sql.*;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.*;

final class Jdbc {
    // Fixed precision preserves chronological order under SQLite's TEXT comparison.
    private static final DateTimeFormatter TIME = new DateTimeFormatterBuilder().appendInstant(9).toFormatter();
    private final SqliteDatabase db;

    Jdbc(SqliteDatabase db) {
        this.db = db;
    }

    @FunctionalInterface
    interface Mapper<T> {
        T read(ResultSet row) throws SQLException;
    }

    <T> List<T> query(String sql, Mapper<T> mapper, Object... args) {
        return db.withConnection(c -> {
            try (var statement = c.prepareStatement(sql)) {
                bind(statement, args);
                try (var rows = statement.executeQuery()) {
                    var results = new ArrayList<T>();
                    while (rows.next()) results.add(mapper.read(rows));
                    return results;
                }
            }
        });
    }

    int update(String sql, Object... args) {
        return db.withConnection(c -> {
            try (var statement = c.prepareStatement(sql)) {
                bind(statement, args);
                return statement.executeUpdate();
            }
        });
    }

    private static void bind(PreparedStatement s, Object[] values) throws SQLException {
        for (int i = 0; i < values.length; i++) {
            int index = i + 1;
            switch (values[i]) {
                case null -> s.setNull(index, Types.NULL);
                case Instant time -> s.setString(index, TIME.format(time));
                case LocalDate date -> s.setString(index, date.toString());
                case Enum<?> e -> s.setString(index, e.name());
                case BigDecimal number -> s.setString(index, number.toPlainString());
                case Boolean flag -> s.setBoolean(index, flag);
                case float[] vector -> {
                    var bytes = ByteBuffer.allocate(vector.length * Float.BYTES).order(ByteOrder.LITTLE_ENDIAN);
                    bytes.asFloatBuffer().put(vector);
                    s.setBytes(index, bytes.array());
                }
                case List<?> list -> s.setString(index, JsonCodec.write(list));
                case Map<?, ?> map -> s.setString(index, JsonCodec.write(map));
                default -> s.setObject(index, values[i]);
            }
        }
    }

    static float[] vector(byte[] bytes) throws SQLException {
        if (bytes == null) return null;
        if (bytes.length % Float.BYTES != 0) throw new SQLException("Malformed embedding");
        var result = new float[bytes.length / Float.BYTES];
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(result);
        return result;
    }

    static Instant instant(String value) {
        return value == null ? null : Instant.parse(value);
    }

    static LocalDate date(String value) {
        return value == null ? null : LocalDate.parse(value);
    }
}
