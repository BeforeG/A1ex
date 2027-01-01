package io.a1ex.storage.repo;

import io.a1ex.common.model.UsageStat;
import io.a1ex.storage.SqliteDatabase;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public final class UsageStatRepository {
    private final SqliteDatabase db;
    private final Jdbc jdbc;

    public UsageStatRepository(SqliteDatabase db) {
        this.db = db;
        jdbc = new Jdbc(db);
    }

    private static UsageStat read(ResultSet r) throws SQLException {
        return new UsageStat(r.getString("provider_id"), r.getString("model_id"), Jdbc.date(r.getString("day")),
                r.getLong("prompt_tokens"), r.getLong("completion_tokens"), new BigDecimal(r.getString("estimated_cost")));
    }

    public List<UsageStat> list() {
        return jdbc.query("SELECT * FROM usage_stats ORDER BY day DESC, provider_id, model_id", UsageStatRepository::read);
    }

    public Optional<UsageStat> find(String provider, String model, LocalDate day) {
        return jdbc.query("SELECT * FROM usage_stats WHERE provider_id=? AND model_id=? AND day=?",
                UsageStatRepository::read, provider, model, day).stream().findFirst();
    }

    public void add(UsageStat delta) {
        db.transaction(() -> {
            // Acquire the SQLite writer lock before reading the previous exact decimal cost.
            jdbc.update("""
                    INSERT INTO usage_stats(provider_id, model_id, day, prompt_tokens, completion_tokens, estimated_cost)
                    VALUES (?, ?, ?, ?, ?, '0')
                    ON CONFLICT(provider_id, model_id, day) DO UPDATE SET
                        prompt_tokens = prompt_tokens + excluded.prompt_tokens,
                        completion_tokens = completion_tokens + excluded.completion_tokens
                    """, delta.providerId(), delta.modelId(), delta.day(), delta.promptTokens(), delta.completionTokens());
            var old = find(delta.providerId(), delta.modelId(), delta.day()).orElseThrow();
            jdbc.update("UPDATE usage_stats SET estimated_cost=? WHERE provider_id=? AND model_id=? AND day=?",
                    old.estimatedCost().add(delta.estimatedCost()), delta.providerId(), delta.modelId(), delta.day());
            return null;
        });
    }

    public boolean delete(String provider, String model, LocalDate day) {
        return jdbc.update("DELETE FROM usage_stats WHERE provider_id=? AND model_id=? AND day=?",
                provider, model, day) == 1;
    }
}
