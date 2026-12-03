-- Silpa gallery, part 2: follows, collections, featured posts, timelapse replays and tag search.
-- Run after 0001_gallery.sql (SQL Editor → New query → paste → Run). Safe to run more than once.

-- ---------- Posts: featured flag, timelapse video, tag search ----------
alter table public.posts add column if not exists featured boolean not null default false;
alter table public.posts add column if not exists timelapse_path text;
create index if not exists posts_featured on public.posts (featured, created_at desc) where featured and status = 'approved';
create index if not exists posts_tags on public.posts using gin (tags);

-- Tags are stored lower-case, trimmed, without '#', and de-duplicated, so search is exact and simple.
create or replace function public.normalize_tags() returns trigger
language plpgsql as $$
begin
  new.tags := coalesce((select array_agg(distinct t) from (
    select left(lower(trim(both from replace(x, '#', ''))), 30) as t from unnest(new.tags) x
  ) s where t <> ''), '{}');
  return new;
end $$;
drop trigger if exists posts_normalize_tags on public.posts;
create trigger posts_normalize_tags before insert on public.posts for each row execute function public.normalize_tags();

-- Re-create the insert rule so a timelapse, like the images, must live in the poster's own folder,
-- and nobody can mark their own post as featured (moderators do that in the dashboard).
drop policy if exists "post as yourself, pending review, after accepting rules" on public.posts;
create policy "post as yourself, pending review, after accepting rules" on public.posts for insert
  with check (user_id = auth.uid() and status = 'pending' and not featured and public.has_accepted_terms()
              and image_path like auth.uid()::text || '/%' and thumb_path like auth.uid()::text || '/%'
              and (timelapse_path is null or timelapse_path like auth.uid()::text || '/%'));

-- ---------- Follows ----------
alter table public.profiles add column if not exists follower_count int not null default 0;
alter table public.profiles add column if not exists following_count int not null default 0;

create table if not exists public.follows (
  follower uuid not null default auth.uid() references public.profiles (id) on delete cascade,
  followee uuid not null references public.profiles (id) on delete cascade,
  created_at timestamptz not null default now(),
  primary key (follower, followee),
  check (follower <> followee)
);
create index if not exists follows_followee on public.follows (followee);
alter table public.follows enable row level security;
drop policy if exists "follows are public" on public.follows;
create policy "follows are public" on public.follows for select using (true);
drop policy if exists "follow as yourself" on public.follows;
create policy "follow as yourself" on public.follows for insert with check (follower = auth.uid());
drop policy if exists "unfollow your own" on public.follows;
create policy "unfollow your own" on public.follows for delete using (follower = auth.uid());

create or replace function public.count_follows() returns trigger
language plpgsql security definer set search_path = public as $$
begin
  if tg_op = 'INSERT' then
    update public.profiles set follower_count = follower_count + 1 where id = new.followee;
    update public.profiles set following_count = following_count + 1 where id = new.follower;
  else
    update public.profiles set follower_count = greatest(0, follower_count - 1) where id = old.followee;
    update public.profiles set following_count = greatest(0, following_count - 1) where id = old.follower;
  end if;
  return null;
end $$;
drop trigger if exists follows_count on public.follows;
create trigger follows_count after insert or delete on public.follows for each row execute function public.count_follows();

-- Newest approved posts from people you follow (RLS on posts still applies).
create or replace function public.following_feed(lim int default 30, off int default 0)
returns setof public.posts language sql stable security invoker set search_path = public as $$
  select p.* from public.posts p
  where p.status = 'approved' and p.user_id in (select followee from public.follows where follower = auth.uid())
  order by p.created_at desc limit least(lim, 60) offset off
$$;
grant execute on function public.following_feed(int, int) to authenticated;

-- ---------- Collections ----------
create table if not exists public.collections (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null default auth.uid() references public.profiles (id) on delete cascade,
  name text not null check (char_length(trim(name)) between 1 and 60),
  is_public boolean not null default false,
  created_at timestamptz not null default now()
);
create index if not exists collections_user on public.collections (user_id, created_at desc);
alter table public.collections enable row level security;
drop policy if exists "public collections, and your own" on public.collections;
create policy "public collections, and your own" on public.collections for select using (is_public or user_id = auth.uid());
drop policy if exists "create your own collections" on public.collections;
create policy "create your own collections" on public.collections for insert with check (user_id = auth.uid());
drop policy if exists "edit your own collections" on public.collections;
create policy "edit your own collections" on public.collections for update using (user_id = auth.uid()) with check (user_id = auth.uid());
drop policy if exists "delete your own collections" on public.collections;
create policy "delete your own collections" on public.collections for delete using (user_id = auth.uid());

-- At most 100 collections per person.
create or replace function public.limit_collections() returns trigger
language plpgsql security definer set search_path = public as $$
begin
  if (select count(*) from public.collections where user_id = new.user_id) >= 100 then raise exception 'Collection limit reached'; end if;
  return new;
end $$;
drop trigger if exists collections_limit on public.collections;
create trigger collections_limit before insert on public.collections for each row execute function public.limit_collections();

create table if not exists public.collection_items (
  collection_id uuid not null references public.collections (id) on delete cascade,
  post_id uuid not null references public.posts (id) on delete cascade,
  added_at timestamptz not null default now(),
  primary key (collection_id, post_id)
);
alter table public.collection_items enable row level security;
drop policy if exists "items of visible collections" on public.collection_items;
create policy "items of visible collections" on public.collection_items for select
  using (exists (select 1 from public.collections c where c.id = collection_id and (c.is_public or c.user_id = auth.uid())));
drop policy if exists "add to your own collections" on public.collection_items;
create policy "add to your own collections" on public.collection_items for insert
  with check (exists (select 1 from public.collections c where c.id = collection_id and c.user_id = auth.uid()));
drop policy if exists "remove from your own collections" on public.collection_items;
create policy "remove from your own collections" on public.collection_items for delete
  using (exists (select 1 from public.collections c where c.id = collection_id and c.user_id = auth.uid()));
