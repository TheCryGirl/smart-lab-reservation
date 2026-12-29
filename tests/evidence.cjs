// Build an offline evidence sheet exclusively from measured JSON outputs.
const fs=require('node:fs'),path=require('node:path')
const {pathToFileURL}=require('node:url')
const {chromium}=require('playwright')
const base=path.join(__dirname,'../docs/evidence')
const json=name=>JSON.parse(fs.readFileSync(path.join(base,name+'.json'),'utf8'))
const escape=str=>String(str).replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;')
function table(head,rows) {
 return '<table><thead><tr>'+head.map(c=>'<th>'+escape(c)+'</th>').join('')+'</tr></thead><tbody>'+rows.map(row=>'<tr>'+row.map(x=>'<td>'+escape(x)+'</td>').join('')+'</tr>').join('')+'</tbody></table>'
}
const style='<meta charset="utf-8"><style>body{font:19px/1.44 "Microsoft YaHei",sans-serif;padding:24px 32px;color:#163745;margin:0;background:white}h1{font-size:30px;margin:0 0 8px}p{color:#476474;margin:6px 0 20px}table{border-collapse:collapse;width:100%;margin-bottom:14px}td,th{padding:10px 12px;border-bottom:1px solid #abc1c6;text-align:left}th{background:#164455;color:white}tr:nth-child(even){background:#edf5f5}td:first-child{font-family:Consolas,monospace}small{color:#495f67}</style>'
async function build(){
 const browser=await chromium.launch({channel:'chrome',headless:true})
 try{
 const page=await browser.newPage({viewport:{width:1080,height:400},deviceScaleFactor:1.4})
 async function capture(id,title,sub,body,source){
  const file=path.join(base,id+'.html')
  fs.writeFileSync(file,'<!doctype html><html lang="zh-CN"><title>'+title+'</title>'+style+'<body><h1>'+title+'</h1><p>'+sub+'</p>'+body+'<small>'+source+'</small></body></html>')
  await page.goto(pathToFileURL(file).href)
  await page.screenshot({path:path.join(base,id+'.png'),fullPage:true})
 }
 const summary=json('summary')
 await capture('quality','核心业务代码的行覆盖率','JaCoCo 0.8.13　·　'+summary.covered+' / '+summary.total+' 行　·　'+(100*summary.covered/summary.total).toFixed(2)+'%',
  table(['类名','已覆盖行','可执行行','覆盖率'],summary.lines.map(([name,n,m])=>[name,n,m,(100*n/m).toFixed(2)+'%'])),
  '数据源　coverage/jacoco.csv　以类的已覆盖行之和除以可执行行之和')
 const checks=json('functional/security')
 await capture('security','会话、权限与信息隔离','本机验收库　·　虚构账号　·　隐藏会话标识和凭据',table(['请求','状态码','响应中的 message'],checks.map(x=>[x.request,x.status,x.response.message])),'数据源　functional/security.json　请求由 tests/functional.py 产生')
 await page.setViewportSize({width:1330,height:375})
 await page.goto(pathToFileURL(path.join(base,'coverage/lab/index.html')).href)
 await page.screenshot({path:path.join(base,'jacoco-original.png'),fullPage:true})
 await page.setViewportSize({width:1080,height:400})
 for(const stage of ['before','after']){
  if(!fs.existsSync(path.join(base,stage,'/results.json')))continue
  const data=json(stage+'/results')
  if(!data.completed)continue
  const db=json(stage+'/db-checks')
  const names={search:'全文检索',week:'资源周表',mine:'本人列表',create:'分散创建',race:'同一设备争用'}
  await capture(stage+'-metrics',(stage==='before'?'优化前':'优化后')+'接口聚合报告',data.started+'　·　预热 '+data.warmup_s+' 秒，采样 '+data.measurement_s+' 秒，分散写入 '+data.rounds+' 轮',
     table(['接口','并发','样本','平均 ms','P90 ms','TPS','冲突','错误率'],data.metrics.map(m=>[names[m.case],m.concurrency,m.samples,m.avg_ms,m.p90_ms,m.tps,m.conflicts,m.error_pct+'%'])),
     '数据源　'+stage+'/results.json　争用场景中符合预期的冲突单列。')
  await capture(stage+'-db','数据库逐轮核对','MySQL '+data.fixture.mysql+'　·　'+data.fixture.accounts+' 个独立会话　·　每次写入后核查，再回收本轮测试记录。',
    table(['写入','轮次','并发','有效预约','事件','站内信','冲突','指纹恢复'],db.map(x=>[names[x.case],x.round,x.concurrency,x.target_active,x.events,x.inbox,x.expected_conflicts,x.snapshot_after===x.snapshot_before?'是':'否'])),
    '数据源　'+stage+'/db-checks.json　包含每轮核验语句、预约编号及数据指纹。')
 }
 }finally{await browser.close()}
}
build().catch(e=>{console.error(e);process.exitCode=1})

