# 联调约定

Java 17 / Spring Boot 3 / JdbcTemplate，包 lab，同源使用 HttpSession。服务 127.0.0.1:18086，Vite 代理 /api。全部路径加 /api，返回裸 JSON，不用外层包装。日期 YYYY-MM-DD，数值 id，实体字段用 snake_case，错误 HTTP 400/401/403/404/409 {message}。请求体 JSON，写操作 POST。师生 STUDENT、TEACHER，管理员 ADMIN。演示账号 S001 至 S200、T001、admin，均用 Demo@12345。开放今天起 28 天，每天 1—10 节，按北辰校区作息（北京时间）执行。GET /catalog 的 periods 数组按第 1 至 10 节排列，每项包含 start 和 end 两个 HH:mm 字符串，由 Slots.PERIODS 统一提供。作息参考 Easy 课表 beichenSlots。每节开始后停止新预约，到结束时间才计入已结束。

| 节次 | 上午 | 节次 | 下午 | 节次 | 晚间 |
| --- | --- | --- | --- | --- | --- |
| 1 | 08:30–09:15 | 5 | 14:00–14:45 | 9 | 18:40–19:25 |
| 2 | 09:20–10:05 | 6 | 14:50–15:35 | 10 | 19:30–20:15 |
| 3 | 10:25–11:10 | 7 | 15:55–16:40 |  |  |
| 4 | 11:15–12:00 | 8 | 16:45–17:30 |  |  |

## 孙嘉鹏负责实现
- 由孙嘉鹏编写 auth.sql (CREATE IF NOT EXISTS) 与 demo.sql。account(id BIGINT,username,name,role,password_hash,enabled tinyint,can_book tinyint)、audit_log、lab(id BIGINT,code,name,location,description)、device(id,code,lab_id,name,description)、course(id,code,name,description)、lab_course(lab_id,course_id)、material(id,lab_id,type,title,content)。所有 id bigint 有符号。实验室 1/2/3 编号 A301 B201 C101，各 6 台设备编号 D01 至 D18（id=1-18 连续），课程编号 K01 至 K03，每间含 K01。确保编码与空值明晰。 
- POST /auth/login {username,password}、GET /auth/me 返回 {id,username,name,role,can_book,enabled}。POST /auth/register {username,name,role,password}、/auth/logout。GET /admin/users 返回账号数组，POST /admin/users/{id} {name,role,enabled,can_book}。提供可用的未注册样例。
- GET /catalog 返回 {labs:[...],devices:[...],courses:[{...,lab_ids:[1]}],materials:[...],periods:[{start:"08:30",end:"09:15"},...]}。GET /search?q=&type= 返回数组 [{id,lab_id,type,title,snippet}]，类型 LAB DEVICE COURSE MANUAL RULE，空值全部。POST /admin/{labs|devices|courses|materials} 同上字段，有 id 编辑否则新增。
- 提供 lab.Auth 组件，方法 Auth.User current()、admin()、member()（登录、仅管理、仅师生），record User(long id,String username,String name,String role,boolean can_book,boolean enabled)。各控制器注入 Auth 后调用鉴权。公共异常由主负责 lab.Problem(int status,String message)。
## 燕光福负责实现
- 表 booking(id BIGINT AUTO_INCREMENT,user_id,lab_id,device_id NULL,day DATE,start_slot,end_slot,status 'ACTIVE'/'CANCELLED',version int,created_at datetime,updated_at datetime)；schedule(id,lab_id,course_id,device_ids varchar,day,start_slot,end_slot,batch_id,row_no)；availability(id,lab_id,device_id bigint 默认0表示房间,day,slot,is_open tinyint) 指定节次覆盖默认。默认今天前27天至后27天房间开放，设备正常。
- GET /week?lab_id=1&device_id=0&start=日期 返回 7 天的平铺数组 [{day,slot,state,reason}]，设备 0=整室，状态 FREE BOOKED COURSE DISABLED CLOSED PAST。GET /bookings 数组本人列表 [{id,user_id,lab_id,device_id,day,start_slot,end_slot,status,version,created_at,updated_at}]，status 另有 ENDED。GET /bookings/{id}/events 数组。POST /bookings {lab_id,device_id,day,start_slot,end_slot}，POST /bookings/{id}/move {day,start_slot,end_slot,version}、/bookings/{id}/cancel {version} 返回 {id}。改期仅原资源，开始前可取消/改期，同人同节不同设备允许。
- POST /admin/availability {lab_id,device_id,day,start_slot,end_slot,is_open:布尔}。GET /admin/template 下载 xlsx。POST /admin/preview multipart 字段 file，POST /admin/import {batch_id}，两者均返回 {batch_id,rows:[{row_no,result,reason}],counts:{OK,DUPLICATE,INVALID,CONFLICT}}。
## 王瑞负责实现
- 表 booking_event(id,booking_id,version,kind,body,created_at)、inbox 等写在 events.sql。lab.Events 组件提供 void emit(long userId,long bookingId,int version,String kind,String body) kind 为 CREATED MOVED CANCELLED。GET /bookings/{id}/events 本人历史接口由王瑞提供 [{id,kind,body,created_at}]。GET /messages 数组 [{id,kind,body,created_at,is_read}]。POST /messages/{id}/read。
- GET /admin/bookings?from=&to=&lab_id=&device_id=&status=&page=1&size=20 返回 {items:[与本人列表相同加 username,name],total}。GET /admin/stats?from=&to=&lab_id=&device_id= 返回 {rooms:[],devices:[],trend:[]}，元素 {lab_id,device_id,label,available,direct,locked,rate}，rate 为百分数 0~100 或 null。可选 id 0或不传表示不限，趋势按天 label 日期。SQL 共享上文定义。

