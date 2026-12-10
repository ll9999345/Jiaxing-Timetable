-- TEST ONLY: minimal Supabase-compatible auth shape in a brand-new disposable PostgreSQL cluster.
-- This validates real Postgres grants/RLS, NOT Supabase Auth, JWT verification or the HTTP gateway.
-- Never run in an existing application database or a real Supabase project.
\set ON_ERROR_STOP on
begin;
do $$ begin
 if exists(select 1 from pg_namespace where nspname='auth') then raise exception 'STOP: auth schema already exists; fixture will not overwrite it';end if;
 if exists(select 1 from pg_roles where rolname in ('anon','authenticated')) then raise exception 'STOP: auth roles already exist; use an isolated fresh cluster';end if;
end $$;
create role anon nologin nosuperuser nobypassrls;
create role authenticated nologin nosuperuser nobypassrls;
create schema auth;
create table auth.users(id uuid primary key,email text);
create function auth.uid() returns uuid language sql stable set search_path='' as $$
 select nullif(pg_catalog.current_setting('request.jwt.claim.sub',true),'')::uuid;
$$;
revoke all on function auth.uid() from public;
grant usage on schema auth,public to anon,authenticated;
grant execute on function auth.uid() to anon,authenticated;
commit;
