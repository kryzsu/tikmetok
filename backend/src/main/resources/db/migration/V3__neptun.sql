-- The student's Neptun code, from the token (students enter it when they register).
-- Teachers see it on the Students page. One code belongs to one account.
alter table app_user add column neptun text;
create unique index app_user_neptun on app_user (neptun) where neptun is not null;
