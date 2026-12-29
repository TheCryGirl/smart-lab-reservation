// Dedicated QA schema and a clean browser profile. Run after tests/functional.py.
const { chromium } = require('playwright')
const fs=require('node:fs'), path=require('node:path')
const out=path.resolve(__dirname,'../docs/evidence/screens')
fs.mkdirSync(out,{recursive:true})
const base='http://127.0.0.1:18087/'
const report={screens:[],errors:[],widths:[],created:new Date().toISOString()}
async function main(){
 const browser=await chromium.launch({channel:'chrome',headless:true})
 const page=await browser.newPage({viewport:{width:1440,height:940},locale:'zh-CN',timezoneId:'Asia/Shanghai'})
 page.setDefaultTimeout(45000)
 page.on('pageerror',err=>report.errors.push(err.message))
 const btn=(name)=>page.getByRole('button',{name,exact:true}).first()
 const shot=async(name,fullPage=false)=>{
    await page.waitForTimeout(450)
    await page.screenshot({path:path.join(out,name+'.png'),fullPage,animations:'disabled',timeout:60000})
    report.screens.push(name);console.log(name)
 }
 const go=async route=>{await page.goto(base+'#'+route,{waitUntil:'domcontentloaded',timeout:60000});await page.waitForTimeout(700)}
 const login=async role=>{
   await btn(role).click()
   await btn('登录').click()
   await page.locator('aside').waitFor()
 }
 try{
    await page.goto(base,{timeout:60000})
    await btn('学生').waitFor()
    await shot('01-login')
    await login('学生')
    await page.locator('table.week button').last().waitFor()
    await page.locator('.toolbar select').nth(1).selectOption('1')
    await page.locator('table.week .DISABLED').first().waitFor()
    await shot('02-week',true)
    for(const [width,height] of [[1366,768],[1024,768],[390,844]]) {
      await page.setViewportSize({width,height})
      await page.waitForTimeout(250)
      report.widths.push(await page.evaluate(()=>({width:window.innerWidth,body:document.documentElement.scrollWidth,cells:document.querySelectorAll('table.week button').length})))
      if(width===1024)await shot('week-small')
    }
    await page.setViewportSize({width:1440,height:940})
    await go('catalog')
    await page.getByLabel('检索关键词').fill('防静电腕带')
    await btn('检索').click()
    await page.getByText(/检索结果/).first().waitFor()
    await shot('03-search')
    await go('bookings');await btn('变更记录').waitFor();await shot('04-orders')
    await go('messages');await page.locator('.item').first().waitFor();await shot('05-mails')
    await go('week')
    await page.locator('table.week button').last().waitFor()
    await page.locator('.toolbar select').nth(1).selectOption('6')
    await page.waitForTimeout(750)
    const cell=page.locator('table.week tr').nth(7).locator('td').last().locator('button')
    if((await cell.innerText()).includes('可约')){
       await cell.click()
       await btn('确认预约').click()
       await btn('确认提交').waitFor()
       await shot('06-confirm')
       let response=page.waitForResponse(r=>r.url().endsWith('/api/bookings') && r.request().method()==='POST')
       await btn('确认提交').click()
       const booking=await response
       if(booking.status()!==200)throw Error('browser creation failed')
       report.booking=(await booking.json()).id
       await go('bookings')
       const line=page.locator('.item').filter({hasText:'预约单 #'+report.booking}).first()
       await line.getByText('取消预约',{exact:true}).click()
       const cancelled=page.waitForResponse(r=>r.url().endsWith('/api/bookings/'+report.booking+'/cancel'))
       await btn('确认取消').click()
       if((await cancelled).status()!==200)throw Error('cancel failed')
       await line.getByText('已取消',{exact:true}).waitFor()
       report.cancelled=true
    }
    const toast=page.locator('.toast')
    if(!await toast.isVisible() || !(await toast.innerText()).includes('预约已取消'))
       throw Error('Cancellation notice not visible before logout')
    const started=Date.now()
    await btn('退出登录').click()
    await btn('登录').waitFor()
    report.logoutMs=Date.now()-started
    if(await toast.isVisible() || report.logoutMs>=3200)
       throw Error('Could not verify notice cleared on logout before timeout')
    report.immediateClear=true
    await login('管理员')
    await go('reports')
    await page.locator('.chart svg, .panel table tbody tr').first().waitFor()
    await page.waitForTimeout(1600)
    if((await page.locator('body').innerText()).includes('预约已取消'))throw Error('Previous session notice persisted')
    report.clearOnLogout=true
    await shot('07-report',true)
    await go('users')
    await page.locator('tbody tr').first().waitFor()
    await shot('08-users')
    await go('imports')
    await page.locator('input[type=file]').setInputFiles(path.join(out,'../functional/schedule.xlsx'))
    await btn('开始预检').click()
    await page.getByText(/预检结果/).first().waitFor()
    await shot('09-import',true)
    await btn('退出登录').click()
    await login('教师')
    await page.locator('table.week button').last().waitFor()
    await shot('10-teacher')
    report.passed=report.errors.length===0 && !!report.cancelled && report.widths.every(w=>w.width>=w.body && w.cells===70)
    console.log(report)
    if(!report.passed) process.exitCode=1
 }catch(e){
    report.failure=e.message
    console.log('Failure',e.message,(await page.locator('body').innerText()).slice(0,320))
    await shot('failure');process.exitCode=1
 }finally{
    fs.writeFileSync(path.join(out,'browser.json'),JSON.stringify(report,null,2))
    await browser.close()
 }
}
main().catch(e=>{console.error(e);process.exitCode=1})

