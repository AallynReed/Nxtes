use axum::Router;
use axum::body::Body;
use axum::http::{Request, StatusCode};
use http_body_util::BodyExt;
use nxtes_server::config::Config;
use nxtes_server::state::AppState;
use serde_json::{Value, json};
use sha2::{Digest, Sha256};
use tower::ServiceExt;

struct Server {
    app: Router,
    state: AppState,
    _dir: tempfile::TempDir,
}

impl Server {
    async fn new() -> Self {
        Self::with(|_| {}).await
    }

    async fn with(change: impl FnOnce(&mut Config)) -> Self {
        let dir = tempfile::tempdir().unwrap();
        let mut config = Config::for_tests(dir.path().to_path_buf());
        change(&mut config);
        let state = AppState::open(config).await.unwrap();
        Server {
            app: nxtes_server::app(state.clone()),
            state,
            _dir: dir,
        }
    }

    async fn call(
        &self,
        method: &str,
        uri: &str,
        token: Option<&str>,
        body: Option<Value>,
    ) -> (StatusCode, Value) {
        let mut req = Request::builder().method(method).uri(uri);
        if let Some(t) = token {
            req = req.header("authorization", format!("Bearer {t}"));
        }
        let req = match body {
            Some(b) => req
                .header("content-type", "application/json")
                .body(Body::from(b.to_string())),
            None => req.body(Body::empty()),
        }
        .unwrap();
        let res = self.app.clone().oneshot(req).await.unwrap();
        let status = res.status();
        let bytes = res.into_body().collect().await.unwrap().to_bytes();
        (
            status,
            serde_json::from_slice(&bytes).unwrap_or(Value::Null),
        )
    }

    async fn raw(
        &self,
        method: &str,
        uri: &str,
        token: &str,
        body: Vec<u8>,
    ) -> (StatusCode, Vec<u8>) {
        let req = Request::builder()
            .method(method)
            .uri(uri)
            .header("authorization", format!("Bearer {token}"))
            .body(Body::from(body))
            .unwrap();
        let res = self.app.clone().oneshot(req).await.unwrap();
        let status = res.status();
        (
            status,
            res.into_body().collect().await.unwrap().to_bytes().to_vec(),
        )
    }

    /// The token in the last mail sent, from its link.
    fn last_mail_token(&self) -> String {
        let outbox = self.state.mailer.outbox.lock().unwrap();
        let body = &outbox.last().expect("no mail").2;
        let link = body
            .lines()
            .find(|l| l.starts_with("http://nxtes.test/"))
            .expect("no link");
        link.rsplit('/').next().unwrap().to_string()
    }

    /// Registers, verifies and signs in; returns the access token.
    async fn signed_in(&self, email: &str) -> String {
        self.call(
            "POST",
            "/v1/auth/register",
            None,
            Some(json!({ "email": email, "password": "correct horse" })),
        )
        .await;
        let t = self.last_mail_token();
        assert_eq!(
            self.call("POST", "/v1/auth/verify", None, Some(json!({ "token": t })))
                .await
                .0,
            StatusCode::OK
        );
        let (status, body) = self
            .call(
                "POST",
                "/v1/auth/login",
                None,
                Some(
                    json!({ "email": email, "password": "correct horse", "device_name": "Tablet" }),
                ),
            )
            .await;
        assert_eq!(status, StatusCode::OK);
        body["access_token"].as_str().unwrap().to_string()
    }
}

fn sha(bytes: &[u8]) -> String {
    hex::encode(Sha256::digest(bytes))
}

#[tokio::test]
async fn accounts_need_a_confirmed_address_before_signing_in() {
    let s = Server::new().await;
    let (status, body) = s
        .call(
            "POST",
            "/v1/auth/register",
            None,
            Some(json!({ "email": "Ana@Example.com", "password": "correct horse" })),
        )
        .await;
    assert_eq!(status, StatusCode::CREATED);
    assert_eq!(body["verification_required"], true);
    let (status, body) = s
        .call(
            "POST",
            "/v1/auth/login",
            None,
            Some(json!({ "email": "ana@example.com", "password": "correct horse" })),
        )
        .await;
    assert_eq!(
        (status, body["error"].as_str()),
        (StatusCode::FORBIDDEN, Some("email_not_verified"))
    );

    let t = s.last_mail_token();
    assert_eq!(
        s.call("POST", "/v1/auth/verify", None, Some(json!({ "token": t })))
            .await
            .0,
        StatusCode::OK
    );
    assert_eq!(
        s.call("POST", "/v1/auth/verify", None, Some(json!({ "token": t })))
            .await
            .0,
        StatusCode::BAD_REQUEST
    );
    let (status, body) = s.call("POST", "/v1/auth/login", None, Some(json!({ "email": "ana@example.com", "password": "correct horse", "device_name": "Tablet" }))).await;
    assert_eq!(status, StatusCode::OK);
    let access = body["access_token"].as_str().unwrap();
    let (_, devices) = s.call("GET", "/v1/devices", Some(access), None).await;
    assert_eq!(devices["devices"][0]["name"], "Tablet");
    assert_eq!(devices["devices"][0]["current"], true);

    let (status, _) = s
        .call(
            "POST",
            "/v1/auth/register",
            None,
            Some(json!({ "email": "ana@example.com", "password": "another one" })),
        )
        .await;
    assert_eq!(status, StatusCode::CONFLICT);
    let (status, _) = s
        .call(
            "POST",
            "/v1/auth/login",
            None,
            Some(json!({ "email": "ana@example.com", "password": "wrong password" })),
        )
        .await;
    assert_eq!(status, StatusCode::UNAUTHORIZED);
}

#[tokio::test]
async fn refresh_rotates_tokens_and_logout_ends_the_device() {
    let s = Server::new().await;
    s.call(
        "POST",
        "/v1/auth/register",
        None,
        Some(json!({ "email": "bo@example.com", "password": "correct horse" })),
    )
    .await;
    let t = s.last_mail_token();
    s.call("POST", "/v1/auth/verify", None, Some(json!({ "token": t })))
        .await;
    let (_, login) = s
        .call(
            "POST",
            "/v1/auth/login",
            None,
            Some(json!({ "email": "bo@example.com", "password": "correct horse" })),
        )
        .await;
    let (status, fresh) = s
        .call(
            "POST",
            "/v1/auth/refresh",
            None,
            Some(json!({ "refresh_token": login["refresh_token"] })),
        )
        .await;
    assert_eq!(status, StatusCode::OK);
    assert_eq!(
        s.call("GET", "/v1/account", login["access_token"].as_str(), None)
            .await
            .0,
        StatusCode::UNAUTHORIZED
    );
    let access = fresh["access_token"].as_str().unwrap();
    assert_eq!(
        s.call("GET", "/v1/account", Some(access), None).await.0,
        StatusCode::OK
    );
    assert_eq!(
        s.call("POST", "/v1/auth/logout", Some(access), None)
            .await
            .0,
        StatusCode::NO_CONTENT
    );
    assert_eq!(
        s.call("GET", "/v1/account", Some(access), None).await.0,
        StatusCode::UNAUTHORIZED
    );
}

#[tokio::test]
async fn password_resets_sign_every_device_out() {
    let s = Server::new().await;
    let access = s.signed_in("cy@example.com").await;
    assert_eq!(
        s.call(
            "POST",
            "/v1/auth/password-reset",
            None,
            Some(json!({ "email": "cy@example.com" }))
        )
        .await
        .0,
        StatusCode::OK
    );
    let t = s.last_mail_token();
    let (status, _) = s
        .call(
            "POST",
            "/v1/auth/password-reset/confirm",
            None,
            Some(json!({ "token": t, "password": "short" })),
        )
        .await;
    assert_eq!(status, StatusCode::BAD_REQUEST);
    let t = {
        sqlx::query("DELETE FROM email_tokens")
            .execute(&s.state.db)
            .await
            .unwrap();
        s.call(
            "POST",
            "/v1/auth/password-reset",
            None,
            Some(json!({ "email": "cy@example.com" })),
        )
        .await;
        s.last_mail_token()
    };
    let (status, _) = s
        .call(
            "POST",
            "/v1/auth/password-reset/confirm",
            None,
            Some(json!({ "token": t, "password": "a new password" })),
        )
        .await;
    assert_eq!(status, StatusCode::OK);
    assert_eq!(
        s.call("GET", "/v1/account", Some(&access), None).await.0,
        StatusCode::UNAUTHORIZED
    );
    let (status, _) = s
        .call(
            "POST",
            "/v1/auth/login",
            None,
            Some(json!({ "email": "cy@example.com", "password": "a new password" })),
        )
        .await;
    assert_eq!(status, StatusCode::OK);
}

#[tokio::test]
async fn reset_mail_is_rate_limited_and_doesnt_reveal_accounts() {
    let s = Server::new().await;
    s.signed_in("di@example.com").await;
    let before = s.state.mailer.outbox.lock().unwrap().len();
    s.call(
        "POST",
        "/v1/auth/password-reset",
        None,
        Some(json!({ "email": "di@example.com" })),
    )
    .await;
    s.call(
        "POST",
        "/v1/auth/password-reset",
        None,
        Some(json!({ "email": "di@example.com" })),
    )
    .await;
    let (status, _) = s
        .call(
            "POST",
            "/v1/auth/password-reset",
            None,
            Some(json!({ "email": "nobody@example.com" })),
        )
        .await;
    assert_eq!(status, StatusCode::OK);
    assert_eq!(s.state.mailer.outbox.lock().unwrap().len(), before + 1);
}

#[tokio::test]
async fn email_changes_wait_for_the_new_address() {
    let s = Server::new().await;
    let access = s.signed_in("ed@example.com").await;
    let (status, _) = s
        .call(
            "POST",
            "/v1/account/email",
            Some(&access),
            Some(json!({ "email": "ed@new.example", "password": "correct horse" })),
        )
        .await;
    assert_eq!(status, StatusCode::ACCEPTED);
    let (_, account) = s.call("GET", "/v1/account", Some(&access), None).await;
    assert_eq!(account["email"], "ed@example.com");
    let t = s.last_mail_token();
    assert_eq!(
        s.call(
            "POST",
            "/v1/auth/email/confirm",
            None,
            Some(json!({ "token": t }))
        )
        .await
        .0,
        StatusCode::OK
    );
    let (_, account) = s.call("GET", "/v1/account", Some(&access), None).await;
    assert_eq!(account["email"], "ed@new.example");
}

#[tokio::test]
async fn blobs_are_checked_against_their_hash_and_the_quota() {
    let s = Server::with(|c| c.default_quota_bytes = 10).await;
    let access = s.signed_in("fe@example.com").await;
    let data = b"page data".to_vec();
    let hash = sha(&data);
    let (_, missing) = s
        .call(
            "POST",
            "/v1/blobs/missing",
            Some(&access),
            Some(json!({ "hashes": [hash] })),
        )
        .await;
    assert_eq!(missing["missing"][0], hash.as_str());
    assert_eq!(
        s.raw(
            "PUT",
            &format!("/v1/blobs/{}", sha(b"other")),
            &access,
            data.clone()
        )
        .await
        .0,
        StatusCode::BAD_REQUEST
    );
    assert_eq!(
        s.raw("PUT", &format!("/v1/blobs/{hash}"), &access, data.clone())
            .await
            .0,
        StatusCode::CREATED
    );
    let (status, back) = s
        .raw("GET", &format!("/v1/blobs/{hash}"), &access, vec![])
        .await;
    assert_eq!((status, back), (StatusCode::OK, data.clone()));
    let (_, usage) = s.call("GET", "/v1/usage", Some(&access), None).await;
    assert_eq!(usage["used"], 9);
    let more = b"too much".to_vec();
    assert_eq!(
        s.raw("PUT", &format!("/v1/blobs/{}", sha(&more)), &access, more)
            .await
            .0,
        StatusCode::INSUFFICIENT_STORAGE
    );

    let other = s.signed_in("gi@example.com").await;
    assert_eq!(
        s.raw("GET", &format!("/v1/blobs/{hash}"), &other, vec![])
            .await
            .0,
        StatusCode::NOT_FOUND
    );
}

#[tokio::test]
async fn documents_move_by_revision_and_conflicts_return_the_servers_copy() {
    let s = Server::new().await;
    let access = s.signed_in("ha@example.com").await;
    let page = b"ink".to_vec();
    let hash = sha(&page);
    let (status, body) = s
        .call(
            "PUT",
            "/v1/documents/doc-1",
            Some(&access),
            Some(json!({ "base_revision": 0, "body": { "title": "Notes", "blobs": [hash] } })),
        )
        .await;
    assert_eq!(
        (status, body["error"].as_str()),
        (StatusCode::BAD_REQUEST, Some("missing_blobs"))
    );
    s.raw("PUT", &format!("/v1/blobs/{hash}"), &access, page)
        .await;
    let (status, body) = s
        .call(
            "PUT",
            "/v1/documents/doc-1",
            Some(&access),
            Some(json!({ "base_revision": 0, "body": { "title": "Notes", "blobs": [hash] } })),
        )
        .await;
    assert_eq!(
        (status, body["revision"].as_i64()),
        (StatusCode::OK, Some(1))
    );

    let (status, body) = s
        .call(
            "PUT",
            "/v1/documents/doc-1",
            Some(&access),
            Some(json!({ "base_revision": 0, "body": { "title": "Other" } })),
        )
        .await;
    assert_eq!(status, StatusCode::CONFLICT);
    assert_eq!(body["item"]["body"]["title"], "Notes");
    assert_eq!(body["item"]["revision"], 1);

    s.call(
        "PUT",
        "/v1/folders/f-1",
        Some(&access),
        Some(json!({ "base_revision": 0, "body": { "name": "Class" } })),
    )
    .await;
    let (_, library) = s.call("GET", "/v1/library", Some(&access), None).await;
    assert_eq!(library["items"].as_array().unwrap().len(), 2);
    let cursor = library["cursor"].as_i64().unwrap();

    let (status, _) = s
        .call(
            "DELETE",
            "/v1/documents/doc-1?base_revision=1",
            Some(&access),
            None,
        )
        .await;
    assert_eq!(status, StatusCode::OK);
    let (_, changes) = s
        .call(
            "GET",
            &format!("/v1/changes?since={cursor}"),
            Some(&access),
            None,
        )
        .await;
    assert_eq!(changes["items"][0]["id"], "doc-1");
    assert_eq!(changes["items"][0]["deleted"], true);
    let (_, library) = s.call("GET", "/v1/library", Some(&access), None).await;
    assert_eq!(library["items"].as_array().unwrap().len(), 1);
}

#[tokio::test]
async fn unreferenced_blobs_are_collected_after_the_grace_time() {
    let s = Server::new().await;
    let access = s.signed_in("io@example.com").await;
    let kept = b"kept".to_vec();
    let loose = b"loose".to_vec();
    s.raw(
        "PUT",
        &format!("/v1/blobs/{}", sha(&kept)),
        &access,
        kept.clone(),
    )
    .await;
    s.raw(
        "PUT",
        &format!("/v1/blobs/{}", sha(&loose)),
        &access,
        loose.clone(),
    )
    .await;
    s.call(
        "PUT",
        "/v1/documents/d",
        Some(&access),
        Some(json!({ "base_revision": 0, "body": { "blobs": [sha(&kept)] } })),
    )
    .await;
    assert_eq!(
        nxtes_server::sync::collect_all_blobs(&s.state)
            .await
            .unwrap(),
        0
    );
    sqlx::query("UPDATE blobs SET created_at = 0")
        .execute(&s.state.db)
        .await
        .unwrap();
    assert_eq!(
        nxtes_server::sync::collect_all_blobs(&s.state)
            .await
            .unwrap(),
        1
    );
    assert_eq!(
        s.raw("GET", &format!("/v1/blobs/{}", sha(&kept)), &access, vec![])
            .await
            .0,
        StatusCode::OK
    );
    assert_eq!(
        s.raw(
            "GET",
            &format!("/v1/blobs/{}", sha(&loose)),
            &access,
            vec![]
        )
        .await
        .0,
        StatusCode::NOT_FOUND
    );
}

#[tokio::test]
async fn device_limits_and_account_deletion() {
    let s = Server::with(|c| c.max_devices = 1).await;
    s.signed_in("jo@example.com").await;
    let (status, body) = s
        .call(
            "POST",
            "/v1/auth/login",
            None,
            Some(json!({ "email": "jo@example.com", "password": "correct horse" })),
        )
        .await;
    assert_eq!(
        (status, body["error"].as_str()),
        (StatusCode::FORBIDDEN, Some("device_limit"))
    );

    let s = Server::new().await;
    let access = s.signed_in("ka@example.com").await;
    let (status, _) = s
        .call(
            "DELETE",
            "/v1/account",
            Some(&access),
            Some(json!({ "password": "wrong password" })),
        )
        .await;
    assert_eq!(status, StatusCode::UNAUTHORIZED);
    let (status, _) = s
        .call(
            "DELETE",
            "/v1/account",
            Some(&access),
            Some(json!({ "password": "correct horse" })),
        )
        .await;
    assert_eq!(status, StatusCode::NO_CONTENT);
    let (status, _) = s
        .call(
            "POST",
            "/v1/auth/login",
            None,
            Some(json!({ "email": "ka@example.com", "password": "correct horse" })),
        )
        .await;
    assert_eq!(status, StatusCode::UNAUTHORIZED);
}

#[tokio::test]
async fn accounts_can_be_deleted_from_the_web_page() {
    let s = Server::new().await;
    s.signed_in("mo@example.com").await;
    let submit = |body: &'static str| {
        let req = Request::post("/delete-account")
            .header("content-type", "application/x-www-form-urlencoded")
            .body(Body::from(body))
            .unwrap();
        let app = s.app.clone();
        async move {
            let res = app.oneshot(req).await.unwrap();
            String::from_utf8(res.into_body().collect().await.unwrap().to_bytes().to_vec()).unwrap()
        }
    };
    assert!(
        submit("email=mo%40example.com&password=wrong+password&confirm=on")
            .await
            .contains("don't match")
    );
    assert!(
        submit("email=mo%40example.com&password=correct+horse")
            .await
            .contains("Tick the box")
    );
    assert!(
        submit("email=MO%40example.com&password=correct+horse&confirm=on")
            .await
            .contains("Account deleted")
    );
    let (status, _) = s
        .call(
            "POST",
            "/v1/auth/login",
            None,
            Some(json!({ "email": "mo@example.com", "password": "correct horse" })),
        )
        .await;
    assert_eq!(status, StatusCode::UNAUTHORIZED);
    for uri in ["/privacy", "/privacy/pt", "/delete-account"] {
        let res = s
            .app
            .clone()
            .oneshot(Request::get(uri).body(Body::empty()).unwrap())
            .await
            .unwrap();
        assert_eq!(res.status(), StatusCode::OK, "{uri}");
    }
}

#[tokio::test]
async fn emailed_links_open_pages_that_need_a_click() {
    let s = Server::new().await;
    s.call(
        "POST",
        "/v1/auth/register",
        None,
        Some(json!({ "email": "lu@example.com", "password": "correct horse" })),
    )
    .await;
    let t = s.last_mail_token();
    let req = Request::get(format!("/verify/{t}"))
        .body(Body::empty())
        .unwrap();
    let res = s.app.clone().oneshot(req).await.unwrap();
    assert_eq!(res.status(), StatusCode::OK);
    let (status, _) = s
        .call(
            "POST",
            "/v1/auth/login",
            None,
            Some(json!({ "email": "lu@example.com", "password": "correct horse" })),
        )
        .await;
    assert_eq!(status, StatusCode::FORBIDDEN);
    let req = Request::post(format!("/verify/{t}"))
        .body(Body::empty())
        .unwrap();
    let res = s.app.clone().oneshot(req).await.unwrap();
    let page =
        String::from_utf8(res.into_body().collect().await.unwrap().to_bytes().to_vec()).unwrap();
    assert!(page.contains("Address confirmed"));
}

#[tokio::test]
async fn shared_pdfs_open_by_link_until_removed_or_expired() {
    let s = Server::new().await;
    let t = s.signed_in("ana@example.com").await;
    let pdf = b"%PDF-1.4 pretend".to_vec();

    let (status, _) = s
        .raw("POST", "/v1/shares?title=Notes", &t, b"hello".to_vec())
        .await;
    assert_eq!(status, StatusCode::BAD_REQUEST);
    let (status, _) = s.call("POST", "/v1/shares", None, None).await;
    assert_eq!(status, StatusCode::UNAUTHORIZED);

    let (status, body) = s
        .raw("POST", "/v1/shares?title=My%20%3Cnotes%3E", &t, pdf.clone())
        .await;
    assert_eq!(status, StatusCode::CREATED);
    let share: Value = serde_json::from_slice(&body).unwrap();
    let url = share["url"].as_str().unwrap();
    let path = url.strip_prefix("http://nxtes.test").unwrap().to_string();
    assert!(path.starts_with("/s/"));

    let (status, page) = s.raw("GET", &path, "", vec![]).await;
    assert_eq!(status, StatusCode::OK);
    let page = String::from_utf8(page).unwrap();
    assert!(page.contains("My &lt;notes&gt;"));
    assert!(page.contains("pdf.min.mjs"));
    let (status, file) = s.raw("GET", &format!("{path}/file.pdf"), "", vec![]).await;
    assert_eq!(status, StatusCode::OK);
    assert_eq!(file, pdf);

    let (_, list) = s.call("GET", "/v1/shares", Some(&t), None).await;
    assert_eq!(list["shares"][0]["views"], 1);
    assert_eq!(list["shares"][0]["url"], url);
    let (_, usage) = s.call("GET", "/v1/usage", Some(&t), None).await;
    assert_eq!(usage["used"], pdf.len());

    let id = share["id"].as_str().unwrap();
    let (status, _) = s
        .call("DELETE", &format!("/v1/shares/{id}"), Some(&t), None)
        .await;
    assert_eq!(status, StatusCode::NO_CONTENT);
    assert_eq!(
        s.raw("GET", &path, "", vec![]).await.0,
        StatusCode::NOT_FOUND
    );

    let (_, body) = s
        .raw("POST", "/v1/shares?title=Soon&days=1", &t, pdf.clone())
        .await;
    let share: Value = serde_json::from_slice(&body).unwrap();
    let path = share["url"]
        .as_str()
        .unwrap()
        .strip_prefix("http://nxtes.test")
        .unwrap()
        .to_string();
    sqlx::query("UPDATE shares SET expires_at = 1")
        .execute(&s.state.db)
        .await
        .unwrap();
    assert_eq!(
        s.raw("GET", &path, "", vec![]).await.0,
        StatusCode::NOT_FOUND
    );
    assert_eq!(
        nxtes_server::shares::collect_expired(&s.state)
            .await
            .unwrap(),
        1
    );
    let (_, list) = s.call("GET", "/v1/shares", Some(&t), None).await;
    assert_eq!(list["shares"].as_array().unwrap().len(), 0);
}

#[tokio::test]
async fn earlier_versions_are_kept_and_can_be_restored() {
    let s = Server::new().await;
    let t = s.signed_in("ana@example.com").await;
    let old = b"old picture".to_vec();
    s.raw("PUT", &format!("/v1/blobs/{}", sha(&old)), &t, old.clone())
        .await;
    let first = json!({ "document": { "title": "Draft" }, "blobs": [sha(&old)] });
    s.call(
        "PUT",
        "/v1/documents/d",
        Some(&t),
        Some(json!({ "base_revision": 0, "body": first })),
    )
    .await;
    s.call(
        "PUT",
        "/v1/documents/d",
        Some(&t),
        Some(json!({ "base_revision": 1, "body": { "document": { "title": "Final" }, "blobs": [] } })),
    )
    .await;

    let (_, history) = s
        .call("GET", "/v1/documents/d/history", Some(&t), None)
        .await;
    assert_eq!(history["current"]["revision"], 2);
    assert_eq!(history["versions"][0]["revision"], 1);
    assert_eq!(history["versions"][0]["title"], "Draft");

    sqlx::query("UPDATE blobs SET created_at = 0")
        .execute(&s.state.db)
        .await
        .unwrap();
    assert_eq!(
        nxtes_server::sync::collect_all_blobs(&s.state)
            .await
            .unwrap(),
        0
    );

    let (status, restored) = s
        .call(
            "POST",
            "/v1/documents/d/restore",
            Some(&t),
            Some(json!({ "revision": 1 })),
        )
        .await;
    assert_eq!(status, StatusCode::OK);
    assert_eq!(restored["revision"], 3);
    let (_, library) = s.call("GET", "/v1/library", Some(&t), None).await;
    assert_eq!(library["items"][0]["body"]["document"]["title"], "Draft");
    let (_, history) = s
        .call("GET", "/v1/documents/d/history", Some(&t), None)
        .await;
    assert_eq!(history["versions"].as_array().unwrap().len(), 2);
}

#[tokio::test]
async fn deleted_documents_come_back_until_their_history_expires() {
    let s = Server::new().await;
    let t = s.signed_in("ana@example.com").await;
    let pic = b"picture".to_vec();
    s.raw("PUT", &format!("/v1/blobs/{}", sha(&pic)), &t, pic.clone())
        .await;
    s.call(
        "PUT",
        "/v1/documents/d",
        Some(&t),
        Some(json!({ "base_revision": 0, "body": { "document": { "title": "Notes" }, "blobs": [sha(&pic)] } })),
    )
    .await;
    s.call("DELETE", "/v1/documents/d?base_revision=1", Some(&t), None)
        .await;

    let (_, deleted) = s.call("GET", "/v1/deleted", Some(&t), None).await;
    assert_eq!(deleted["items"][0]["title"], "Notes");
    assert_eq!(deleted["items"][0]["revision"], 1);
    sqlx::query("UPDATE blobs SET created_at = 0")
        .execute(&s.state.db)
        .await
        .unwrap();
    assert_eq!(
        nxtes_server::sync::collect_all_blobs(&s.state)
            .await
            .unwrap(),
        0
    );

    let out = nxtes_server::admin::run(
        &s.state,
        nxtes_server::admin::Admin::Restore {
            email: "ana@example.com".into(),
            id: "d".into(),
            revision: None,
        },
    )
    .await
    .unwrap();
    assert!(out.contains("revision 3"), "{out}");
    let (status, _) = s
        .raw("GET", &format!("/v1/blobs/{}", sha(&pic)), &t, vec![])
        .await;
    assert_eq!(status, StatusCode::OK);

    s.call("DELETE", "/v1/documents/d?base_revision=3", Some(&t), None)
        .await;
    sqlx::query("UPDATE item_history SET replaced_at = 0")
        .execute(&s.state.db)
        .await
        .unwrap();
    assert_eq!(
        nxtes_server::sync::collect_all_blobs(&s.state)
            .await
            .unwrap(),
        1
    );
    let (_, deleted) = s.call("GET", "/v1/deleted", Some(&t), None).await;
    assert_eq!(deleted["items"].as_array().unwrap().len(), 0);
}

#[tokio::test]
async fn backup_writes_a_consistent_copy_of_the_database() {
    let s = Server::new().await;
    s.signed_in("ana@example.com").await;
    let dir = tempfile::tempdir().unwrap();
    let path = dir.path().join("copy.db");
    nxtes_server::admin::run(
        &s.state,
        nxtes_server::admin::Admin::Backup {
            path: path.display().to_string(),
        },
    )
    .await
    .unwrap();
    assert!(std::fs::metadata(&path).unwrap().len() > 0);
    assert!(
        nxtes_server::admin::run(
            &s.state,
            nxtes_server::admin::Admin::Backup {
                path: path.display().to_string()
            }
        )
        .await
        .is_err()
    );
}

#[tokio::test]
async fn sqlite_keeps_temp_files_in_memory() {
    let s = Server::new().await;
    for _ in 0..3 {
        let mode: i64 = sqlx::query_scalar("PRAGMA temp_store")
            .fetch_one(&s.state.db)
            .await
            .unwrap();
        assert_eq!(mode, 2);
    }
}

/// A stand-in for Claude that answers with a short event stream and keeps what it was sent.
async fn fake_claude() -> (
    String,
    std::sync::Arc<std::sync::Mutex<Vec<(String, Value)>>>,
) {
    let seen = std::sync::Arc::new(std::sync::Mutex::new(Vec::new()));
    let kept = seen.clone();
    let app = Router::new().route(
        "/v1/messages",
        axum::routing::post(
            move |headers: axum::http::HeaderMap, body: axum::Json<Value>| async move {
                let key = headers["x-api-key"].to_str().unwrap().to_string();
                kept.lock().unwrap().push((key, body.0));
                (
                    [("content-type", "text/event-stream")],
                    "event: message_stop\ndata: {\"type\":\"message_stop\"}\n\n",
                )
            },
        ),
    );
    let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
    let url = format!("http://{}", listener.local_addr().unwrap());
    tokio::spawn(async move { axum::serve(listener, app).await.unwrap() });
    (url, seen)
}

#[tokio::test]
async fn ai_chat_goes_through_the_servers_key_and_daily_limit() {
    let (url, seen) = fake_claude().await;
    let off = Server::new().await;
    let token = off.signed_in("a@example.com").await;
    let chat = json!({
        "system": "Help.",
        "messages": [{ "role": "user", "content": "Hi" }],
        "tools": [{ "name": "go_to_page", "description": "Turns the page.", "input_schema": { "type": "object" } }],
    });
    assert_eq!(
        off.call("POST", "/v1/ai/messages", Some(&token), Some(chat.clone()))
            .await
            .0,
        StatusCode::SERVICE_UNAVAILABLE
    );

    let s = Server::with(|c| {
        c.anthropic_api_key = Some("sk-test".into());
        c.anthropic_url = url;
        c.ai_daily_requests = 2;
        c.ai_emails = vec!["b@example.com".into()];
    })
    .await;
    let other = s.signed_in("c@example.com").await;
    assert_eq!(
        s.call("GET", "/v1/ai/access", Some(&other), None).await.1["allowed"],
        false
    );
    assert_eq!(
        s.call("POST", "/v1/ai/messages", Some(&other), Some(chat.clone()))
            .await
            .1["error"],
        "ai_not_allowed"
    );
    assert_eq!(
        s.call("POST", "/v1/ai/messages", None, Some(chat.clone()))
            .await
            .0,
        StatusCode::UNAUTHORIZED
    );
    let token = s.signed_in("b@example.com").await;
    let (status, body) = s
        .raw(
            "POST",
            "/v1/ai/messages",
            &token,
            chat.to_string().into_bytes(),
        )
        .await;
    assert_eq!(status, StatusCode::UNSUPPORTED_MEDIA_TYPE, "{body:?}");
    let req = Request::builder()
        .method("POST")
        .uri("/v1/ai/messages")
        .header("authorization", format!("Bearer {token}"))
        .header("content-type", "application/json")
        .body(Body::from(chat.to_string()))
        .unwrap();
    let res = s.app.clone().oneshot(req).await.unwrap();
    assert_eq!(res.status(), StatusCode::OK);
    assert_eq!(res.headers()["content-type"], "text/event-stream");
    let text = res.into_body().collect().await.unwrap().to_bytes();
    assert!(String::from_utf8_lossy(&text).contains("message_stop"));
    {
        let seen = seen.lock().unwrap();
        let (key, sent) = &seen[0];
        assert_eq!(key, "sk-test");
        assert_eq!(sent["model"], "claude-sonnet-5-5");
        assert_eq!(sent["stream"], true);
        assert_eq!(sent["tools"][0]["name"], "go_to_page");
    }

    let server_tool = json!({
        "system": "Help.",
        "messages": [{ "role": "user", "content": "Hi" }],
        "tools": [{ "type": "web_search_20260209", "name": "web_search" }],
    });
    assert_eq!(
        s.call("POST", "/v1/ai/messages", Some(&token), Some(server_tool))
            .await
            .0,
        StatusCode::BAD_REQUEST
    );
    assert_eq!(
        s.call("POST", "/v1/ai/messages", Some(&token), Some(chat.clone()))
            .await
            .0,
        StatusCode::OK
    );
    let (status, body) = s
        .call("POST", "/v1/ai/messages", Some(&token), Some(chat))
        .await;
    assert_eq!(status, StatusCode::FORBIDDEN);
    assert_eq!(body["error"], "ai_limit");
}

#[tokio::test]
async fn ai_chat_takes_one_of_the_allowed_models() {
    let (url, seen) = fake_claude().await;
    let s = Server::with(|c| {
        c.anthropic_api_key = Some("sk-test".into());
        c.anthropic_url = url;
        c.ai_emails = vec!["a@example.com".into()];
    })
    .await;
    let token = s.signed_in("a@example.com").await;
    let chat = |model: &str| {
        json!({
            "system": "Help.",
            "messages": [{ "role": "user", "content": "Hi" }],
            "model": model,
        })
    };
    for model in ["claude-opus-5-5", "claude-haiku-5-5"] {
        let (status, _) = s
            .call("POST", "/v1/ai/messages", Some(&token), Some(chat(model)))
            .await;
        assert_eq!(status, StatusCode::OK, "{model}");
    }
    let (status, body) = s
        .call(
            "POST",
            "/v1/ai/messages",
            Some(&token),
            Some(chat("claude-fable-5-2")),
        )
        .await;
    assert_eq!(status, StatusCode::BAD_REQUEST);
    assert_eq!(body["error"], "bad_model");
    let seen = seen.lock().unwrap();
    assert_eq!(seen.len(), 2);
    assert_eq!(seen[0].1["model"], "claude-opus-5-5");
    assert_eq!(seen[0].1["fallbacks"], "default");
    assert_eq!(seen[1].1["model"], "claude-haiku-5-5");
    assert!(seen[1].1.get("fallbacks").is_none());
}

#[tokio::test]
async fn ai_chats_are_saved_per_account_count_as_storage_and_expire() {
    let s = Server::with(|c| c.default_quota_bytes = 2000).await;
    let a = s.signed_in("a@example.com").await;
    let b = s.signed_in("b@example.com").await;
    let data = json!({ "history": [{ "role": "user", "content": "Olá" }], "items": [] });
    let (status, saved) = s
        .call(
            "PUT",
            "/v1/ai/chats/chat-1",
            Some(&a),
            Some(json!({ "title": "Eixo cortado", "data": data })),
        )
        .await;
    assert_eq!(status, StatusCode::OK);
    let size = saved["size"].as_i64().unwrap();
    assert!(size > 0);
    assert_eq!(
        s.call("GET", "/v1/usage", Some(&a), None).await.1["used"],
        size
    );

    let list = s.call("GET", "/v1/ai/chats", Some(&a), None).await.1;
    assert_eq!(list["chats"][0]["title"], "Eixo cortado");
    assert_eq!(
        s.call("GET", "/v1/ai/chats/chat-1", Some(&a), None).await.1["data"],
        data
    );
    assert_eq!(
        s.call("GET", "/v1/ai/chats/chat-1", Some(&b), None).await.0,
        StatusCode::NOT_FOUND
    );
    assert_eq!(
        s.call("GET", "/v1/ai/chats", Some(&b), None).await.1["chats"],
        json!([])
    );

    let big = json!({ "title": "Grande", "data": "x".repeat(3000) });
    assert_eq!(
        s.call("PUT", "/v1/ai/chats/chat-2", Some(&a), Some(big))
            .await
            .1["error"],
        "quota_exceeded"
    );
    assert_eq!(
        s.call(
            "PUT",
            "/v1/ai/chats/bad.id",
            Some(&a),
            Some(json!({ "title": "x", "data": {} }))
        )
        .await
        .0,
        StatusCode::BAD_REQUEST
    );

    assert_eq!(
        s.call("DELETE", "/v1/ai/chats/chat-1", Some(&a), None)
            .await
            .0,
        StatusCode::NO_CONTENT
    );
    assert_eq!(
        s.call("GET", "/v1/usage", Some(&a), None).await.1["used"],
        0
    );

    s.call(
        "PUT",
        "/v1/ai/chats/old",
        Some(&a),
        Some(json!({ "title": "Velho", "data": {} })),
    )
    .await;
    s.call(
        "PUT",
        "/v1/ai/chats/new",
        Some(&a),
        Some(json!({ "title": "Novo", "data": {} })),
    )
    .await;
    sqlx::query("UPDATE ai_chats SET updated_at = 0 WHERE id = 'old'")
        .execute(&s.state.db)
        .await
        .unwrap();
    assert_eq!(
        nxtes_server::ai::collect_old_chats(&s.state).await.unwrap(),
        1
    );
    let left = s.call("GET", "/v1/ai/chats", Some(&a), None).await.1;
    assert_eq!(left["chats"].as_array().unwrap().len(), 1);
    assert_eq!(left["chats"][0]["id"], "new");
}
