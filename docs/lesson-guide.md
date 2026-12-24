# Writing lessons for Tikmetok

This guide covers everything you need to write a lesson: what a lesson is, the JSON format, how the animation engine behaves, layout rules for the scene, how to write captions, cards and quizzes, and how to test and publish a lesson.

The short version of the format is in the README ("The lesson file"). This guide explains the reasons behind it and the traps.

---

## 1. What a lesson is

A lesson is one swipeable card in the feed. It has up to three parts:

| Part | What the student sees | Required? |
|---|---|---|
| **Scene** (or a video) | An animation of boxes and messages with a caption under it, and a play button and a timeline (scrubber) | One of scene or video, to publish |
| **Cards** | Tabs the student swipes through sideways: Summary, Explanation, Code, Term, Source | No, but every good lesson has them |
| **Quiz** | One multiple-choice question, shown after every few lessons | No, but every lesson in the seed course has one |

A lesson teaches **one idea**. If you find yourself writing "and also…" in the scene, it's probably two lessons.

**Target length:** a scene of 7–10 steps, 6–9 seconds each, so about one minute. The cards hold the depth; the scene holds the story.

---

## 2. Files and where things live

```
backend/src/main/resources/seed/
  course.json                 chapters and lesson order
  lessons/NN-short-name.json  one file per lesson
backend/src/main/resources/static/
  app.js                      the student app, including the animation engine and icons
  validate.js                 lesson checks shared by the app and the teacher page
backend/src/main/java/tikmetok/course/LessonValidator.java   the same checks on the server
backend/src/test/java/tikmetok/course/LessonValidatorTest.java
```

- **Slug** = file name without `.json`, e.g. `27-timeouts`. Allowed: lowercase letters, digits and `-`, starting with a letter or digit, at most 63 characters. The number prefix is just for keeping files unique and sorted; it does **not** decide the order in the course.
- **Order** comes from `course.json`, chapter by chapter.
- The seed files are loaded **only into an empty database** (`Seeder.java`). After that, the database is the live copy, edited on the teacher page or through the admin API. Keep the seed files in sync. They are the version in Git, and the test checks them.

### course.json

```json
{
  "id": "distributed-applications",
  "title": "Distributed Applications",
  "quizEvery": 3,
  "chapters": [
    { "title": "Why distribute?", "lessons": ["01-why-distribute", "21-tiers-dental-practice", "07-load-balancer"] }
  ]
}
```

`quizEvery: 3` means: after every 3 lessons the student gets the quizzes of those lessons. A wrongly answered quiz brings its lesson back at the end of the course.

---

## 3. The lesson file

```jsonc
{
  "title": "Timeouts: how long should you wait?",
  "scene": {
    "nodes": [ … ],
    "links": [ … ],
    "steps": [ … ]
  },
  "cards": [ … ],
  "quiz": { … }
}
```

`video` and `captionsFile` are set by the server after a video upload. Never write them by hand. If a lesson has a video, the video is shown instead of the scene.

### 3.1 Title

- Says the idea, not just the topic: "Timeouts: how long should you wait?" beats "Timeouts".
- A pattern that works: **Topic: the question or promise**. Examples: "Outbox: save and send without losing either", "Circuit breaker: stop calling a broken service".
- Keep it under about 60 characters; it's shown large and wraps.

---

## 4. The scene

### 4.1 Nodes

```json
{ "id": "pay", "name": "Payments", "icon": "card", "x": 84, "y": 40, "value": "load 40%", "state": "ok" }
```

| Field | Meaning |
|---|---|
| `id` | Used in links, messages and steps. Short and lowercase: `pay`, `db`, `p1`. Must be unique. |
| `name` | Label under the icon. Always visible while the node is visible. |
| `icon` | One of: `phone`, `server`, `database`, `queue`, `balancer`, `card`, `warehouse`, `truck`, `file`, `image`, `container`, `laptop`. Unknown names fall back to `server`. |
| `x`, `y` | Position in percent of the scene (0–100). See layout rules below. |
| `value` | Optional blue text under the name: the node's current state in words. |
| `state` | Optional starting state: `ok` (default), `warn`, `highlight`, `down`, `hidden`. |

**Choosing icons** (there is no "correct" icon, just be consistent):

| Icon | Typical use |
|---|---|
| `phone` | a patient or user, a mobile client, an SMS service |
| `laptop` | a developer, a receptionist, an admin, a browser, `oc` commands |
| `server` | a service, pod, node, kubelet, scheduler |
| `database` | databases, replicas, etcd |
| `queue` | Kafka topics, partitions, queues, caches |
| `balancer` | load balancer, Service, Route, gateway, circuit breaker |
| `card` | payments, Keycloak (identity), Secrets |
| `warehouse` | a registry, rooms/inventory |
| `file` | Dockerfile, Deployment YAML, ConfigMap, lease, log |
| `image` | a container image, ImageStream |
| `container` | a running container or pod |
| `truck` | shipping |

Adding a new icon means adding an SVG path to `ICONS` in `app.js` (drawn around 0,0, about ±32 wide and ±30 high, with classes `shape` and `stroke`) and adding its name to the README list.

### 4.2 Links

```json
"links": [["phone", "booking"], ["booking", "pay"]]
```

- A link is a line between two nodes. It means "these can talk". It isn't a direction.
- A link is referred to in steps as `"from-to"` **in the order you wrote it**: `["booking", "pay"]` is `"booking-pay"`, never `"pay-booking"`.
- A link is hidden automatically while either of its nodes is hidden.
- Messages don't need a link; they fly in a straight line between any two nodes. Add a link when the connection itself is part of the story.

### 4.3 Steps

```json
{ "seconds": 8,
  "caption": "Payments hangs: its database is locked. No answer comes back.",
  "messages": [{ "from": "booking", "to": "pay", "text": "charge €40", "lost": false }],
  "state":     { "pay": "warn" },
  "value":     { "pay": "hanging" },
  "linkState": { "booking-pay": "broken" } }
```

| Field | Meaning |
|---|---|
| `seconds` | Duration of the step, more than 0. |
| `caption` | Text shown under the scene during this step. |
| `messages` | Bubbles flying from one node to another. `lost: true` stops the bubble halfway and marks it as lost. |
| `state` | Node states to set: `ok`, `warn` (amber), `highlight`, `down` (red with an X), `hidden`. |
| `value` | Node values to set. `""` clears a value. |
| `linkState` | `broken` (red dashed), `hidden`, or `""` to return to normal. |

### 4.4 How the engine applies steps (important)

1. **Everything is cumulative.** The state at step N is: the node defaults, then the changes of steps 1…N applied in order. A value or state you set stays until a later step changes it. To undo something, set it back explicitly (`"state": {"b": "ok"}`, `"value": {"b": ""}`, `"linkState": {"svc-b": ""}`).
2. **Timing of changes:**
   - A step **without** messages applies its changes immediately when it starts.
   - A step **with** messages applies its changes at **66%** of the step, when the bubbles arrive. So "send a request, then the node turns red" needs just one step.
3. **Messages** fly from 16% to 84% of the path during the first ~64% of the step, then fade out. All messages of a step fly at the same time.
4. **The timeline is scrubbable.** Every frame is calculated from the time alone, so you can jump to any moment and it looks right. No hidden state.
5. **Starting state:** before step 1 is applied, nodes show their `state` and `value` from the node list. If step 1 has messages, the starting picture is visible for the first two thirds of step 1.
6. A node with `"state": "hidden"` in the node list doesn't exist yet visually. Reveal it later with `"state": {"id": "ok"}`. This is how new pods, replicas or services "appear".

### 4.5 Layout rules

The scene is drawn in a 360 × 400 viewBox; `x` and `y` are percentages of that. One `x` unit is 3.6 px, one `y` unit is 4 px. The icon is about 64 px wide, the name sits 50 px below the node's centre, and the value 70 px below.

**Safe area:** `x` from about 10 to 90, `y` from about 8 to 78. Below 78 the value text is cut off at the bottom (a node that never shows a value can go down to about 84); above 8 the icon touches the top edge.

**Common grids that work:**

| Layout | Positions |
|---|---|
| 3 in a row | x = 14, 50, 86 |
| 4 in a row | x = 12, 38, 64, 90 (short names only) |
| 2 rows | y = 12 and y = 70 (or 10 / 76) |
| 3 rows | y = 12, 42, 72 |
| triangle | top (50, 10), bottom (16, 74) and (84, 74) |
| hub and spokes | centre (50, 42), others at the corners |

**Text needs room.** Names and values are centred under the node and may overlap their neighbours. A useful estimate is **about 2 x-units per character**. Two nodes on the same row (`y` within 10) need:

```
distance in x  ≥  (length of text A + length of text B) / 2 × 2.05 + 2
```

Check this for the names **and** for every pair of values that are shown at the same time. Example: "span A: 0–2410 ms" (17) next to "span B: 2390 ms" (15) needs 35 units; at 32 they collide.

**Other limits that keep scenes readable:**

- Names up to about 18 characters, values up to about 24.
- Message text up to about 18 characters (the bubble is `length × 7.8 + 22` px wide).
- 3–6 nodes. Seven is crowded; more than that, split the lesson.
- Nodes at least ~18 units apart in `x` or ~22 in `y`.
- Don't let links cross icons. Move nodes or drop the link.

### 4.6 Captions

The caption carries the story; the animation illustrates it.

- **One or two short sentences**, under about 230 characters. The student reads while the animation plays.
- **Concrete:** "Payments hangs: its database is locked" rather than "a downstream dependency experiences latency".
- **Say what changes and why it matters:** "…so the Service stops sending it requests."
- **Present tense, plain English.** Introduce each term once, in context ("this is a poison message"). The Term card defines it properly.
- **Seconds:** about 1 second per 4–5 words, minimum 6. Steps with several messages or a big change need 8–9.

### 4.7 A good scene arc

Most lessons in the course follow this shape:

1. **Normal situation** (1–2 steps): what works and how.
2. **The problem** (2–3 steps): something fails, and you show the consequence for a person (a patient sees an error, gets three SMS…).
3. **The fix** (2–3 steps): the pattern, step by step.
4. **The limit or trade-off** (1–2 steps): what the fix costs or doesn't cover.

Showing the failure first is what makes the fix memorable.

### 4.8 The running story

The course uses one world: **a dental practice that grows into a clinic chain**. It has a booking service, patients booking on phones, receptionists, payments, rooms, SMS reminders, X-ray archive, Kafka, OpenShift. Reusing it means students don't have to learn a new domain for every lesson, and lessons can refer to each other ("remember the failed 1.6 rollout"). Use concrete, believable details: "book Tue 10:00", "€40", "Mrs. Kovács".

---

## 5. Cards

```json
"cards": [
  { "type": "summary", "text": ["…", "", "…"] },
  { "type": "explanation", "text": [ … ] },
  { "type": "code", "title": "Java", "text": [ … ] },
  { "type": "term", "text": [ … ] },
  { "type": "source", "text": [ … ] }
]
```

- `type`: `summary`, `explanation`, `code`, `term`, `source`. The tab is named after the type (Summary, Explanation, Code, Term, Source), unless you give a `title`. Use `title` for code cards: "Java", "Dockerfile", "YAML", "Commands".
- You may have several cards of one type, e.g. two code cards "Deployment" and "Commands".
- `text` is a list of lines (a single string also works).

### 5.1 Text formatting (all cards except code)

| Write | Result |
|---|---|
| `**bold**` | bold |
| `` `code` `` | inline code |
| an empty line `""` | new paragraph |
| consecutive lines starting with `- ` | bullet list |
| other consecutive lines | one paragraph with line breaks |

Nothing else is markdown: no headings, links, numbered-list rendering or nesting. For a "heading" inside a card use a bold line followed by an empty line. Numbered lists are written as plain lines (`1. …`).

**Code cards** are shown as-is in a monospaced block: no formatting, whitespace kept. Keep lines under about 70 characters; long lines scroll.

### 5.2 What each card is for

- **Summary:** the lesson in 3–6 lines. If the student reads only this, they have the idea. Bold the key terms.
- **Explanation:** the depth the scene couldn't show:
  - when to use it and when not,
  - the important settings and their defaults,
  - **common mistakes** (this section is often the most valuable),
  - how it relates to other lessons.

  Bold lead-ins such as `**Common mistakes**` help scanning.
- **Code:** a small, realistic, correct example in the stack the course uses (Java 21, Spring Boot, Kafka clients, Docker, `oc`, OpenShift YAML). Comments explain the important lines. Use `…` for parts that don't matter.
- **Term:** 4–6 definitions, one line each: `**Term:** definition.`
- **Source:** where to read more: official documentation, the original paper or book, well-known articles. Names only; titles are enough to search.

### 5.3 Accuracy

These lessons teach professionals. Before publishing:

- Check every command, flag, property name, default value and API in the current documentation.
- Prefer stable, current APIs (e.g. `apps/v1` Deployments rather than the deprecated DeploymentConfig).
- Don't name products as examples unless you're sure of the claim. For example, group video calls in Google Meet go through media servers, so they aren't an example of direct P2P video.
- Numbers in the story should add up (99% × 99% × 99% ≈ 97%; 0.5% of 30 days ≈ 3.6 hours).

---

## 6. The quiz

```json
"quiz": {
  "question": "A call to Payments times out after 2 seconds. What do you know about the charge?",
  "answers": ["It failed, so it is safe to charge again", "It succeeded, because the request was sent", "Nothing: it may or may not have happened"],
  "correct": 3,
  "explanation": "The request may have been lost, processed slowly, or processed with the answer lost…"
}
```

- `correct` counts **from 1**.
- 3 answers are the norm (at least 2).
- **Test understanding, not recall.** Ask about a situation ("the database is down for 2 minutes and…") rather than a definition.
- **Wrong answers should be tempting:** use the misconceptions the lesson corrects.
- Answers of similar length and style; the right one shouldn't stand out by being the longest.
- **Vary the position** of the correct answer across lessons.
- The `explanation` is shown after answering, right or wrong. Explain why the right answer is right **and** why the tempting one is wrong.

---

## 7. Workflow

### 7.1 Write and check locally

1. Pick the next free number and write `backend/src/main/resources/seed/lessons/NN-name.json`.
2. Add the slug to the right chapter in `seed/course.json`, in the position where it should appear.
3. Run the validator test. It checks every lesson listed in `course.json` and that the file exists:

   ```
   cd backend
   mvn -q test -Dtest=LessonValidatorTest
   ```

   It also asserts the total number of lessons; update that number when you add or remove lessons.

The validator catches: missing title, missing scene/video, duplicate node IDs, non-numeric positions, links/messages/states/values pointing to unknown nodes, unknown states, unknown link names (watch the `from-to` order!), non-positive seconds, and quiz `correct` out of range.

It does **not** catch layout problems. For those, run the layout checker:

```
python3 tools/check-lessons.py          # every lesson in course.json
python3 tools/check-lessons.py 27 38    # only these (by number or slug)
```

It applies the rules from 4.5 at every step, with the values shown at that moment: safe area, nodes too close, overlapping names or values, long labels and captions, unknown link names, quiz range. Long message texts are printed as notes: allowed, but look at them in the browser. Its text-width estimate is slightly cautious, so a borderline overlap is worth a look rather than an automatic fix. It exits with 1 when it finds a problem.

### 7.2 Publish to the running app

Start the system (see README "Running"), then either:

- **Teacher page** (`/teacher.html`, user `teacher`): create the lesson in a chapter, paste the JSON into the editor, save, publish. The editor shows the same validation messages.
- **Admin API** (with a teacher token from Keycloak):

  | Call | Body |
  |---|---|
  | `POST /api/admin/chapters` | `{"title": "Observability"}` |
  | `POST /api/admin/lessons` | `{"chapterId": 8, "slug": "54-logs-metrics-traces", "content": { …lesson… }}` |
  | `PUT /api/admin/lessons/{slug}` | `{"content": { … }}`: update |
  | `PUT /api/admin/lessons/{slug}/published` | `{"published": true}` |
  | `POST /api/admin/lessons/{slug}/move` | `{"direction": -1}`: one place up (`1` = down) |
  | `POST /api/admin/chapters/{id}/move` | `{"direction": -1}` |
  | `PUT /api/admin/lessons/{slug}/chapter` | `{"chapterId": 8}` |

  New lessons and chapters are added at the end; move them into place afterwards.

A published lesson must stay valid: saving invalid content to a published lesson is refused.

**Many lessons at once:** `tools/sync-lessons.py` makes the running app match the seed. It creates missing chapters and lessons, publishes them and reorders everything to match `course.json`. It also **overwrites the content of existing lessons with their seed files**, so copy any teacher-page edits into the seed first. It never deletes. Run `python3 tools/sync-lessons.py --dry-run` to see what it would do. The URLs and the teacher login are taken from environment variables, with defaults for the local setup (see the top of the script).

### 7.3 Look at it

Open the app, find the lesson (the search box filters by title), and play it. Then scrub to the frames that matter:

- the first frame (starting state),
- each step where nodes appear, disappear or change state,
- the last frame.

Check: no text overlaps, nothing is cut off at the bottom, the right node is red at the right moment, broken links look broken, hidden nodes come and go as intended, and the captions match what you see.

Then swipe through every card, and answer the quiz once right and once wrong.

### 7.4 Before committing

- [ ] Validator test passes.
- [ ] `tools/check-lessons.py` reports no problems for the lesson.
- [ ] Lesson is in `course.json` at the right place.
- [ ] Layout checked in the browser (first, key and last frames).
- [ ] Facts, commands and defaults verified.
- [ ] Quiz has one clearly right answer and plausible wrong ones.
- [ ] Seed file and database content are the same.
- [ ] If you added an icon: `app.js` and the README icon list updated.

---

## 8. Common mistakes

| Mistake | Symptom | Fix |
|---|---|---|
| Link name in the wrong order | "no such link: pay-booking" | Use the order from `links`: `booking-pay` |
| Forgetting that state is cumulative | A node stays red or a value stays visible for the rest of the lesson | Reset it in the step where it should end |
| Changing state in a step with messages, expecting it at once | The node changes only when the bubble arrives | Intended; split into two steps if you need the change first |
| A node at `y` > 78 | Value text cut off at the bottom | Move it up (76 is the usual bottom row) |
| Long values on close neighbours | Overlapping blue text | Shorten the value or move the nodes apart (rule in 4.5) |
| Long message text | Huge bubble covering nodes | 18 characters or fewer |
| Too much in one lesson | 14 steps, 8 nodes | Split into two lessons |
| Editing only the database (teacher page) | Git and a fresh install lose the change | Copy the change into the seed file |
| Editing only the seed file | The running app doesn't change | Update through the teacher page or `PUT /api/admin/lessons/{slug}` |
| `correct` counted from 0 | Validator error, or the wrong answer marked right | Count from 1 |

---

## 9. A minimal complete example

```json
{
  "title": "Retries: try again, carefully",
  "scene": {
    "nodes": [
      { "id": "booking", "name": "Booking", "icon": "server", "x": 16, "y": 42 },
      { "id": "pay", "name": "Payments", "icon": "card", "x": 84, "y": 42 }
    ],
    "links": [["booking", "pay"]],
    "steps": [
      { "seconds": 7, "caption": "A short network hiccup: the charge request is lost.",
        "messages": [{ "from": "booking", "to": "pay", "text": "charge", "lost": true }] },
      { "seconds": 6, "caption": "Booking waits 200 ms and tries again with the same idempotency key. It works.",
        "messages": [{ "from": "booking", "to": "pay", "text": "charge (retry)" }, { "from": "pay", "to": "booking", "text": "ok" }],
        "value": { "pay": "charged once" } }
    ]
  },
  "cards": [
    { "type": "summary", "text": ["Retry **temporary** failures, with a pause and an idempotency key."] },
    { "type": "term", "text": ["**Retry:** sending the same request again after a failure."] }
  ],
  "quiz": {
    "question": "What makes a retried payment safe?",
    "answers": ["A longer timeout", "An idempotency key", "Retrying faster"],
    "correct": 2,
    "explanation": "With the same key, Payments recognises the repeat and doesn't charge twice."
  }
}
```

For full-size examples, see `seed/lessons/24-openshift-probes-rollout.json` (cumulative state, hidden nodes reused, link states), `27-timeouts.json` (a classic problem → fix → limit arc) and `38-kafka-partitions.json` (links shown and hidden as assignments change).
