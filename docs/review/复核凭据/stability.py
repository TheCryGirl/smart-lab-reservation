from pathlib import Path
import time,sys,json,datetime,statistics,hashlib
here=Path(__file__).parent
sys.path.insert(0,str(here.parents[2]/'tests'))
from functional import Client,period,d,clock
agents=[Client('S19'+str(i)) for i in (1,2,3,4)]
assert all(not x.call('/bookings') for x in agents)
dest=here/'stability.jsonl'
assert not dest.exists()
begin=clock(); t=time.monotonic()
rows=[]
for i in range(121):
 wait=t+5*i-time.monotonic()
 if wait>0:time.sleep(wait)
 client=agents[i%4];dev=15+i%4;day=18+i//40;slot=1+i//4%10
 q='/week?lab_id=3&device_id='+str(dev)+'&start='+d(day)
 item={'round':i+1,'at':clock().isoformat(timespec='milliseconds'),'device':dev,'day':d(day),'slot':slot}
 try:
  def state():
   cells=client.call(q)
   assert len(cells)==70
   return cells[slot-1]['state']
  assert state()=='FREE'
  bid=client.call('/bookings',period(3,dev,day,slot,slot))['id']
  item['booking']=bid
  assert state()=='BOOKED'
  own=client.call('/bookings')
  assert sum(x['id']==bid and x['status']=='ACTIVE' for x in own)==1
  client.call('/bookings/'+str(bid)+'/cancel',{'version':1})
  assert state()=='FREE'
  events=client.call('/bookings/'+str(bid)+'/events')
  assert [e['kind'] for e in events]==['CREATED','CANCELLED']
  assert sum(x['id']==bid and x['status']=='CANCELLED' for x in client.call('/bookings'))==1
  item['passed']=True
 except Exception as e:
  item.update(passed=False,error=repr(e)[:200])
 item['seconds']=round(time.monotonic()-t,3)
 rows.append(item)
 with dest.open('a',encoding='utf8') as f:f.write(json.dumps(item,ensure_ascii=False)+'\n')
 if i%20==0:print(i+1,item['seconds'],item['passed'],flush=True)
counts=[[len(c.call('/bookings')),len(c.call('/messages'))] for c in agents]
out=dict(start=begin.isoformat(timespec='seconds'),end=clock().isoformat(timespec='seconds'),elapsed=rows[-1]['seconds'],attempts=len(rows),passed=sum(r['passed'] for r in rows),distinct=len({r.get('booking') for r in rows}),bookings_messages=counts,scenario='四个独立学生会话每五秒轮换，连续查看周表，分散预约、核验、取消、释放并核对变更事件。')
(here/'stability.json').write_text(json.dumps(out,ensure_ascii=False,indent=2),'utf8')
print(out)
assert out['passed']==out['distinct']==121 and out['elapsed']>=600 and counts==[[31,62],[30,60],[30,60],[30,60]]

