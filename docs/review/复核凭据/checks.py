from pathlib import Path
import time,json,sys,os,math,io,zipfile,threading,datetime,traceback
from http.client import HTTPConnection
from concurrent.futures import ThreadPoolExecutor
here=Path(__file__).parent
project=Path(os.getenv('LAB_REVIEW_ROOT',str(here.parents[2])))
sys.path.insert(0,str(project/'tests'))
import functional as F
from functional import Client,period,d,clock
ts=time.perf_counter
def record(key,**data):
 data['at']=clock().isoformat(timespec='milliseconds')
 (here/(key+'.json')).write_text(json.dumps(data,ensure_ascii=False,indent=2),encoding='utf8')
 print(key, {k:v for k,v in data.items() if type(v) not in (list,dict)},flush=True)
def timed(fn):
 start=ts();v=fn();return v, round((ts()-start)*1000,3)
def gate(items,fn):
 bar=threading.Barrier(len(items),timeout=45)
 def run(item):
  bar.wait()
  return timed(lambda:fn(item))
 with ThreadPoolExecutor(max_workers=len(items)) as pool:return list(pool.map(run,items))
def stats(res):
 ms=sorted([t for _,t in res])
 return dict(count=len(ms),avg=round(sum(ms)/len(ms),3),p90=ms[math.ceil(len(ms)*.9)-1],max=ms[-1])
def testusers():
 items=list(range(50))
 def login(i):
  c=Client(f'S{i+31:03d}')
  assert c.call('/auth/me')['username']==f'S{i+31:03d}' and not c.call('/bookings')
  return c
 log=gate(items,login);clients=[r[0] for r in log]
 assert len({c.cookie for c in clients})==50
 def slot(i,shift=0):
  s=1+(i//5%5)+shift
  return period(2,7+i%5,11+i//25,s,s)
 creates=gate(items,lambda i:clients[i].call('/bookings',slot(i))['id'])
 ids=[r[0] for r in creates]
 assert len(set(ids))==50
 moves=gate(items,lambda i:clients[i].call(f'/bookings/{ids[i]}/move',{**slot(i,5),'version':1})['id'])
 assert ids==[r[0] for r in moves]
 def own(i):
  b=clients[i].call('/bookings')
  assert len(b)==1 and b[0]['id']==ids[i] and b[0]['user_id']==i+31 and b[0]['version']==2 and b[0]['start_slot']==slot(i,5)['start_slot']
  assert {x['kind'] for x in clients[i].call('/messages')}=={'CREATED','MOVED'}
  return True
 assert all(v for v,t in gate(items,own))
 cancels=gate(items,lambda i:clients[i].call(f'/bookings/{ids[i]}/cancel',{'version':2})['id'])
 assert ids==[r[0] for r in cancels]
 assert all([i.call('/bookings')[0]['status']=='CANCELLED' and len(i.call('/messages'))==3 for i in clients])
 record('P02-P05',sessions=50,unique=len(set(ids)),same_owner=50,all_cancelled=True,create_p90_ms=stats(creates)['p90'],move_p90_ms=stats(moves)['p90'],detail={k:stats(v) for k,v in [('login_and_check',log),('create',creates),('move',moves),('cancel',cancels)]},raw_ms=[dict(id=bid,create=creates[i][1],move=moves[i][1],cancel=cancels[i][1]) for i,bid in enumerate(ids)])
def latency():
 c=Client('S081');assert c.call('/messages')==[]
 rows=[]
 for i in range(3):
  for name in ['CREATED','MOVED','CANCELLED']:
   t=ts()
   if name=='CREATED':bid=c.call('/bookings',period(2,12,14+i,1,1))['id']
   if name=='MOVED':c.call(f'/bookings/{bid}/move',dict(day=d(14+i),start_slot=3,end_slot=3,version=1))
   if name=='CANCELLED':c.call(f'/bookings/{bid}/cancel',dict(version=2))
   u=ts();mail=c.call('/messages');end=ts()
   assert len(mail)==len(rows)+1 and mail[0]['kind']==name
   rows.append(dict(event=name,booking=bid,message=mail[0]['id'],end_to_end_ms=round((end-t)*1000,3),after_reply_ms=round((end-u)*1000,3)))
 record('P03',cases=len(rows),max_ms=max(r['end_to_end_ms'] for r in rows),samples=rows)
def limits():
 F.admin=Client('admin')
 rows=[['A301','K01',d(day),n,n,''] for day in range(6,26) for n in range(1,11)]
 base=F.workbook(rows)
 def pad(size):
  def gen(n):
   b=io.BytesIO()
   with zipfile.ZipFile(io.BytesIO(base)) as z,zipfile.ZipFile(b,'w') as y:
    for obj in z.infolist():
     x=z.read(obj)
     if obj.filename=='docProps/core.xml':
      obj.compress_type=zipfile.ZIP_STORED;x+=b'<!--'+b' '*n+b'-->'
     y.writestr(obj,x)
   return b.getvalue()
  result=gen(size-len(gen(0)));assert len(result)==size
  F.load_workbook(io.BytesIO(result))
  return result
 checks=[]
 for label,buf,code in [('200 rows',base,200),('201 rows',F.workbook(rows+rows[:1]),400),('1 MiB',pad(1048576),200),('1 MiB + 1 byte',pad(1048577),400)]:
  v,dur=timed(lambda:F.admin.call('/admin/preview',buf,code))
  checks.append(dict(label=label,bytes=len(buf),status=code,time_ms=dur,result=v.get('counts',v.get('message'))))
  if code==200:assert len(v['rows'])==200 and v['counts']['OK']==200
 record('P06',cases=len(checks),worst_ms=max(a['time_ms'] for a in checks),samples=checks)
def extra():
 c=Client('S082');admin=Client('admin')
 base=Client('S001').call('/bookings')
 a=admin.call('/admin/labs',dict(code='REVIEW06',name='复验实验室',location='模拟教学区',description='扩展性检验'))['id']
 dev=[admin.call('/admin/devices',dict(lab_id=a,code=f'RV{i}',name=f'复验设备{i}',description='教学样例'))['id'] for i in (1,2)]
 cat=c.call('/catalog')
 assert len(cat['labs'])==4 and len(cat['devices'])==20
 b=c.call('/bookings',period(a,dev[0],3,1,1))['id']
 def start(u):return c.call(f'/week?lab_id={a}&device_id={u}&start={d(3)}')[0]['state']
 assert [start(u) for u in [0]+dev]==['BOOKED','BOOKED','FREE']
 assert base==Client('S001').call('/bookings')
 record('P11',rooms=len(cat['labs']),devices=len(cat['devices']),new_id=a,new_devices=dev,booking=b,preserved=len(base),states=[start(u) for u in [0]+dev])
 def get(n,k):
  v=c.call(f'/week?lab_id=1&device_id=1&start={d(n)}')[k-1]
  assert v['reason'].strip()
  return v
 states=[get(1,x) for x in [1,3,5,7]]+[get(39,1),get(-2,1)]
 assert {r['state'] for r in states}=={'FREE','COURSE','DISABLED','CLOSED','PAST','BOOKED'}
 record('P12',count=len(states),states=states)
def retry():
 F.admin=Client('admin')
 c=Client('S083')
 payload=period(1,4,26,7,8)
 path='/bookings'
 def drop(path,data):
  raw=HTTPConnection('127.0.0.1',18087,timeout=8)
  raw.request('POST','/api'+path,json.dumps(data).encode(),{'Content-Type':'application/json','Cookie':c.cookie})
  raw.close()
 drop(path,payload)
 for _ in range(50):
  orders=c.call(path)
  if orders:break
  time.sleep(.1)
 assert len(orders)==1
 c.call(path,payload,409);bid=orders[0]['id']
 assert len(c.call('/messages'))==1 and len(c.call('/bookings'))==1
 move=dict(day=d(26),start_slot=9,end_slot=10,version=1)
 drop(f'/bookings/{bid}/move',move)
 for _ in range(50):
  order=c.call(path)[0]
  if order['version']==2:break
  time.sleep(.1)
 assert order['version']==2
 c.call(f'/bookings/{bid}/move',move,409)
 c.call(f'/bookings/{bid}/cancel',{'version':2})
 c.call(f'/bookings/{bid}/cancel',{'version':2},409)
 events=c.call(f'/bookings/{bid}/events'); assert len(events)==len(c.call('/messages'))==3
 row=['A301','K01',d(26),3,4,'']
 pre=F.admin.call('/admin/preview',F.workbook([row]))
 assert pre['counts']['OK']==1
 assert c.call('/week?lab_id=1&start='+d(26))[2]['state']=='FREE'
 confirmed=F.confirm(pre)
 assert confirmed['counts']['OK']==1 and confirmed==F.confirm(pre)
 c.call('/bookings',period(1,1,26,4,4),409)
 assert len(c.call('/messages'))==3
 record('P10',booking=bid,dropped_replies=2,retry_conflicts=3,events=[x['kind'] for x in events],messages=3,batch_replayed=True,course_first_blocked=True)
if __name__=='__main__':
 failed=[]
 for fn in (testusers,latency,limits,retry,extra):
  if len(sys.argv)>1 and fn.__name__ not in sys.argv[1:]:continue
  try:fn()
  except Exception:
   traceback.print_exc();failed.append(fn.__name__)
 assert not failed,failed

