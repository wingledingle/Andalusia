-- Behavioural tests for 0002_social.sql. Run on a fresh database after the stub and both migrations.
\set ON_ERROR_STOP on
grant select, insert, update, delete on all tables in schema public to authenticated;
grant select on all tables in schema public to anon;
insert into auth.users values ('11111111-1111-1111-1111-111111111111'), ('22222222-2222-2222-2222-222222222222'), ('33333333-3333-3333-3333-333333333333');
create function pg_temp.as_user(u text) returns void language plpgsql as $$ begin perform set_config('request.jwt.claim.sub', u, false); end $$;

-- Mira (1) posts twice, with messy tags and a timelapse in her own folder.
set role authenticated; select pg_temp.as_user('11111111-1111-1111-1111-111111111111');
select public.accept_terms();
insert into public.posts (id, title, image_path, thumb_path, timelapse_path, width, height, tags)
  values ('aaaaaaaa-0000-0000-0000-000000000001', 'Witch', '11111111-1111-1111-1111-111111111111/a.jpg', '11111111-1111-1111-1111-111111111111/t.jpg',
          '11111111-1111-1111-1111-111111111111/a.mp4', 100, 100, array['#Anime', 'anime', ' Witch ', '']);
do $$ begin assert (select tags from public.posts where id = 'aaaaaaaa-0000-0000-0000-000000000001') = array['anime', 'witch'], 'tags normalized'; end $$;
-- A timelapse in someone else's folder is refused; so is self-featuring.
do $$ begin
  begin
    insert into public.posts (title, image_path, thumb_path, timelapse_path, width, height) values ('x', '11111111-1111-1111-1111-111111111111/b.jpg', '11111111-1111-1111-1111-111111111111/t.jpg', '22222222-2222-2222-2222-222222222222/x.mp4', 10, 10);
    raise exception 'FAIL: foreign timelapse accepted';
  exception when insufficient_privilege then null; end;
  begin
    insert into public.posts (title, image_path, thumb_path, width, height, featured) values ('x', '11111111-1111-1111-1111-111111111111/b.jpg', '11111111-1111-1111-1111-111111111111/t.jpg', 10, 10, true);
    raise exception 'FAIL: self-featured';
  exception when insufficient_privilege then null; end;
end $$;
insert into public.posts (id, title, image_path, thumb_path, width, height, tags)
  values ('aaaaaaaa-0000-0000-0000-000000000002', 'Pending one', '11111111-1111-1111-1111-111111111111/c.jpg', '11111111-1111-1111-1111-111111111111/t2.jpg', 100, 100, array['sketch']);
reset role; update public.posts set status = 'approved', featured = true where id = 'aaaaaaaa-0000-0000-0000-000000000001';

-- Sam (2) follows Mira; can't follow as someone else or follow himself.
set role authenticated; select pg_temp.as_user('22222222-2222-2222-2222-222222222222');
insert into public.follows (followee) values ('11111111-1111-1111-1111-111111111111');
do $$ begin
  begin insert into public.follows (follower, followee) values ('33333333-3333-3333-3333-333333333333', '11111111-1111-1111-1111-111111111111'); raise exception 'FAIL: followed as someone else';
  exception when insufficient_privilege then null; end;
  begin insert into public.follows (followee) values ('22222222-2222-2222-2222-222222222222'); raise exception 'FAIL: self-follow';
  exception when check_violation then null; end;
end $$;
do $$ begin assert (select follower_count from public.profiles where id = '11111111-1111-1111-1111-111111111111') = 1, 'follower counted'; end $$;
do $$ begin assert (select following_count from public.profiles where id = '22222222-2222-2222-2222-222222222222') = 1, 'following counted'; end $$;
-- Following feed: only the approved post.
do $$ begin assert (select count(*) from public.following_feed()) = 1, 'following feed shows approved posts of followees'; end $$;
-- Tag search and featured feed.
do $$ begin assert (select count(*) from public.posts where tags @> array['anime']) = 1, 'tag search'; end $$;
do $$ begin assert (select count(*) from public.posts where featured) = 1, 'featured feed'; end $$;

-- Collections: Sam keeps a private and a public one.
insert into public.collections (id, name) values ('cccccccc-0000-0000-0000-000000000001', 'Refs');
insert into public.collections (id, name, is_public) values ('cccccccc-0000-0000-0000-000000000002', 'Faves', true);
insert into public.collection_items (collection_id, post_id) values ('cccccccc-0000-0000-0000-000000000001', 'aaaaaaaa-0000-0000-0000-000000000001'), ('cccccccc-0000-0000-0000-000000000002', 'aaaaaaaa-0000-0000-0000-000000000001');

-- Kim (3) sees only the public collection and can't add to Sam's.
select pg_temp.as_user('33333333-3333-3333-3333-333333333333');
do $$ begin assert (select count(*) from public.collections) = 1, 'only public collections visible'; end $$;
do $$ begin assert (select count(*) from public.collection_items) = 1, 'only items of public collections visible'; end $$;
do $$ begin
  begin insert into public.collection_items (collection_id, post_id) values ('cccccccc-0000-0000-0000-000000000002', 'aaaaaaaa-0000-0000-0000-000000000001'); raise exception 'FAIL: added to a stranger''s collection';
  exception when insufficient_privilege or unique_violation then null; end;
end $$;
do $$ begin update public.collections set name = 'hacked' where true; assert (select count(*) from public.collections where name = 'hacked') = 0, 'FAIL: edited a stranger''s collection'; end $$;
do $$ begin assert (select count(*) from public.following_feed()) = 0, 'empty following feed for someone who follows nobody'; end $$;

-- Unfollow updates counts.
select pg_temp.as_user('22222222-2222-2222-2222-222222222222');
delete from public.follows where followee = '11111111-1111-1111-1111-111111111111';
do $$ begin assert (select follower_count from public.profiles where id = '11111111-1111-1111-1111-111111111111') = 0, 'unfollow counted'; end $$;
reset role;
select 'social scenarios passed' as result;
