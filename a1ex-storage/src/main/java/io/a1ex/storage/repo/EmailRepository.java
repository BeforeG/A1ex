package io.a1ex.storage.repo;

import io.a1ex.common.model.*;
import io.a1ex.storage.SqliteDatabase;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

public final class EmailRepository {
    private final Jdbc jdbc;
    private final JdbcTable<EmailConfig> configs;
    private final JdbcTable<EmailDraft> drafts;

    public EmailRepository(SqliteDatabase db) {
        jdbc = new Jdbc(db);
        configs = new JdbcTable<>(jdbc, "email_configs",
                "id, host, port, username, from_address, start_tls",
                EmailRepository::readConfig, v -> new Object[]{
                    v.id(), v.host(), v.port(), v.username(), v.fromAddress(), v.startTls()
                });
        drafts = new JdbcTable<>(jdbc, "email_drafts",
                "id, config_id, to_address, subject, body_markdown, approval_status, created_at, sent_at",
                EmailRepository::readDraft, v -> new Object[]{
                    v.id(), v.configId(), v.toAddress(), v.subject(), v.bodyMarkdown(), v.approvalStatus(),
                    v.createdAt(), v.sentAt()
                });
    }

    private static EmailConfig readConfig(ResultSet r) throws SQLException {
        return new EmailConfig(
                r.getString("id"), r.getString("host"), r.getInt("port"), r.getString("username"),
                r.getString("from_address"), r.getBoolean("start_tls"));
    }

    public void saveConfig(EmailConfig value) {
        configs.save(value);
    }

    public Optional<EmailConfig> findConfig(String id) {
        return configs.find(id);
    }

    public List<EmailConfig> listConfigs() {
        return configs.list("ORDER BY rowid");
    }

    public boolean deleteConfig(String id) {
        return configs.delete(id);
    }

    private static EmailDraft readDraft(ResultSet r) throws SQLException {
        return new EmailDraft(
                r.getString("id"), r.getString("config_id"), r.getString("to_address"),
                r.getString("subject"), r.getString("body_markdown"),
                ApprovalStatus.valueOf(r.getString("approval_status")),
                Jdbc.instant(r.getString("created_at")), Jdbc.instant(r.getString("sent_at")));
    }

    public void saveDraft(EmailDraft value) {
        drafts.save(value);
    }

    public Optional<EmailDraft> findDraft(String id) {
        return drafts.find(id);
    }

    public List<EmailDraft> listDrafts() {
        return drafts.list("ORDER BY created_at DESC");
    }

    public boolean deleteDraft(String id) {
        return drafts.delete(id);
    }

    public boolean approve(String id) {
        return jdbc.update("""
                UPDATE email_drafts SET approval_status = 'APPROVED'
                WHERE id = ? AND approval_status = 'PENDING' AND sent_at IS NULL
                """, id) == 1;
    }
}
