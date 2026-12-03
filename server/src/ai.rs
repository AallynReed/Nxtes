use crate::error::{ApiError, ApiResult};
use crate::state::{AppState, Session};
use crate::util::now;
use axum::Json;
use axum::body::Body;
use axum::extract::State;
use axum::http::{StatusCode, header};
use axum::response::Response;
use serde::Deserialize;
use serde_json::{Value, json};

pub const DEFAULT_MODEL: &str = "claude-sonnet-5-5";
const MAX_TOKENS: u32 = 16000;
const MAX_TOOLS: usize = 64;
const MAX_SYSTEM_CHARS: usize = 20_000;

#[derive(Deserialize)]
pub struct Chat {
    system: String,
    messages: Vec<Value>,
    #[serde(default)]
    tools: Vec<Value>,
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
    let body = json!({
        "model": state.config.ai_model,
        "max_tokens": MAX_TOKENS,
        "stream": true,
        "system": chat.system,
        "messages": chat.messages,
        "tools": chat.tools,
        "output_config": { "effort": "medium" },
        "cache_control": { "type": "ephemeral" },
        "fallbacks": "default",
    });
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
