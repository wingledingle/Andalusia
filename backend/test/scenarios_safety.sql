-- Behavioural tests for 0003_safety.sql. Run on a fresh database after the stub and all migrations.
\set ON_ERROR_STOP on
grant select, insert, update, delete on all tables in schema public to authenticated;
grant select on all tables in schema public to anon;
insert into auth.users values ('11111111-1111-1111-1111-111111111111'), ('22222222-2222-2222-2222-222222222222'), ('33333333-3333-3333-3333-333333333333');
create function pg_temp.as_user(u text) returns void language plpgsql as $$ begin perform set_config('request.jwt.claim.sub', u, false); end $$;
-- Profiles are a day old, so the new-account flag doesn't fire for these tests.
update public.profiles set created_at = now() - interval '2 days';

-- Artist (1) posts a normal piece, a self-marked mature piece, one the text screen marks mature, and one the app flagged.
set role authenticated; select pg_temp.as_user('11111111-1111-1111-1111-111111111111');
select public.accept_terms();
insert into public.posts (id, title, image_path, thumb_path, width, height) values
  ('aaaaaaaa-0000-0000-0000-000000000001', 'Landscape', '11111111-1111-1111-1111-111111111111/1.jpg', '11111111-1111-1111-1111-111111111111/1t.jpg', 10, 10);
insert into public.posts (id, title, image_path, thumb_path, width, height, mature) values
  ('aaaaaaaa-0000-0000-0000-000000000002', 'Figure study', '11111111-1111-1111-1111-111111111111/2.jpg', '11111111-1111-1111-1111-111111111111/2t.jpg', 10, 10, true);
insert into public.posts (id, title, description, image_path, thumb_path, width, height, tags) values
  ('aaaaaaaa-0000-0000-0000-000000000003', 'Battle', 'some GORE here', '11111111-1111-1111-1111-111111111111/3.jpg', '11111111-1111-1111-1111-111111111111/3t.jpg', 10, 10, array['action']);
insert into public.posts (id, title, image_path, thumb_path, width, height, auto_flags) values
  ('aaaaaaaa-0000-0000-0000-000000000004', 'Beach', '11111111-1111-1111-1111-111111111111/4.jpg', '11111111-1111-1111-1111-111111111111/4t.jpg', 10, 10,
   array['device:mature', 'device:skin', 'text:fake', 'status:approved']);
-- Words that are only part of another word don't trigger ("Nudelman" is not "nude").
insert into public.posts (id, title, image_path, thumb_path, width, height) values
  ('aaaaaaaa-0000-0000-0000-000000000005', 'Nudelman street', '11111111-1111-1111-1111-111111111111/5.jpg', '11111111-1111-1111-1111-111111111111/5t.jpg', 10, 10);
-- Refused outright.
do $$ begin
  begin
    insert into public.posts (title, image_path, thumb_path, width, height, tags) values ('x', '11111111-1111-1111-1111-111111111111/6.jpg', '11111111-1111-1111-1111-111111111111/6t.jpg', 10, 10, array['loli']);
    raise exception 'FAIL: rejected term accepted';
  exception when raise_exception then
    if sqlerrm like 'FAIL%' then raise; end if;
  end;
end $$;
reset role;
do $$ begin
  assert not (select mature from public.posts where id = 'aaaaaaaa-0000-0000-0000-000000000001'), 'normal post not mature';
  assert (select auto_flags from public.posts where id = 'aaaaaaaa-0000-0000-0000-000000000001') = '{}', 'normal post unflagged';
  assert (select mature from public.posts where id = 'aaaaaaaa-0000-0000-0000-000000000002'), 'self-marked mature kept';
  assert (select mature from public.posts where id = 'aaaaaaaa-0000-0000-0000-000000000003'), 'text screen marks mature';
  assert (select 'text:gore' = any(auto_flags) from public.posts where id = 'aaaaaaaa-0000-0000-0000-000000000003'), 'text flag recorded';
  assert (select mature from public.posts where id = 'aaaaaaaa-0000-0000-0000-000000000004'), 'device:mature marks mature';
  assert (select auto_flags from public.posts where id = 'aaaaaaaa-0000-0000-0000-000000000004') @> array['device:mature', 'device:skin'], 'device flags kept';
  assert not ((select auto_flags from public.posts where id = 'aaaaaaaa-0000-0000-0000-000000000004') && array['text:fake', 'status:approved']), 'forged flags dropped';
  assert not (select mature from public.posts where id = 'aaaaaaaa-0000-0000-0000-000000000005'), 'no partial-word match';
  assert (select count(*) from public.moderation_queue) = 5, 'all in the queue';
  assert (select id from public.moderation_queue limit 1) = 'aaaaaaaa-0000-0000-0000-000000000004', 'most-flagged first';
end $$;
-- Moderator approves everything.
update public.posts set status = 'approved';

-- A stranger (anon) sees only the non-mature posts.
set role anon; select pg_temp.as_user('');
do $$ begin assert (select count(*) from public.posts) = 2, 'anon sees 2 non-mature posts, saw ' || (select count(*) from public.posts); end $$;
reset role;

-- A 16-year-old can't turn mature content on, and can't change their birth date afterwards.
set role authenticated; select pg_temp.as_user('22222222-2222-2222-2222-222222222222');
select public.set_mature_content(false, (current_date - interval '16 years')::date);
do $$ begin
  begin perform public.set_mature_content(true); raise exception 'FAIL: minor enabled mature'; exception when raise_exception then if sqlerrm like 'FAIL%' then raise; end if; end;
  begin perform public.set_mature_content(true, (current_date - interval '30 years')::date); raise exception 'FAIL: birth date changed'; exception when raise_exception then if sqlerrm like 'FAIL%' then raise; end if; end;
  assert (select count(*) from public.posts) = 2, 'minor still sees 2';
  assert not public.viewer_sees_mature(), 'minor never sees mature';
end $$;
-- They can't write their settings table directly either.
do $$ begin
  begin update public.viewer_settings set show_mature = true, birth_date = '1990-01-01'; exception when insufficient_privilege then null; end;
  assert not (select show_mature from public.viewer_settings), 'direct update blocked';
end $$;

-- An adult who opts in sees everything; turning it off hides mature posts again.
select pg_temp.as_user('33333333-3333-3333-3333-333333333333');
do $$ begin
  begin perform public.set_mature_content(true); raise exception 'FAIL: no birth date'; exception when raise_exception then if sqlerrm like 'FAIL%' then raise; end if; end;
end $$;
select public.set_mature_content(true, (current_date - interval '25 years')::date);
do $$ begin assert (select count(*) from public.posts) = 5, 'adult opted in sees 5'; end $$;
select public.set_mature_content(false);
do $$ begin assert (select count(*) from public.posts) = 2, 'opted out sees 2'; end $$;
-- Nobody can read someone else's birth date.
do $$ begin assert (select count(*) from public.viewer_settings) = 1, 'only own settings visible'; end $$;

-- The author always sees their own mature posts.
select pg_temp.as_user('11111111-1111-1111-1111-111111111111');
do $$ begin assert (select count(*) from public.posts) = 5, 'author sees own 5'; end $$;
reset role;
select 'safety scenarios passed' as result;
