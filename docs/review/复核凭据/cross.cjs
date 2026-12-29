const {chromium}=require('playwright')
const fs=require('fs'),path=require('path')
const base='http://127.0.0.1:18087'
const stage=process.argv[2]||'initial'
async function main(){
 const b=await chromium.launch({headless:true,channel:'chrome'})
 const p=await b.newPage({locale:'zh-CN',timezoneId:'Asia/Shanghai',viewport:{width:1366,height:768}})
 p.setDefaultTimeout(6500)
 const adm=await b.newContext()
 const post=async(url,data)=>{
  const r=await adm.request.post(base+'/api'+url,{data})
  if(!r.ok())throw Error('Admin request failed '+r.status());return await r.json()
 }
 const btn=n=>p.getByRole('button',{name:n,exact:true}).first()
 const result={stage,at:new Date().toISOString(),errors:[]};p.on('pageerror',e=>result.errors.push(e.message))
 let orig,edited=false,toggled=false
 try{
  await post('/auth/login',{username:'admin',password:'Demo@12345'})
  const cat=await (await adm.request.get(base+'/api/catalog')).json()
  orig=cat.materials.find(m=>m.content.includes('防静电腕带'))
  await p.goto(base)
  await btn('学生').click();await btn('登录').click();await p.locator('table.week button').last().waitFor()
  await p.goto(base+'/#catalog');await p.getByLabel('检索关键词').waitFor()
  const mark='课程复验双会话'+Date.now()
  edited=true;await post('/admin/materials',{...orig,content:orig.content+' '+mark})
  await p.getByLabel('检索关键词').fill(mark)
  await btn('检索').click()
  await btn('查看内容').waitFor()
  result.searchHit=(await p.locator('.item').first().innerText()).includes(mark)
  await btn('查看内容').click()
  await p.locator('dialog .words').waitFor()
  result.fullText=(await p.locator('dialog .words').innerText()).includes(mark)
  await p.keyboard.press('Escape')
  await post('/admin/materials',orig);edited=false
  await p.goto(base+'/#week')
  await p.locator('table.week button').last().waitFor()
  async function change(value){
    await post('/admin/users/1',{can_book:value})
    const got=p.waitForResponse(r=>r.url().includes('/api/week?')&&r.ok())
    await btn('刷新周表').click();await got;await p.locator('table.week button').last().waitFor()
    await p.waitForTimeout(220)
    return await p.getByText('当前账号仅可浏览',{exact:false}).isVisible()
  }
  toggled=true;result.disableWarning=await change(false)
  await p.reload();await p.locator('table.week button').last().waitFor()
  result.warningAfterReload=await p.getByText('当前账号仅可浏览',{exact:false}).isVisible()
  result.restoredPermission=!(await change(true));toggled=false
  await p.reload();await p.locator('table.week button').last().waitFor()
  await p.locator('table.week button').filter({hasText:'已过'}).first().click()
  const alert=p.locator('.toast')
  if(!await alert.isVisible())throw Error('initial toast absent')
  result.beforeLogoutToast=await alert.innerText()
  const t=Date.now()
  await btn('退出登录').click();await btn('登录').waitFor()
  result.immediateClear=!(await alert.isVisible());result.logoutMs=Date.now()-t
  result.pass=result.searchHit&&result.fullText&&result.disableWarning&&result.warningAfterReload&&result.restoredPermission&&result.immediateClear&&result.logoutMs<3200&&result.errors.length===0
 }finally{
  if(edited)await post('/admin/materials',orig)
  if(toggled)await post('/admin/users/1',{can_book:true})
  fs.writeFileSync(path.join(__dirname,'cross-'+stage+'.json'),JSON.stringify(result,null,2))
  console.log(result)
  await b.close()
 }
}
main().catch(e=>{console.error(e);process.exitCode=1})
