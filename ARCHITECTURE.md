# Krikbuzz Live — System Architecture

Krikbuzz Live is a real-time cricket match centre engineered for mobile-first fan engagement, deterministic scoring accuracy, ordered WebSocket delivery with gap-free reconnection, predictions & leaderboards, moderated fan chat, and strictly grounded AI commentary and match Q&A.

---

## 1. High-Level System Topology

```text
+-------------------------------------------------------------------------+
|                   Mobile-First Web Client (React + PWA)                 |
|  - Live Scoreboard & Ball Feed (Native WS: /ws?matchId=demo&since=seq)  |
|  - Fan Chat & Async Commentary Upgrades (STOMP: /stomp -> /topic/...)   |
|  - Offline Scorecard Cache (localStorage + public/sw.js)                |
|  - Voice Ask Match (Web Speech API) & Wicket Push Notifications         |
+------------------------------------+------------------------------------+
                                     | HTTPS + Bearer / WS / STOMP
                                     v
+-------------------------------------------------------------------------+
|              Spring Boot 4 Backend (Java 17 / Embedded Tomcat)          |
|                                                                         |
|  SecurityConfig + AuthTokenFilter (Stateless Bearer SHA-256 Tokens)     |
|  ├── REST Controllers: Auth, Match, Score, OverPrediction, Chat, Ask    |
|  ├── DemoMatchSimulator (@Scheduled 2800ms) + MatchLockRegistry         |
|  ├── LiveWebSocketHub (/ws) + LiveMatchBroadcaster (STOMP)              |
|  ├── ChatRateLimitService (5 msgs / 10s) + ChatModerationService        |
|  └── AskMatchService + GeminiCommentaryService (@Async "taskExecutor")  |
+-------------------+-----------------------------------+-----------------+
                    | Spring Data JPA / Hibernate       | HTTPS REST
                    v                                   v
+-------------------------------------+   +-------------------------------+
| Relational Database                 |   | Groq Chat Completions API     |
| - Production: PostgreSQL (Render)   |   | - openai/gpt-oss-120b (Q&A,   |
| - Local Dev:  MySQL                 |   |   Moderation, Innings Summary)|
| - Tests:      H2 PostgreSQL mode    |   | - openai/gpt-oss-20b (Ball    |
+-------------------------------------+   |   Commentary + Fallback)      |
                                          +-------------------------------+
```

---

## 2. Core Modules & Implementation Details

### M1 — Authentication & Server-Enforced Roles
- **Files:** `SecurityConfig.java`, `AuthTokenFilter.java`, `AuthService.java`, `AuthController.java`, `CurrentUserService.java`, `AuthenticatedUser.java`, `User.java`, `UserToken.java`
- **Mechanism:**
  - Passwords are hashed using `BCryptPasswordEncoder`.
  - `/api/auth/signup` assigns `ROLE_FAN` and rejects duplicate emails (`409 Conflict`).
  - `/api/auth/login` issues an opaque Bearer token stored as a SHA-256 digest in `user_tokens` with a 30-day expiry, allowing multiple active fan sessions per account.
  - `AuthTokenFilter` resolves `Authorization: Bearer <token>` on every request without HTTP sessions (`SessionCreationPolicy.STATELESS`). Missing/invalid tokens return JSON `401 Unauthorized`; `FAN` callers hitting admin endpoints (`POST /api/matches/{id}/simulate`, `POST /api/matches`, `DELETE /api/matches/**`) receive JSON `403 Forbidden`.

### M2 — Continuous Match Simulator & Scoring Engine
- **Files:** `DemoMatchSimulator.java`, `MatchLockRegistry.java`, `BallService.java`, `MatchService.java`, `Match.java`, `Ball.java`
- **Concurrency & Sequence Safety:**
  - `DemoMatchSimulator` executes every `2800ms` (`< 3s` requirement) on the `demo` match slug and loops continuously across match cycles (`currentCycle`, `lastEventSequence`) without resetting or deleting historical records when a match reaches `COMPLETED`.
  - Every delivery is executed inside an explicit per-match `ReentrantLock` (`MatchLockRegistry`) wrapping `TransactionTemplate`. Locking **outside** the database transaction guarantees two threads (scheduler + admin `/simulate`) cannot compute stale overs or reuse the same `eventSequence` before commit.
- **Cricket Rules:**
  - `BallService` calculates runs (`runs + extras`), wickets, legal balls (`legalDelivery == true`), formatted overs (`(legalBalls / 6) + "." + (legalBalls % 6)`), and run rate (`runs * 6.0 / legalBalls`), plus 2nd-innings target and required run rate.

### M3 — Real-Time Delivery & Gap-Free Reconnection
*(Walkthrough Question: "How does a reconnecting fan get missed balls without missing or duplicating any?")*
- **Files:** `WebSocketConfig.java`, `LiveWebSocketHandler.java`, `LiveWebSocketHub.java`, `LiveMatchBroadcaster.java`
- **Handshake:** Clients connect to `/ws?matchId=<id>&since=<seq>` (`<id>` resolves both numeric IDs and slugs such as `demo`).
- **Race-Free Replay Protocol (`LiveWebSocketHub.connect`):**
  1. Wraps each `WebSocketSession` in `ConcurrentWebSocketSessionDecorator` (`2000ms` send timeout, `512KB` buffer limit) so slow mobile connections cannot stall healthy clients.
  2. Creates a `ClientState` initialized with `lastSentSeq = since` and `replayDone = false`, and registers it in the match session map **before** reading the database.
  3. Any live ball emitted while the DB query runs sees `!state.replayDone` and queues into `state.pendingLive`.
  4. Replays missed balls from `ballService.getBallsAfterSequence(matchId, since)` strictly in ascending `eventSequence` order, attaching the current `score` summary on the tail event.
  5. Drains `state.pendingLive`, discarding any `seq <= state.lastSentSeq`, then flips `state.replayDone = true`.
- **Single-Serialization & Non-Duplication:**
  - `LiveWebSocketHub.broadcast` serializes the `{ type: "ball", seq, ... }` JSON payload once per delivery and writes across all open sessions.
  - Asynchronous AI commentary updates (`GeminiCommentaryService`) only emit over STOMP (`LiveMatchBroadcaster.broadcastCommentaryUpdate` -> `/topic/matches/{slug}`), preventing duplicate `type: "ball"` frames on `/ws`.

### M4 — Over Predictions & Live Leaderboard
- **Files:** `OverPredictionController.java`, `OverPredictionService.java`, `OverPrediction.java`, `FanMatchScore.java`, `LeaderboardController.java`
- **Rules & Locking:**
  - Fans submit `{ innings, over, bucket }` where `bucket` is normalized to `0-5`, `6-10`, or `11+`.
  - Validations run under `MatchLockRegistry` + `TransactionTemplate`: rejects out-of-range overs (`0..19`), already-started/completed overs (`over <= currentBallOver`), and duplicate predictions per `(user, match, matchCycle, innings, over)` (`409 Conflict` / `400`).
  - When an over completes, `OverPredictionService` scores all predictions for that `(matchCycle, innings, over)` (`10` points exact bucket, `3` points adjacent bucket, `0` otherwise) and updates persistent totals in `fan_match_scores`.

### M5 — Fan Chat, Rate Limiting & Abuse Moderation
- **Files:** `ChatController.java`, `ChatService.java`, `ChatRateLimitService.java`, `ChatModerationService.java`, `ChatMessage.java`
- **Sliding-Window Rate Limit:** `ChatRateLimitService` enforces at most **5 messages per 10 seconds** per user atomically inside `ConcurrentHashMap.compute`, returning HTTP `429 Too Many Requests` on burst overflow.
- **Two-Layer Moderation & Quota Resilience:**
  - Rate limit checks and external moderation run **outside** the database transaction so blocked calls never hold DB connections.
  - `ChatModerationService` first evaluates an instant deterministic abuse/profanity/harassment filter (returning HTTP `422 Unprocessable Content` cleanly with zero network delay).
  - For all other messages, it invokes Groq moderation (`openai/gpt-oss-20b`, fallback `openai/gpt-oss-120b`) when an API key is active and not in cooldown; if Groq blocks the message, it rejects with HTTP `422`.
  - If Groq returns HTTP `429` or is unreachable, the service honors Groq's `Retry-After` cooldown window (`45s`–`15m`) and falls back to the deterministic local filter so legitimate fan messages are never dropped with `503`.

### M6 — Grounded AI Commentary, Innings Highlights & "Ask the Match"
*(Walkthrough Question: "How do you stop the AI from inventing stats?")*
- **Files:** `GeminiCommentaryService.java`, `AskMatchService.java`, `AskMatchController.java`
- **Non-Blocking Ball Commentary (`GeminiCommentaryService`):**
  - Persisted balls always carry deterministic ball-data commentary on commit so the live feed is never blocked.
  - `GeminiCommentaryService.generateCommentary` executes asynchronously via `@Async("taskExecutor")` after DB transaction commit (`TransactionSynchronizationManager.registerSynchronization`), using `openai/gpt-oss-20b` (reserving `openai/gpt-oss-120b` for Q&A, moderation, and innings summaries), skipping external API calls when no WebSocket/HTTP audience has been active within `180s`, and applying `Retry-After` backoff (`45s`–`15m`) on `429`.
  - On innings completion (`G2`), `generateInningsSummary` produces a 3-highlight summary backed by computed DB figures.
- **Hallucination Guardrails (`AskMatchService`):**
  1. **Out-of-Scope Refusal:** Questions referencing unstored external data (weather, toss, umpires, pitch reports, rankings, career records, IPL, etc.) are refused explicitly before invoking any LLM.
  2. **Deterministic DB Computations First:** Direct single-metric queries (`"Who is the top scorer?"`, score, wickets, overs, run rate, target, last ball) are answered directly from PostgreSQL/H2 aggregations in `<10ms`.
  3. **Strict Context & Authoritative Footer:** Analytical questions only receive stored scorecard totals, per-batter/per-bowler figures, over summaries, wickets, and the last 10 balls under `temperature: 0.2`. Responses automatically append an authoritative `OFFICIAL MATCH SNAPSHOT` computed by Java, and gracefully return a DB-backed summary on Groq `429`/timeout.

### M7 & Bonus — Mobile-First Client, PWA, Alerts & Voice
- **Files:** `frontend/src/App.jsx`, `frontend/src/components/AskMatch.jsx`, `frontend/src/components/AuthPanel.jsx`, `frontend/src/services/api.js`, `frontend/src/styles/global.css`, `frontend/src/App.css`, `frontend/public/sw.js`, `frontend/public/manifest.webmanifest`
- **Key Features:** Responsive card-based UI with light/dark themes, scroll-activated floating pill navbar, accessible live regions (`aria-live`), auto-reconnecting `/ws` client storing `lastEventSequence`, offline scorecard caching in `localStorage` + `sw.js` service worker, wicket browser/toast alerts, and Web Speech API voice input & speech synthesis in Ask Match.

---

## 3. Database Entities & Persistence Model

| Entity | Table / Key Columns | Purpose |
| :--- | :--- | :--- |
| `User` | `users` (`email` unique, `passwordHash`, `role`, `name`) | Registered fans and server-seeded admin accounts |
| `UserToken` | `user_tokens` (`tokenHash` unique, `user_id`, `expiresAt`) | SHA-256 hashed Bearer tokens supporting multi-device sessions |
| `Match` | `matches` (`slug` unique, `teamA`, `teamB`, `venue`, `status`, `currentCycle`, `lastEventSequence`, `inningsSummary`) | Live & completed match state, monotonic sequence cursor, highlights |
| `Ball` | `balls` (`match_id`, `matchCycle`, `eventSequence`, `inningsNumber`, `overNumber`, `ballNumber`, `runs`, `extras`, `extraType`, `wicket`, `legalDelivery`, `commentary`) | Immutable ordered delivery log for replay, scoring & AI Q&A |
| `OverPrediction` | `over_predictions` (`user_id`, `match_id`, `matchCycle`, `inningsNumber`, `overNumber`, `predictedBucket`, `pointsAwarded`) | Next-over predictions scored cleanly on over completion |
| `FanMatchScore` | `fan_match_scores` (`user_id`, `match_id`, `totalPoints`) | Cumulative per-match leaderboard points |
| `ChatMessage` | `chat_messages` (`match_id`, `user_id`, `message`, `createdAt`) | Persisted moderated match chat |

---

## 4. Scaling Analysis: What Breaks First at 100,000 Fans?

1. **Single-JVM WebSocket Connections & `@Scheduled` Simulator:**
   - **Bottleneck:** Holding 100,000 open WebSocket TCP sockets on a single Spring Boot instance exhausts OS file descriptors (`ulimit -n`), heap/thread memory, and socket write bandwidth; additionally, deploying multiple backend replicas with an uncoordinated `@Scheduled` loop would simulate duplicate deliveries.
   - **Evolution:** Horizontally scale stateless WebSocket gateway nodes behind an L7 load balancer with **Redis Pub/Sub** distributing each committed ball and chat message across all nodes, while coordinating `DemoMatchSimulator` under a single-writer distributed lock (Redis lock / Postgres advisory lock).
2. **Database Read Amplification on Replay & Scoreboard Calculation:**
   - **Bottleneck:** Computing `MatchScore` and `getBallsAfterSequence` directly against the primary PostgreSQL table on every `/score` load or reconnect spike across 100k viewers saturates DB connection pools.
   - **Evolution:** Maintain an incrementally updated match-score hash and hot tail-delivery ring buffer (`N` latest balls) in **Redis** written atomically on delivery commit, serving reconnect catch-ups from Redis or read replicas.
3. **In-Memory Rate Limiting (`ChatRateLimitService`):**
   - **Bottleneck:** `ConcurrentHashMap<Long, Deque<Long>>` is local to one JVM; behind multiple instances a user could send 5 messages per instance.
   - **Evolution:** Move the 5-messages / 10-seconds sliding window into **Redis** via an atomic `ZSET` / token-bucket Lua script.
4. **LLM Provider Quota Exhaustion (24/7 Simulator vs Real Traffic):**
   - **Bottleneck:** Calling Groq `20b`/`120b` unconditionally every 3 seconds burns ~28,800 requests/day per match, exhausting free-tier daily request limits.
   - **Implemented Mitigations:** Audience-activity gating (skipping per-ball LLM calls when idle), model-tier separation (`20b` commentary vs `120b` Q&A/moderation/highlights), dynamic `Retry-After` cooldown backoff, deterministic DB Q&A answers, and offline/rate-limit deterministic fallbacks. At massive scale, commentary updates are computed once per ball server-side and fanned out via Pub/Sub.
