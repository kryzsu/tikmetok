create table course (
  id         text primary key,
  title      text not null,
  quiz_every int  not null default 3
);

create table chapter (
  id        bigserial primary key,
  course_id text not null references course (id) on delete cascade,
  title     text not null,
  position  int  not null
);

-- content is the lesson file the app renders (title, scene, cards, quiz).
-- The video fields are filled by the server, never by the teacher's JSON.
create table lesson (
  id            bigserial primary key,
  slug          text        not null unique,
  chapter_id    bigint      not null references chapter (id) on delete cascade,
  position      int         not null,
  content       json        not null, -- json, not jsonb: keeps the teacher's key order and formatting
  published     boolean     not null default false,
  video_status  text        not null default 'NONE' check (video_status in ('NONE', 'PROCESSING', 'READY', 'FAILED')),
  video_key     text,
  video_error   text,
  captions_key  text,
  updated_at    timestamptz not null default now()
);
create index lesson_chapter on lesson (chapter_id, position);

-- user_id is the "sub" of the Keycloak token: no names or e-mails are stored here.
create table user_state (
  user_id      text primary key,
  where_lesson text,
  reset_at     timestamptz not null default 'epoch'
);

create table lesson_progress (
  user_id    text        not null,
  lesson_id  bigint      not null references lesson (id) on delete cascade,
  seen       boolean     not null default false,
  saved      boolean     not null default false,
  unclear    boolean     not null default false,
  updated_at timestamptz not null default now(),
  primary key (user_id, lesson_id)
);

-- Every attempt is kept, so statistics can use first attempts even after a reset.
create table quiz_answer (
  id          bigserial primary key,
  user_id     text        not null,
  lesson_id   bigint      not null references lesson (id) on delete cascade,
  answer      int         not null,
  correct     boolean     not null,
  answered_at timestamptz not null default now()
);
create index quiz_answer_user on quiz_answer (user_id, lesson_id, answered_at);

-- A small job queue in the database: workers take jobs with FOR UPDATE SKIP LOCKED,
-- so several app instances can process videos without taking the same one.
create table video_job (
  id         bigserial primary key,
  lesson_id  bigint      not null references lesson (id) on delete cascade,
  source_key text        not null,
  status     text        not null default 'PENDING' check (status in ('PENDING', 'RUNNING', 'DONE', 'FAILED', 'CANCELLED')),
  attempts   int         not null default 0,
  error      text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create index video_job_pending on video_job (id) where status = 'PENDING';
