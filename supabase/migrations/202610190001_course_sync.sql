-- Review and apply only to a dedicated Supabase development database.
-- No accounts, secrets, school data or production migration are created by this file.
begin;

create function public.course_sync_valid_snapshot(p jsonb) returns boolean
language plpgsql immutable set search_path = '' as $$
declare c jsonb; w jsonb; n integer;
begin
  if pg_catalog.jsonb_typeof(p) is distinct from 'object'
    or pg_catalog.jsonb_typeof(p->'schemaVersion') is distinct from 'number'
    or pg_catalog.jsonb_typeof(p->'revision') is distinct from 'number'
    or p->>'schemaVersion' is distinct from '1'
    or pg_catalog.jsonb_typeof(p->'courses') is distinct from 'array'
    or pg_catalog.jsonb_array_length(p->'courses') > 1000
    or coalesce(p->>'feedId','') !~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
    or coalesce(p->>'revision','') !~ '^[1-9][0-9]{0,9}$' then return false; end if;
  if (p->>'revision')::numeric > 2147483647 then return false; end if;
  for c in select value from pg_catalog.jsonb_array_elements(p->'courses') loop
    if pg_catalog.jsonb_typeof(c) is distinct from 'object'
      or pg_catalog.jsonb_typeof(c->'id') is distinct from 'string'
      or coalesce(c->>'id','') !~ '^[A-Za-z0-9_-]{1,100}$'
      or c->>'id' in ('__proto__','constructor','prototype')
      or pg_catalog.jsonb_typeof(c->'name') is distinct from 'string'
      or length(btrim(c->>'name')) = 0 or length(c->>'name') > 200
      or pg_catalog.jsonb_typeof(c->'teacher') is distinct from 'string' or length(c->>'teacher') > 200
      or pg_catalog.jsonb_typeof(c->'position') is distinct from 'string' or length(c->>'position') > 200
      or pg_catalog.jsonb_typeof(c->'day') is distinct from 'number'
      or pg_catalog.jsonb_typeof(c->'startSection') is distinct from 'number'
      or pg_catalog.jsonb_typeof(c->'endSection') is distinct from 'number'
      or coalesce(c->>'day','') !~ '^[1-7]$'
      or coalesce(c->>'startSection','') !~ '^[1-9][0-9]?$'
      or coalesce(c->>'endSection','') !~ '^[1-9][0-9]?$'
      or pg_catalog.jsonb_typeof(c->'weeks') is distinct from 'array' then return false; end if;
    if (c->>'endSection')::integer > 40 or (c->>'startSection')::integer > (c->>'endSection')::integer then return false; end if;
    n := pg_catalog.jsonb_array_length(c->'weeks');
    if n < 1 or n > 60 then return false; end if;
    for w in select value from pg_catalog.jsonb_array_elements(c->'weeks') loop
      if pg_catalog.jsonb_typeof(w) is distinct from 'number' or w::text !~ '^[1-9][0-9]?$' then return false; end if;
      if w::text::integer > 60 then return false; end if;
    end loop;
    if (select count(distinct value) from pg_catalog.jsonb_array_elements(c->'weeks')) <> n then return false; end if;
  end loop;
  return (select count(distinct value->>'id') = count(*) from pg_catalog.jsonb_array_elements(p->'courses'));
exception when others then return false;
end;
$$;

create function public.course_sync_valid_overlay(p jsonb) returns boolean
language plpgsql immutable set search_path = '' as $$
declare k text; v jsonb; area text;
begin
  if pg_catalog.jsonb_typeof(p) is distinct from 'object' or pg_catalog.octet_length(p::text)>16000 then return false; end if;
  if exists (select 1 from pg_catalog.jsonb_object_keys(p) as keys(key) where key not in ('values','baseValues','hidden','deletionAcknowledged')) then return false; end if;
  if p ? 'hidden' and pg_catalog.jsonb_typeof(p->'hidden') is distinct from 'boolean' then return false; end if;
  if p ? 'deletionAcknowledged' and pg_catalog.jsonb_typeof(p->'deletionAcknowledged') is distinct from 'boolean' then return false; end if;
  foreach area in array array['values','baseValues'] loop
    if pg_catalog.jsonb_typeof(p->area) is distinct from 'object' then return false; end if;
    for k,v in select key,value from pg_catalog.jsonb_each(p->area) loop
      if k not in ('name','teacher','position','day','startSection','endSection','weeks','remark')
        or pg_catalog.jsonb_typeof(v) is distinct from 'string' or length(v#>>'{}')>300 then return false; end if;
    end loop;
  end loop;
  return true;
end;
$$;

create table public.course_sync_feeds (
  id uuid primary key,
  title text not null check (length(title) between 1 and 200),
  head_revision integer not null default 0 check (head_revision >= 0)
);
create table public.course_sync_members (
  feed_id uuid not null references public.course_sync_feeds(id) on delete cascade,
  user_id uuid not null references auth.users(id) on delete cascade,
  role text not null check (role in ('reader','publisher')),
  primary key (feed_id,user_id)
);
create table public.course_sync_releases (
  feed_id uuid not null references public.course_sync_feeds(id) on delete cascade,
  revision integer not null check (revision > 0),
  payload jsonb not null check (public.course_sync_valid_snapshot(payload)),
  primary key (feed_id,revision),
  check (payload->>'feedId' = feed_id::text and payload->>'revision' = revision::text)
);
create table public.course_sync_private (
  user_id uuid not null references auth.users(id) on delete cascade,
  feed_id uuid not null references public.course_sync_feeds(id) on delete restrict,
  course_id text not null check (course_id ~ '^[A-Za-z0-9_-]{1,100}$' and course_id not in ('__proto__','constructor','prototype')),
  version integer not null check (version > 0),
  operation_id uuid not null,
  payload jsonb not null check (public.course_sync_valid_overlay(payload)),
  primary key(user_id,feed_id,course_id)
);

alter table public.course_sync_feeds enable row level security;
alter table public.course_sync_members enable row level security;
alter table public.course_sync_releases enable row level security;
alter table public.course_sync_private enable row level security;

revoke all on table public.course_sync_feeds,public.course_sync_members,public.course_sync_releases,public.course_sync_private from public,anon,authenticated;
grant select on table public.course_sync_feeds,public.course_sync_members,public.course_sync_releases,public.course_sync_private to authenticated;
-- Membership and publisher assignments are managed only by a trusted database operator.
create policy course_sync_members_self on public.course_sync_members for select to authenticated
  using (user_id = (select auth.uid()));
create policy course_sync_feeds_members on public.course_sync_feeds for select to authenticated
  using (exists (select 1 from public.course_sync_members m where m.feed_id=course_sync_feeds.id and m.user_id=(select auth.uid())));
create policy course_sync_releases_members on public.course_sync_releases for select to authenticated
  using (exists (select 1 from public.course_sync_members m where m.feed_id=course_sync_releases.feed_id and m.user_id=(select auth.uid())));
create policy course_sync_private_owner on public.course_sync_private for select to authenticated
  using (user_id = (select auth.uid()));

-- One MVCC statement returns the full immutable release, never a paginated partial timetable.
create function public.course_sync_snapshot(p_feed_id uuid) returns jsonb
language sql stable security invoker set search_path = '' as $$
  select r.payload from public.course_sync_releases r
  join public.course_sync_feeds f on f.id=r.feed_id and f.head_revision=r.revision
  where f.id=p_feed_id;
$$;

-- SECURITY DEFINER is intentional: direct table writes are denied to all clients.
-- Identity/role checks happen before writes; fixed empty search_path; no dynamic SQL.
create function public.course_sync_publish(p_feed_id uuid,p_expected_revision integer,p_payload jsonb) returns integer
language plpgsql security definer set search_path = '' as $$
declare current_revision integer; who uuid := auth.uid();
begin
  if who is null or not exists(select 1 from public.course_sync_members where feed_id=p_feed_id and user_id=who and role='publisher') then
    raise exception 'publisher_required' using errcode='42501'; end if;
  if not public.course_sync_valid_snapshot(p_payload) or p_payload->>'feedId' is distinct from p_feed_id::text
    or p_expected_revision is null or p_expected_revision < 0 or p_expected_revision >= 2147483647 then raise exception 'invalid_snapshot' using errcode='22023'; end if;
  select head_revision into current_revision from public.course_sync_feeds where id=p_feed_id for update;
  if not found then raise exception 'feed_not_available' using errcode='42501'; end if;
  -- Retry of the identical publication is idempotent; a different body at that version is rejected.
  if current_revision=p_expected_revision+1 and exists(select 1 from public.course_sync_releases
    where feed_id=p_feed_id and revision=current_revision and payload=p_payload) then return current_revision; end if;
  if current_revision<>p_expected_revision then raise exception 'revision_conflict' using errcode='40001'; end if;
  if p_payload->>'revision' is distinct from (current_revision+1)::text then raise exception 'revision_must_increment' using errcode='22023'; end if;
  insert into public.course_sync_releases(feed_id,revision,payload) values(p_feed_id,current_revision+1,p_payload);
  update public.course_sync_feeds set head_revision=current_revision+1 where id=p_feed_id;
  return current_revision+1;
end;
$$;

-- Optional future private-overlay upload path. Current test pages retain notes locally only.
-- CAS + operation id avoids last-write-wins when two devices edit the same private overlay.
create function public.course_sync_put_private(p_feed_id uuid,p_course_id text,p_expected_version integer,p_operation_id uuid,p_payload jsonb) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare who uuid := auth.uid(); previous public.course_sync_private%rowtype; next_version integer;
begin
  if who is null or not exists(select 1 from public.course_sync_members where feed_id=p_feed_id and user_id=who) then
    raise exception 'membership_required' using errcode='42501'; end if;
  if p_course_id is null or p_course_id !~ '^[A-Za-z0-9_-]{1,100}$' or p_course_id in ('__proto__','constructor','prototype')
    or p_expected_version is null or p_expected_version<0 or p_expected_version>=2147483647
    or p_operation_id is null or not public.course_sync_valid_overlay(p_payload) then raise exception 'invalid_overlay' using errcode='22023'; end if;
  select * into previous from public.course_sync_private where user_id=who and feed_id=p_feed_id and course_id=p_course_id for update;
  if found then
    if previous.operation_id=p_operation_id then
      if previous.payload=p_payload then return pg_catalog.jsonb_build_object('version',previous.version,'payload',previous.payload); end if;
      raise exception 'operation_id_reused' using errcode='22023';
    end if;
    if previous.version<>p_expected_version then raise exception 'private_version_conflict' using errcode='40001'; end if;
    next_version:=previous.version+1;
    update public.course_sync_private set version=next_version,operation_id=p_operation_id,payload=p_payload
      where user_id=who and feed_id=p_feed_id and course_id=p_course_id;
  else
    if p_expected_version<>0 then raise exception 'private_version_conflict' using errcode='40001'; end if;
    next_version:=1;
    insert into public.course_sync_private(user_id,feed_id,course_id,version,operation_id,payload)
      values(who,p_feed_id,p_course_id,next_version,p_operation_id,p_payload);
  end if;
  return pg_catalog.jsonb_build_object('version',next_version,'payload',p_payload);
exception when unique_violation then raise exception 'private_version_conflict' using errcode='40001';
end;
$$;

revoke all on function public.course_sync_valid_snapshot(jsonb),public.course_sync_valid_overlay(jsonb),
  public.course_sync_snapshot(uuid),public.course_sync_publish(uuid,integer,jsonb),
  public.course_sync_put_private(uuid,text,integer,uuid,jsonb) from public,anon,authenticated;
grant execute on function public.course_sync_snapshot(uuid),public.course_sync_publish(uuid,integer,jsonb),
  public.course_sync_put_private(uuid,text,integer,uuid,jsonb) to authenticated;
commit;
