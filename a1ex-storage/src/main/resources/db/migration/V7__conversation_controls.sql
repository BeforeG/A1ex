ALTER TABLE conversations ADD COLUMN approval_policy TEXT
    CHECK (approval_policy IN ('READ_ONLY','ASK_BEFORE_RUN','AUTO_APPROVE_WORKSPACE','FULL_AUTO'));

ALTER TABLE conversations ADD COLUMN reasoning_effort TEXT
    CHECK (reasoning_effort IN ('OFF','LOW','MEDIUM','HIGH'));
