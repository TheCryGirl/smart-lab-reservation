"""Offline review. Only reads files in the complete project. Python 3.10+, standard library."""
from pathlib import Path
from decimal import Decimal, ROUND_HALF_UP
from collections import Counter, defaultdict
from zipfile import ZipFile
import json, csv, gzip, re, hashlib, math, xml.etree.ElementTree as ET

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
EV = ROOT / 'docs/evidence'
OUT = HERE / 'metrics-check.json'
LABELS = dict(search='全文检索', week='资源周表', mine='本人列表', create='分散创建', race='同一设备争用')
READS = {'search','week','mine'}
STAGES = ('before','after')
issues, notes, shas = [], [], {}
def check(value, reason):
    if not value:
        issues.append(reason)
def sha(path):
    digest = hashlib.sha256(path.read_bytes()).hexdigest()
    key=path.relative_to(ROOT).as_posix() if path.is_relative_to(ROOT) else 'review6/'+path.relative_to(HERE).as_posix()
    shas[key] = digest
    return digest
def read(path):
    sha(path)
    return json.loads(path.read_bytes())
def html(path):
    sha(path)
    return [re.findall('<td>(.*?)</td>',s) for s in re.findall('<tr>(.*?)</tr>',path.read_text('utf8')) if '<td>' in s]
def ratio(a,b):
    return None if not b else str((Decimal(100*a)/b).quantize(Decimal('0.01'), rounding=ROUND_HALF_UP))
def raw(stage):
    path=EV/stage/'raw.csv.gz'
    sha(path)
    timings, runs, http = defaultdict(list), {}, Counter()
    incorrect=0
    with gzip.open(path,'rt',newline='',encoding='utf8') as f:
        rows=csv.reader(f)
        check(next(rows)==['case','concurrency','round','session','ms','http','outcome','booking_id'],stage+' raw header')
        for name,cc,rnd,uid,ms,code,out,bid in rows:
            c,r,t=int(cc),int(rnd),float(ms)
            k=name,c,r
            if k not in runs:
                runs[k]={'sessions':set(),'codes':Counter(),'ids':[]}
            x=runs[k]
            x['sessions'].add(int(uid))
            x['codes'][code]+=1
            http[code]+=1
            timings[name,c,r==0].append(t)
            if bid!='0':
                x['ids'].append(int(bid))
            # Reconstruct status classes from HTTP code, case and returned ID.
            valid=((name in READS and code=='200' and bid=='0' and out=='ok') or
                   (name in ('create','race') and code in ('200','201') and int(bid)>0 and out=='ok') or
                   (name=='race' and code=='409' and bid=='0' and out=='expected_conflict'))
            if not(valid and math.isfinite(t) and t>=0):
                incorrect+=1
    check(incorrect==0, f'{stage} invalid raw records {incorrect}')
    expected={(a,c,r) for a in LABELS for c in ((50,100,200) if a=='race' else (50,100))
              for r in ((0,1) if a in READS else (1,2,3) if a=='create' else (1,))}
    check(set(runs)==expected,stage+' round names or coverage')
    for (a,c,r),x in runs.items():
        check(x['sessions']==set(range(1,c+1)),f'{stage} sessions {a} {c} {r}')
        if a not in READS:
            check(sum(x['codes'].values())==c,f'{stage} one write per session {a} {c} {r}')
    return timings,runs,http,incorrect
def audit(stage):
    p=EV/stage
    data=read(p/'results.json')
    db=read(p/'db-checks.json')
    fixture=data['fixture']
    check(data['stage']==stage and data['completed'] and data['passed'] and data['suite']=='all', stage+' completion')
    check([data[k] for k in ('warmup_s','measurement_s','rounds')]==[10,60,3],stage+' measurement settings')
    check(fixture['accounts']==200 and fixture['users_with_bookings']==0,stage+' users')
    timings,runs,http,incorrect=raw(stage)
    actual,all_ids,db_times=[],set(),defaultdict(list)
    db_html=html(EV/f'{stage}-db.html')
    ag_html=html(EV/f'{stage}-metrics.html')
    check(len(db)==len(db_html)==9 and len(ag_html)==11, stage+' HTML count')
    dbkeys={(x['case'],x['concurrency'],x['round']) for x in db}
    check(dbkeys=={k for k in runs if k[0] not in READS},stage+' db round coverage')
    for x in db:
        a,c,r=x['case'],x['concurrency'],x['round']
        desc=f'{stage} {a}/{c}/round{r}'
        run=runs[a,c,r]
        ids=sorted(run['ids'])
        n=1 if a=='race' else c
        check(len(ids)==len(set(ids))==n and not all_ids.intersection(ids),desc+' distinct bookings')
        all_ids.update(ids)
        check(ids==sorted(x['returned_ids']),desc+' returned IDs')
        check(all(x[k]==n for k in ('expected','target_active','bookings','events','inbox')),desc+' row counts')
        check(x['expected_conflicts']==c-n==run['codes']['409'] and x['failed_requests']==0 and x['passed'],desc+' verdict')
        check(fixture['snapshot']==x['snapshot_before']==x['snapshot_after'],desc+' selected-field fingerprint')
        db_times[a,c].append(x['elapsed_s'])
        sql=x['count_sql']
        tokens=re.findall(r"\(lab_id=(\d+) AND \(device_id=(\d+) OR device_id IS NULL\) AND day='([\d-]+)' AND start_slot<=(\d+) AND end_slot>=(\d+)\)",sql)
        check(sql.startswith("SELECT COUNT(*) FROM booking WHERE status='ACTIVE' AND (") and len(tokens)==len(set(tokens))==n,desc+' SQL predicate coverage')
        check(all(s==e and 1<=int(s)<=10 and fixture['first']<=d<=fixture['last'] for l,b,d,e,s in tokens),desc+' dates/periods')
        if a=='race':
            target=fixture['race_slot']
            check(tokens==[tuple(str(target[k]) for k in ('lab_id','device_id','day','end_slot','start_slot'))],desc+' race target')
        check([LABELS[a],str(r),str(c),str(n),str(n),str(n),str(c-n),'是'] in db_html,desc+' DB HTML')
        actual.append(dict(case=a,concurrency=c,round=r,sessions=len(run['sessions']),http=run['codes'],
            checked_ids=len(ids),first_id=ids[0],last_id=ids[-1],sql_unique_targets=len(set(tokens)),
            target_active=x['target_active'],bookings=x['bookings'],events=x['events'],inbox=x['inbox'],
            same_fingerprint=x['snapshot_before']==x['snapshot_after']==fixture['snapshot']))
    sha(p/'aggregate.csv')
    with (p/'aggregate.csv').open(encoding='utf-8-sig',newline='') as cf:
        csv_rows=list(csv.DictReader(cf))
    check(len(csv_rows)==11 and csv_rows==[{k:str(v) for k,v in row.items()} for row in data['metrics']],stage+' aggregate.csv')
    measured=[]
    keys={(x['case'],x['concurrency'],warm):x for warm,rows in [(False,data['metrics']),(True,data['warmups'])] for x in rows}
    check(keys.keys()==timings.keys() and len(keys)==17,stage+' groups')
    for (a,c,warm),ts in timings.items():
        x=keys[a,c,warm]
        desc=f'{stage} {a}/{c}/warmup={warm}'
        ts.sort()
        n=len(ts)
        codes=sum((v['codes'] for (case,cc,r),v in runs.items() if case==a and cc==c and warm==(r==0)), Counter())
        ok=codes['200']+codes['201']
        conflicts=codes['409'] if a=='race' else 0
        errors=n-ok-conflicts
        pct=round(100*errors/n,5)
        mean=round(math.fsum(ts)/n,3)
        p90=round(ts[(9*n+9)//10-1],3)
        got=dict(stage=stage,case=a,concurrency=c,samples=n,ok=ok,conflicts=conflicts,errors=errors,
                 error_pct=pct,avg_ms=mean,p90_ms=p90)
        for k,v in got.items():
            check(x[k]==v,f'{desc} {k} recomputed={v}, recorded={x[k]}')
        # Elapsed seconds stored with 5 decimals; the clock cannot be recovered from per-request latency.
        sec=x['elapsed_s']
        low,high=n/(sec+5e-6),n/(sec-5e-6)
        tps_ok=low-0.00050001<=x['tps']<=high+0.00050001
        check(tps_ok,desc+' TPS out of rounding bounds')
        if a in READS:
            check(sec>=(10 if warm else 60),desc+' elapsed read length')
        else:
            check(abs(sec-sum(db_times[a,c]))<=5.00001e-6*(len(db_times[a,c])+1),desc+' elapsed write length')
        if not warm:
            check([LABELS[a],str(c),str(n),str(mean),str(p90),str(x['tps']),str(conflicts),f'{pct:g}%'] in ag_html,desc+' metrics HTML')
        measured.append(dict(**got,warmup=warm,elapsed_s=sec,tps_from_rounded_seconds=round(n/sec,6),
            recorded_tps=x['tps'],tps_bounds=[round(low,7),round(high,7)],tps_consistent=tps_ok))
    return dict(fixture=fixture,started=data['started'],finished=data['finished'],stage_source=data['stage_source'],
                http=http,invalid_rows=incorrect,raw_count=sum(http.values()),warmup_count=sum(i['samples'] for i in measured if i['warmup']),
                formal_count=sum(i['samples'] for i in measured if not i['warmup']),metrics=measured,db_rounds=actual),all_ids
def document():
    path=ROOT/'docs/report/技术报告.docx'
    sha(path)
    with ZipFile(path) as z:
        embedded={hashlib.sha256(z.read(j)).hexdigest() for j in z.namelist() if j.startswith('word/media/')}
        tree=ET.fromstring(z.read('word/document.xml'))
    w='{http://schemas.openxmlformats.org/wordprocessingml/2006/main}'
    def plain(cell):
        return ''.join(t.text or '' for t in cell.iter(w+'t')).strip()
    tables=[[[plain(cell) for cell in tr.findall(w+'tc')] for tr in tbl.findall(w+'tr')] for tbl in tree.iter(w+'tbl')]
    def find(header):
        return next(t[1:] for t in tables if t and t[0][0:len(header)]==header)
    media={p.name:sha(p) in embedded for p in list(EV.glob('*.png'))+list((EV/'screens').glob('*.png'))+[ROOT/'docs/design/07-er.png']}
    required=['after-db.png','before-metrics.png','after-metrics.png','jacoco-original.png','quality.png','security.png','07-report.png','07-er.png']
    check(all(media[k] for k in required),'embedded report screenshots')
    metrics=find(['对象','并发','阶段','样本'])
    races=find(['版本','并发','成功','预期冲突'])
    check(len(metrics)==16 and len(races)==6,'report rows')
    blanks=[]
    for stage,st in zip(STAGES,'前后'):
        for row in stages[stage]['metrics']:
            if row['warmup']: continue
            a,c=row['case'],row['concurrency']
            if a=='race':
                target=['优化'+st,str(c),str(row['ok']),str(row['conflicts']),str(row['errors']),'1','1','1']
                if target not in races:
                    target[4]=''
                    if target in races and row['errors']==0:
                        blanks.append(stage+' '+str(c))
                    else:
                        issues.append(stage+' race report numbers '+str(c))
            else:
                target=[LABELS[a],str(c),st,str(row['samples']),f"{row['avg_ms']:.3f}",f"{row['p90_ms']:.3f}",
                        f"{row['recorded_tps']:.1f}",f"{row['error_pct']:.1f}%"]
                check(target in metrics,'report comparison '+str(target))
    if blanks:
        notes.append('表5-C错误栏缺零 '+', '.join(blanks))
    if any('未纳入预热样本' in plain(p) for p in tree.iter(w+'p')):
        notes.append('原始文件保留轮次0预热样本，正式统计排除预热。报告表述需指明对象。')
    if any('师生访问管理员用户清单' in r[0] for r in find(['场景','实际响应','结论'])):
        script=ROOT/'tests/functional.py'
        sha(script)
        if "teacher.call('/admin/users'" not in script.read_text('utf8'):
            notes.append('表5-E的管理员清单403仅找到学生调用记录，未找到教师调用。')
    schema=read(ROOT/'docs/design/fields.json')
    sql=''
    for name in ['auth','booking','events']:
        f=ROOT/f'backend/src/main/resources/{name}.sql'
        sha(f)
        sql+=f.read_text(encoding='utf-8-sig')+'\n'
    # Inspect this project's three DDL scripts. These patterns are not a general SQL parser.
    bodies=dict(re.findall(r'CREATE TABLE IF NOT EXISTS (\w+) \((.*?)\n\)',sql,flags=re.S))
    dct={a:re.findall(r'(?im)(?:^|,)\s*(\w+)\s+((?:VARCHAR|TINYINT|BIGINT|INT|DATETIME|DATE|MEDIUMTEXT|TEXT)(?:\(\d+\))?)(?=\s|,|$)',body)
         for a,body in re.findall(r'CREATE TABLE IF NOT EXISTS (\w+) \((.*?)\n\)',sql,flags=re.S)}
    names=find(['序号','中文表名','英文表名'])
    field_tables=[t[1:] for t in tables if t[0][:3]==['序号','字段中文名','字段英文名']]
    check(len(dct)==len(names)==len(field_tables)==len(schema)==13,'13 entities')
    for i,x in enumerate(schema):
        name=x['name']
        body=bodies[name]
        check(names[i][1:]==[x['zh'],name,x['purpose']],name+' report table list')
        check(dct[name]==[(r[1],r[2]) for r in x['fields']],name+' DDL field/type')
        check([row[1:] for row in field_tables[i]]==x['fields'],name+' report dictionary')
        primary=re.findall(r'PRIMARY KEY\s*\(([^)]+)\)',body)
        primary=[a.strip() for a in primary[0].split(',')] if primary else ['id']
        check(primary==[row[1] for row in x['fields'] if '主键' in row[3]],name+' primary key')
        foreign={k:t+'.'+col for k,t,col in re.findall(r'FOREIGN KEY\s*\((\w+)\)\s*REFERENCES\s*(\w+)\((\w+)\)',body)}
        indexes=[tuple(a.strip() for a in cols.split(',')) for cols in re.findall(r'UNIQUE KEY \w+\s*\(([^)]+)\)',body)]
        unique=[(row[1],) for row in x['fields'] if '，唯一' in row[3]]
        positions=[(int(re.search(r'联合唯一第\s*(\d+)\s*列',row[3])[1]),row[1])
                   for row in x['fields'] if '联合唯一' in row[3]]
        compound=tuple(col for n,col in sorted(positions))
        if compound:
            unique.append(compound)
        if sorted(indexes)!=sorted(unique):
            if sorted(sorted(v) for v in indexes)==sorted(sorted(v) for v in unique):
                notes.append(f'{name} 联合唯一列相同，次序不一致。DDL {indexes}，字典 {unique}')
            else:
                check(False,name+' unique keys')
        for zh,col,typ,constraint,note in x['fields']:
            prefix=name+'.'+col
            definition=re.search(r'(?m)(?:^|,)\s*'+col+r'\s+'+re.escape(typ)+r'([^,\n]*)',body).group(1)
            required=col in primary or 'NOT NULL' in definition
            check(required==('可空' not in constraint),prefix+' nullability')
            check(('AUTO_INCREMENT' in definition)==('自增' in constraint),prefix+' auto-increment')
            fk=re.search(r'外键 (\w+\.\w+)',constraint)
            check(foreign.get(col)==(fk[1] if fk else None),prefix+' FK')
        rel=next((plain(p) for p in tree.iter(w+'p') if plain(p).startswith(name+'(')),None)
        terms=[k+(' PK' if k in primary else '')+(' FK' if k in foreign else '') for k,t in dct[name]]
        check(rel==name+'('+', '.join(terms)+')',name+' relation and PK/FK labels')
    summary=read(EV/'summary.json')
    path=EV/'coverage/jacoco.csv'
    sha(path)
    with path.open(encoding='utf-8-sig',newline='') as f:
        by_class={r['CLASS']:(int(r['LINE_COVERED']),int(r['LINE_COVERED'])+int(r['LINE_MISSED'])) for r in csv.DictReader(f)}
    check(all(by_class[k]==(a,b) for k,a,b in summary['lines']),'class coverage')
    core=[k for k,a,b in summary['lines']]
    covered,total=[sum(by_class[k][n] for k in core) for n in (0,1)]
    check([covered,total]==[summary['covered'],summary['total']],'coverage totals')
    for area,classes,counts in find(['模块','核心类','已覆盖 / 可执行']):
        check(counts==' / '.join(str(sum(by_class[k][i] for k in classes.split('、'))) for i in (0,1)),'report coverage '+area)
    suites=find(['测试类','用例数','失败','错误','跳过'])
    for suite in summary['suites']:
        check([suite['name'].split('.')[-1]]+[suite[k] for k in ('tests','failures','errors','skipped')] in suites,'test suite '+suite['name'])
    return dict(embedded=media,report_blanks=blanks,schema={k:len(v) for k,v in dct.items()},
        ddl_columns=sum(map(len,dct.values())),core_classes=len(core),covered=covered,total=total,coverage_pct=ratio(covered,total),
        suites={k:sum(int(s[k]) for s in summary['suites']) for k in ('tests','failures','errors','skipped')})
def functional():
    rows=read(EV/'functional/functional.json')
    sec=read(EV/'functional/security.json')
    declared={r['id']:r for r in rows}
    check(len(declared)==len(rows)==21 and all(r['passed'] for r in rows),'functional rows')
    example=ratio(2+1,10-2-1)
    for k in ('F6-02','F6-03'):
        check(example+'%' in declared[k]['actual'],k+' example')
    check('null' in declared['F6-03']['actual'],'zero denominator')
    # Manual transcription of room numerators and denominators from 07-report.png, no OCR inference.
    rooms={'C101':(2,68),'A301':(1,68),'B201':(0,58)}
    nums,dens=(sum(x) for x in zip(*rooms.values()))
    check(html(EV/'security.html')==[[x['request'],str(x['status']),x['response']['message']] for x in sec],'security HTML')
    return dict(functional_passes=sum(r['passed'] for r in rows),security_responses=Counter(x['status'] for x in sec),
        device_example_pct=example,rooms_from_manual_transcription={k:ratio(*v) for k,v in rooms.items()},
        weighted_combined_room_pct=ratio(nums,dens),zero_denominator=ratio(0,0))
def supplement():
    # Supplemental results are independent of the project's archived benchmark.
    result={}
    if (HERE/'P02-P05.json').exists():
        data=read(HERE/'P02-P05.json')
        rows=data['raw_ms']
        check(len({r['id'] for r in rows})==len(rows)==data['sessions']==data['same_owner']==data['unique']==50 and data['all_cancelled'],'P02/P05 owners')
        for label in ('create','move','cancel'):
            t=sorted(r[label] for r in rows)
            p90=t[(9*len(t)+9)//10-1]
            check(p90==data['detail'][label]['p90'] and p90<=3000,'supplemental P90 '+label)
            result[label+'_p90_ms']=p90
        result['owners']=data['same_owner']
    if (HERE/'P03.json').exists():
        msg=read(HERE/'P03.json')
        samples=msg['samples']
        result['notification_max_ms']=max(x['end_to_end_ms'] for x in samples)
        check(len(samples)==len({x['message'] for x in samples})==9 and
              [x['event'] for x in samples]==['CREATED','MOVED','CANCELLED']*3 and
              result['notification_max_ms']==msg['max_ms']<=5000,'P03 messages')
    if (HERE/'P06.json').exists():
        data=read(HERE/'P06.json')
        samples=data['samples']
        result['preview_max_ms']=max(x['time_ms'] for x in samples)
        check([s['status'] for s in samples]==[200,400,200,400] and
              [s['bytes'] for s in samples[2:]]==[1048576,1048577] and
              [s['result']['OK'] for s in samples if s['status']==200]==[200,200] and
              result['preview_max_ms']==data['worst_ms']<=10000,'P06 boundaries')
    if (HERE/'P10.json').exists():
        data=read(HERE/'P10.json')
        check(data['events']==['CREATED','MOVED','CANCELLED'] and data['batch_replayed'] and
              data['dropped_replies']==2 and data['retry_conflicts']==3 and data['messages']==3,'P10 retries')
        result['dropped_replies']=data['dropped_replies']
    if (HERE/'P11.json').exists():
        data=read(HERE/'P11.json')
        check(data['rooms']==4 and data['devices']==20 and data['preserved']>0 and
              data['states']==['BOOKED','BOOKED','FREE'],'P11 resources')
        result['preserved']=data['preserved']
    if (HERE/'P12.json').exists():
        data=read(HERE/'P12.json')
        check({x['state'] for x in data['states'] if x['reason'].strip()}=={'FREE','BOOKED','COURSE','CLOSED','DISABLED','PAST'},'P12 states')
        result['state_count']=len(data['states'])
    if (HERE/'stability.json').exists() and (HERE/'stability.jsonl').exists():
        data=read(HERE/'stability.json')
        p=HERE/'stability.jsonl'
        sha(p)
        rows=[json.loads(s) for s in p.read_text('utf8').splitlines()]
        check([r['round'] for r in rows]==list(range(1,122)) and len({r['booking'] for r in rows})==121 and
              all(r['passed'] for r in rows) and rows[-1]['seconds']==data['elapsed']>=600 and
              data['passed']==data['attempts']==data['distinct']==121 and
              data['bookings_messages']==[[31,62],[30,60],[30,60],[30,60]],'P09 stability')
        result['stability']=data
    else:
        result['stability']='awaiting final summary'
    if (HERE/'race/db-checks.json').exists():
        folder=HERE/'race'
        fresh=read(folder/'results.json')
        db=read(folder/'db-checks.json')
        sha(folder/'raw.csv.gz')
        with gzip.open(folder/'raw.csv.gz','rt',newline='',encoding='utf8') as f:
            rows=list(csv.DictReader(f))
        check(len(rows)==350 and len(db)==3 and fresh['completed'] and fresh['passed'],'fresh race count')
        for c in (50,100,200):
            g=[r for r in rows if r['case']=='race' and int(r['concurrency'])==c and r['round']=='1']
            x=next(d for d in db if d['concurrency']==c)
            ids=[int(r['booking_id']) for r in g if r['outcome']=='ok' and r['http']=='200']
            conflict=sum(r['outcome']=='expected_conflict' and r['http']=='409' for r in g)
            check(len(g)==len({r['session'] for r in g})==c and ids==x['returned_ids'] and
                  len(ids)==x['bookings']==x['events']==x['inbox']==x['target_active']==1 and
                  conflict==x['expected_conflicts']==c-1 and x['failed_requests']==0 and
                  x['snapshot_before']==x['snapshot_after']==fresh['fixture']['snapshot'],'fresh race '+str(c))
        result['fresh_race_409']=sum(r['http']=='409' for r in rows)
    return result
stages={}
seen=set()
for stage in STAGES:
    stages[stage],ids=audit(stage)
    check(not seen.intersection(ids),'reused IDs across stages')
    seen.update(ids)
check(stages['before']['fixture']==stages['after']['fixture'],'different benchmark fixtures')
p90={(a,m['case'],m['concurrency']):m['p90_ms'] for a,v in stages.items() for m in v['metrics'] if not m['warmup']}
changes={f'{a}_{c}':round((1-p90['after',a,c]/p90['before',a,c])*100,1) for a in LABELS if a!='race' for c in (50,100)}
check(changes['search_50']==14.4 and changes['week_50']==29.4,'reported P90 relative changes')
report=document()
functional_summary=functional()
totals={k:sum(stage[k] for stage in stages.values()) for k in ('raw_count','formal_count','warmup_count','invalid_rows')}
totals.update(distinct_booking_ids=len(seen),conflicts=sum(s['http']['409'] for s in stages.values()))
summary=dict(totals=totals,issues=issues,review_notes=notes,report=report,functional=functional_summary,observed_p90_decrease_pct=changes,supplemental=supplement())
OUT.write_text(json.dumps(dict(**summary,stages=stages,sha256=shas),ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
print(json.dumps(summary,ensure_ascii=False,indent=2))
if issues:
    raise SystemExit(1)

