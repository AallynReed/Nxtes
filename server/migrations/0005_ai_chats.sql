CREATE TABLE ai_chats (
    user_id TEXT NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    id TEXT NOT NULL,
    title TEXT NOT NULL,
    updated_at INTEGER NOT NULL,
    data TEXT NOT NULL,
    size INTEGER NOT NULL,
    PRIMARY KEY (user_id, id)
);
CREATE INDEX ai_chats_updated ON ai_chats (updated_at);
