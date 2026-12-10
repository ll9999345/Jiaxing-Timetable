-- Actual Postgres RLS/grant/CAS assertions for a DISPOSABLE LOCAL Supabase database.
-- Requires migration 202610190001_course_sync.sql. Test records are synthetic and rolled back.
\set ON_ERROR_STOP on
begin;
insert into auth.users(id,email) values
 ('11111111-1111-4111-8111-111111111111','course-sync-a@example.invalid'),
 ('22222222-2222-4222-8222-222222222222','course-sync-b@example.invalid'),
 ('33333333-3333-4333-8333-333333333333','course-sync-outsider@example.invalid');
insert into public.course_sync_feeds(id,title) values('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa','Synthetic test feed');
insert into public.course_sync_members(feed_id,user_id,role) values
 ('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa','11111111-1111-4111-8111-111111111111','publisher'),
 ('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa','22222222-2222-4222-8222-222222222222','reader');

set local role authenticated;
select set_config('request.jwt.claim.sub','11111111-1111-4111-8111-111111111111',true);
do $$ declare payload jsonb := '{"schemaVersion":1,"feedId":"aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa","revision":1,"courses":[{"id":"lesson-001","name":"Synthetic course","teacher":"Synthetic teacher","position":"A101","day":1,"startSection":1,"endSection":2,"weeks":[1,2]}]}';
begin
 if public.course_sync_publish('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa',0,payload) is distinct from 1 then raise exception 'publisher cannot publish'; end if;
 if public.course_sync_publish('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa',0,payload) is distinct from 1 then raise exception 'publication retry not idempotent'; end if;
 begin
  perform public.course_sync_publish('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa',0,jsonb_set(payload,'{courses,0,position}','"changed"'));
  raise exception 'same revision mutation was allowed';
 exception when serialization_failure then null; end;
 begin
  perform public.course_sync_publish('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa',null,jsonb_set(payload,'{revision}','2'));
  raise exception 'null CAS was allowed';
 exception when invalid_parameter_value then null; end;
 begin
  perform public.course_sync_publish('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa',1,jsonb_set(jsonb_set(payload,'{revision}','2'),'{courses,0,weeks}','[0]'));
  raise exception 'invalid weeks were allowed';
 exception when invalid_parameter_value then null; end;
 if (select head_revision from public.course_sync_feeds where id='aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa') is distinct from 1 then raise exception 'failed publication advanced revision'; end if;
end $$;

do $$ declare first jsonb; retried jsonb;
begin
 first:=public.course_sync_put_private('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa','lesson-001',0,'aaaaaaaa-0000-4000-8000-000000000001','{"values":{"remark":"Synthetic note A"},"baseValues":{}}');
 retried:=public.course_sync_put_private('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa','lesson-001',0,'aaaaaaaa-0000-4000-8000-000000000001','{"values":{"remark":"Synthetic note A"},"baseValues":{}}');
 if first is distinct from retried or (first->>'version') is distinct from '1' then raise exception 'private retry not idempotent'; end if;
 begin
  perform public.course_sync_put_private('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa','lesson-001',0,'aaaaaaaa-0000-4000-8000-000000000002','{"values":{"remark":"stale"},"baseValues":{}}');
  raise exception 'stale private edit overwritten';
 exception when serialization_failure then null; end;
 begin
  update public.course_sync_members set role='publisher';
  raise exception 'membership self elevation allowed';
 exception when insufficient_privilege then null; end;
 if (select count(*) from public.course_sync_private)<>1 then raise exception 'A own note missing'; end if;
end $$;

select set_config('request.jwt.claim.sub','22222222-2222-4222-8222-222222222222',true);
do $$ begin
 if (public.course_sync_snapshot('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa')->>'revision') is distinct from '1' then raise exception 'reader cannot read published snapshot'; end if;
 if (public.course_sync_snapshot('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa')#>>'{courses,0,position}') is distinct from 'A101' then raise exception 'reader snapshot course payload missing'; end if;
 if (select count(*) from public.course_sync_private)<>0 then raise exception 'B can read A private note'; end if;
 if (select count(*) from public.course_sync_members)<>1 then raise exception 'B can enumerate other members'; end if;
 begin
  perform public.course_sync_publish('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa',1,'{"schemaVersion":1,"feedId":"aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa","revision":2,"courses":[]}');
  raise exception 'reader published public courses';
 exception when insufficient_privilege then null; end;
 begin
  insert into public.course_sync_releases values('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa',2,'{}');
  raise exception 'direct public write allowed';
 exception when insufficient_privilege then null; end;
 begin
  update public.course_sync_private set payload='{}' where user_id='11111111-1111-4111-8111-111111111111';
  raise exception 'direct private write allowed';
 exception when insufficient_privilege then null; end;
 begin
  perform public.course_sync_put_private('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa','lesson-001',0,'bbbbbbbb-0000-4000-8000-000000000001','{"values":{"remark":"B"},"baseValues":{},"user_id":"11111111-1111-4111-8111-111111111111"}');
  raise exception 'forged owner payload allowed';
 exception when invalid_parameter_value then null; end;
 perform public.course_sync_put_private('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa','lesson-001',0,'bbbbbbbb-0000-4000-8000-000000000001','{"values":{"remark":"Synthetic note B"},"baseValues":{}}');
 if (select count(*) from public.course_sync_private)<>1 or exists(select 1 from public.course_sync_private where user_id<>auth.uid()) then raise exception 'B private isolation failed'; end if;
end $$;

select set_config('request.jwt.claim.sub','33333333-3333-4333-8333-333333333333',true);
do $$ begin
 if public.course_sync_snapshot('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa') is not null then raise exception 'outsider reads feed'; end if;
 if (select count(*) from public.course_sync_feeds)<>0 or (select count(*) from public.course_sync_private)<>0 then raise exception 'outsider enumerates private data'; end if;
 begin
  perform public.course_sync_put_private('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa','lesson-001',0,'cccccccc-0000-4000-8000-000000000001','{"values":{},"baseValues":{}}');
  raise exception 'outsider wrote feed overlay';
 exception when insufficient_privilege then null; end;
end $$;

set local role anon;
select set_config('request.jwt.claim.sub','',true);
do $$ begin
 begin perform public.course_sync_snapshot('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa');raise exception 'anonymous RPC allowed';exception when insufficient_privilege then null;end;
 begin perform count(*) from public.course_sync_private;raise exception 'anonymous private read allowed';exception when insufficient_privilege then null;end;
 begin perform count(*) from public.course_sync_releases;raise exception 'anonymous release read allowed';exception when insufficient_privilege then null;end;
end $$;

reset role;
do $$ begin
 if (select count(*) from public.course_sync_private)<>2 then raise exception 'expected exactly two separate private records'; end if;
 if exists(select 1 from pg_class where oid in ('public.course_sync_feeds'::regclass,'public.course_sync_members'::regclass,'public.course_sync_releases'::regclass,'public.course_sync_private'::regclass) and not relrowsecurity) then raise exception 'RLS not enabled'; end if;
end $$;
rollback;
\echo 'PASS: actual database grants/RLS/publication CAS/private CAS assertions; synthetic records rolled back.'
