use crate::error::{ApiError, ApiResult};
use crate::state::{AppState, Session};
use crate::util::now;
use axum::Json;
use axum::body::Body;
use axum::extract::{Path, State};
use axum::http::{StatusCode, header};
use axum::response::Response;
use serde::Deserialize;
use serde_json::{Value, json};

pub const DEFAULT_MODEL: &str = "claude-sonnet-5-5";
/// The models the app may ask for; anything else is refused.
pub const MODELS: [&str; 3] = ["claude-sonnet-5-5", "claude-opus-5-5", "claude-haiku-5-5"];
/// Claude Haiku 5.5 has no server-side fallback and must not be sent `fallbacks`.
const NO_FALLBACK: &str = "claude-haiku-5-5";
const MAX_TOKENS: u32 = 16000;
const MAX_TOOLS: usize = 64;
const MAX_SYSTEM_CHARS: usize = 20_000;

#[derive(Deserialize)]
pub struct Chat {
    system: String,
    messages: Vec<Value>,
    #[serde(default)]
    tools: Vec<Value>,
    #[serde(default)]
    model: Option<String>,
}

/// Passes a chat turn to Claude with the server's key and streams the reply back as it comes.
/// The app runs the tools itself; the model, limits and key are the server's.
pub async fn messages(
    State(state): State<AppState>,
    session: Session,
    Json(chat): Json<Chat>,
) -> ApiResult<Response> {
    let key = state
        .config
        .anthropic_api_key
        .as_deref()
        .ok_or_else(|| ApiError::new(StatusCode::SERVICE_UNAVAILABLE, "ai_unavailable"))?;
    if !allowed(&state, &session).await? {
        return Err(ApiError::forbidden("ai_not_allowed"));
    }
    if chat.messages.is_empty()
        || chat.tools.len() > MAX_TOOLS
        || chat.system.chars().count() > MAX_SYSTEM_CHARS
        || !chat.tools.iter().all(is_custom_tool)
    {
        return Err(ApiError::bad_request("bad_chat"));
    }
    let model = match chat.model.as_deref() {
        None => state.config.ai_model.as_str(),
        Some(m) if MODELS.contains(&m) => m,
        Some(_) => return Err(ApiError::bad_request("bad_model")),
    };
    let limit = state.config.ai_daily_requests;
    if limit > 0 {
        let day = now() / 86_400_000;
        let (used,): (i64,) = sqlx::query_as(
            "INSERT INTO ai_usage (user_id, day, requests) VALUES (?, ?, 1)
             ON CONFLICT (user_id, day) DO UPDATE SET requests = requests + 1 RETURNING requests",
        )
        .bind(&session.user_id)
        .bind(day)
        .fetch_one(&state.db)
        .await?;
        if used > limit {
            return Err(ApiError::forbidden("ai_limit"));
        }
    }
    let mut body = json!({
        "model": model,
        "max_tokens": MAX_TOKENS,
        "stream": true,
        "system": chat.system,
        "messages": chat.messages,
        "tools": chat.tools,
        "output_config": { "effort": "medium" },
        "cache_control": { "type": "ephemeral" },
        "fallbacks": "default",
    });
    if model == NO_FALLBACK {
        body.as_object_mut().unwrap().remove("fallbacks");
    }
    let upstream = state
        .http
        .post(format!("{}/v1/messages", state.config.anthropic_url))
        .header("x-api-key", key)
        .header("anthropic-version", "2026-10-21")
        .header("anthropic-beta", "server-side-fallback-2026-07-01")
        .header(header::CONTENT_TYPE, "application/json")
        .body(body.to_string())
        .send()
        .await
        .map_err(|e| {
            tracing::warn!("Claude request failed: {e}");
            ApiError::new(StatusCode::BAD_GATEWAY, "ai_upstream")
        })?;
    let status = upstream.status();
    if !status.is_success() {
        let bytes = upstream.bytes().await.unwrap_or_default();
        let detail: Value = serde_json::from_slice(&bytes).unwrap_or(Value::Null);
        tracing::warn!("Claude answered {status}: {detail}");
        let code = if status.as_u16() == 429 || status.as_u16() == 529 {
            StatusCode::SERVICE_UNAVAILABLE
        } else {
            StatusCode::BAD_GATEWAY
        };
        return Err(ApiError::new(code, "ai_upstream")
            .with("status", status.as_u16())
            .with("message", detail["error"]["message"].clone()));
    }
    Response::builder()
        .header(header::CONTENT_TYPE, "text/event-stream")
        .header(header::CACHE_CONTROL, "no-cache")
        .header("x-accel-buffering", "no")
        .body(Body::from_stream(upstream.bytes_stream()))
        .map_err(ApiError::internal)
}

/// Whether the account may use the AI chat, so the app can hide it otherwise.
pub async fn access(State(state): State<AppState>, session: Session) -> ApiResult<Json<Value>> {
    let allowed = state.config.anthropic_api_key.is_some() && allowed(&state, &session).await?;
    Ok(Json(json!({ "allowed": allowed })))
}

async fn allowed(state: &AppState, session: &Session) -> ApiResult<bool> {
    let email: String = sqlx::query_scalar("SELECT email FROM users WHERE id = ?")
        .bind(&session.user_id)
        .fetch_one(&state.db)
        .await?;
    Ok(state.config.ai_emails.contains(&email))
}

/// A tool the app defines and runs; the server's own tools would run on the server's account.
fn is_custom_tool(tool: &Value) -> bool {
    let custom = match tool.get("type") {
        None => true,
        Some(Value::String(t)) => t == "custom",
        _ => false,
    };
    custom && tool["name"].is_string() && tool["input_schema"].is_object()
}

const MAX_TITLE_CHARS: usize = 200;
pub const CHAT_DAYS: i64 = 90;

#[derive(Deserialize)]
pub struct SavedChat {
    title: String,
    data: Value,
}

/// The account's saved chats, newest first, without their contents.
pub async fn chats(State(state): State<AppState>, session: Session) -> ApiResult<Json<Value>> {
    let rows: Vec<(String, String, i64, i64)> = sqlx::query_as(
        "SELECT id, title, updated_at, size FROM ai_chats WHERE user_id = ? ORDER BY updated_at DESC",
    )
    .bind(&session.user_id)
    .fetch_all(&state.db)
    .await?;
    let chats: Vec<Value> = rows
        .into_iter()
        .map(|(id, title, updated_at, size)| json!({ "id": id, "title": title, "updated_at": updated_at, "size": size }))
        .collect();
    Ok(Json(json!({ "chats": chats })))
}

pub async fn chat(
    State(state): State<AppState>,
    session: Session,
    Path(id): Path<String>,
) -> ApiResult<Json<Value>> {
    let row: Option<(String, i64, String)> =
        sqlx::query_as("SELECT title, updated_at, data FROM ai_chats WHERE user_id = ? AND id = ?")
            .bind(&session.user_id)
            .bind(&id)
            .fetch_optional(&state.db)
            .await?;
    let (title, updated_at, data) = row.ok_or_else(ApiError::not_found)?;
    let data: Value = serde_json::from_str(&data).map_err(ApiError::internal)?;
    Ok(Json(
        json!({ "id": id, "title": title, "updated_at": updated_at, "data": data }),
    ))
}

/// Saves a chat whole; it counts toward the account's storage.
pub async fn save_chat(
    State(state): State<AppState>,
    session: Session,
    Path(id): Path<String>,
    Json(chat): Json<SavedChat>,
) -> ApiResult<Json<Value>> {
    if id.is_empty() || id.len() > 64 || !id.chars().all(|c| c.is_ascii_alphanumeric() || c == '-')
    {
        return Err(ApiError::bad_request("bad_id"));
    }
    let title: String = chat.title.trim().chars().take(MAX_TITLE_CHARS).collect();
    let data = chat.data.to_string();
    let size = (data.len() + title.len()) as i64;
    let old: i64 = sqlx::query_scalar(
        "SELECT COALESCE((SELECT size FROM ai_chats WHERE user_id = ? AND id = ?), 0)",
    )
    .bind(&session.user_id)
    .bind(&id)
    .fetch_one(&state.db)
    .await?;
    let room = crate::sync::quota(&state, &session.user_id).await?
        - crate::sync::used_bytes(&state, &session.user_id).await?
        + old;
    if size > room {
        return Err(ApiError::new(
            StatusCode::INSUFFICIENT_STORAGE,
            "quota_exceeded",
        ));
    }
    let updated_at = now();
    sqlx::query(
        "INSERT INTO ai_chats (user_id, id, title, updated_at, data, size) VALUES (?, ?, ?, ?, ?, ?)
         ON CONFLICT (user_id, id) DO UPDATE SET title = excluded.title, updated_at = excluded.updated_at,
         data = excluded.data, size = excluded.size",
    )
    .bind(&session.user_id)
    .bind(&id)
    .bind(&title)
    .bind(updated_at)
    .bind(&data)
    .bind(size)
    .execute(&state.db)
    .await?;
    Ok(Json(json!({ "updated_at": updated_at, "size": size })))
}

pub async fn delete_chat(
    State(state): State<AppState>,
    session: Session,
    Path(id): Path<String>,
) -> ApiResult<StatusCode> {
    sqlx::query("DELETE FROM ai_chats WHERE user_id = ? AND id = ?")
        .bind(&session.user_id)
        .bind(&id)
        .execute(&state.db)
        .await?;
    Ok(StatusCode::NO_CONTENT)
}

/// Deletes chats nobody has touched in [CHAT_DAYS] days.
pub async fn collect_old_chats(state: &AppState) -> ApiResult<u64> {
    Ok(sqlx::query("DELETE FROM ai_chats WHERE updated_at < ?")
        .bind(now() - CHAT_DAYS * 86_400_000)
        .execute(&state.db)
        .await?
        .rows_affected())
}
