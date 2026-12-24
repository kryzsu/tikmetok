-- Who a user id (the Keycloak "sub") belongs to. Filled from the token when the user
-- opens the app. The teacher page shows only the id; the name stays in the database.
create table app_user (
  user_id    text        primary key,
  username   text,
  name       text,
  teacher    boolean     not null default false,
  first_seen timestamptz not null default now(),
  last_seen  timestamptz not null default now()
);
