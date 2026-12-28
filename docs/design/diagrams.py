"""从可编辑的图元生成设计图。执行 python diagrams.py 需要 Pillow 和微软雅黑。"""
from pathlib import Path
from functools import lru_cache
from math import hypot
import os
from PIL import Image, ImageDraw, ImageFont

BASE = Path(__file__).resolve().parent
FONTS = Path(os.getenv("LAB_FONTS", "C:/Windows/Fonts"))
SCALE, WIDTH = 3, 900
INK, SEA, LINE = "#163f4c", "#156861", "#3d6571"
ICE, AQUA, LIGHT = "#eaf3f6", "#e4f5ef", "#f4f8fa"
GOLD, SAND, WHITE = "#8a5115", "#fff3e2", "#ffffff"


def start(h):
    global canvas, draw
    canvas = Image.new("RGB", (WIDTH*SCALE, h*SCALE), WHITE)
    draw = ImageDraw.Draw(canvas)


def end(name):
    canvas.save(BASE/(name+".png"), dpi=(360, 360), optimize=True)


def xy(x, y):
    return round(x*SCALE), round(y*SCALE)


@lru_cache(None)
def face(size, bold):
    return ImageFont.truetype(str(FONTS/("msyhbd.ttc" if bold else "msyh.ttc")), size*SCALE)


def text(x, y, s, size=21, color=INK, bold=False, align="mm", limit=0, paper=None):
    f = face(size, bold)
    while limit and f.getlength(s) > limit*SCALE:
        size -= 1
        f = face(size, bold)
    if size < 15:
        print("小字号提醒", size, s)
    px, py = xy(x, y-1)
    if paper:
        a,b,c,d = draw.textbbox((px,py),s,font=f,anchor=align)
        draw.rectangle((a-6,b-4,c+6,d+4),fill=paper)
    draw.text((px,py),s,anchor=align,font=f,fill=color)


def box(x,y,w,h,fill=WHITE,stroke=LINE,r=0,width=1.6):
    draw.rounded_rectangle((*xy(x,y),*xy(x+w,y+h)),radius=SCALE*r,
                           fill=fill,outline=stroke,width=round(SCALE*width))


def path(*p,color=LINE,w=2,arrow=False,dash=False):
    for (x1,y1),(x2,y2) in zip(p,p[1:]):
        length = max(0.01,hypot(x2-x1,y2-y1))
        a,b=(x2-x1)/length,(y2-y1)/length
        if dash:
            for n in range(0,int(length),13):
                m=min(n+7,length)
                draw.line([xy(x1+a*n,y1+b*n),xy(x1+a*m,y1+b*m)],fill=color,width=round(SCALE*w))
        else:
            draw.line([xy(x1,y1),xy(x2,y2)],fill=color,width=round(SCALE*w))
    if arrow:
        draw.polygon([xy(x2,y2),xy(x2-a*12-b*5,y2-b*12+a*5),
                      xy(x2-a*12+b*5,y2-b*12-a*5)],fill=color)


def label(x,y,w,h,s,fill=ICE,stroke=LINE,size=22):
    box(x,y,w,h,fill,stroke,6)
    text(x+w/2,y+h/2,s,size,stroke,True,limit=w-15)


def package(x,y,w,title,body):
    box(x,y,90,21,ICE,LINE)
    box(x,y+16,w,110,WHITE,LINE)
    box(x+1,y+18,w-2,40,ICE,None)
    text(x+w/2,y+37,title,23,INK,True,limit=w-10)
    for i,line in enumerate(body):
        text(x+w/2,y+76+i*29,line,20,INK,limit=w-12)


def package_diagram():
    start(708)
    package(15,10,870,"表示层　/　frontend/src",
            ["Vue 3　·　登录与目录　·　预约周表　·　课表导入　·　站内信　·　报表",
             "core.ts 统一会话状态与请求，路由按角色显示入口"])
    path((450,137),(450,194),dash=True,arrow=True)
    text(468,162,"同源 HTTP　/　JSON 与 XLSX",20,SEA,align="lm")
    box(8,198,884,500,LIGHT,LINE,5)
    text(26,224,"后端　/　Java 包 lab",23,INK,True,align="lm")
    text(872,224,"按业务职责划分逻辑模块",20,LINE,align="rm")
    label(27,253,846,57,"接口层　·　各模块 API 先调用 Auth 核对会话与角色",AQUA,SEA)
    centers=[165,450,735]
    for x in centers:
        path((x,311),(x,355),dash=True,arrow=True)
    package(29,356,270,"身份与目录",["IdentityService","CatalogReader / Editor"])
    package(315,356,270,"排课与预约",["ImportService","BookingService"])
    package(600,356,270,"通知与分析",["Events / Reports","Utilization"])
    for x in centers:
        path((x,483),(x,526),dash=True,arrow=True)
    label(27,527,846,62,"共享规则与类型　·　Slots、CalendarService、Problem、数据记录")
    path((450,591),(450,627),dash=True,arrow=True)
    label(27,628,846,49,"数据访问　·　JdbcTemplate　/　事务管理　/　MySQL",INK,WHITE)
    end("01-package")


def component(x,y,w,h,title,body,fill=ICE):
    box(x,y,w,h,fill,LINE)
    for i in (12,26):
        box(x+w-39,y+i,18,8,WHITE,LINE,0,1.3)
    path((x+w-30,y+12),(x+w-30,y+7),(x+w-11,y+7),
         (x+w-11,y+39),(x+w-30,y+39),(x+w-30,y+34),w=1.4)
    text(x+14,y+26,title,22,INK,True,align="lm",limit=w-64)
    for i,s in enumerate(body):
        text(x+w/2,y+65+i*30,s,20,LINE,limit=w-18)


def component_diagram():
    start(716)
    component(15,10,409,103,"客户端构件",["Vue 界面与 ECharts 图表"])
    component(481,10,405,103,"后端入口",["Spring MVC　·　HttpSession"])
    path((425,64),(481,64),arrow=True)
    for x in (150,450,750):
        path((683,114),(683,155),(x,155),(x,195),arrow=True)
    component(13,196,274,125,"身份与权限",["Auth / IdentityService","BCrypt 口令核验"],AQUA)
    component(313,196,274,125,"目录与检索",["CatalogReader","SearchIndex 快照"],AQUA)
    component(613,196,274,125,"排课与预约",["POI 解析课表","CalendarService 判定"],AQUA)
    path((150,322),(150,387),arrow=True)
    path((450,322),(450,387),arrow=True)
    path((750,322),(750,387),arrow=True)
    text(163,353,"核对名册",19,LINE,align="lm")
    text(462,353,"读取资源",19,LINE,align="lm")
    text(762,353,"同事务",19,LINE,align="lm")
    component(13,388,274,117,"只读文件",["roster.csv","虚构师生数据"])
    component(313,388,274,117,"持久化构件",["JdbcTemplate","InnoDB 事务"])
    component(613,388,274,117,"事件与消息",["Events","预约事件与收件箱"])
    path((612,445),(587,445),arrow=True)
    path((287,276),(300,276),(300,421),(313,421),arrow=True)
    path((613,276),(600,276),(600,420),(587,420),arrow=True)
    path((450,506),(450,574),arrow=True)
    text(461,540,"JDBC",19,LINE,align="lm")
    component(313,575,274,124,"数据库",["MySQL 8","labdb　·　13 张表"])
    component(613,575,274,124,"报表服务",["Reports / Utilization","一致性快照与节次去重"],AQUA)
    path((749,575),(749,546),(542,546),(542,505),arrow=True)
    path((801,114),(801,134),(894,134),(894,612),(887,612),arrow=True)
    text(152,612,"实线箭头表示调用方向",19,LINE,True,limit=270)
    text(152,655,"接口边界按职责划分",19,LINE)
    end("02-component")


def node(y,h,title,lines):
    x,w=55,772
    box(x,y,w,h,WHITE,INK,0,2)
    path((x,y),(x+17,y-15),(x+w+17,y-15),(x+w,y),w=2)
    path((x+w+17,y-15),(x+w+17,y+h-15),(x+w,y+h),w=2)
    text(x+19,y+26,title,23,INK,True,align="lm")
    for i,line in enumerate(lines):
        label(x+18,y+51+55*i,w-36,43,line,ICE,LINE,20)


def deployment_diagram():
    start(761)
    node(25,158,"«设备»　Windows 本机　/　浏览器进程",
         ["Vue 3 + TypeScript 构建产物　·　ECharts","会话凭据使用 HttpOnly、SameSite=Strict 的 Cookie"])
    path((450,185),(450,247),arrow=True)
    text(464,212,"HTTP　127.0.0.1:18086",21,SEA,True,align="lm")
    node(264,211,"«执行环境»　Java 虚拟机　/　内嵌 Tomcat",
         ["lab-1.0.0.jar　·　静态资源与 Spring Boot 服务同源",
          "classpath　·　建表脚本、演示数据、虚构名册",
          "运行参数　·　LAB_DB_PASSWORD 与 LAB_OPTIMIZED"])
    path((450,477),(450,540),arrow=True)
    text(464,505,"JDBC　127.0.0.1:33186",21,SEA,True,align="lm")
    node(557,158,"«执行环境»　MySQL 8 独立实例",
         ["labdb　·　InnoDB　·　utf8mb4　·　东八区",".local/db 保存本机数据，运行凭据不进入交付包"])
    text(450,743,"仅绑定本机回环地址，实际教学网部署需另行配置 HTTPS 与访问控制。",19,LINE)
    end("03-deployment")


def klass(x,y,title,attr,ops):
    w,h=267,166
    box(x,y,w,h,WHITE,LINE)
    box(x+2,y+2,w-4,43,ICE,None)
    text(x+w/2,y+23,title,23,INK,True,limit=w-14)
    path((x,y+47),(x+w,y+47),w=1.5)
    text(x+12,y+68,attr,19,LINE,align="lm",limit=w-22)
    path((x,y+89),(x+w,y+89),w=1.5)
    for i,m in enumerate(ops):
        text(x+12,y+110+33*i,m,20,INK,align="lm",limit=w-22)


def class_diagram():
    start(795)
    a,b,c=10,316,622
    klass(a,10,"Auth","− request, db",["+ member() : User","+ admin() : User"])
    klass(b,10,"BookingApi","− auth, service, calendar",["~ create(body)","~ own()"])
    klass(c,10,"ImportApi","− auth, service",["~ preview(file)","~ confirm(body)"])
    klass(a,267,"CalendarService","− db, optimized",["+ week(...) : List","~ ensureFree(...)"])
    klass(b,267,"BookingService","− db, calendar, events",["+ create(...) : long","+ revise(...) : long"])
    klass(c,267,"ImportService","− db, json",["+ preview(...)","+ confirm(...)"])
    klass(a,524,"Slots","− START : List",["+ validate(...)","~ clashes(...)"])
    klass(b,524,"Events","− db : JdbcTemplate",["+ emit(...) : void","+ messages(...)"])
    klass(c,524,"JdbcTemplate","− 连接与执行配置",["+ query(...)","+ update(...)"])
    path((316,99),(277,99),arrow=True)
    path((350,177),(350,211),(143,211),(143,267),arrow=True)
    path((450,177),(450,267),arrow=True)
    path((755,177),(755,267),arrow=True)
    path((316,345),(277,345),arrow=True)
    path((143,434),(143,524),arrow=True,dash=True)
    path((450,434),(450,524),arrow=True)
    path((755,434),(755,524),arrow=True)
    path((584,609),(622,609),arrow=True)
    for x,y,s in [(160,236,"展示周表"),(461,220,"预约写入"),(766,220,"导入批次"),
                  (158,477,"判定互斥"),(462,477,"同事务通知"),(766,477,"持久化")]:
        text(x,y,s,19,SEA,align="lm")
    text(450,724,"实线表示持有协作对象，虚线表示调用静态方法。图中仅列核心成员。",20,LINE)
    text(450,760,"Auth、CalendarService 与 BookingService 也通过 JdbcTemplate 访问数据库。",19,LINE)
    end("04-class")


def sequence_diagram():
    start(942)
    names=["浏览器","预约接口","预约服务","日历服务","事件服务","数据库"]
    keys=["Vue","BookingApi","BookingService","CalendarService","Events","MySQL"]
    xs=[63,203,365,539,695,834]
    widths=[110,137,165,175,120,110]
    box(11,347,878,550,WHITE,LINE,0,1.8)
    box(13,348,874,152,SAND,None)
    box(13,502,874,392,AQUA,None)
    path((12,501),(889,501),dash=True)
    for x,w,title,key in zip(xs,widths,names,keys):
        box(x-w/2,10,w,73,ICE,LINE,3)
        text(x,31,title,21,INK,True)
        text(x,62,key,18,LINE,limit=w-6)
        path((x,84),(x,893),w=1.4,dash=True,color="#8ca5ab")
    for idx,y,h in ((1,136,201),(2,194,145),(3,251,85),(4,678,92)):
        box(xs[idx]-5,y,10,h,"#c1ded9",LINE,0,1.3)
    def msg(i,j,y,s,ret=False,fill=WHITE):
        start,end=xs[i],xs[j]
        direction=1 if j>i else -1
        path((start+direction*5,y),(end-direction*6,y),arrow=True,dash=ret)
        text((start+end)/2,y-21,s,19,INK,limit=max(174,abs(start-end)+30),paper=fill)
    msg(0,1,136,"提交预约")
    msg(1,2,194,"鉴权后 create")
    msg(2,3,251,"锁房间并校验")
    msg(3,5,312,"FOR UPDATE，查询占用")
    text(23,369,"alt　[存在冲突]",20,GOLD,True,align="lm",paper=SAND)
    msg(3,2,395,"抛出冲突异常",True,SAND)
    msg(2,5,438,"回滚事务，释放行锁",False,SAND)
    msg(1,0,478,"409 与原因",True,SAND)
    text(23,528,"[全部可用]",20,SEA,True,align="lm",paper=AQUA)
    msg(3,2,557,"通过",True,AQUA)
    msg(2,5,606,"插入预约，读取单号",False,AQUA)
    msg(2,4,678,"emit（收件人、单号、版本、类型、正文）",False,AQUA)
    msg(4,5,757,"写事件和站内信",False,AQUA)
    msg(2,5,810,"提交事务，释放行锁",False,AQUA)
    msg(2,1,861,"返回单号",True,AQUA)
    msg(1,0,861,"显示成功",True,AQUA)
    text(450,923,"事务边界由 Spring 管理。事件或站内信写入失败会回滚整个预约。",20,LINE)
    end("05-sequence")


def state_diagram():
    start(711)
    draw.ellipse((*xy(227,10),*xy(253,36)),fill=INK)
    path((240,36),(240,115),arrow=True)
    text(254,78,"创建 v1",21,SEA,align="lm")
    label(61,116,359,81,"有效 · 未开始（ACTIVE）",AQUA,SEA)
    path((420,157),(530,157),(530,83),(469,83),(469,46),(389,46),(389,116),arrow=True)
    text(547,106,"改期成功，版本加 1",21,INK,align="lm")
    text(547,144,"失败则保留原占用",20,LINE,align="lm")
    path((240,198),(240,332),arrow=True)
    text(254,276,"到达开始节次",21,SEA,align="lm")
    label(61,333,359,81,"进行中（ACTIVE）",ICE,LINE)
    path((420,184),(679,184),(679,333),arrow=True)
    text(693,236,"开始前取消",21,GOLD,align="lm")
    text(693,275,"版本加 1",21,GOLD,align="lm")
    label(501,333,355,81,"已取消（CANCELLED）",SAND,GOLD)
    path((240,415),(240,530),arrow=True)
    text(253,472,"末节结束",21,LINE,align="lm")
    label(61,531,359,81,"已结束（ENDED）",LIGHT,LINE)
    box(503,451,354,160,LIGHT,LINE,6)
    text(680,481,"查询与统计规则",22,INK,True)
    text(680,521,"已取消的预约立即释放占用。",20,LINE)
    text(680,556,"已结束的有效预约保留历史，",20,LINE)
    text(680,588,"计入相应日期的利用率。",20,LINE)
    text(450,649,"数据库只保存 ACTIVE 与 CANCELLED，进行中和已结束由当前时间推导。",20,INK)
    text(450,686,"改期和取消须核对预约人、版本及开始时间。时间经过不生成新事件。",20,LINE)
    end("06-state")


def er_diagram():
    start(989)
    def entity(x,y,zh,name,green=False):
        box(x-91,y-39,182,78,AQUA if green else ICE,SEA if green else LINE,4)
        text(x,y-15,zh,22,INK,True,limit=172)
        text(x,y+17,name,20,SEA if green else LINE,limit=174)
    def link(*p,logical=False):
        path(*p,arrow=True,dash=logical,color=GOLD if logical else LINE)
    text(13,20,"A　资源、开课与管理",23,INK,True,align="lm")
    text(885,20,"箭头由一端指向多端，虚线表示逻辑关联",19,LINE,align="rm")
    a,b,c,d=106,336,565,794
    entity(a,109,"资源资料","material")
    entity(b,109,"实验室","lab",True)
    entity(c,109,"开课关系","lab_course")
    entity(d,109,"实验课程","course",True)
    link((244,109),(198,109))
    link((428,109),(473,109))
    link((702,109),(657,109))
    entity(a,264,"实验设备","device",True)
    entity(b,264,"开放设置","availability")
    entity(d,264,"课程安排","schedule")
    link((284,149),(284,188),(a,188),(a,225))
    link((b,149),(b,225))
    link((393,149),(393,188),(747,188),(747,225))
    link((d,149),(d,225))
    link((198,264),(244,264),logical=True)
    link((a,304),(a,343),(d,343),(d,304),logical=True)
    text(447,334,"课程所需设备　多对多，按编号集合核对",18,GOLD,paper=WHITE)
    entity(a,438,"操作审计","audit_log")
    entity(b,438,"用户账号","account",True)
    entity(c,438,"导入批次","import_batch")
    link((244,438),(198,438))
    link((428,438),(473,438))
    link((657,438),(836,438),(836,304),logical=True)
    text(750,463,"批次与行号",18,GOLD)
    path((15,509),(885,509),w=1.4)
    text(13,543,"B　预约、事件与站内信",23,INK,True,align="lm")
    text(885,543,"同名框为同一实体，绿色标示跨区引用的核心实体",19,LINE,align="rm")
    entity(a,639,"实验室","lab",True)
    entity(b,639,"实验设备","device",True)
    link((a,679),(a,713),(283,713),(283,763))
    link((b,679),(b,763))
    text(353,721,"每张预约可选 0 或 1 台设备",19,LINE,align="lm")
    entity(a,803,"用户账号","account",True)
    entity(b,803,"预约单","booking")
    entity(c,803,"预约事件","booking_event")
    entity(d,803,"站内信","inbox")
    link((198,803),(244,803))
    link((428,803),(473,803))
    link((657,803),(702,803))
    text(680,749,"一对一",19,SEA,True)
    link((a,843),(a,900),(d,900),(d,843))
    text(450,900,"接收　1 对 0..*",19,LINE,paper=WHITE)
    text(450,955,"一张预约至少对应一次事件，首次创建、每次改期和取消各产生一封站内信。",19,LINE)
    end("07-er")


if __name__ == "__main__":
    for render in (package_diagram, component_diagram, deployment_diagram,
                   class_diagram, sequence_diagram, state_diagram, er_diagram):
        render()
