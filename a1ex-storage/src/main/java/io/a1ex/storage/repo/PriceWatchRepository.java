package io.a1ex.storage.repo;

import io.a1ex.common.model.*;
import io.a1ex.storage.SqliteDatabase;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

public final class PriceWatchRepository {
    private final Jdbc jdbc;
    private final JdbcTable<PriceWatch> rows;
    private final JdbcTable<PriceSnapshot> snapshots;

    public PriceWatchRepository(SqliteDatabase db) {
        jdbc = new Jdbc(db);
        rows = new JdbcTable<>(jdbc, "price_watches",
                "id, product_name, category, target_price, currency, notes, created_at",
                PriceWatchRepository::read, v -> new Object[]{
                    v.id(), v.productName(), v.category(), v.targetPrice(), v.currency(), v.notes(), v.createdAt()
                });
        snapshots = new JdbcTable<>(jdbc, "price_snapshots",
                "id, watch_id, source_name, price, url, in_stock, captured_at",
                PriceWatchRepository::readSnapshot, v -> new Object[]{
                    v.id(), v.watchId(), v.sourceName(), v.price(), v.url(), v.inStock(), v.capturedAt()
                });
    }

    private static PriceWatch read(ResultSet r) throws SQLException {
        return new PriceWatch(
                r.getString("id"), r.getString("product_name"), r.getString("category"),
                r.getBigDecimal("target_price"), r.getString("currency"), r.getString("notes"),
                Jdbc.instant(r.getString("created_at")));
    }

    public void save(PriceWatch value) {
        rows.save(value);
    }

    public Optional<PriceWatch> find(String id) {
        return rows.find(id);
    }

    public List<PriceWatch> list() {
        return rows.list("ORDER BY rowid");
    }

    public boolean delete(String id) {
        return rows.delete(id);
    }

    private static PriceSnapshot readSnapshot(ResultSet r) throws SQLException {
        return new PriceSnapshot(
                r.getString("id"), r.getString("watch_id"), r.getString("source_name"),
                r.getBigDecimal("price"), r.getString("url"), r.getBoolean("in_stock"),
                Jdbc.instant(r.getString("captured_at")));
    }

    public void saveSnapshot(PriceSnapshot value) {
        snapshots.save(value);
    }

    public Optional<PriceSnapshot> findSnapshot(String id) {
        return snapshots.find(id);
    }

    public List<PriceSnapshot> listSnapshots() {
        return snapshots.list("ORDER BY rowid");
    }

    public boolean deleteSnapshot(String id) {
        return snapshots.delete(id);
    }

    public List<PriceSnapshot> history(String watchId) {
        return snapshots.list("WHERE watch_id = ? ORDER BY captured_at DESC", watchId);
    }

    public Optional<PriceSnapshot> lowest(String watchId) {
        return history(watchId).stream().filter(PriceSnapshot::inStock)
                .min(Comparator.comparing(PriceSnapshot::price));
    }
}
