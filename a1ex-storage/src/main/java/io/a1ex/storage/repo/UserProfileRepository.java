package io.a1ex.storage.repo;

import io.a1ex.common.model.*;
import io.a1ex.storage.SqliteDatabase;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

public final class UserProfileRepository {
    private final Jdbc jdbc;
    private final JdbcTable<UserProfileTrait> rows;

    public UserProfileRepository(SqliteDatabase db) {
        jdbc = new Jdbc(db);
        rows = new JdbcTable<>(jdbc, "user_profile_traits",
                "id, category, trait_key, trait_value, confidence, evidence_count, user_verified, " +
                "updated_at",
                UserProfileRepository::read, v -> new Object[]{
                    v.id(), v.category(), v.traitKey(), v.traitValue(), v.confidence(), v.evidenceCount(),
                    v.userVerified(), v.updatedAt()
                });
    }

    private static UserProfileTrait read(ResultSet r) throws SQLException {
        return new UserProfileTrait(
                r.getString("id"), TraitCategory.valueOf(r.getString("category")),
                r.getString("trait_key"), r.getString("trait_value"), r.getDouble("confidence"),
                r.getInt("evidence_count"), r.getBoolean("user_verified"),
                Jdbc.instant(r.getString("updated_at")));
    }

    public void save(UserProfileTrait value) {
        rows.save(value);
    }

    public Optional<UserProfileTrait> find(String id) {
        return rows.find(id);
    }

    public List<UserProfileTrait> list() {
        return rows.list("ORDER BY rowid");
    }

    public boolean delete(String id) {
        return rows.delete(id);
    }

    public List<UserProfileTrait> byCategory(TraitCategory category) {
        return rows.list("WHERE category = ? ORDER BY trait_key", category);
    }
}
