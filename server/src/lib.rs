pub mod admin;
pub mod ai;
pub mod auth;
pub mod config;
pub mod error;
pub mod history;
pub mod mail;
pub mod pages;
mod privacy;
pub mod shares;
pub mod state;
pub mod sync;
pub mod util;

use axum::Router;
use axum::extract::DefaultBodyLimit;
use axum::routing::{delete, get, post, put};
use state::AppState;

const AI_BODY_LIMIT: usize = 16 * 1024 * 1024;

/// Every route; see docs/plan.md for the API.
pub fn app(state: AppState) -> Router {
    let blob_limit = state.config.max_blob_bytes;
    let assets = state.config.assets_dir.clone();
    let router = Router::new()
        .route("/", get(pages::home))
        .route("/healthz", get(|| async { "ok" }))
        .route("/privacy", get(pages::privacy))
        .route("/privacy/pt", get(pages::privacy_pt))
        .route(
            "/delete-account",
            get(pages::delete_page).post(pages::delete_submit),
        )
        .route("/v1/auth/register", post(auth::register))
        .route("/v1/auth/login", post(auth::login))
        .route("/v1/auth/refresh", post(auth::refresh))
        .route("/v1/auth/logout", post(auth::logout))
        .route("/v1/auth/verify", post(auth::verify))
        .route(
            "/v1/auth/resend-verification",
            post(auth::resend_verification),
        )
        .route(
            "/v1/auth/password-reset",
            post(auth::request_password_reset),
        )
        .route(
            "/v1/auth/password-reset/confirm",
            post(auth::confirm_password_reset),
        )
        .route("/v1/auth/email/confirm", post(auth::confirm_email))
        .route(
            "/v1/account",
            get(auth::account).delete(auth::delete_account),
        )
        .route("/v1/account/email", post(auth::change_email))
        .route("/v1/devices", get(auth::devices))
        .route("/v1/devices/{id}", delete(auth::remove_device))
        .route("/v1/usage", get(sync::usage))
        .route("/v1/blobs/missing", post(sync::missing_blobs))
        .route(
            "/v1/blobs/{sha256}",
            put(sync::put_blob)
                .get(sync::get_blob)
                .layer(DefaultBodyLimit::max(blob_limit)),
        )
        .route(
            "/v1/shares",
            post(shares::create)
                .get(shares::list)
                .layer(DefaultBodyLimit::max(blob_limit)),
        )
        .route("/v1/shares/{id}", delete(shares::remove))
        .route("/s/{token}", get(shares::view))
        .route("/s/{token}/file.pdf", get(shares::file))
        .route("/v1/ai/access", get(ai::access))
        .route(
            "/v1/ai/messages",
            post(ai::messages).layer(DefaultBodyLimit::max(AI_BODY_LIMIT)),
        )
        .route("/v1/ai/chats", get(ai::chats))
        .route(
            "/v1/ai/chats/{id}",
            get(ai::chat)
                .put(ai::save_chat)
                .delete(ai::delete_chat)
                .layer(DefaultBodyLimit::max(AI_BODY_LIMIT)),
        )
        .route("/v1/library", get(sync::library))
        .route("/v1/changes", get(sync::changes))
        .route("/v1/events", get(sync::events))
        .route(
            "/v1/documents/{id}",
            put(sync::put_document).delete(sync::delete_document),
        )
        .route(
            "/v1/folders/{id}",
            put(sync::put_folder).delete(sync::delete_folder),
        )
        .route(
            "/v1/documents/{id}/history",
            get(history::document_versions),
        )
        .route("/v1/folders/{id}/history", get(history::folder_versions))
        .route(
            "/v1/documents/{id}/restore",
            post(history::restore_document),
        )
        .route("/v1/folders/{id}/restore", post(history::restore_folder))
        .route("/v1/deleted", get(history::deleted))
        .route(
            "/verify/{token}",
            get(pages::verify_page).post(pages::verify_submit),
        )
        .route(
            "/reset/{token}",
            get(pages::reset_page).post(pages::reset_submit),
        )
        .route(
            "/confirm-email/{token}",
            get(pages::confirm_email_page).post(pages::confirm_email_submit),
        )
        .layer(DefaultBodyLimit::max(4 * 1024 * 1024))
        .layer(tower_http::trace::TraceLayer::new_for_http())
        .with_state(state);
    match assets {
        Some(dir) => router.nest_service("/assets", tower_http::services::ServeDir::new(dir)),
        None => router,
    }
}
