-- Silpa Gallery schema for Supabase (Postgres). Run once in the Supabase SQL editor
-- (or `supabase db push`). Safe defaults for Google Play's user-generated content policy:
--  * users must accept the community rules before posting or commenting;
--  * every artwork is reviewed (status 'pending') before anyone else can see it;
--  * in-app reporting of posts, comments and users; 3 reports auto-hide content;
--  * blocking; rate limits; and in-app account deletion.

create extension if not exists pgcrypto;

-- ---------- Profiles ----------
create table if not exists public.profiles (
  id uuid primary key references auth.users (id) on delete cascade,
  display_name text not null default 'Artist' check (char_length(display_name) between 1 and 40),
  accepted_terms_at timestamptz,
  created_at timestamptz not null default now()
);
alter table public.profiles enable row level security;
create policy "profiles are public" on public.profiles for select using (true);

create or replace function public.handle_new_user() returns trigger
language plpgsql security definer set search_path = public as $$
begin
  insert into public.profiles (id, display_name) values (new.id, 'Artist ' || substr(new.id::text, 1, 4))
  on conflict (id) do nothing;
  return new;
end $$;
drop trigger if exists on_auth_user_created on auth.users;
create trigger on_auth_user_created after insert on auth.users
  for each row execute function public.handle_new_user();

create or replace function public.has_accepted_terms() returns boolean
language sql stable security definer set search_path = public as $$
  select exists (select 1 from public.profiles where id = auth.uid() and accepted_terms_at is not null)
$$;

-- Profile changes go through functions (simple POST calls; users can't touch other columns).
create or replace function public.accept_terms() returns void
language sql security definer set search_path = public as $$
  update public.profiles set accepted_terms_at = now() where id = auth.uid()
$$;
create or replace function public.set_display_name(name text) returns void
language sql security definer set search_path = public as $$
  update public.profiles set display_name = left(trim(name), 40) where id = auth.uid() and char_length(trim(name)) > 0
$$;
revoke all on function public.accept_terms(), public.set_display_name(text) from public;
grant execute on function public.accept_terms(), public.set_display_name(text) to authenticated;

-- ---------- Posts ----------
do $$ begin
  create type public.post_status as enum ('pending', 'approved', 'rejected', 'hidden');
exception when duplicate_object then null; end $$;

create table if not exists public.posts (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null default auth.uid() references public.profiles (id) on delete cascade,
  title text not null check (char_length(title) between 1 and 80),
  description text not null default '' check (char_length(description) <= 1000),
  tags text[] not null default '{}' check (cardinality(tags) <= 10),
  license text not null default 'all-rights-reserved' check (license in ('all-rights-reserved', 'cc-by', 'cc0')),
  allow_bank boolean not null default false,
  image_path text not null,
  thumb_path text not null,
  width int not null check (width > 0),
  height int not null check (height > 0),
  status public.post_status not null default 'pending',
  like_count int not null default 0,
  comment_count int not null default 0,
  report_count int not null default 0,
  created_at timestamptz not null default now()
);
create index if not exists posts_new on public.posts (status, created_at desc);
create index if not exists posts_top on public.posts (status, like_count desc, created_at desc);
create index if not exists posts_user on public.posts (user_id, created_at desc);
alter table public.posts enable row level security;
create policy "approved posts are public; authors see their own" on public.posts for select
  using (status = 'approved' or user_id = auth.uid());
create policy "post as yourself, pending review, after accepting rules" on public.posts for insert
  with check (user_id = auth.uid() and status = 'pending' and public.has_accepted_terms()
              and image_path like auth.uid()::text || '/%' and thumb_path like auth.uid()::text || '/%');
create policy "delete own posts" on public.posts for delete using (user_id = auth.uid());
-- No update policy: only moderators (dashboard / service role) change status.

-- At most 10 new posts per user per day.
create or replace function public.limit_posts() returns trigger
language plpgsql security definer set search_path = public as $$
begin
  if (select count(*) from public.posts where user_id = new.user_id and created_at > now() - interval '1 day') >= 10 then
    raise exception 'Daily posting limit reached';
  end if;
  return new;
end $$;
drop trigger if exists posts_rate_limit on public.posts;
create trigger posts_rate_limit before insert on public.posts for each row execute function public.limit_posts();

-- ---------- Likes ----------
create table if not exists public.likes (
  post_id uuid not null references public.posts (id) on delete cascade,
  user_id uuid not null default auth.uid() references public.profiles (id) on delete cascade,
  created_at timestamptz not null default now(),
  primary key (post_id, user_id)
);
alter table public.likes enable row level security;
create policy "likes are public" on public.likes for select using (true);
create policy "like as yourself" on public.likes for insert with check (user_id = auth.uid());
create policy "unlike your own" on public.likes for delete using (user_id = auth.uid());

create or replace function public.count_likes() returns trigger
language plpgsql security definer set search_path = public as $$
begin
  if tg_op = 'INSERT' then update public.posts set like_count = like_count + 1 where id = new.post_id;
  else update public.posts set like_count = greatest(like_count - 1, 0) where id = old.post_id; end if;
  return null;
end $$;
drop trigger if exists likes_count on public.likes;
create trigger likes_count after insert or delete on public.likes for each row execute function public.count_likes();

-- ---------- Comments ----------
create table if not exists public.comments (
  id uuid primary key default gen_random_uuid(),
  post_id uuid not null references public.posts (id) on delete cascade,
  user_id uuid not null default auth.uid() references public.profiles (id) on delete cascade,
  body text not null check (char_length(body) between 1 and 500),
  hidden boolean not null default false,
  report_count int not null default 0,
  created_at timestamptz not null default now()
);
create index if not exists comments_post on public.comments (post_id, created_at);
alter table public.comments enable row level security;
create policy "visible comments are public" on public.comments for select
  using (not hidden or user_id = auth.uid());
create policy "comment as yourself on approved posts after accepting rules" on public.comments for insert
  with check (user_id = auth.uid() and not hidden and public.has_accepted_terms()
              and exists (select 1 from public.posts p where p.id = post_id and p.status = 'approved'));
create policy "delete own comments" on public.comments for delete using (user_id = auth.uid());

create or replace function public.count_comments() returns trigger
language plpgsql security definer set search_path = public as $$
begin
  if tg_op = 'INSERT' then
    if (select count(*) from public.comments where user_id = new.user_id and created_at > now() - interval '1 hour') > 30 then
      raise exception 'Slow down: too many comments';
    end if;
    update public.posts set comment_count = comment_count + 1 where id = new.post_id;
  else update public.posts set comment_count = greatest(comment_count - 1, 0) where id = old.post_id; end if;
  return null;
end $$;
drop trigger if exists comments_count on public.comments;
create trigger comments_count after insert or delete on public.comments for each row execute function public.count_comments();

-- ---------- Reports (only moderators can read them) ----------
create table if not exists public.reports (
  id uuid primary key default gen_random_uuid(),
  reporter uuid not null default auth.uid() references public.profiles (id) on delete cascade,
  target_type text not null check (target_type in ('post', 'comment', 'user')),
  target_id uuid not null,
  reason text not null check (char_length(reason) between 1 and 300),
  created_at timestamptz not null default now(),
  unique (reporter, target_type, target_id)
);
alter table public.reports enable row level security;
create policy "report as yourself" on public.reports for insert with check (reporter = auth.uid());

create or replace function public.apply_report() returns trigger
language plpgsql security definer set search_path = public as $$
begin
  if new.target_type = 'post' then
    update public.posts set report_count = report_count + 1,
      status = case when report_count + 1 >= 3 and status = 'approved' then 'hidden'::public.post_status else status end
    where id = new.target_id;
  elsif new.target_type = 'comment' then
    update public.comments set report_count = report_count + 1, hidden = hidden or report_count + 1 >= 3
    where id = new.target_id;
  end if;
  return null;
end $$;
drop trigger if exists reports_apply on public.reports;
create trigger reports_apply after insert on public.reports for each row execute function public.apply_report();

-- ---------- Blocks ----------
create table if not exists public.blocks (
  blocker uuid not null default auth.uid() references public.profiles (id) on delete cascade,
  blocked uuid not null references public.profiles (id) on delete cascade,
  created_at timestamptz not null default now(),
  primary key (blocker, blocked),
  check (blocker <> blocked)
);
alter table public.blocks enable row level security;
create policy "see own blocks" on public.blocks for select using (blocker = auth.uid());
create policy "block as yourself" on public.blocks for insert with check (blocker = auth.uid());
create policy "unblock your own" on public.blocks for delete using (blocker = auth.uid());

-- ---------- Account deletion (Play requires it in-app) ----------
create or replace function public.delete_my_account() returns void
language plpgsql security definer set search_path = public, storage as $$
begin
  if auth.uid() is null then raise exception 'Not signed in'; end if;
  delete from storage.objects where bucket_id = 'artworks' and name like auth.uid()::text || '/%';
  delete from auth.users where id = auth.uid();
end $$;
revoke all on function public.delete_my_account() from public;
grant execute on function public.delete_my_account() to authenticated;

-- ---------- Moderation queue (dashboard / service role only) ----------
create or replace view public.moderation_queue with (security_invoker = true) as
  select p.id, p.title, p.description, p.status, p.report_count, p.created_at, pr.display_name, p.image_path
  from public.posts p join public.profiles pr on pr.id = p.user_id
  where p.status in ('pending', 'hidden') order by p.created_at;
revoke all on public.moderation_queue from anon, authenticated;

-- ---------- Image storage ----------
insert into storage.buckets (id, name, public) values ('artworks', 'artworks', true) on conflict (id) do nothing;
create policy "upload into your own folder" on storage.objects for insert to authenticated
  with check (bucket_id = 'artworks' and (storage.foldername(name))[1] = auth.uid()::text);
create policy "delete your own files" on storage.objects for delete to authenticated
  using (bucket_id = 'artworks' and (storage.foldername(name))[1] = auth.uid()::text);
