# 基于资源最优调配的实验室智能预约平台

河北工业大学《软件系统开发实践》2026 版 · 第 6 题

**项目组署名**　燕光福、孙嘉鹏、张韬、王瑞

**组长**　燕光福

平台面向学生、教师和实验室管理员。师生可以按课程、实验室或设备检索资源，选择连续节次预约整间实验室或单台设备。系统根据课表、开放时间和已有预约判断冲突。管理员可以导入课表、管理资源，并按可预约节次统计利用率。

## 项目文档

| 分册 | 阅读重点 | 在线阅读 | 可编辑版本 |
| --- | --- | --- | --- |
| 01　项目开发计划书 | 项目范围、人员分工、进度与风险安排 | [PDF · 14 页](docs/01-项目开发计划书.pdf) | [Word](docs/01-项目开发计划书.docx) |
| 02　需求规格说明书 | 角色与用例、业务规则、非功能需求及验收场景 | [PDF · 23 页](docs/02-需求规格说明书.pdf) | [Word](docs/02-需求规格说明书.docx) |
| 03　设计规格说明书 | 架构决策、七张设计图、接口约定及 13 张表的字段定义 | [PDF · 23 页](docs/03-设计规格说明书.pdf) | [Word](docs/03-设计规格说明书.docx) |

## 小组分工

| 姓名 | 负责范围 |
| --- | --- |
| 燕光福（组长） | 总体设计、预约冲突判定、课表导入与系统集成 |
| 孙嘉鹏 | 身份权限、资源目录与检索、数据库设计 |
| 张韬 | 前端界面、预约周表与浏览器交互验证 |
| 王瑞 | 站内信、利用率统计、并发与性能验证 |

建议先看需求规格中的预约场景，再对照设计规格中的预约时序图、状态图和数据字典。文档中的身份样例用于教学演示。

## 系统演示

《软件系统开发实践》2026 版第 6 题，仓库名为 `smart-lab-reservation`。本项目用于本地教学演示。支持学生、教师和管理员。师生可以检索手册正文，按同日连续节次预约整室或一台设备，查看变更记录和站内信。管理员能设置开放窗口、批量导入课表、查看明细和利用率。

![师生预约周表](docs/evidence/screens/02-week.png)

## 第一次启动

在 Windows 上使用 JDK 17 或兼容版本、MySQL 8.4。需要 java、mysql、mysqld、mysqladmin 已加入 PATH。实际验证的版本为 JDK 24.0.1 和 MySQL 8.4.9。源代码编译目标 Java 17。启动不需要提供现有的 MySQL 管理员账号。

**直接运行**　仓库已附带合并前后端的 [演示 JAR](demo/lab-1.0.0.jar)。克隆仓库或用 GitHub 的 Code → Download ZIP 下载并解压整个目录。在有写入权限的位置，双击“启动演示.cmd”。首次初始化需创建隔离库并生成 202 个演示账号的密码摘要。看到 LAB_READY 后访问 [本机主页](http://127.0.0.1:18086/)。保持该窗口打开。登录界面点“学生”“教师”或“管理员”填入演示账号，再点登录。

脚本优先运行本地构建的 `backend/target/lab-1.0.0.jar`，该文件不存在时使用 `demo/lab-1.0.0.jar`。

**重新构建** 时还需 Maven 与 Node.js，实测 Maven 3.9.9 与 Node 24.18.0。首次构建需要下载依赖。用 PowerShell 在项目根目录执行以下命令。第一行把隔离库连接信息传递给本次构建，以运行数据库测试。

```powershell
. ./deploy/database.ps1
./deploy/build.ps1
./deploy/start.ps1
```

退出时先在服务窗口按 Ctrl+C，再双击“关闭演示库.cmd”。脚本校验数据目录里的实例 UUID，拒绝停止其他实例。启动器为当前 Windows PowerShell 进程指定 RemoteSigned，无持久策略修改。本机使用回环接口和 HTTP，严禁将演示口令复用于真实账号。不要上传 .local 目录、会话或数据库文件。

| 身份 | 账号 | 演示口令 | 可核验操作 |
|---|---|---|---|
| 学生 | S001 | Demo@12345 | 周表选设备、预约、改期、取消 |
| 教师 | T001 | Demo@12345 | 与学生竞争相同资源并检查提示 |
| 管理员 | admin | Demo@12345 | 课表导入、设备开放、权限与统计 |

可以用虚构学生 S202、姓名周可言，或虚构教师 T003、姓名许宁演示注册。密码为 8 至 64 个字符，UTF-8 不超过 72 字节。名册只用于模拟实名核对。

## 三分钟演示

1. 学生在“资源检索”输入“防静电腕带”，说明命中来自手册正文。打开 A301 的 D01，选择未来空闲的连续两节并提交。
2. 使用独立的另一个浏览器会话登录教师，查询同一时段。整室和 D01 已占用，D02 仍可约。试着改期，核对站内信和旧时段释放。
3. 管理员下载课表模板，将某行调到刚才预约的房间和时段。预览可看到冲突原因。确认导入只增加合格记录，再导入相同文件不会额外占用。
4. 查看统计中的房间与设备。设备分子为直接预约加整室锁定，分母为开放节次扣除教学与停用的并集。取消单保留在明细中，利用率不代表到场率。

## 目录与实施选择

- backend 为 Spring Boot、JdbcTemplate、MySQL、POI 和 BCrypt。依赖中保留了计划中的 MyBatis-Plus starter，实际数据访问采用显式参数化 SQL。业务目录在 backend/src/main/java/lab，建表与演示资料在 backend/src/main/resources。
- frontend 为 Vue 3、TypeScript、ECharts。Vite 开发服务将 /api 代理到 18086。生产静态资源与后端一起打包。
- deploy 为项目本地脚本。数据库仅使用 127.0.0.1:33186，随机口令与数据保存在当前目录的 .local，勿复制到其他账户或提交。主库 labdb，独立验收库 labqa。已有实例占用端口时先辨明来源，不要强行结束系统服务。
- [接口约定](docs/contract.md)和[设计、架构决策与数据库字典](docs/design/design.md)对应实际模块。按房间串行化写入，导课确认按编号顺序锁定全部房间。单实例检索缓存会在变更提交后失效。
- [报告](docs/report/技术报告.pdf)、[演示文稿](docs/defense/实验室智能预约平台_答辩.pptx)、[演讲稿](docs/defense/逐页讲稿与答辩问答.md)、[协作与复核记录](docs/协作与复核.md)。
- 2026-12-22 本机证据在 docs/evidence，含 [JaCoCo 原始报告](docs/evidence/coverage/index.html)、[功能记录](docs/evidence/functional/functional.json)、[安全验证](docs/evidence/security.html)、[压测前](docs/evidence/before-metrics.html)、[压测后](docs/evidence/after-metrics.html)和[数据库核对](docs/evidence/after-db.html)。

## 验证方法

### 构建检查

前端执行 npm run lint 与 npm run check。后端在根目录先执行 . ./deploy/database.ps1，再进入 backend 执行 mvn.cmd clean test。若未提供 LAB_DB_PASSWORD，7 项数据库测试自动跳过。单元测试检查覆盖率见 backend/target/site/jacoco。数据库测试使用演示数据与事务回滚，请勿连接实际业务库。

### 业务与浏览器

在单独的演示副本运行 ./deploy/qa.ps1，端口为 18087。准备 Python 3、openpyxl，以及 Node Playwright 与 Chrome。使用全新 labqa 副本依次执行下列命令。脚本会保留测试记录和样例，功能脚本以空业务库为前置条件。已有演示数据请保留，使用新副本复现。命令按当前日期生成新的课表，历史 XLSX 文件仅作为证据。

```powershell
python tests/functional.py
node tests/browser.cjs
node tests/evidence.cjs
```

浏览器脚本可使用独立 Node 环境中的 playwright，通过 NODE_PATH 指向对应 node_modules。功能报告为接口自动化验收，浏览器结果按已执行的流程列出。原始记录中没有私人账号和会话值。

### 同一设备争用和四个接口的基线

在专用空闲演示副本进行。勿与人工操作同时进行。第一轮使用 ./deploy/start.ps1 -Baseline，结束服务后用 ./deploy/start.ps1 启动优化模式。每轮均在新的 PowerShell 窗口从根目录加载数据库环境，再执行对应行。两轮会使用相同的 200 个演示账号。读接口每档预热 10 秒、测量 60 秒，写入每档三轮。保持机器散热良好并预留约 16 分钟。

```powershell
. ./deploy/database.ps1
python tests/load.py --stage before --confirm-local-labdb --out .local/run-before
# 切换到优化服务并等到 LAB_READY 后运行下一行
python tests/load.py --stage after --confirm-local-labdb --out .local/run-after
```

脚本只连接本机指定端口。写入后核验有效预约、事件和收件箱，仅清理由当次会话产生且编号、版本、资源、时段和身份仍相符的样本。自动递增编号不回退，业务指纹应恢复一致。样本不是生产流量，100 并发不等同于承载 100 个真实用户时的表现。

## 综合复核

[复核报告](docs/review/综合复核报告.pdf)和[验收记录](docs/review/复核凭据/)单独保留本轮补测，原测试记录均保留在 docs/evidence。管理员更新资料后可重新检索，调整预约权限后点“刷新周表”同步。默认开放窗口按当前日期前后各 27 天滚动，更早日期的节次只反映显式开放设置。查历史订单请使用预约明细，长期利用率需要另存开放历史。

## 交付边界

本目录由 Codex 在本地协助实现，AI 角色沿用组员分工。Git 历史为实际本地记录，未代填组员评审、站会、签字和贡献占比。专业、班级、指导教师及课程起止日期待确认。完整报告包含姓名和学号，请仅在获授权的课程范围内分享。本项目在本机运行，未部署到公网。
