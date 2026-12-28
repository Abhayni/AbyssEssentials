# Abyss Essentials — Phase 8 API Reference

**Base URL (Portal):** `https://abyss-launcher.cloud.run`  
**Handler:** `backend-world-share/social-handler.mjs` (plus existing `backend-world-share/handler.mjs` for `/api/world-share/*`)  
**Authentication:** `Authorization: Bearer <session-token>` required on **every** endpoint (fail-closed `401 AUTH_REQUIRED`). Identity is derived exclusively from the verified session — client-supplied `fromUid` / `userId` fields are ignored.  
**Payload Limit:** `64 KB` max JSON body (`413 PAYLOAD_TOO_LARGE`).  
**Headers:** `Cache-Control: no-store`, `X-Content-Type-Options: nosniff`.  
**Error Format:** `{ "code": "<STABLE_CODE>", "error": "<safe player-facing message>" }`.

---

## 1. Profiles & Search

| Method | Route | Query / Body | Success | Notes / Limits |
| --- | --- | --- | --- | --- |
| `GET` | `/api/profile/me` | — | `200 { profile }` | Includes caller's `privacySettings`; never exposes private email/secrets. |
| `POST` | `/api/profile/update` | `{ displayName?, bio?, statusText?, avatarUrl?, privacySettings? }` | `200 { profile }` | Rate limit: `10/min`. `avatarUrl` must be `https://` without credentials (`<=512`). |
| `GET` | `/api/profile/:uid` | — | `200 { profile }` | Returns `404` if blocked/missing; returns restricted view if `profileVisibility` restricts caller. |
| `GET` | `/api/friends/search` | `?q=&limit=20&offset=0` | `200 { results[], total, hasMore }` | `q >= 2` chars, case-insensitive username/displayName, max `limit=25`, rate limit `20/min`. Excludes self, deleted, blocked, and `private` profiles. |

---

## 2. Blocks & Privacy

| Method | Route | Body | Success | Notes |
| --- | --- | --- | --- | --- |
| `GET` | `/api/blocks` | — | `200 { blocked[] }` | Lists only caller's own blocks. |
| `POST` | `/api/blocks/add` | `{ targetUid, reason? }` | `200 { blocked: true, targetUid }` | Removes friendship and cancels pending friend/party requests between both users. Emits `friendship_removed`. |
| `POST` | `/api/blocks/remove` | `{ targetUid }` | `200 { unblocked, targetUid }` | Does not auto-restore prior friendship. |

`privacySettings`: `{ friendRequests: "all"|"friends"|"nobody", privateMessages: "all"|"friends"|"nobody", partyInvites: "all"|"friends"|"nobody", showOnlineStatus: boolean, showLastSeen: boolean, profileVisibility: "public"|"friends"|"private" }`.

---

## 3. Friends & Friend Requests

| Method | Route | Query / Body | Success | Notes / Limits |
| --- | --- | --- | --- | --- |
| `GET` | `/api/friends` | `?q=&online=false&limit=50&offset=0` | `200 { friends[], total, hasMore }` | Sorted by `inGame` → `online` → `username`; includes `unreadCount` and privacy-filtered presence. |
| `GET` | `/api/friends/requests` | — | `200 { incoming[], outgoing[], pendingCount }` | Auto-expires requests past `14d` TTL. |
| `POST` | `/api/friends/request` | `{ ref }` (UUID or username) | `201 { request }` | Rate limit `12/min`. Rejects self (`400`), blocked (`403`), privacy (`403`), already friends (`409`), duplicate pending (`409`). |
| `POST` | `/api/friends/respond` | `{ requestId, action: "accept"\|"reject" }` | `200 { request }` | Recipient-only. Atomic friendship creation on `accept`. Checks blocklist. |
| `POST` | `/api/friends/cancel` | `{ requestId }` | `200 { request }` | Sender-only. |
| `POST` | `/api/friends/remove` | `{ friendUid }` | `200 { removed, friendUid }` | Emits `friendship_removed` to both users. |

---

## 4. Private Chat (1:1)

| Method | Route | Query / Body | Success | Notes / Limits |
| --- | --- | --- | --- | --- |
| `GET` | `/api/conversations` | — | `200 { conversations[] }` | Sorted by most recent message; includes `unreadCount` and `blocked`. |
| `POST` | `/api/conversations/open` | `{ peerUid }` | `200 { conversation }` | Deterministic `pair_key` reuse; rejects blocked users (`403`). |
| `GET` | `/api/messages/history` *(alias: `/api/launcher/messages`)* | `?peerUid=&conversationId=&before=<cursor>&limit=40` | `200 { conversationId, messages[], nextCursor, hasMore }` | Membership enforced (`403` for non-members). Cursor format: `<createdAtMs>\|<id>`. Max `limit=100`. |
| `POST` | `/api/messages/send` | `{ toUid, body, clientMsgId? }` | `201 { message, duplicate: false, conversationId }` (or `200 duplicate: true`) | Rate limit `30/min`. Body `1..2000` chars. Rejects empty, blocked, privacy-restricted, non-friends (when `friends` privacy). Receipt starts strictly as `sent` (never `delivered`). |
| `POST` | `/api/messages/delivered` | `{ messageIds[] }` | `200 { updated }` | Upgrades `sent` → `delivered` only for verified conversation recipient. |
| `POST` | `/api/messages/read` | `{ peerUid?, conversationId? }` | `200 { conversationId, updatedMessageIds[], peerUid, readAt }` | Upgrades to `read` (never downgrades) and emits `message_read`. |
| `POST` | `/api/messages/delete` | `{ messageId }` | `200 { deleted: true, messageId, conversationId }` | Sender-only soft delete (`deleted: true`, body cleared). |

---

## 5. Parties

| Method | Route | Body | Success | Notes / Limits |
| --- | --- | --- | --- | --- |
| `GET` | `/api/party` | — | `200 { party, invites[], outgoingInvites[] }` | Includes `status` (`active\|full\|disbanded\|expired\|recovering`), `maxMembers` (`2..16`), member roles & presence. |
| `POST` | `/api/party/create` | `{ maxMembers?: 8 }` | `200` snapshot | Idempotent if already in an active party. |
| `POST` | `/api/party/invite` | `{ friendUid }` | `200` snapshot | Rate limit `12/min`. Leader-only, friends-only, blocks/privacy/full (`409 PARTY_FULL`)/duplicate (`409`) enforced. |
| `POST` | `/api/party/invite/cancel` | `{ inviteId }` | `200` snapshot | Sender or leader only. |
| `POST` | `/api/party/respond` | `{ inviteId, action: "accept"\|"decline" }` | `200` snapshot | Recipient-only, checks expiry (`410`), blocks (`403`), full (`409`). |
| `POST` | `/api/party/leave` | `{}` | `200` snapshot | Deterministic succession to earliest-joined remaining member; disbands if last member leaves. |
| `POST` | `/api/party/disband` | `{}` | `200` snapshot | Leader-only; cancels pending invites. |
| `POST` | `/api/party/kick` | `{ memberUid }` | `200` snapshot | Leader-only, cannot kick self. |
| `POST` | `/api/party/promote` | `{ memberUid }` | `200` snapshot | Leader-only leadership transfer. |
| `POST` | `/api/party/cleanup` | `{}` | `200 { expiredFriendRequests, expiredPartyInvites, expiredParties, offlinedPresence }` | Sweeps stale social rows. |

---

## 6. Presence, Notifications & Realtime SSE

| Method | Route | Query / Body | Success | Notes |
| --- | --- | --- | --- | --- |
| `POST` | `/api/presence` | `{ deviceId?, status, mcVersion?, activity? }` | `200 { presence }` | Status: `online\|away\|offline\|in_minecraft\|in_world\|in_party`. Rate limit `10/min`. TTL `2 min`. |
| `POST` | `/api/presence/offline` | `{ deviceId? }` | `200 { presence }` | Marks calling device offline immediately and notifies allowed friends. |
| `GET` | `/api/presence` | `?uids=u1,u2` | `200 { presence: { [uid]: ... } }` | Enforces blocklist + `showOnlineStatus` + `showLastSeen`. |
| `GET` | `/api/notifications` | `?unread=false&limit=30` | `200 { notifications[], unreadCount }` | Recipient-scoped only. |
| `POST` | `/api/notifications/read` | `{ ids?: string[] }` | `200 { updated }` | Omit `ids` to mark all read. |
| `GET` | `/api/realtime/stream` | Header `Last-Event-ID` or `?lastEventId=` | `200 text/event-stream` | Authenticated, strictly user-scoped SSE stream with `20s` keepalive comments and ring-buffer replay (`128` events/user). |

### Realtime Event Names (`15`)
- **Friends:** `friend_request_received`, `friend_request_updated`, `friendship_created`, `friendship_removed`, `user_presence_changed`
- **Chat:** `message_created`, `message_read`, `conversation_updated`
- **Parties:** `party_created`, `party_invitation_received`, `party_member_joined`, `party_member_left`, `party_member_removed`, `party_leader_changed`, `party_disbanded`

---

## 7. Stable Error Codes

`AUTH_REQUIRED` (`401`), `INVALID_INPUT` (`400`), `INVALID_JSON` (`400`), `SELF_REQUEST` (`400`), `EMPTY_MESSAGE` (`400`), `INVALID_MEMBER` (`400`), `FORBIDDEN` (`403`), `USER_BLOCKED` (`403`), `PRIVACY_RESTRICTED` (`403`), `NOT_FRIENDS` (`403`), `USER_NOT_FOUND` (`404`), `REQUEST_NOT_FOUND` (`404`), `INVITE_NOT_FOUND` (`404`), `MESSAGE_NOT_FOUND` (`404`), `CONVERSATION_NOT_FOUND` (`404`), `NOT_FOUND` (`404`), `ALREADY_FRIENDS` (`409`), `DUPLICATE_REQUEST` (`409`), `ALREADY_MEMBER` (`409`), `PARTY_FULL` (`409`), `INVALID_STATE` (`409`), `REQUEST_EXPIRED` (`410`), `INVITE_EXPIRED` (`410`), `PARTY_GONE` (`410`), `PAYLOAD_TOO_LARGE` (`413`), `RATE_LIMITED` (`429`), `DB_ERROR`, `INTERNAL_ERROR` (`500`).
