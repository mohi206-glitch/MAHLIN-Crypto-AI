const { chromium }=require('playwright-core');
const fs=require('node:fs');
(async()=>{
 const browser=await chromium.launch({channel:'chrome'});
 try{
 const password=fs.readFileSync(process.env.ProgramData+'/MAHLIN/Server/dashboard-password.txt','utf8').trim();
 for(const width of [360,1366]){
 const page=await browser.newPage({viewport:{width,height:850},httpCredentials:{username:'mahlin',password,origin:'http://127.0.0.1:8787'}});
 const errors=[];
 page.on('pageerror',e=>errors.push(e.name));
 await page.goto('http://127.0.0.1:8787/');
 await page.waitForFunction(()=>document.getElementById('cash').textContent==='200');
 const tabs=page.locator('nav button');
 if(await tabs.count()!==10)throw Error('Missing navigation');
 for(let i=0;i<10;i++){
 await tabs.nth(i).click();
 if(!await page.locator('section:visible').count())throw Error('Empty view '+i);
 if(await page.evaluate(()=>document.body.scrollWidth>innerWidth+2))throw Error('Overflow '+width+' tab '+i);
 if(i===1){await page.fill('#query','BTC');console.log('Market rows',await page.locator('#quotes tr').count())}
 }
 if(errors.length)throw Error(errors.join(','));
 console.log('Dashboard navigation OK at width',width);
 await page.close();
 }
 }finally{await browser.close()}
})().catch(e=>{console.error(e.message);process.exitCode=1});
