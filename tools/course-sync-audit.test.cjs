const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),cp=require('node:child_process');
const root=path.resolve(__dirname,'..');
const sql=fs.readFileSync(path.join(root,'supabase/migrations/202610190001_course_sync.sql'),'utf8');
test('静态权限审查：四表启用RLS，客户端仅授予SELECT，没有开放写表权限',()=>{
 for(const table of ['feeds','members','releases','private'])assert.match(sql,new RegExp('alter table public.course_sync_'+table+' enable row level security'));
 assert.match(sql,/revoke all on table[\s\S]*?from public,anon,authenticated/);
 assert.doesNotMatch(sql,/grant\s+(?:all|insert|update|delete)\s+on\s+table[^;]*to\s+(?:authenticated|anon)/i);
 assert.match(sql,/course_sync_private_owner[\s\S]*?using \(user_id = \(select auth\.uid\(\)\)\)/);
 assert.doesNotMatch(sql,/using\s*\(\s*true\s*\)/i);
});
test('静态RPC审查：固定search_path、发布者检查、版本CAS和幂等重复检查存在',()=>{
 const publish=sql.slice(sql.indexOf('create function public.course_sync_publish'),sql.indexOf('-- Optional future private-overlay'));
 assert.match(publish,/security definer set search_path = ''/);
 assert.match(publish,/user_id=who and role='publisher'/);
 assert.ok(publish.indexOf("role='publisher'")<publish.indexOf('insert into public.course_sync_releases'));
 assert.match(publish,/p_expected_revision is null/);assert.match(publish,/for update/);assert.match(publish,/payload=p_payload/);assert.match(publish,/revision_conflict/);
 const privateRpc=sql.slice(sql.indexOf('create function public.course_sync_put_private'));
 assert.match(privateRpc,/who uuid := auth\.uid\(\)/);assert.match(privateRpc,/user_id=who/);assert.match(privateRpc,/private_version_conflict/);assert.match(privateRpc,/previous\.operation_id=p_operation_id/);
});
test('静态验收脚本包含双用户隔离、匿名拒绝、越权发布、重试和回滚断言',()=>{
 const text=fs.readFileSync(path.join(root,'supabase/tests/course_sync_permissions.sql'),'utf8');
 for(const marker of ['B can read A private note','reader published public courses','outsider reads feed','anonymous RPC allowed','publication retry not idempotent','stale private edit overwritten','rollback;'])assert.ok(text.includes(marker),marker);
});
test('数据库运行器无确认或远程/host覆盖目标时，在执行psql前拒绝（不连接数据库）',()=>{
 const python=process.env.SYNC_TEST_PYTHON;if(!python)throw new Error('Set SYNC_TEST_PYTHON to an existing Python interpreter');
 const runner=path.join(root,'supabase/run-local-tests.py');
 const noConfirm=cp.spawnSync(python,[runner],{encoding:'utf8'});assert.notEqual(noConfirm.status,0);assert.match(noConfirm.stderr,/STOP/);
 for(const url of ['postgresql://remote.example/course_sync_test','postgresql://127.0.0.1/course_sync_test?host=remote.example','postgresql:///course_sync_test?host=/tmp/other-project/socket','postgresql://localhost/course_sync_test?service=production']){
  const r=cp.spawnSync(python,[runner,'--local-disposable'],{encoding:'utf8',env:{...process.env,COURSE_SYNC_TEST_DATABASE_URL:url}});assert.notEqual(r.status,0);assert.match(r.stderr,/Remote hosts are rejected/);
 }
});
