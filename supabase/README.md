# Supabase课程同步方案与本地真实数据库验收

此目录包含迁移和合成验收。已在获批的全新本地PostgreSQL16.15执行权限/RLS/CAS断言并通过；Auth为测试替身，没有创建云项目、真实认证账号或持久凭据，也没有上传真实课程。

## 权限与一致性

- 4张表全部启用RLS，撤销PUBLIC/anon/authenticated原默认表权限后，仅向authenticated授予SELECT。
- 成员只读自己的订阅成员记录；只有订阅成员能读公共快照；私有覆盖只读自己的user_id。
- 普通客户端不能直接写公共表、成员表或私人表。发布RPC在服务端从`auth.uid()`校验该订阅publisher身份，再锁定head进行CAS、写不可变新快照和推进版本；相同内容重试幂等，不同内容同版本拒绝。
- publisher是由可信数据库管理者分配的成员角色，不由客户端或用户可修改的metadata决定。创建订阅和分配角色的产品流程尚未实现。
- 私有覆盖RPC只使用服务器识别的当前uid，不接受另一个user_id参数；使用版本CAS和operation_id。公共课程删除不会级联删除个人覆盖。该接口当前未被测试客户端调用，个人备注仍仅在设备缓存。
- 写RPC有意使用SECURITY DEFINER绕开客户端无写表权限的限制，因此在写入前检查身份/成员/角色，固定空search_path，不用动态SQL。必须在实际数据库测试并审查函数owner及默认权限后才能部署。
- 快照RPC为SECURITY INVOKER，用一个MVCC查询返回完整发布版本，避免表分页被误当成课程删除。无权限/未发布返回null，客户端拒绝覆盖。

## 文件

- `migrations/202610190001_course_sync.sql`：一次性新建方案，未使用`DROP`或改动既有课表。不要直接重复应用到已有同名表/函数的项目。
- `tests/course_sync_permissions.sql`：真实SQL正反例，覆盖publisher发布/重试、reader越权写入拒绝、双用户私人数据隔离、匿名及非成员拒绝、CAS旧版本和伪造owner拒绝。测试记录全部合成，事务ROLLBACK。
- `tests/local_auth_fixture.sql`：**仅全新隔离Postgres集群**使用的最小auth形状与nologin测试角色；真实Postgres权限/RLS可以执行，但不代表Supabase Auth/JWT/网关集成。已有auth schema或角色时拒绝执行。
- `run-local-tests.py`：默认拒绝执行；必须显式`--local-disposable`并提供环境变量URL。只允许无覆盖参数的localhost/loopback连接，或开发目录`pg-test/`下的Unix socket；拒绝远程和query host/service覆盖。未确认、缺psql或环境不合要求时不连接数据库。

## 本轮真实数据库验收（2026-10-20）

用户批准后，官方Postgres.app 2.9.6单版本16工具安装在任务`tooling/pg-tools/Postgres.app`，未启动图形App、未注册服务。DMG下载112949293字节，官方GitHub release SHA256匹配：`2689dc64d6a02e0a66e4585616919060d8fbf5bb06886fccc05b7f87638bf081`；DMG校验及应用深度严格代码签名校验通过。App占约369MiB，另保留113MB下载包及临时集群，均在原约1GB预留内。

PostgreSQL **16.15** 已实际解析并执行迁移、grants/RLS、发布重试/CAS、私人记录隔离/CAS、reader/outsider/anon越权拒绝断言。正例使用NULL安全比较，核验reader实际取得课程字段；不是只查静态SQL或mock。测试业务记录事务ROLLBACK。`auth.uid()`和角色是全新隔离集群的测试替身，**不代表真实Supabase Auth、JWT、PostgREST或生产owner配置验证**，也未做并发压力测试。

最终证据在开发目录外侧`evidence/postgres-20261020/attempt-04/`的`result.json`和`rls_permissions.log`；首次迁移成功记录在`attempt-03/`。服务已停止、无PID文件；`listen_addresses=''`，私有Unix socket权限0700，从未开放TCP监听。没有连接其他数据库、学校或云端。

官方来源：

- PostgreSQL macOS入口：https://www.postgresql.org/download/macosx/
- 提供方下载页：https://postgresapp.com/downloads.html
- 已核实release：https://github.com/PostgresApp/PostgresApp/releases/tag/v2.9.6
- CLI说明：https://postgresapp.com/documentation/cli-tools.html

`run-local-tests.py --permissions-only`仅重跑已经迁移的本地一次性数据库断言，不创建角色或重应用迁移；仍必须显式`--local-disposable`，仍拒绝远程。任务内`run_postgres_rls.py --resume --permissions-only`要求上一轮成功、集群已停止、迁移摘要不变，启动后只运行断言并自动停止。不要对已有真实数据的数据库使用这些脚本。

在已有、明确隔离的本地Supabase测试数据库中可运行：

```sh
export COURSE_SYNC_TEST_DATABASE_URL='postgresql://localhost:54322/your_disposable_test_database'
python3 run-local-tests.py --local-disposable
```

在获批新建的纯Postgres隔离集群中，用本开发目录`pg-test/socket`的绝对路径设置Unix socket URL，再加`--with-auth-fixture`。只有此情况才创建测试用auth schema/角色。不要把真实连接串或口令写进仓库、报告或命令历史。

本地真实RLS通过后，仍需单独完成真实Supabase Auth、PostgREST RPC、成员配置、客户端会话与生产部署验收。当前的Ktor/微信HTTP mock不是这层验证。
