-- Silpa Gallery safety: mature-content filter with an age check, and automatic screening of new posts.
-- Run after 0001_gallery.sql and 0002_social.sql.
--  * Artists mark posts as mature; screening and moderators can mark them too.
--  * Mature posts are hidden from everyone except signed-in adults (18+) who turned them on.
--  * The date of birth is private (own row only) and can't be changed once given.
--  * New posts are screened automatically: words in the title, description and tags are checked
--    against a moderator-managed list, and the app adds on-device image findings. Flags are shown to
--    moderators in the review queue; every post is still reviewed by a person before it appears.

-- ---------- Viewer settings (private) ----------
create table if not exists public.viewer_settings (
  user_id uuid primary key default auth.uid() references public.profiles (id) on delete cascade,
  birth_date date,
  show_mature boolean not null default false,
  updated_at timestamptz not null default now()
);
alter table public.viewer_settings enable row level security;
create policy "read your own settings" on public.viewer_settings for select using (user_id = auth.uid());
-- No insert/update policies: changes go through set_mature_content(), which enforces the age check.

create or replace function public.set_mature_content(show boolean, birth date default null) returns void
language plpgsql security definer set search_path = public as $$
declare known date;
begin
  if auth.uid() is null then raise exception 'Not signed in'; end if;
  if birth is not null and (birth > current_date or birth < date '1900-01-01') then raise exception 'Please enter a real date of birth'; end if;
  select birth_date into known from public.viewer_settings where user_id = auth.uid();
  if known is not null and birth is not null and birth <> known then raise exception 'Your date of birth can''t be changed'; end if;
  known := coalesce(known, birth);
  if show and known is null then raise exception 'Enter your date of birth first'; end if;
  if show and known > (current_date - interval '18 years')::date then raise exception 'Mature content is only for people aged 18 or older'; end if;
  insert into public.viewer_settings (user_id, birth_date, show_mature, updated_at) values (auth.uid(), known, show, now())
    on conflict (user_id) do update set birth_date = excluded.birth_date, show_mature = excluded.show_mature, updated_at = now();
end $$;
revoke all on function public.set_mature_content(boolean, date) from public;
grant execute on function public.set_mature_content(boolean, date) to authenticated;

create or replace function public.viewer_sees_mature() returns boolean
language sql stable security definer set search_path = public as $$
  select coalesce((select show_mature and birth_date is not null and birth_date <= (current_date - interval '18 years')::date
                   from public.viewer_settings where user_id = auth.uid()), false)
$$;
grant execute on function public.viewer_sees_mature() to anon, authenticated;

-- ---------- Posts: mature flag and screening results ----------
alter table public.posts add column if not exists mature boolean not null default false;
alter table public.posts add column if not exists auto_flags text[] not null default '{}';

drop policy if exists "approved posts are public; authors see their own" on public.posts;
create policy "approved posts are public, mature ones to opted-in adults" on public.posts for select
  using ((status = 'approved' and (not mature or public.viewer_sees_mature())) or user_id = auth.uid());

-- ---------- Automatic screening ----------
-- action: 'flag' = tell moderators; 'mature' = mark the post mature; 'reject' = refuse the post outright.
create table if not exists public.screen_terms (
  term text primary key check (term = lower(term) and char_length(term) between 2 and 40),
  action text not null check (action in ('flag', 'mature', 'reject'))
);
alter table public.screen_terms enable row level security; -- no policies: moderators manage it from the dashboard
insert into public.screen_terms (term, action) values
  ('nsfw', 'mature'), ('nude', 'mature'), ('nudes', 'mature'), ('nudity', 'mature'), ('naked', 'mature'),
  ('hentai', 'mature'), ('lewd', 'mature'), ('ecchi', 'mature'), ('r18', 'mature'), ('explicit', 'mature'),
  ('gore', 'mature'), ('guro', 'mature'), ('porn', 'mature'), ('xxx', 'mature'), ('sexy', 'flag'),
  ('loli', 'reject'), ('lolicon', 'reject'), ('shota', 'reject'), ('shotacon', 'reject'), ('cp', 'reject'),
  ('underage', 'reject'), ('child porn', 'reject'),
  ('kys', 'flag'), ('kill yourself', 'flag'), ('onlyfans', 'flag'), ('telegram', 'flag'), ('whatsapp', 'flag'), ('crypto', 'flag')
on conflict (term) do nothing;

create or replace function public.screen_post() returns trigger
language plpgsql security definer set search_path = public as $$
declare
  body text := ' ' || regexp_replace(lower(coalesce(new.title, '') || ' ' || coalesce(new.description, '') || ' ' || array_to_string(new.tags, ' ')), '[^a-z0-9]+', ' ', 'g') || ' ';
  t record;
  flags text[];
begin
  -- Keep only well-formed on-device findings sent by the app ("device:<name>"), at most 5.
  select coalesce(array_agg(distinct f), '{}') into flags
    from (select f from unnest(coalesce(new.auto_flags, '{}')) f where f ~ '^device:[a-z-]{1,30}$' limit 5) s;
  if 'device:mature' = any(flags) then new.mature := true; end if;
  for t in select term, action from public.screen_terms loop
    if position(' ' || regexp_replace(t.term, '[^a-z0-9]+', ' ', 'g') || ' ' in body) > 0 then
      if t.action = 'reject' then raise exception 'This post breaks the community rules and can''t be published'; end if;
      if t.action = 'mature' then new.mature := true; end if;
      flags := flags || ('text:' || t.term);
    end if;
  end loop;
  if (select created_at from public.profiles where id = new.user_id) > now() - interval '1 day' then flags := flags || 'new-account'::text; end if;
  new.auto_flags := flags;
  return new;
end $$;
drop trigger if exists posts_zz_screen on public.posts;
-- Named to run after the rate limit and tag normalization triggers (Postgres fires them alphabetically).
create trigger posts_zz_screen before insert on public.posts for each row execute function public.screen_post();

-- ---------- Moderation queue now shows screening results ----------
drop view if exists public.moderation_queue;
create view public.moderation_queue with (security_invoker = true) as
  select p.id, p.title, p.description, p.status, p.report_count, p.created_at, pr.display_name, p.image_path, p.mature, p.auto_flags
  from public.posts p join public.profiles pr on pr.id = p.user_id
  where p.status in ('pending', 'hidden')
  order by cardinality(p.auto_flags) desc, p.created_at;
revoke all on public.moderation_queue from anon, authenticated;
