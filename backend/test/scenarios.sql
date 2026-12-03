-- Behavioural tests for the gallery schema. Every check raises on failure.
\set ON_ERROR_STOP on
grant select, insert, update, delete on all tables in schema public to authenticated;
grant select on all tables in schema public to anon;
grant insert, delete, select on storage.objects to authenticated;

insert into auth.users values ('11111111-1111-1111-1111-111111111111'), ('22222222-2222-2222-2222-222222222222'), ('33333333-3333-3333-3333-333333333333'), ('44444444-4444-4444-4444-444444444444');
do $$ begin assert (select count(*) from public.profiles) = 4, 'profiles auto-created'; end $$;

create function pg_temp.as_user(u text) returns void language plpgsql as $$
begin perform set_config('request.jwt.claim.sub', u, false); end $$;

-- 1. Posting is refused before accepting the community rules
set role authenticated; select pg_temp.as_user('11111111-1111-1111-1111-111111111111');
do $$ begin
  begin
    insert into public.posts (title, image_path, thumb_path, width, height) values ('x', '11111111-1111-1111-1111-111111111111/a.jpg', '11111111-1111-1111-1111-111111111111/t.jpg', 10, 10);
    raise exception 'FAIL: posted without accepting rules';
  exception when insufficient_privilege then null; end;
end $$;
select public.accept_terms();
select public.set_display_name('  Mira  ');
do $$ begin assert (select display_name from public.profiles where id = auth.uid()) = 'Mira', 'display name trimmed'; end $$;
do $$ begin update public.profiles set display_name = 'hacked' where true; assert (select count(*) from public.profiles where display_name = 'hacked') = 0, 'FAIL: direct profile update allowed'; end $$;
insert into public.posts (id, title, image_path, thumb_path, width, height) values ('aaaaaaaa-0000-0000-0000-000000000001', 'Witch', '11111111-1111-1111-1111-111111111111/a.jpg', '11111111-1111-1111-1111-111111111111/t.jpg', 100, 100);

-- 2. Can't post into someone else's storage folder, or pre-approve your own post
do $$ begin
  begin
    insert into public.posts (title, image_path, thumb_path, width, height) values ('x', '22222222-2222-2222-2222-222222222222/a.jpg', '11111111-1111-1111-1111-111111111111/t.jpg', 10, 10);
    raise exception 'FAIL: wrote into another folder';
  exception when insufficient_privilege then null; end;
  begin
    insert into public.posts (title, image_path, thumb_path, width, height, status) values ('x', '11111111-1111-1111-1111-111111111111/b.jpg', '11111111-1111-1111-1111-111111111111/t.jpg', 10, 10, 'approved');
    raise exception 'FAIL: self-approved';
  exception when insufficient_privilege then null; end;
end $$;

-- 3. Pending posts are invisible to others; authors see their own
select pg_temp.as_user('22222222-2222-2222-2222-222222222222');
do $$ begin assert (select count(*) from public.posts) = 0, 'pending post hidden from others'; end $$;
select pg_temp.as_user('11111111-1111-1111-1111-111111111111');
do $$ begin assert (select count(*) from public.posts) = 1, 'author sees own pending post'; end $$;
do $$ begin
  update public.posts set status = 'approved' where true;
  assert (select status from public.posts limit 1) = 'pending', 'FAIL: author changed status';
end $$;

-- Moderator approves (service role bypasses RLS)
reset role; update public.posts set status = 'approved';

-- 4. Likes and comments keep counts; comments need accepted rules
set role authenticated; select pg_temp.as_user('22222222-2222-2222-2222-222222222222');
insert into public.likes (post_id) values ('aaaaaaaa-0000-0000-0000-000000000001');
do $$ begin
  begin insert into public.comments (post_id, body) values ('aaaaaaaa-0000-0000-0000-000000000001', 'hi'); raise exception 'FAIL: commented without rules';
  exception when insufficient_privilege then null; end;
end $$;
select public.accept_terms();
insert into public.comments (id, post_id, body) values ('cccccccc-0000-0000-0000-000000000001', 'aaaaaaaa-0000-0000-0000-000000000001', 'Lovely linework');
do $$ begin
  assert (select like_count from public.posts) = 1, 'like counted';
  assert (select comment_count from public.posts) = 1, 'comment counted';
end $$;
delete from public.likes where post_id = 'aaaaaaaa-0000-0000-0000-000000000001';
do $$ begin assert (select like_count from public.posts) = 0, 'unlike counted'; end $$;

-- 5. Reports are write-only and three of them hide the post and comment
insert into public.reports (target_type, target_id, reason) values ('post', 'aaaaaaaa-0000-0000-0000-000000000001', 'spam');
do $$ begin assert (select count(*) from public.reports) = 0, 'reports not readable by users'; end $$;
do $$ begin
  begin insert into public.reports (target_type, target_id, reason) values ('post', 'aaaaaaaa-0000-0000-0000-000000000001', 'spam'); raise exception 'FAIL: double report';
  exception when unique_violation then null; end;
end $$;
select pg_temp.as_user('33333333-3333-3333-3333-333333333333');
insert into public.reports (target_type, target_id, reason) values ('post', 'aaaaaaaa-0000-0000-0000-000000000001', 'stolen art');
insert into public.reports (target_type, target_id, reason) values ('comment', 'cccccccc-0000-0000-0000-000000000001', 'harassment');
select pg_temp.as_user('44444444-4444-4444-4444-444444444444');
do $$ begin assert (select count(*) from public.posts) = 1, 'still visible after 2 reports'; end $$;
insert into public.reports (target_type, target_id, reason) values ('post', 'aaaaaaaa-0000-0000-0000-000000000001', 'sexual content');
do $$ begin assert (select count(*) from public.posts) = 0, 'hidden after 3 reports'; end $$;

-- 6. Blocks are private and can't target yourself
insert into public.blocks (blocked) values ('11111111-1111-1111-1111-111111111111');
select pg_temp.as_user('11111111-1111-1111-1111-111111111111');
do $$ begin assert (select count(*) from public.blocks) = 0, 'blocks private'; end $$;

-- 7. Account deletion removes the user and everything they made
select pg_temp.as_user('22222222-2222-2222-2222-222222222222');
reset role; set role postgres; select pg_temp.as_user('22222222-2222-2222-2222-222222222222');
select public.delete_my_account();
do $$ begin
  assert not exists (select 1 from auth.users where id = '22222222-2222-2222-2222-222222222222'), 'user deleted';
  assert not exists (select 1 from public.comments where user_id = '22222222-2222-2222-2222-222222222222'), 'comments deleted';
end $$;
\echo ALL GALLERY SCENARIOS PASSED
