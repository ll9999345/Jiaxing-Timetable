#!/usr/bin/env python3
"""Explicit opt-in for an already-running, disposable LOCAL Supabase database only."""
import argparse,os,shutil,subprocess,sys
from pathlib import Path
from urllib.parse import urlsplit,parse_qs,unquote
p=argparse.ArgumentParser(description=__doc__)
p.add_argument('--local-disposable',action='store_true',help='confirm this local Supabase database is disposable and contains no real users/data')
p.add_argument('--with-auth-fixture',action='store_true',help='only for a fresh isolated plain PostgreSQL cluster; creates test-only auth schema/roles, not real Supabase Auth')
p.add_argument('--permissions-only',action='store_true',help='rerun rolled-back synthetic assertions on an already migrated disposable local database')
a=p.parse_args()
if not a.local_disposable:sys.exit('STOP: --local-disposable is required. No database action was performed.')
if a.permissions_only and a.with_auth_fixture:sys.exit('STOP: permission-only rerun cannot create the auth fixture.')
url=os.environ.get('COURSE_SYNC_TEST_DATABASE_URL','')
u=urlsplit(url)
query=parse_qs(u.query,keep_blank_values=True)
socket_root=Path(__file__).resolve().parents[2]/'pg-test'
local_tcp=u.hostname in {'localhost','127.0.0.1','::1'} and not u.query
local_socket=False
if u.hostname is None and set(query)<= {'host','port'} and len(query.get('host',[]))==1:
 socket=Path(query['host'][0])
 local_socket=socket.is_absolute() and socket.resolve().is_relative_to(socket_root.resolve()) and all(len(v)==1 for v in query.values())
if u.scheme not in {'postgres','postgresql'} or not (local_tcp or local_socket) or not u.path.strip('/') or u.fragment:
 sys.exit('STOP: set COURSE_SYNC_TEST_DATABASE_URL to a local disposable Supabase database. Remote hosts are rejected.')
psql=shutil.which('psql')
if not psql:sys.exit('STOP: psql is not installed. No database action was performed.')
root=Path(__file__).resolve().parent
# Keep the connection URL out of argv/logs. Do not create accounts, services or persistent credentials.
env=os.environ.copy()
for key in ['PGSERVICE','PGSERVICEFILE','PGHOST','PGHOSTADDR','PGPORT','PGUSER','PGPASSWORD','PGPASSFILE']:
 env.pop(key,None)
disabled_passfile=socket_root/'disabled-password-file'
if disabled_passfile.exists():sys.exit('STOP: disabled-password-file must not exist; no credentials will be read.')
env['PGHOST']=u.hostname if local_tcp else query['host'][0]
port=str(u.port or 5432) if local_tcp else query.get('port',['5432'])[0]
if not port.isdigit() or not 1<=int(port)<=65535:sys.exit('STOP: invalid local database port.')
env['PGPORT']=port;env['PGDATABASE']=unquote(u.path.lstrip('/'));env['PGPASSFILE']=str(disabled_passfile)
if u.username is not None:env['PGUSER']=unquote(u.username)
if u.password is not None:env['PGPASSWORD']=unquote(u.password)
if a.with_auth_fixture:
 r=subprocess.run([psql,'-X','-v','ON_ERROR_STOP=1','-f',str(root/'tests/local_auth_fixture.sql')],env=env)
 if r.returncode:sys.exit(r.returncode)
check=subprocess.run([psql,'-X','-A','-t','-v','ON_ERROR_STOP=1','-c',"select to_regprocedure('auth.uid()') is not null and exists(select 1 from pg_roles where rolname='authenticated')"],env=env,capture_output=True,text=True)
if check.returncode or check.stdout.strip()!='t':sys.exit('STOP: this is not a prepared local Supabase test database.')
scripts=[root/'tests/course_sync_permissions.sql'] if a.permissions_only else [root/'migrations/202610190001_course_sync.sql',root/'tests/course_sync_permissions.sql']
for script in scripts:
 r=subprocess.run([psql,'-X','-v','ON_ERROR_STOP=1','-f',str(script)],env=env)
 if r.returncode:sys.exit(r.returncode)
