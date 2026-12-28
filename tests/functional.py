"""Run on the independent labqa schema via deploy/qa.ps1, with a fresh demo dataset.
Requires openpyxl. The generated demonstration bookings remain available for review.
"""
import json
from datetime import datetime, timedelta, timezone
from pathlib import Path
from http.client import HTTPConnection
from urllib.parse import urlencode
from io import BytesIO
from openpyxl import load_workbook

HOME=Path(__file__).resolve().parents[1]
OUT=HOME/'docs'/'evidence'/'functional'
OUT.mkdir(parents=True,exist_ok=True)
clock=lambda:datetime.now(timezone(timedelta(hours=8)))
today=clock().date()
d=lambda n:str(today+timedelta(days=n))
results=[]
security=[]

class Client:
    def __init__(self,account=None):
        self.cookie=''
        if account: self.login(account)
    def login(self,user):
        return self.call('/auth/login',dict(username=user,password='Demo@12345'))
    def call(self,path,data=None,code=200,capture=False):
        h={'Cookie':self.cookie}
        if isinstance(data,bytes):
            boundary='lab-boundary-92d19'
            h['Content-Type']='multipart/form-data; boundary='+boundary
            data=(('--'+boundary+'\r\nContent-Disposition: form-data; name="file"; filename="schedule.xlsx"\r\n'
                   'Content-Type: application/vnd.openxmlformats-officedocument.spreadsheetml.sheet\r\n\r\n').encode()
                  +data+('\r\n--'+boundary+'--\r\n').encode())
        elif data is not None:
            data=json.dumps(data).encode()
            h['Content-Type']='application/json'
        http=HTTPConnection('127.0.0.1',18087,timeout=18)
        method='GET' if data is None else 'POST'
        http.request(method,'/api'+path,data,h)
        r=http.getresponse()
        self.cookie=(r.getheader('Set-Cookie') or self.cookie).split(';')[0]
        buf=r.read();http.close()
        if code!=r.status:raise AssertionError((path,r.status,buf.decode(errors='replace')[:300]))
        if path.endswith('/template'):return buf
        body=json.loads(buf)
        if capture:security.append(dict(request=method+' /api'+path,status=r.status,response=body))
        return body

def note(key,action,expected,actual):
    results.append(dict(id=key,time=clock().isoformat(timespec='seconds'),input=action,
                        expected=expected,actual=str(actual),passed=True))
    (OUT/'functional.json').write_text(json.dumps(results,indent=2,ensure_ascii=False),encoding='utf8')
    print(key,actual,flush=True)

def period(room,dev,day,a,b):
    return dict(lab_id=room,device_id=dev,day=d(day),start_slot=a,end_slot=b)

def workbook(rows):
    wb=load_workbook(BytesIO(admin.call('/admin/template')))
    sh=wb.active; sh.delete_rows(2,sh.max_row)
    for row in rows:sh.append(row)
    stream=BytesIO();wb.save(stream)
    return stream.getvalue()

def confirm(pre):
    return admin.call('/admin/import',{'batch_id':pre['batch_id']})

def search(term,kind):
    return student.call('/search?'+urlencode({'q':term,'type':kind}))

def main():
    global student,admin
    admin=Client('admin');teacher=Client('T001'); student=Client('S001')
    client=Client()
    client.call('/auth/me',code=401,capture=True)
    client.call('/auth/login',dict(username='S001',password='invalid-example'),401)
    for name,uid,role in [('林晓禾','S201','STUDENT'),('顾云青','T002','TEACHER')]:
        data=dict(username=uid,name=name,role=role,password='TestDemo1234@')
        client.call('/auth/register',{**data,'name':'姓名不符'},400)
        if not any(m['username']==uid for m in admin.call('/admin/users')):
            assert client.call('/auth/register',data)['role']==role
        client.call('/auth/register',data,409)
        client.call('/auth/logout',{})
        client.call('/auth/me',code=401,capture=True)
    note('F1-01','虚构师生、错名与重号','两身份成功，错误拒绝','师生各 1 个，错名 400，重复 409')
    assert [c.call('/auth/me')['role'] for c in [student,teacher,admin]]==['STUDENT','TEACHER','ADMIN']
    note('F1-02','三角色登录、错密和退出后访问','分身份，失效时拒绝','3 个身份匹配，错密及退出后 401')
    student.call('/admin/users',code=403,capture=True)
    path='/admin/users/2';tmp=Client('S002')
    try:
        assert not admin.call(path,dict(can_book=False))['can_book']
        tmp.call('/bookings',period(1,0,5,1,2),403)
        admin.call(path,dict(enabled=False));tmp.call('/auth/me',code=401)
    finally:admin.call(path,dict(enabled=True,can_book=True))
    note('F1-03','撤销预约权、停用后恢复','原会话立即受限','预约 403，停用 401，已恢复')
    cat=student.call('/catalog')
    assert len(cat['labs'])==3 and len(cat['devices'])==18 and cat['courses'] and cat['materials']
    note('F2-01','读取全部资源及资料关联','房间及关联资源可见',f"3 室 18 台，{len(cat['courses'])} 门课，{len(cat['materials'])} 篇资料")
    samples={'LAB':['计算机实验室','电子实验室'],'DEVICE':['图形工作站','数字示波器'],
             'COURSE':['数据结构','数字电路'],'MANUAL':['防静电腕带','校准方波'],'RULE':['离场登记','工具清点']}
    for kind,terms in samples.items():
        for term in terms:
            hits=search(term,kind)
            assert any(h['type']==kind and term in h['snippet']+h['title'] for h in hits),(term,hits)
    assert not search('不应命中的检索样例_424','')
    note('F2-02','五类各 2 词和无匹配词','正文可查，空结果正确','10 个正例命中，反例 0 项')
    manual=cat['materials'][0]
    try:
        admin.call('/admin/materials',dict(manual,content=manual['content']+'复核词九二'))
        assert search('复核词九二','')
        admin.call('/admin/materials',dict(manual,lab_id=999999),400)
    finally:admin.call('/admin/materials',manual)
    assert not search('复核词九二','')
    note('F2-03','改正文、错归属、恢复','变更可检索，错误拒绝','新词生效，错归属 400，已复原')
    def setting(p,flag,code=200):
        return admin.call('/admin/availability',dict(p,is_open=flag),code)
    def at(dev,n,slot):
        rows=student.call(f'/week?lab_id=1&device_id={dev}&start={d(n)}')
        assert len(rows)==70
        return rows[slot-1]['state']
    setting(period(1,0,2,9,10),False)
    assert at(1,2,10)=='CLOSED'
    setting(period(1,0,2,9,10),True)
    assert at(1,2,10)=='FREE'
    note('F3-01','关闭整室并再次开放','室内设备状态联动','CLOSED → FREE')
    setting(period(1,1,1,5,5),False)
    assert at(1,1,5)=='DISABLED' and at(2,1,5)=='FREE'
    setting(period(1,1,1,5,5),True);assert at(1,1,5)=='FREE'
    setting(period(1,1,1,5,5),False)
    note('F3-02','D01 停用与恢复，D02 对照','停用仅限指定设备','D01 停用后可恢复，D02 可约')
    six=[['B201','K01',d(j),1,2,''] for j in range(2,8)]
    rows=six+six[:2]+[['不存在','K01',d(6),1,2,''],['A301','K01',d(1),4,5,'']]
    file=workbook(rows)
    (OUT/'schedule.xlsx').write_bytes(file)
    pre=admin.call('/admin/preview',file)
    expected=dict(OK=6,DUPLICATE=2,INVALID=1,CONFLICT=1)
    assert pre['counts']==expected,pre
    assert student.call('/week?lab_id=2&start='+d(2))[0]['state']=='FREE'
    admin.call('/admin/preview',workbook([]),400)
    admin.call('/admin/preview',workbook(rows*21),400)
    note('F3-03','十行样例、空表、210 行','预检不占用，空表及超限拒绝','6/2/1/1，空表和超限均 400')
    done=confirm(pre)
    assert done['counts']==expected and confirm(pre)==done
    repeat=confirm(admin.call('/admin/preview',file))
    assert repeat['counts']==dict(expected,OK=0,DUPLICATE=8)
    pending=admin.call('/admin/preview',workbook([['C101','K01',d(4),5,6,'']]))
    assert pending['counts']['OK']==1
    teacher.call('/bookings',period(3,13,4,6,6))
    assert confirm(pending)['counts']['CONFLICT']==1
    note('F3-04','重导与预览后插入预约','重复不增加，重检拦截','重导 0/8/1/1，抢约后冲突 1 行')
    assert at(2,1,3)=='COURSE' and at(1,1,6)=='FREE'
    note('F4-01','D02 周表与课程占用','共 70 格，课内不可约','70 格，第 3 节课程、第 6 节可约')
    r1=student.call('/bookings',period(1,1,1,1,2))['id']
    r2=teacher.call('/bookings',period(1,0,1,6,6))['id']
    r3=student.call('/bookings',period(3,0,5,7,8))['id']
    student.call('/bookings',period(1,2,1,1,2))
    student.call('/bookings',period(1,0,2,4,2),400)
    note('F4-02','两类师生各约房间和设备，反向区间','四种组合成功，非法区间拒绝','均完成，反向节次 400')
    for p in [period(1,1,1,2,3),period(1,2,1,6,7),period(1,0,1,1,1),period(1,0,1,3,4)]:
        error=teacher.call('/bookings',p,409,True)
        assert 'S001' not in str(error) and '演示学生' not in str(error)
    setting(period(1,1,1,1,1),False,409)
    note('F4-03','整室、设备、跨节、课程和停用冲突','全部拦截，提示脱敏','5 次 409，无他人姓名或学号')
    li=student.call('/bookings')
    assert all(b['user_id']==1 for b in li) and r2 not in [b['id'] for b in li]
    teacher.call(f'/bookings/{r1}/events',code=404,capture=True)
    teacher.call(f'/bookings/{r1}/cancel',dict(version=1),404,True)
    note('F4-04','读本人列表，跨账号查历史和取消','仅返回本人记录','归属一致，跨账号两次 404')
    path=f'/bookings/{r3}'
    student.call(path+'/move',dict(day=d(4),start_slot=5,end_slot=6,version=1),409)
    assert next(b for b in student.call('/bookings') if b['id']==r3)['day']==d(5)
    student.call(path+'/move',dict(day=d(5),start_slot=8,end_slot=9,version=1))
    note('F4-05','先冲突，再与原单部分重叠改期','失败留旧，原单不自冲突','旧单保留，7–8 改为 8–9')
    student.call(path+'/cancel',dict(version=2))
    student.call(path+'/cancel',dict(version=2),409)
    teacher.call('/bookings',period(3,0,5,8,9))
    note('F4-06','取消、重复取消、另一人重约','释放且不重复写入','重试 409，原时段重约成功')
    events=student.call(path+'/events')
    assert [e['kind'] for e in events]==['CREATED','MOVED','CANCELLED']
    messages=student.call('/messages')
    assert all(any(m['body']==e['body'] for m in messages) for e in events)
    note('F5-01','同一单成功、改期、取消及失败重试','三条事件与消息逐一对应','事件与通知均为 3 条')
    mid=messages[0]['id'];uri=f'/messages/{mid}/read'
    teacher.call(uri,{},404,True)
    for _ in range(2):student.call(uri,{})
    assert sum(m['is_read'] for m in student.call('/messages'))==1
    note('F5-02','同一消息重复已读，跨账号标记','幂等，越权拒绝','已读仅增 1，越权 404')
    page=admin.call('/admin/bookings?status=CANCELLED&page=1&size=1')
    assert page['total']==1 and page['items'][0]['id']==r3
    note('F6-01','管理员筛选取消记录，页长 1','保留已取消记录','总数 1，编号与取消单相同')
    stats=admin.call(f'/admin/stats?from={d(1)}&to={d(1)}&lab_id=1')
    device=next(i for i in stats['devices'] if i['device_id']==1)
    assert (device['available'],device['direct'],device['locked'],device['rate'])==(7,2,1,42.86),device
    note('F6-02','10 节扣课 2、停用 1，直接 2、锁定 1','3/7 四舍五入','可约 7，合计 3，42.86%')
    trend=admin.call(f'/admin/stats?from={d(1)}&to={d(1)}&device_id=1')
    assert trend['trend'][0]['rate']==42.86
    detail=admin.call(f'/admin/bookings?from={d(1)}&to={d(1)}&device_id=1&include_locked=true')
    assert detail['total']==2
    zero=admin.call(f'/admin/stats?from={d(39)}&to={d(39)}&device_id=1')
    assert zero['devices'][0]['rate'] is None
    note('F6-03','趋势、明细、零分母','数值一致，零分母不报 0%','趋势 42.86%，2 笔，零分母 null')
    (OUT/'security.json').write_text(json.dumps(security,ensure_ascii=False,indent=2),encoding='utf8')
    assert len(results)==21
    print('PASS',len(results),'functions;',len(security),'redacted security observations')

if __name__=='__main__':main()

