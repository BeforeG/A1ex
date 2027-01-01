package io.a1ex.tools;

import io.a1ex.common.model.*;

@FunctionalInterface
public interface MailTransport {
    void send(EmailConfig config, String password, EmailDraft draft) throws Exception;
}
