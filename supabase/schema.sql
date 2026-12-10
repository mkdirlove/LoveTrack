-- LoveTrack schema for Supabase (free tier).
-- Run once: Supabase dashboard -> SQL Editor -> New query -> paste -> Run.
-- Safe to re-run.

-- =========================================================== core tables

-- Pairs: a 6-character code shared by the two people.
create table if not exists public.pairs (
  code       text primary key,
  created_at timestamptz not null default now()
);

-- Members: one row per phone, pointing at its pair, holding its latest location.
create table if not exists public.members (
  user_id    uuid primary key references auth.users(id) on delete cascade,
  pair_code  text not null references public.pairs(code) on delete cascade,
  joined_at  timestamptz not null default now(),
  lat        double precision,
  lng        double precision,
  accuracy   real,
  battery    int,
  updated_at timestamptz
);
create index if not exists members_pair_idx on public.members(pair_code);

-- Thinking-of-you pings.
create table if not exists public.pings (
  id         bigint generated always as identity primary key,
  pair_code  text not null references public.pairs(code) on delete cascade,
  sender_id  uuid not null references auth.users(id) on delete cascade,
  created_at timestamptz not null default now()
);
create index if not exists pings_pair_time_idx on public.pings(pair_code, created_at);

-- Chat messages.
create table if not exists public.messages (
  id         bigint generated always as identity primary key,
  pair_code  text not null references public.pairs(code) on delete cascade,
  sender_id  uuid not null references auth.users(id) on delete cascade,
  body       text not null check (char_length(body) between 1 and 1000),
  created_at timestamptz not null default now()
);
create index if not exists messages_pair_time_idx on public.messages(pair_code, created_at);

-- Saved places (geofences). hide_location = nothing is shared while inside.
create table if not exists public.places (
  id            bigint generated always as identity primary key,
  pair_code     text not null references public.pairs(code) on delete cascade,
  created_by    uuid not null references auth.users(id) on delete cascade,
  name          text not null check (char_length(name) between 1 and 40),
  lat           double precision not null,
  lng           double precision not null,
  radius_m      int not null default 150 check (radius_m between 30 and 2000),
  hide_location boolean not null default false,
  created_at    timestamptz not null default now()
);
create index if not exists places_pair_idx on public.places(pair_code);

-- Arrival and departure events, one row per change.
create table if not exists public.place_events (
  id         bigint generated always as identity primary key,
  pair_code  text not null references public.pairs(code) on delete cascade,
  user_id    uuid not null references auth.users(id) on delete cascade,
  place_id   bigint not null references public.places(id) on delete cascade,
  kind       text not null check (kind in ('arrive', 'leave')),
  created_at timestamptz not null default now()
);
create index if not exists place_events_pair_time_idx on public.place_events(pair_code, created_at);

-- Route history: sampled positions, kept for 24 hours by the app.
create table if not exists public.track_points (
  id          bigint generated always as identity primary key,
  pair_code   text not null references public.pairs(code) on delete cascade,
  user_id     uuid not null references auth.users(id) on delete cascade,
  lat         double precision not null,
  lng         double precision not null,
  recorded_at timestamptz not null default now()
);
create index if not exists track_points_pair_time_idx on public.track_points(pair_code, recorded_at);

-- ======================================================= row level security

alter table public.pairs        enable row level security;
alter table public.members      enable row level security;
alter table public.pings        enable row level security;
alter table public.messages     enable row level security;
alter table public.places       enable row level security;
alter table public.place_events enable row level security;
alter table public.track_points enable row level security;

-- Returns the caller's pair code. SECURITY DEFINER so policies don't recurse into themselves.
create or replace function public.my_pair_code()
returns text
language sql
stable
security definer
set search_path = public
as $$
  select pair_code from public.members where user_id = auth.uid()
$$;

-- members: read my pair; update only my own row (location).
drop policy if exists members_read_pair on public.members;
create policy members_read_pair on public.members
  for select to authenticated
  using (pair_code = public.my_pair_code());

drop policy if exists members_update_own on public.members;
create policy members_update_own on public.members
  for update to authenticated
  using (user_id = auth.uid())
  with check (user_id = auth.uid() and pair_code = public.my_pair_code());

-- pings
drop policy if exists pings_read on public.pings;
create policy pings_read on public.pings
  for select to authenticated using (pair_code = public.my_pair_code());
drop policy if exists pings_insert on public.pings;
create policy pings_insert on public.pings
  for insert to authenticated
  with check (sender_id = auth.uid() and pair_code = public.my_pair_code());

-- messages
drop policy if exists messages_read on public.messages;
create policy messages_read on public.messages
  for select to authenticated using (pair_code = public.my_pair_code());
drop policy if exists messages_insert on public.messages;
create policy messages_insert on public.messages
  for insert to authenticated
  with check (sender_id = auth.uid() and pair_code = public.my_pair_code());

-- places: both read; only the creator can add (as self) or delete.
drop policy if exists places_read on public.places;
create policy places_read on public.places
  for select to authenticated using (pair_code = public.my_pair_code());
drop policy if exists places_insert on public.places;
create policy places_insert on public.places
  for insert to authenticated
  with check (created_by = auth.uid() and pair_code = public.my_pair_code());
drop policy if exists places_delete on public.places;
create policy places_delete on public.places
  for delete to authenticated using (created_by = auth.uid());

-- place_events
drop policy if exists place_events_read on public.place_events;
create policy place_events_read on public.place_events
  for select to authenticated using (pair_code = public.my_pair_code());
drop policy if exists place_events_insert on public.place_events;
create policy place_events_insert on public.place_events
  for insert to authenticated
  with check (user_id = auth.uid() and pair_code = public.my_pair_code());

-- track_points: both read; each user writes and prunes only their own.
drop policy if exists track_read on public.track_points;
create policy track_read on public.track_points
  for select to authenticated using (pair_code = public.my_pair_code());
drop policy if exists track_insert on public.track_points;
create policy track_insert on public.track_points
  for insert to authenticated
  with check (user_id = auth.uid() and pair_code = public.my_pair_code());
drop policy if exists track_delete on public.track_points;
create policy track_delete on public.track_points
  for delete to authenticated using (user_id = auth.uid());

-- ============================================================ RPC functions

-- Create a new pair for the signed-in user (or return their existing pair).
create or replace function public.create_pair()
returns text
language plpgsql
security definer
set search_path = public
as $$
declare
  uid      uuid := auth.uid();
  existing text;
  new_code text;
  attempt  int  := 0;
begin
  if uid is null then
    raise exception 'not signed in';
  end if;

  select pair_code into existing from public.members where user_id = uid;
  if found then
    return existing;
  end if;

  loop
    select string_agg(
             substr('ABCDEFGHJKLMNPQRSTUVWXYZ23456789', floor(random() * 32)::int + 1, 1),
             '')
      into new_code
      from generate_series(1, 6);
    begin
      insert into public.pairs(code) values (new_code);
      exit;
    exception when unique_violation then
      attempt := attempt + 1;
      if attempt > 10 then
        raise exception 'could not allocate a code, try again';
      end if;
    end;
  end loop;

  insert into public.members(user_id, pair_code) values (uid, new_code);
  return new_code;
end;
$$;

-- Join an existing pair. A pair holds at most two members.
create or replace function public.join_pair(p_code text)
returns text
language plpgsql
security definer
set search_path = public
as $$
declare
  uid   uuid := auth.uid();
  code  text := upper(trim(p_code));
  cnt   int;
begin
  if uid is null then
    raise exception 'not signed in';
  end if;

  if exists (select 1 from public.members where user_id = uid and pair_code = code) then
    return code;
  end if;
  if exists (select 1 from public.members where user_id = uid) then
    raise exception 'this phone is already paired with someone else';
  end if;

  -- Lock the pair row so two simultaneous joins can't both take the last slot.
  perform 1 from public.pairs where pairs.code = join_pair.p_code for update;
  if not found then
    raise exception 'no pair with that code';
  end if;

  select count(*) into cnt from public.members where pair_code = code;
  if cnt >= 2 then
    raise exception 'that code is already used by two people';
  end if;

  insert into public.members(user_id, pair_code) values (uid, code);
  return code;
end;
$$;

revoke execute on function public.create_pair()    from public, anon;
revoke execute on function public.join_pair(text)  from public, anon;
revoke execute on function public.my_pair_code()   from public, anon;
grant  execute on function public.create_pair()    to authenticated;
grant  execute on function public.join_pair(text)  to authenticated;
grant  execute on function public.my_pair_code()   to authenticated;

-- ========================================================= realtime (live updates)
-- Pushes partner location and new route points to the apps as they're written.
-- Row Level Security still applies, so each phone only receives its own pair's rows.
alter table public.members      replica identity full;
alter table public.track_points replica identity full;

do $$ begin
  alter publication supabase_realtime add table public.members;
exception when duplicate_object then null;
end $$;

do $$ begin
  alter publication supabase_realtime add table public.track_points;
exception when duplicate_object then null;
end $$;

-- ============================================================ nicknames
-- Each phone sets its own nickname. Partners can read it through the existing members policy,
-- and members_update_own already lets you change only your own row.
alter table public.members add column if not exists nickname text
  check (nickname is null or char_length(nickname) between 1 and 24);

-- Pings are pushed live too, so the partner's heart animation plays while the app is open.
alter table public.pings replica identity full;
do $$ begin
  alter publication supabase_realtime add table public.pings;
exception when duplicate_object then null;
end $$;

-- ========================================================= round 2 features
-- 1. On my way: a status on my member row (walking / driving / late) and when I set it.
alter table public.members add column if not exists status text
  check (status is null or status in ('walking', 'driving', 'late'));
alter table public.members add column if not exists status_at timestamptz;

-- 5. Relationship counter: dates live on the pair, and both members can read and change them.
alter table public.pairs add column if not exists together_since date;
alter table public.pairs add column if not exists anniversary date;

drop policy if exists pairs_read on public.pairs;
create policy pairs_read on public.pairs
  for select to authenticated using (code = public.my_pair_code());

drop policy if exists pairs_update on public.pairs;
create policy pairs_update on public.pairs
  for update to authenticated
  using (code = public.my_pair_code())
  with check (code = public.my_pair_code());

-- 3. SOS alerts. Either member can resolve an alert.
create table if not exists public.sos_alerts (
  id         bigint generated always as identity primary key,
  pair_code  text not null references public.pairs(code) on delete cascade,
  sender_id  uuid not null references auth.users(id) on delete cascade,
  lat        double precision,
  lng        double precision,
  resolved   boolean not null default false,
  created_at timestamptz not null default now()
);
create index if not exists sos_pair_time_idx on public.sos_alerts(pair_code, created_at);
alter table public.sos_alerts enable row level security;

drop policy if exists sos_read on public.sos_alerts;
create policy sos_read on public.sos_alerts
  for select to authenticated using (pair_code = public.my_pair_code());

drop policy if exists sos_insert on public.sos_alerts;
create policy sos_insert on public.sos_alerts
  for insert to authenticated
  with check (sender_id = auth.uid() and pair_code = public.my_pair_code());

drop policy if exists sos_resolve on public.sos_alerts;
create policy sos_resolve on public.sos_alerts
  for update to authenticated
  using (pair_code = public.my_pair_code())
  with check (pair_code = public.my_pair_code());

alter table public.sos_alerts replica identity full;
do $$ begin
  alter publication supabase_realtime add table public.sos_alerts;
exception when duplicate_object then null;
end $$;

-- 4. Shared moments: photo metadata in a table, image files in a private storage bucket.
create table if not exists public.moments (
  id           bigint generated always as identity primary key,
  pair_code    text not null references public.pairs(code) on delete cascade,
  user_id      uuid not null references auth.users(id) on delete cascade,
  storage_path text not null,
  caption      text check (caption is null or char_length(caption) <= 200),
  lat          double precision,
  lng          double precision,
  created_at   timestamptz not null default now()
);
create index if not exists moments_pair_time_idx on public.moments(pair_code, created_at);
alter table public.moments enable row level security;

drop policy if exists moments_read on public.moments;
create policy moments_read on public.moments
  for select to authenticated using (pair_code = public.my_pair_code());

drop policy if exists moments_insert on public.moments;
create policy moments_insert on public.moments
  for insert to authenticated
  with check (user_id = auth.uid() and pair_code = public.my_pair_code());

insert into storage.buckets (id, name, public)
values ('moments', 'moments', false)
on conflict (id) do nothing;

-- Image files live under <pair_code>/<file>, so only that pair's members can read or upload them.
drop policy if exists moments_files_read on storage.objects;
create policy moments_files_read on storage.objects
  for select to authenticated
  using (bucket_id = 'moments' and (storage.foldername(name))[1] = public.my_pair_code());

drop policy if exists moments_files_insert on storage.objects;
create policy moments_files_insert on storage.objects
  for insert to authenticated
  with check (bucket_id = 'moments' and (storage.foldername(name))[1] = public.my_pair_code());

-- Moments: people can delete only their own photos. Storage deletes are limited to the pair's folder.
drop policy if exists moments_delete on public.moments;
create policy moments_delete on public.moments
  for delete to authenticated using (user_id = auth.uid());

drop policy if exists moments_files_delete on storage.objects;
create policy moments_files_delete on storage.objects
  for delete to authenticated
  using (bucket_id = 'moments' and (storage.foldername(name))[1] = public.my_pair_code());

-- ========================================================= round 3 features
-- Chat media: a message can carry a photo, video or voice note in a private bucket.
alter table public.messages add column if not exists kind text not null default 'text'
  check (kind in ('text', 'image', 'video', 'audio'));
alter table public.messages add column if not exists media_path text;
alter table public.messages add column if not exists duration_ms int;

insert into storage.buckets (id, name, public)
values ('chat-media', 'chat-media', false)
on conflict (id) do nothing;

drop policy if exists chat_media_read on storage.objects;
create policy chat_media_read on storage.objects
  for select to authenticated
  using (bucket_id = 'chat-media' and (storage.foldername(name))[1] = public.my_pair_code());
drop policy if exists chat_media_insert on storage.objects;
create policy chat_media_insert on storage.objects
  for insert to authenticated
  with check (bucket_id = 'chat-media' and (storage.foldername(name))[1] = public.my_pair_code());

-- Home check-in: arriving at a place marked as home sends "Home safe" to the chat.
alter table public.places add column if not exists is_home boolean not null default false;

-- Meet-ups: a shared meeting point with a time. Each person's arrival is recorded.
create table if not exists public.meetups (
  id         bigint generated always as identity primary key,
  pair_code  text not null references public.pairs(code) on delete cascade,
  created_by uuid not null references auth.users(id) on delete cascade,
  name       text not null check (char_length(name) between 1 and 40),
  lat        double precision not null,
  lng        double precision not null,
  meet_at    timestamptz not null,
  created_at timestamptz not null default now()
);
alter table public.meetups enable row level security;
drop policy if exists meetups_read on public.meetups;
create policy meetups_read on public.meetups
  for select to authenticated using (pair_code = public.my_pair_code());
drop policy if exists meetups_insert on public.meetups;
create policy meetups_insert on public.meetups
  for insert to authenticated
  with check (created_by = auth.uid() and pair_code = public.my_pair_code());
drop policy if exists meetups_delete on public.meetups;
create policy meetups_delete on public.meetups
  for delete to authenticated using (created_by = auth.uid());

create table if not exists public.meetup_arrivals (
  meetup_id  bigint not null references public.meetups(id) on delete cascade,
  pair_code  text not null references public.pairs(code) on delete cascade,
  user_id    uuid not null references auth.users(id) on delete cascade,
  arrived_at timestamptz not null default now(),
  primary key (meetup_id, user_id)
);
alter table public.meetup_arrivals enable row level security;
drop policy if exists meetup_arrivals_read on public.meetup_arrivals;
create policy meetup_arrivals_read on public.meetup_arrivals
  for select to authenticated using (pair_code = public.my_pair_code());
drop policy if exists meetup_arrivals_insert on public.meetup_arrivals;
create policy meetup_arrivals_insert on public.meetup_arrivals
  for insert to authenticated
  with check (user_id = auth.uid() and pair_code = public.my_pair_code());

-- Weekly recap: distance walked per person per day. Each phone writes only its own rows.
create table if not exists public.daily_distance (
  pair_code text not null references public.pairs(code) on delete cascade,
  user_id   uuid not null references auth.users(id) on delete cascade,
  day       date not null,
  meters    double precision not null default 0,
  primary key (pair_code, user_id, day)
);
alter table public.daily_distance enable row level security;
drop policy if exists daily_distance_read on public.daily_distance;
create policy daily_distance_read on public.daily_distance
  for select to authenticated using (pair_code = public.my_pair_code());
drop policy if exists daily_distance_write on public.daily_distance;
create policy daily_distance_write on public.daily_distance
  for insert to authenticated
  with check (user_id = auth.uid() and pair_code = public.my_pair_code());
drop policy if exists daily_distance_update on public.daily_distance;
create policy daily_distance_update on public.daily_distance
  for update to authenticated
  using (user_id = auth.uid()) with check (user_id = auth.uid());

-- ============================================================
-- Round 4: accounts. Guests can register with email and password, sign in on
-- a new phone, sign out, and delete their account.
-- Every user table references auth.users with ON DELETE CASCADE, so deleting
-- the auth user removes all of that user's data.
-- ============================================================

create or replace function public.delete_my_account()
returns void
language plpgsql
security definer
set search_path = public, auth
as $$
declare
  uid uuid := auth.uid();
begin
  if uid is null then
    raise exception 'Not signed in';
  end if;
  delete from auth.users where id = uid;
end;
$$;

revoke all on function public.delete_my_account() from public, anon;
grant execute on function public.delete_my_account() to authenticated;

-- ============================================================
-- Round 5: shared daily mood, per user per day
-- ============================================================

create table if not exists public.moods (
  pair_code text not null references public.pairs(code) on delete cascade,
  user_id   uuid not null references auth.users(id) on delete cascade,
  day       date not null,
  mood      text not null check (char_length(mood) between 1 and 16),
  primary key (pair_code, user_id, day)
);

alter table public.moods enable row level security;

drop policy if exists moods_read on public.moods;
create policy moods_read on public.moods
  for select to authenticated using (pair_code = public.my_pair_code());

drop policy if exists moods_insert on public.moods;
create policy moods_insert on public.moods
  for insert to authenticated
  with check (user_id = auth.uid() and pair_code = public.my_pair_code());

drop policy if exists moods_update on public.moods;
create policy moods_update on public.moods
  for update to authenticated
  using (user_id = auth.uid())
  with check (user_id = auth.uid() and pair_code = public.my_pair_code());
