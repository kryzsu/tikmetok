# Tikmetok – a short-video learning app

A learning app for university students that you scroll through like TikTok. Students
swipe vertically through lessons (a video or an animation with captions), swipe
sideways to read text cards, and get a quiz after every few lessons. The first course
is *Distributed Applications*.

This is **phase 1 (MVP)** of the plan: login, teacher uploads, quizzes, and progress
stored on the server.

```
browser (index.html, teacher.html)
   │  OIDC + PKCE            ┌──────────── Keycloak (login, roles)
   ├─────────────────────────┘
   │  REST + Bearer token
   ▼
Spring Boot API ──── PostgreSQL (course, lessons, progress, quiz answers, video_job queue)
   │
   └─ VideoWorker: video_job queue → FFmpeg → /media/<uuid>.mp4
```

## Running

The whole system with Docker:

```
docker compose up --build
```

Then open http://localhost:8080. Users:

| user      | password  | role                                     |
|-----------|-----------|------------------------------------------|
| `student` | `student` | student                                  |
| `teacher` | `teacher` | teacher (can also open the teacher page) |

Keycloak admin console: http://localhost:8081 (`admin` / `admin`).

### Development

Run only the database and Keycloak in Docker, and the app with Maven:

```
docker compose up -d db keycloak
cd backend
mvn spring-boot:run
```

Tests (they use Testcontainers, so Docker must be running):

```
cd backend
mvn test
```

Without FFmpeg on your machine, uploaded videos are published without conversion.
The Docker image includes FFmpeg.

### Opening it from a phone or another computer

By default everything is set up for `localhost`. To open the app at your machine's
network address (for example `http://192.168.1.20:8080` from a phone on the same
Wi-Fi), start it with `PUBLIC_HOST` set to that address:

```
PUBLIC_HOST=192.168.1.20 docker compose up --build
```

`PUBLIC_HOST` is used for Keycloak's public address (`KC_HOSTNAME`), for the
Keycloak address the app gives the browser, and in the realm file's allowed
redirect URIs (`${PUBLIC_HOST:localhost}`). `localhost` keeps working.

In development mode, pass the same address to the app:

```
PUBLIC_HOST=192.168.1.20 docker compose up -d db keycloak
cd backend
TIKMETOK_AUTH_URL=http://192.168.1.20:8081/realms/tikmetok mvn spring-boot:run
```

Notes:

- Keycloak imports the realm file only when it starts with no data (in dev mode its
  data lives in the container). After changing `PUBLIC_HOST`, recreate it:
  `docker compose up -d --force-recreate keycloak`. The demo users have fixed IDs in
  the realm file, so their progress in the app is kept.
- Over plain HTTP on a network address, browsers don't offer `crypto.subtle`; the
  login code then uses its own SHA-256 for the PKCE challenge (`auth.js`).
- With `PUBLIC_HOST` set, the login page is always served from that address, also
  when you open the app via `localhost`, so the machine must be reachable there.

## The course

The seed course *Distributed Applications* has 62 lessons in 11 chapters:

| Chapter | Topics |
|---|---|
| Why distribute? | one machine's limits, tiers, load balancer, microservices vs. monolith, sync vs. async, P2P, hybrid P2P |
| Failures on the network | lost responses, timeouts, retries with backoff, idempotency, circuit breaker, bulkheads |
| Data on several machines | replication, read-your-writes, CAP, sharding, caching, lost update, locking |
| Transactions | two-phase commit, saga, outbox |
| Messaging with Kafka | at-most-once, at-least-once, exactly-once, partitions and consumer groups, dead-letter topic, choreography vs. orchestration |
| Containers with Docker | first container, run options, images, publish, pull and run, layers, multi-stage builds, image security, volumes, networking, Compose |
| Running on OpenShift | Route/Service/Deployment/Pod, ConfigMap and Secret, requests and limits, probes and rollback, graceful shutdown, blue-green and canary, storage, builds, network policies |
| Autoscaling | scaling on requests and on events, scaling down safely, cluster autoscaling |
| Observability | logs, metrics and traces; distributed tracing; SLOs and alerting |
| Time and coordination | clocks, leader election, Raft |
| Security | service-to-service authentication, OpenID Connect login, rate limiting |

## Where things are

| | |
|---|---|
| `backend/src/main/resources/static/index.html`, `app.js` | the student app (the prototype's engine, connected to the API) |
| `.../static/teacher.html`, `teacher.js` | teacher page: chapters, lessons, JSON editor, video and caption upload, statistics |
| `.../static/auth.js` | login with Keycloak (authorization code + PKCE), API calls |
| `.../static/validate.js` | lesson file checks, shared by both pages |
| `backend/src/main/java/tikmetok/` | Spring Boot API |
| `backend/src/main/resources/db/migration/` | database schema (Flyway) |
| `backend/src/main/resources/seed/` | the first course; loaded into an empty database |
| `keycloak/tikmetok-realm.json` | realm, client, roles, demo users |
| `docs/lesson-guide.md` | how to write lessons |
| `tools/check-lessons.py` | layout checks for the seed lessons |
| `tools/sync-lessons.py` | makes a running app match the seed lessons |

## API

Every `/api/**` call needs a Bearer token, except `/api/config`. `/api/admin/**` is
available only with the `teacher` role.

| | |
|---|---|
| `GET /api/course` | the whole course with its published lessons; with `?preview=true`, teachers also get drafts |
| `GET /api/progress` | your own progress: seen, saved, "I don't get it", quiz answers, where you are |
| `PUT /api/progress/lessons/{id}` | `{"seen":true}`, `{"saved":true}`, `{"unclear":true}`: only the given field changes |
| `POST /api/progress/quiz/{id}` | `{"answer":0}` (counted from 0). The server decides whether it's correct |
| `PUT /api/progress/where` · `DELETE /api/progress` | where you are · start over (statistics keep the first attempt) |
| `GET /api/admin/course`, `/api/admin/stats` | teacher view, aggregated statistics |
| `GET /api/admin/users`, `/api/admin/users/{id}` | per-student progress (Neptun code and ID, never names) |
| `POST/PUT/DELETE /api/admin/chapters…`, `/api/admin/lessons…` | editing, ordering, publishing |
| `POST /api/admin/lessons/{id}/video` · `/captions` | upload a video (MP4, MOV, M4V, WebM) · captions (WebVTT) |

## The lesson file

A lesson is one JSON object. It can be edited on the teacher page; the server saves
and validates it.

The full guide to writing lessons (scene, layout, cards, quiz, publishing) is in
[docs/lesson-guide.md](docs/lesson-guide.md).

```jsonc
{
  "title": "Idempotency: asking twice is fine",
  "scene": {                       // animation; an uploaded video is shown instead, if there is one
    "nodes": [ { "id": "orders", "name": "Orders", "icon": "server", "x": 50, "y": 10, "value": "", "state": "ok" } ],
    "links": [ ["orders", "payments"] ],
    "steps": [
      { "seconds": 5, "caption": "Caption for this step",
        "messages": [ { "from": "orders", "to": "payments", "text": "€100, K7", "lost": false } ],
        "state":     { "orders": "warn" },        // ok | warn | highlight | down | hidden
        "value":     { "payments": "charged" },   // blue text under the node
        "linkState": { "orders-payments": "broken" } }  // broken | hidden
    ]
  },
  "cards": [                       // cards the student swipes through sideways
    { "type": "summary", "text": ["A paragraph with **bold** and `code`", "", "- a list item"] }
    // type: summary | explanation | code | term | source; "title" overrides the tab name
  ],
  "quiz": { "question": "…?", "answers": ["A", "B", "C"], "correct": 1, "explanation": "…" }  // correct: counted from 1
}
```

- `x`, `y`: a number from 0 to 100, a percentage of the scene's width or height.
- Icons: `phone`, `server`, `database`, `queue`, `balancer`, `card`, `warehouse`, `truck`, `file`, `image`, `container`, `laptop`.
- `video` and `captionsFile` are set by the server after an upload; they can't be written by hand.
- A draft can be saved without a scene or video; publishing needs one of them.
- `quizEvery` (set in the course, currently 3): the quizzes come after this many lessons. A lesson
  whose quiz was answered wrongly comes back at the end of the course.

Checking the seed lessons:

```
cd backend && mvn -q test -Dtest=LessonValidatorTest   # every lesson in course.json is valid
python3 tools/check-lessons.py                         # layout: positions, overlapping labels
```

## Running on a server or NAS

For an internet-facing install behind HTTPS (production-mode Keycloak, passwords from `.env`),
see [deploy/nas/README.md](deploy/nas/README.md).
For OpenShift (also the free Developer Sandbox), see [deploy/openshift/README.md](deploy/openshift/README.md).

## Privacy

Students register themselves on the Keycloak sign-in page ("Register") and must enter their
6-character **Neptun code**; every new account gets the `student` role. The code travels in the
token as the `neptun` claim, and one code can belong to only one account (the app refuses a second).

When a user opens the app, the `app_user` table records their Keycloak ID (`sub`), username,
name and Neptun code. Teachers see, on the **Students** tab, every student's progress by Neptun
code and ID, and can open one student lesson by lesson. Names and emails are never sent to the
teacher page; they stay in the database (and in Keycloak). The **Statistics** tab stays aggregated.

The demo users have the codes `DEMO01` (student) and `TEACH1` (teacher).

## Not done yet (planned for phase 2)

- HLS in several qualities, and a CDN; for now one fast-starting 720p MP4 is made.
- Object storage (S3/MinIO); for now videos are kept in the `media-dir` directory.
- Media files are public (with unguessable UUID names); files of deleted lessons are kept.
- Several courses, university SSO, statistics over time.
