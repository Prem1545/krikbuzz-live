# Krikbuzz Live — Live Cricket Match Centre with AI

A mobile-first, real-time cricket match centre featuring a continuously looping demo match simulator, ordered WebSocket delivery & reconnection replay, role-enforced Bearer authentication, next-over fan predictions & live leaderboard, rate-limited & AI-moderated fan chat, async AI ball commentary, and grounded **Ask the Match** Q&A.

---

## Architecture Overview

- **Frontend:** React 19, Vite, Bootstrap 5, native WebSocket (`/ws`) for live deliveries + STOMP (`/stomp`) for real-time fan chat & commentary updates, PWA service worker + offline scorecard cache, voice Ask Match (Web Speech API), and wicket push notifications.
- **Backend:** Java 17, Spring Boot 4, Spring Security (Bearer SHA-256 hashed tokens with multi-session `user_tokens`), Spring Data JPA / Hibernate, Spring WebSocket.
- **Databases:** PostgreSQL (Render production) / MySQL (local) / H2 PostgreSQL-mode (automated tests).
- **AI Provider:** Groq Chat Completions API (`openai/gpt-oss-120b` & `openai/gpt-oss-20b` with fallback + cooldown).

```text
  Browser / Mobile Fan Client (React + PWA)
     │
     ├── REST (HTTPS + Bearer Token) ──► Spring Security (AuthTokenFilter) ──► Controllers & Services
     ├── Native WS (/ws?matchId=demo&since=seq) ──► LiveWebSocketHub (Ordered Replay + Fan-Out)
     └── STOMP WS (/stomp) ──► Chat & Async AI Commentary Upgrades
```

---

## Key Engineering Highlights

### 1. Reconnection Without Missing or Duplicated Balls (`/ws?matchId=<id>&since=<seq>`)
1. Every simulated ball receives a strictly monotonic `eventSequence` (`seq`) per match under an application-level `ReentrantLock` wrapping the DB transaction (`MatchLockRegistry` + `TransactionTemplate`), ensuring the lock is never released before DB commit.
2. When a fan reconnects to `/ws?matchId=demo&since=<seq>`, `LiveWebSocketHub` registers a per-session `ClientState` buffer **before** querying `ballService.getBallsAfterSequence(matchId, since)`.
3. Any live broadcasts arriving during the DB replay query are buffered in `pendingLive`, then drained after replay strictly deduplicating against `lastSentSeq`.
4. Socket writes are wrapped in `ConcurrentWebSocketSessionDecorator` (2s send limit / 512KB buffer) and JSON is serialized once per broadcast so slow clients cannot block healthy clients during 50+ concurrent connections.
5. Asynchronous AI commentary upgrades update `Ball.commentary` in the database and push only to STOMP (`/topic/matches/{slug}`), avoiding duplicate `type: "ball"` emissions on `/ws`.

### 2. Preventing AI Hallucinations ("Ask the Match" & Commentary)
1. **Deterministic DB Aggregations First:** `AskMatchService` computes authoritative scores, overs, run rates, target/RRR, boundaries, extras, per-batter runs/balls/4s/6s (`"Who is the top scorer?"`), and per-bowler figures directly from stored `Ball` records.
2. **Scoped Prompt Context + Authoritative Snapshot:** Only computed match data (scorecard, bowling figures, per-over summary, wicket log, and last 10 balls) is passed to Groq under strict system rules (`temperature: 0.2`), and Java appends an authoritative `OFFICIAL MATCH SNAPSHOT` to LLM answers.
3. **Out-of-Scope Refusal & Non-Blocking Fallbacks:** Questions outside stored match data (weather, toss, umpires, external career records) are refused explicitly; AI commentary runs asynchronously `afterCommit` on `openai/gpt-oss-20b` (reserving `openai/gpt-oss-120b` for Ask Match, moderation, and innings highlights) with audience-activity quota gating, pre-populated fallback commentary, and `Retry-After` cooldown (`45s`–`15m`). See [`ARCHITECTURE.md`](ARCHITECTURE.md) for the complete system architecture.

### 3. What Breaks First at 100,000 Fans & How to Scale
1. **Single-JVM WebSocket & Simulator Bottleneck:** At 100k concurrent WebSockets, one JVM exhausts file descriptors/memory and an uncoordinated `@Scheduled` simulator cannot scale horizontally. **Fix:** Introduce **Redis Pub/Sub** (broadcast balls/chat across stateless WS nodes), a distributed lock (Redisson / Postgres advisory lock) for the single active match simulator, and sticky/edge WS termination.
2. **Repeated Full-Cycle DB Reads:** Recomputing score from all `balls` rows on every `/score` and replay query bottlenecks PostgreSQL connections. **Fix:** Maintain incremental match score snapshots in Redis (write-through from simulator) and read replicas for historical `/balls?since=` catch-up.
3. **In-Memory Rate Limiter:** `ChatRateLimitService` uses per-JVM `ConcurrentHashMap`. **Fix:** Move the 5-msg/10s sliding window to Redis `INCR`/`ZSET` Lua scripts.

---

## Implemented API Contract

| Method & Path | Auth | Purpose |
| :--- | :--- | :--- |
| `GET /api/health` | Public | Health check (`{"status":"ok"}`) |
| `POST /api/auth/signup` | Public | Create `FAN` user `{email, password, name}` → `201 {token, user}` |
| `POST /api/auth/login` | Public | Authenticate `{email, password}` → `200 {token, user}` |
| `GET /api/auth/me` | Bearer | Current authenticated user profile |
| `GET /api/matches` | Public | List matches (includes slug `demo`) |
| `GET /api/matches/:id` | Public | Get match by numeric ID or slug (`demo`) |
| `GET /api/matches/:id/score` | Public | Live scoreboard, chase calculations & AI innings highlights |
| `GET /api/matches/:id/balls?since=<seq>` | Public | Deliveries after `seq` (`{"balls":[...]}`) |
| `WS /ws?matchId=<id>&since=<seq>` | Public | Native WebSocket stream (`{"type":"ball","seq":...}`) |
| `POST /api/matches/:id/predictions` | Bearer (`FAN`/`ADMIN`) | Submit next-over prediction `{innings, over, bucket}` (`0-5`, `6-10`, `11+`) |
| `GET /api/matches/:id/predictions` | Public | List current-cycle predictions |
| `GET /api/matches/:id/leaderboard` | Public | Persistent match leaderboard |
| `POST /api/matches/:id/chat` | Bearer (`FAN`/`ADMIN`) | Rate-limited (5/10s → `429`) & AI-moderated chat (`422` on abuse) |
| `GET /api/matches/:id/chat` | Public | Latest 100 chat messages |
| `POST /api/matches/:id/ask` | Public | Grounded Q&A `{question}` → `{"answer":"..."}` |
| `POST /api/matches/:id/simulate` | Bearer (`ADMIN`) | Manually trigger next delivery (`403` for `FAN`) |

---

## Local Setup & Verification

### Backend Tests (Isolated In-Memory H2)
```powershell
cd backend/backend
.\mvnw.cmd test
```

### Run Locally With Live Groq
```powershell
cd backend/backend
$env:GROQ_API_KEY = "<your-groq-api-key>"
$env:SPRING_TASK_SCHEDULING_ENABLED = "true"
$env:ENABLE_AI_COMMENTARY = "true"
.\mvnw.cmd -o spring-boot:test-run
```

### Frontend Lint, Build & Dev Server
```powershell
cd frontend
npm.cmd run lint
npm.cmd run build
npm.cmd run dev
```

### Environment Variables (Production / Render)
- `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`
- `GROQ_API_KEY`
- `ENABLE_AI_COMMENTARY` (`true` / `false`)
- Optional `ADMIN_EMAIL`, `ADMIN_PASSWORD`, `ADMIN_NAME` for admin account seeding
