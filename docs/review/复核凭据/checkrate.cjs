const {chromium}=require('playwright')
const fs=require('fs'),path=require('path')
const base='http://127.0.0.1:18087'
async function run(){
 const browser=await chromium.launch({channel:'chrome',headless:true})
 try{
  const p=await browser.newPage({locale:'zh-CN',timezoneId:'Asia/Shanghai'})
  p.setDefaultTimeout(8000)
  let stats={date:new Date().toISOString(),type:'UI fixture, constructed read-only values',samples:[]}
  let fixture
  const btn=name=>p.getByRole('button',{name,exact:true}).first()
  await p.route('**/api/admin/stats?*',async route=>{
   if(!fixture)return route.continue()
   const row={lab_id:1,device_id:0,label:'小数舍入用例',...fixture,locked:0}
   await route.fulfill({json:{rooms:[row],devices:[],trend:[{...row,label:'2026-12-22'}]}})
  })
  await p.goto(base)
  await btn('管理员').click();await btn('登录').click()
  const rate=p.locator('.metrics b').first()
  await rate.waitFor()
  for(const [used,available,expected] of [[3,4000,'0.08%'],[3,7,'42.86%'],[0,8,'0.00%'],[0,0,'无可约时段']]){
    fixture={direct:used,available,rate:available?Number(expected.slice(0,-1)):null}
    const res=p.waitForResponse(r=>r.url().includes('/api/admin/stats?'))
    await btn('查询').click()
    await res;await p.waitForTimeout(220)
    const actual=await rate.innerText()
    stats.samples.push({used,available,expected,actual})
    if(actual!==expected)throw Error(JSON.stringify(stats))
  }
  await p.getByLabel('开始日期').fill('2026-11-10')
  await p.getByText(/所选日期超出默认开放记录范围/).waitFor()
  stats.rangeWarning=true
  stats.oldRounding=(100*3/4000).toFixed(2)
  fs.writeFileSync(path.join(__dirname,'P07.json'),JSON.stringify(stats,null,2))
  console.log(stats)
 }finally{await browser.close()}
}
run().catch(e=>{console.error(e);process.exitCode=1})
