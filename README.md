# Tikmetok – rövid videós tanulóapp

TikTok-szerűen pörgethető tanulóapp egyetemistáknak. A hallgató függőlegesen
lapozza a leckéket (videó vagy animáció felirattal), oldalra húzva olvassa a
szövegkártyákat, és néhány lecke után kvízt kap. Az első kurzus: *Distributed
Applications*.

Ez a terv **1. MVP** fázisa: belépés, oktatói feltöltés, kvíz, a haladás a szerveren.

```
böngésző (index.html, teacher.html)
   │  OIDC + PKCE            ┌──────────── Keycloak (belépés, szerepek)
   ├─────────────────────────┘
   │  REST + Bearer token
   ▼
Spring Boot API ──── PostgreSQL (kurzus, leckék, haladás, kvízválaszok, video_job sor)
   │
   └─ VideoWorker: video_job sorból → FFmpeg → /media/<uuid>.mp4
```

## Indítás

Az egész rendszer Dockerrel:

```
docker compose up --build
```

Utána nyisd meg a http://localhost:8080 címet. Felhasználók:

| felhasználó | jelszó    | szerep                          |
|-------------|-----------|---------------------------------|
| `student`   | `student` | hallgató                        |
| `teacher`   | `teacher` | oktató (az oktatói oldalt is látja) |

A Keycloak admin felülete: http://localhost:8081 (`admin` / `admin`).

### Fejlesztés

Csak az adatbázis és a Keycloak fusson Dockerben, az app Mavennel:

```
docker compose up -d db keycloak
cd backend
mvn spring-boot:run
```

Tesztek (Testcontainers, tehát Docker kell hozzá):

```
cd backend
mvn test
```

Ha nincs FFmpeg a gépen, a feltöltött videó konvertálás nélkül kerül ki. A
Docker-image tartalmazza az FFmpeget.

## Mi hol van

| | |
|---|---|
| `backend/src/main/resources/static/index.html`, `app.js` | a hallgatói app (a prototípus motorja, API-ra kötve) |
| `.../static/teacher.html`, `teacher.js` | oktatói oldal: fejezetek, leckék, JSON-szerkesztő, videó- és feliratfeltöltés, statisztika |
| `.../static/auth.js` | belépés Keycloakkal (authorization code + PKCE), API-hívások |
| `.../static/validate.js` | a leckefájl ellenőrzése, közös a két oldalnak |
| `backend/src/main/java/tikmetok/` | Spring Boot API |
| `backend/src/main/resources/db/migration/` | adatbázisséma (Flyway) |
| `backend/src/main/resources/seed/` | az első kurzus; üres adatbázisba ez töltődik be |
| `keycloak/tikmetok-realm.json` | realm, kliens, szerepek, demo felhasználók |

## API

Minden `/api/**` hívás Bearer tokent kér, kivéve a `/api/config`-ot. A `/api/admin/**`
csak `teacher` szereppel érhető el.

| | |
|---|---|
| `GET /api/course` | a teljes kurzus a közzétett leckékkel; `?preview=true` oktatónak a piszkozatokkal együtt |
| `GET /api/progress` | a saját haladás: látott, mentett, „nem értem”, kvízválaszok, hol tart |
| `PUT /api/progress/lessons/{id}` | `{"seen":true}`, `{"saved":true}`, `{"unclear":true}` – csak a megadott mező változik |
| `POST /api/progress/quiz/{id}` | `{"answer":0}` (0-tól számozva). A helyességet a szerver dönti el |
| `PUT /api/progress/where` · `DELETE /api/progress` | hol tart · újrakezdés (a statisztika megtartja az első próbálkozást) |
| `GET /api/admin/course`, `/api/admin/stats` | oktatói nézet, összesített statisztika |
| `POST/PUT/DELETE /api/admin/chapters…`, `/api/admin/lessons…` | szerkesztés, sorrend, közzététel |
| `POST /api/admin/lessons/{id}/video` · `/captions` | videó (MP4, MOV, M4V, WebM) · felirat (WebVTT) feltöltése |

## A leckefájl

Egy lecke egy JSON-objektum. Az oktatói oldalon szerkeszthető; a szerver menti
és ellenőrzi.

Részletes útmutató a leckeíráshoz (jelenet, elrendezés, kártyák, kvíz, közzététel):
[docs/lesson-guide.md](docs/lesson-guide.md).

```jsonc
{
  "title": "Idempotency: asking twice is fine",
  "scene": {                       // animáció; ha van feltöltött videó, az látszik helyette
    "nodes": [ { "id": "orders", "name": "Orders", "icon": "server", "x": 50, "y": 10, "value": "", "state": "ok" } ],
    "links": [ ["orders", "payments"] ],
    "steps": [
      { "seconds": 5, "caption": "Felirat ehhez a lépéshez",
        "messages": [ { "from": "orders", "to": "payments", "text": "€100, K7", "lost": false } ],
        "state":     { "orders": "warn" },        // ok | warn | highlight | down | hidden
        "value":     { "payments": "charged" },   // a csomópont alatti kék szöveg
        "linkState": { "orders-payments": "broken" } }  // broken | hidden
    ]
  },
  "cards": [                       // oldalra húzható kártyák
    { "type": "summary", "text": ["Bekezdés **félkövérrel** és `kóddal`", "", "- lista"] }
    // type: summary | explanation | code | term | source; "title" felülírja a fül nevét
  ],
  "quiz": { "question": "…?", "answers": ["A", "B", "C"], "correct": 1, "explanation": "…" }  // correct: 1-től számozva
}
```

- `x`, `y`: 0–100 közötti szám, a jelenet szélességének/magasságának százaléka.
- Ikonok: `phone`, `server`, `database`, `queue`, `balancer`, `card`, `warehouse`, `truck`, `file`, `image`, `container`, `laptop`.
- A `video` és `captionsFile` mezőt a szerver tölti ki a feltöltés után, kézzel nem írható.
- Piszkozat menthető jelenet vagy videó nélkül is; közzétenni csak úgy lehet, ha van valamelyik.
- `quizEvery` (a kurzusban, most 3): ennyi lecke után jönnek a kvízek. A rosszul
  megválaszolt kvíz leckéje a kurzus végén újra előjön.

## Adatvédelem

A szerver a felhasználót csak a Keycloak-azonosítójával (`sub`) tárolja, nevet és
e-mailt nem. Az oktató csak összesített számokat lát.

## Ami még hiányzik (a terv 2. fázisától)

- HLS több minőségben és CDN; most egy 720p-s, gyorsan induló MP4 készül.
- Objektumtár (S3/MinIO); most a videók a `media-dir` könyvtárban vannak.
- A médiafájlok nyilvánosak (nem kitalálható UUID-s névvel); a törölt leckék fájljai megmaradnak.
- Több kurzus, egyetemi SSO, statisztika időben.
