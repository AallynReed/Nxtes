# Google Drive as a sync backend: feasibility and plan

Status: study, nothing built. Written against the 1.4.1 code (Dec 2026).

**Question.** Can a user keep their library in their own Google Drive instead of on a Nxtes server?
This would be the storage counterpart of the planned 1.5.0 bring-your-own-key AI mode. With both,
Nxtes could run with no Nxtes server at all.

**Short answer.** It's feasible for sync between one person's devices.

- Use the hidden app data folder with the non-sensitive `drive.appdata` scope.
- Talk to the Drive REST API through the OkHttp client the app already has.
- Detect conflicts on the client, since Drive has no compare-and-swap.

Some things are lost: share links, live push and the device list. Two costs are real:

- It needs Google Play services, a second closed-source dependency after ML Kit.
- Conflict detection becomes the app's job, and that is the hard part.

## 1. What the server provides today

| Capability | Where | Drive can replace it? |
|---|---|---|
| Auth: accounts, devices, tokens (`users`, `devices`, `sessions`) | `server/src/auth.rs` | **Yes.** Google authorization replaces it. No Nxtes account is needed. |
| Content-addressed blobs (pages, PDFs, audio, fonts) with hash check | `sync.rs` `put_blob`/`get_blob`/`missing_blobs` | **Yes.** One Drive file per SHA-256. The client checks the hash on download, as `SyncClient.getBlob` already does. |
| Items: folder and document manifests with `revision` and per-user `seq` | `sync.rs` `write_item`, `items` table | **Yes, but differently.** Each revision is stored as an immutable file (§4). |
| Conflict arbitration: a stale `base_revision` gets a 409 with the server's copy | `sync.rs` `write_item` | **Only partly.** Drive has no conditional write, so conflicts are detected after the fact (§4.3). |
| Change feed (`/v1/changes?since=seq`) | `sync.rs` `changes` | **Yes.** Drive's `changes.list` with `spaces=appDataFolder`. |
| Live push (`/v1/events` SSE) | `sync.rs` `events` | **No.** Drive's `changes.watch` delivers to an HTTPS webhook, which means a server. Polling replaces it. |
| Version history (30 days) and deleted items | `history.rs`, `item_history` | **Yes, on the client.** Old manifests are kept as files (§4.5). |
| Quota and usage | `sync.rs` `quota`/`used_bytes` | **Becomes the user's own Drive quota.** A full Drive returns a 403 error. |
| Blob garbage collection with a 1 h grace (`BLOB_GRACE_MS`) | `sync.rs` `collect_blobs` | **Yes, on the client.** It needs care (§4.6). |
| Share links: a public PDF viewer at `/s/{token}` | `shares.rs` | **No** from the app data folder, whose files can't be shared. See §6. |
| AI chat storage (90-day expiry) | `ai.rs` `ai_chats` | **Yes.** One JSON file per chat, pruned by the client. |
| AI proxy holding the Anthropic key | `ai.rs` `messages` | Not a storage concern. 1.5.0 bring-your-own-key covers it. |

Nxtes has no sharing between accounts: "shares" are public PDF links. So Drive mode loses no
collaboration feature, only public links.

## 2. Drive API approach on Android

### 2.1 Where the files live

| | App data folder (`drive.appdata`) | Visible folder (`drive.file`) |
|---|---|---|
| Visible to the user | No. Hidden from the user and from other apps ([appdata guide][appdata]). | Yes, in My Drive. |
| Scope class | Non-sensitive ([scopes][scopes]) | Non-sensitive ([scopes][scopes]) |
| Can share files | No (`notSupportedForAppDataFolderFiles`) | Yes |
| Can trash | No. A delete is permanent. | Yes |
| User can break the layout | Only by deleting all hidden app data | Easily: renaming, moving or deleting files |

**Recommendation: the app data folder.** The sync layout is internal: thousands of hash-named blobs
and manifests mean nothing to a person. Hiding them keeps users from breaking it. Users who want a
readable copy already have the backup zip and PDF export.

One open question about `drive.file`: whether a second device or a reinstall sees files the app
created earlier, and whether `changes.list` is filtered to them. The docs I read don't say. Test
this before ever choosing `drive.file`.

### 2.2 Scopes and verification

- `drive.appdata` and `drive.file` are **non-sensitive**. They need only basic OAuth app
  verification, which is brand verification. They need no security assessment (CASA), which applies
  to restricted scopes only ([scopes][scopes]).
- The unverified-app screen and the 100-new-user cap are tied to sensitive and restricted scopes
  ([unverified apps][unverified]). Whether an unverified app with only non-sensitive scopes shows a
  warning isn't stated, so plan on doing brand verification before release.
- Brand verification ([requirements][brand]) needs:
  - a homepage on a domain verified in Search Console that describes the app (the server's `/`
    page at nxtes.mildhope.net could serve);
  - a privacy policy on the same domain that covers how Google user data is used. `privacy.rs`
    needs a new "Google Drive" section in EN and PT.
- **Never** ask for `drive` or `drive.readonly`. They are restricted and would trigger restricted
  verification plus a security assessment.

### 2.3 Sign-in and authorization

- Google's current guidance ([authorization][authz]):
  - Use Credential Manager for authentication (who the user is).
  - Use `AuthorizationClient` (`Identity.getAuthorizationClient`, in
    `com.google.android.gms:play-services-auth`) for scopes.
  - Request scopes when the user acts, for example by tapping "Use Google Drive".
- Nxtes needs no identity at all, only the scope. So skip Credential Manager and the email and
  profile scopes, and call `authorize()` with `drive.appdata` alone. Any personal data a Google
  account would bring stays out of the app.
- `authorize()` returns a cached access token that lasts one hour. Calling it again later returns a
  fresh token with no user interaction while the grant stands. The app needs no refresh token and
  stores none, so `SyncAccount` holds nothing secret in Drive mode.
- On a 401, call `clearToken()` and then `authorize()` again. This mirrors the refresh-once logic in
  `SyncClient.authed`.
- The OAuth "Android" client is registered with the **package name and the SHA-1 of the signing
  key** ([authorization][authz]). The GitHub APKs signed with the project's release key work. Any
  build signed with another key (a fork, or a future F-Droid build) needs its own client in its own
  Cloud project.

### 2.4 Play services and de-Googled devices

- `AuthorizationClient` is part of Google Play services. Without Play services there is no
  documented alternative for an Android app:
  - Google's native-app OAuth guide says custom URI schemes are no longer supported on Android and
    the loopback redirect is deprecated ([native apps][native]).
  - So an AppAuth-style browser flow with the Android client type is out.
- Whether microG's reimplementation works hasn't been checked. Treat it as unsupported.
- Consequence: Drive sync works on stock Android, which covers nearly all users of the GitHub APK.
  Devices without Google stay on the Nxtes server or a self-hosted one, which keep working.
- `play-services-auth` would be the second closed-source dependency after ML Kit (README, "the one
  closed-source part of the app"). Two ways to handle that:
  - Put the Drive backend in a `gms` build flavor next to a `foss` flavor that has only the server
    backends. This is the clean option if an F-Droid build is ever wanted.
  - Or accept it in the single build and say so in the README.

### 2.5 REST or client library

Use **plain REST over the existing OkHttp client.** The Google API Java client
(`google-api-services-drive`) adds a large dependency tree for about 8 endpoints:

- `files.create` (multipart under 5 MB, resumable above, per the [upload guide][uploads])
- `files.get?alt=media`
- `files.list` with `spaces=appDataFolder`
- `files.delete`
- `changes.getStartPageToken`
- `changes.list`
- `files.generateIds`
- `about.get` for the storage quota

`SyncClient` already does retry-on-429, streaming SHA-256 checks and coroutine-wrapped calls. A
`DriveClient` can reuse that shape.

### 2.6 Limits

Drive meters usage in quota units ([limits][limits]):

- 325,000 units per minute per user. Reads cost 5 units, lists 100, edits 50 and downloads 200.
  That allows thousands of writes a minute, so a first upload of a large library is bounded by
  bandwidth, not quota.
- 750 GB of uploads per day per user.
- 403 `userRateLimitExceeded` and 429 call for truncated exponential backoff with jitter.
  `SyncClient.request` retries only 429, so the Drive client must also retry those 403s.

The engine's `PARALLEL_UPLOADS = 6` is fine.

## 3. One interface, several backends

`SyncEngine` already depends only on `SyncService` (`SyncModels.kt`): `changes`, `missingBlobs`,
`putBlob`, `getBlob`, `putItem`, `deleteItem`. A `DriveSyncService` implements the same six methods,
and the engine's pull, push and conflict logic stays as it is. The changes needed:

1. **The cursor becomes opaque.** Drive's change token is a string. So `changes(since: Long)`
   becomes `changes(since: String)`, and `SyncState.cursor` becomes a `String`. The server backend
   puts its `seq` in that string. Existing `state.json` files need a one-line migration.
2. **Capabilities.** Add a `SyncBackend` holding the service plus flags: `history`, `deleted`,
   `shareLinks`, `devices`, `liveEvents`, `usage`, `aiChats`. `SyncDialog`, `VersionHistory` and
   `ShareLinks` then hide what the active backend lacks, instead of calling
   `SyncClient` directly.
3. **AI chats go through the backend.** `ai/Assistant.kt` calls `app.sync.client.saveAiChat`,
   `aiChats` and `aiChat` directly. Move these into an `AiChatStore` interface with a server
   implementation and a Drive implementation. This fits 1.5.0: the bring-your-own-key provider
   plus Drive chat storage makes the assistant work without a server.
4. **`SyncManager` picks the backend** from settings: none, Nxtes server, or Google Drive.
   `engine.reset(userId)` keys on the library ID (§4.1) in Drive mode.
5. **Live events.** The server's SSE loop stays server-only. In Drive mode:
   - poll `changes.list` when the app comes to the foreground;
   - poll every 1–2 minutes while a document is open;
   - poll after each local change (this already exists);
   - keep the hourly WorkManager job.

   A `changes.list` call costs 100 units, so polling once a minute is cheap.

## 4. Mapping the sync model onto Drive

### 4.1 Layout in the app data folder

Drive folders are optional. The layout lives in names and `appProperties`, all flat in
`appDataFolder`:

| File | Name | appProperties | Content |
|---|---|---|---|
| Library marker | `library.json` | `t=library` | `{ "library": <random uuid>, "format": 1 }` |
| Blob | `<sha256>` | `t=blob` | raw bytes |
| Item revision | `<kind>-<id>-<rev>-<writer>` | `t=item, kind, id, rev, base, writer, hash` | the `DocumentBody`/`FolderBody` JSON, or `{deleted:true}` |
| AI chat | `chat-<id>` | `t=chat, updated, title` | chat JSON |

- `writer` is a random per-install ID. It carries no device name or account data.
- The client keeps a local index built from `changes.list` (with `fields` set so `appProperties`
  come back). It maps each blob hash to a file ID and each `(kind, id)` to its revisions.
  `missingBlobs` and the head lookup then cost no extra network call.
- A full `files.list` rebuilds the index on first use and whenever the change token is no longer
  valid.

### 4.2 Change detection

- `changes.getStartPageToken` on first connect.
- `changes.list?spaces=appDataFolder&includeRemoved=true&pageSize=1000` after that
  ([manage changes][changes], [changes.list][changeslist]).
- `newStartPageToken` becomes the engine cursor.
- New item-revision files become `RemoteItem`s for the engine. Only the head per item counts, and
  it is the highest `rev` after the tie rule below.
- No etags are needed: the File resource has none, but blobs are named by their hash and item
  revisions are immutable, so a file's identity never changes meaning.

### 4.3 Conflicts and atomicity

This is the main difference from the server, and the riskiest part.

**What the server does.** `write_item` runs inside a transaction. If `base_revision` isn't the
current revision, it returns 409 with the current copy, and the engine passes that copy to
`receive()`.

**What Drive offers.** No equivalent. The File resource has no etag, and the v3 docs describe no
`If-Match` or other conditional update ([files][files]). Two devices can always both write.

**The design that works without it:**

1. **Writes never overwrite.** `putItem(kind, id, base, body)` checks the local index:
   - If the index head is newer than `base`, throw `ApiException(409, "conflict")` carrying that
     head. This is the same path the engine uses today.
   - Otherwise create a **new** file `rev = base + 1`.
   - Revisions are never updated in place, so no write is ever lost. In the worst case two files
     share a revision.
2. **Deterministic winner.** If two files claim the same `(kind, id, rev)`, every device picks the
   same head: the file with the lowest `writer` string wins that revision.
3. **The loser becomes a conflict.** The service checks right after each write: it lists that
   item's files with `rev = base + 1`. On a later pull it also checks any item whose index shows a
   same-revision sibling. If this install's write lost, it reports the winner as a remote item with
   a synthetic revision above the loser's. The engine sees "changed here and there" and puts the
   item in `state.conflicts`. The existing `ConflictDialog` (keep mine, keep theirs, keep both)
   then works unchanged.
   - Without this step, `receive()` would skip the winner, because
     `known.revision >= item.revision`, and the two devices would silently diverge. This needs a
     dedicated test.
4. **Folders** keep this device's version, as today.

**Possible improvement, prototype only.** Drive accepts pre-generated file IDs, and a retried
create with an ID that already exists returns 409 ([upload guide][uploads]). If every manifest
stored a pre-generated ID for its successor, two writers over the same base would race to create
the same ID, and one would get 409: a real compare-and-swap. The docs show that 409 only for
retries, not as a promise for concurrent creates, so the design above must be correct without it.

**Atomicity of a document write.** This is the same order the server path already uses:

- Blobs first: `upload()` before `putItem()`.
- The manifest last, so a manifest never refers to blobs that aren't there.
- A crash in between leaves only orphan blobs, which GC removes.

### 4.4 The library marker, the most important safety rule

The app data folder is deleted when the user removes the app from Drive's settings or deletes hidden
app data ([appdata guide][appdata]). Read naively, the change feed would then report every item as
removed. `receiveDocument` would delete the whole library on this device, and the next push would
spread nothing back: data loss on every device.

Rules:

- `library.json` holds a random library ID. That ID is the engine's `userId`, so `engine.reset()`
  runs when it changes.
- **Missing marker:**
  - treat the remote as reset;
  - never turn removals into local deletions;
  - ask the user, then re-upload the local library under a new library ID.
- **Removals:** only a `{deleted:true}` revision file deletes an item. A file disappearing from the
  feed never does. This includes `includeRemoved` entries.

### 4.5 Version history and deleted items

Old revision files are already immutable, so history comes almost for free:

- `VersionHistory` lists an item's revisions from the index.
- "Restore" writes a new revision with an old body, as `history.rs` does.
- A client-side prune deletes revisions older than 30 days, except each item's head.

Don't rely on Drive's own file revisions: they are purgeable after about 30 days or 100 revisions
([revisions][revisions]), and the design never updates a file in place anyway.

### 4.6 Blob garbage collection

Deletes in the app data folder are permanent: no trash. GC must therefore be conservative:

- Run it only right after a sync that ended fully caught up, with no pending conflicts.
- Mark: every blob referenced by any revision file still kept (heads and history), across
  **all** items.
- Sweep only blobs whose `createdTime` is over 1 h old. This mirrors `BLOB_GRACE_MS`, so a blob
  another device has just uploaded ahead of its manifest survives.
- Run it at most daily and on one device at a time. A `gc.json` lease file (writer and time) is
  enough. If the lease is stolen, the cost is a skipped run, not data loss.

## 5. Risks

| Risk | Impact | Mitigation |
|---|---|---|
| App data deleted by the user (§4.4) | Library wiped on all devices | Library marker; removals never become deletions |
| No compare-and-swap; tie handling has a bug | Silent divergence between devices | Immutable revisions, deterministic winner, loser goes to conflicts; a multi-device race test with a fake Drive |
| GC removes a blob still needed | Missing pages | Grace period; GC only when caught up; one lease holder; deletes are permanent, so a bug can't be undone |
| Play services dependency | No Drive sync on de-Googled devices; second closed-source library | Build flavor; server and self-host stay available |
| OAuth client tied to the signing key | Forks and other builds can't use the official client | Document setting up your own Cloud project in the README |
| Brand verification | Wait of days to weeks; policy upkeep | Start early; it runs in parallel with the coding |
| Many small files (a blob per page) | A slow first sync for big libraries | Parallel uploads (already 6); resumable uploads for big PDFs and audio |
| Drive outages or policy changes | Sync stops; data stays local | The local library is the source of truth; sync is additive |
| Two code paths to maintain | Bugs in only one backend | The engine stays shared; backend tests run the same scenarios against a fake server and a fake Drive |

## 6. Out of scope for Drive mode

- **Share links.** They need the Nxtes server, as today. If wanted later: upload the PDF to a
  visible folder with `drive.file` and add an "anyone with the link" permission. The viewer would
  be Google's, and the extra scope would need re-consent. Not in the first version.
- **Device list and remote sign-out.** Revoking access is done in the Google account's
  third-party access settings.
- **Live push.** Polling (§3) replaces it.

## 7. Plan and effort

Rough, for one developer. Google's verification is calendar time, not work, and it runs in
parallel.

| Phase | Work | Effort |
|---|---|---|
| 0. Groundwork | String cursor plus migration; `SyncBackend` with capability flags; UI hides missing features; `AiChatStore` taken out of `SyncClient` (shared with the 1.5.0 bring-your-own-key work) | 3–4 days |
| 1. Google setup | Cloud project, Android client (release SHA-1), consent screen branding, homepage, privacy policy section (EN and PT); submit for brand verification | 1–2 days, then waiting |
| 2. Drive client | OkHttp `DriveClient`: authorize and clearToken, multipart and resumable upload, download with hash check, list, delete, changes, backoff on 403 and 429 | 3–4 days |
| 3. `DriveSyncService` | Layout, local index, library marker, put and delete with the winner and loser rule, history and restore, GC with lease | 1.5–2 weeks |
| 4. Product | Settings choice (server / Drive / none), switching backends (re-upload from local, never merge two remotes automatically), Drive chats with 90-day prune, quota from `about.get`, strings in EN and PT, README | 4–5 days |
| 5. Hardening | Fake Drive for unit tests; race, crash-midway, marker-deleted and full-Drive tests; two-device tests on real hardware | 1 week |
| **Total** | | **about 4–5 weeks** |

## 8. Recommendation

**Do it, after 1.5.0's bring-your-own-key AI, with three conditions:**

1. App data folder plus `drive.appdata` only. No restricted scopes, ever.
2. Phase 0 first. It costs little and pays off on its own (the string cursor, capability flags and
   chat storage abstraction help 1.5.0 too).
3. Ship it only with the library-marker rule and the race tests from phase 5 passing.

Together with bring-your-own-key AI, this gives a mode with no Nxtes server that suits users who
won't make an account. The server stays the default: it is the only path for de-Googled devices,
share links and live sync. If the extra closed-source dependency or the verification work isn't
worth it, self-hosting already covers "don't depend on the official server".

## Sources

- appdata: https://developers.google.com/workspace/drive/api/guides/appdata
- scopes: https://developers.google.com/workspace/drive/api/guides/api-specific-auth
- authz: https://developer.android.com/identity/authorization
- native: https://developers.google.com/identity/protocols/oauth2/native-app
- brand: https://support.google.com/cloud/answer/13464321
- unverified: https://support.google.com/cloud/answer/7454865
- limits: https://developers.google.com/workspace/drive/api/guides/limits
- changes: https://developers.google.com/workspace/drive/api/guides/manage-changes
- changeslist: https://developers.google.com/workspace/drive/api/reference/rest/v3/changes/list
- files: https://developers.google.com/workspace/drive/api/reference/rest/v3/files
- uploads: https://developers.google.com/workspace/drive/api/guides/manage-uploads
- revisions: https://developers.google.com/workspace/drive/api/guides/manage-revisions

[appdata]: https://developers.google.com/workspace/drive/api/guides/appdata
[scopes]: https://developers.google.com/workspace/drive/api/guides/api-specific-auth
[authz]: https://developer.android.com/identity/authorization
[native]: https://developers.google.com/identity/protocols/oauth2/native-app
[brand]: https://support.google.com/cloud/answer/13464321
[unverified]: https://support.google.com/cloud/answer/7454865
[limits]: https://developers.google.com/workspace/drive/api/guides/limits
[changes]: https://developers.google.com/workspace/drive/api/guides/manage-changes
[changeslist]: https://developers.google.com/workspace/drive/api/reference/rest/v3/changes/list
[files]: https://developers.google.com/workspace/drive/api/reference/rest/v3/files
[uploads]: https://developers.google.com/workspace/drive/api/guides/manage-uploads
[revisions]: https://developers.google.com/workspace/drive/api/guides/manage-revisions
