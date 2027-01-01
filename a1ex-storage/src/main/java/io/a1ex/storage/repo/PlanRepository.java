package io.a1ex.storage.repo;

import io.a1ex.common.model.*;
import io.a1ex.storage.SqliteDatabase;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

public final class PlanRepository {
    private final Jdbc jdbc;
    private final JdbcTable<Plan> rows;
    private final JdbcTable<PlanItem> items;

    public PlanRepository(SqliteDatabase db) {
        jdbc = new Jdbc(db);
        rows = new JdbcTable<>(jdbc, "plans",
                "id, title, category, description, target_date, priority, completion_percentage, created_at",
                PlanRepository::read, v -> new Object[]{
                    v.id(), v.title(), v.category(), v.description(), v.targetDate(), v.priority(),
                    v.completionPercentage(), v.createdAt()
                });
        items = new JdbcTable<>(jdbc, "plan_items",
                "id, plan_id, parent_id, title, due_date, priority, completed",
                PlanRepository::readItem, v -> new Object[]{
                    v.id(), v.planId(), v.parentId(), v.title(), v.dueDate(), v.priority(), v.completed()
                });
    }

    private static Plan read(ResultSet r) throws SQLException {
        return new Plan(
                r.getString("id"), r.getString("title"), r.getString("category"),
                r.getString("description"), Jdbc.date(r.getString("target_date")), r.getInt("priority"),
                r.getInt("completion_percentage"), Jdbc.instant(r.getString("created_at")));
    }

    public void save(Plan value) {
        rows.save(value);
    }

    public Optional<Plan> find(String id) {
        return rows.find(id);
    }

    public List<Plan> list() {
        return rows.list("ORDER BY rowid");
    }

    public boolean delete(String id) {
        return rows.delete(id);
    }

    private static PlanItem readItem(ResultSet r) throws SQLException {
        return new PlanItem(
                r.getString("id"), r.getString("plan_id"), r.getString("parent_id"), r.getString("title"),
                Jdbc.date(r.getString("due_date")), r.getInt("priority"), r.getBoolean("completed"));
    }

    public void saveItem(PlanItem value) {
        items.save(value);
    }

    public Optional<PlanItem> findItem(String id) {
        return items.find(id);
    }

    public List<PlanItem> listItems() {
        return items.list("ORDER BY rowid");
    }

    public boolean deleteItem(String id) {
        return items.delete(id);
    }

    public List<PlanItem> items(String planId) {
        return items.list("WHERE plan_id = ? ORDER BY rowid", planId);
    }
}
