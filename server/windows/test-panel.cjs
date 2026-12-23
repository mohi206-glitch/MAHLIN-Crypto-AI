const { chromium }=require('playwright-core');
const fs=require('node:fs');
(async()=>{
 const browser=await chromium.launch({channel:'chrome'});
 try{
 const password=process.env.MAHLIN_TEST_SECRET;
 for(const width of [360,1366]){
 const page=await browser.newPage({viewport:{width,height:850},httpCredentials:{username:'mahlin',password,origin:'http://127.0.0.1:8787'}});
 const errors=[];
 page.on('pageerror',e=>errors.push(e.name));
 await page.goto('http://127.0.0.1:8787/');
 await page.locator('#cash').filter({hasText:/[0-9]/}).waitFor();
 const tabs=page.locator('nav button');
 if(await tabs.count()!==10)throw Error('Missing navigation');
 for(let i=0;i<10;i++){
 await tabs.nth(i).click();
 if(!await page.locator('section:visible').count())throw Error('Empty view '+i);
 if(await page.evaluate(()=>document.body.scrollWidth>innerWidth+2))throw Error('Overflow '+width+' tab '+i);
 if(i===1){await page.fill('#query','BTC');console.log('Market rows',await page.locator('#quotes tr').count())}
 }
 await tabs.nth(5).click();
 page.on('dialog',dialog=>dialog.accept());
 const send=async(id,endpoint)=>{
 const [response]=await Promise.all([page.waitForResponse(r=>r.url().endsWith('/api/'+endpoint)&&r.request().method()==='POST'),page.click('#'+id)]);
 if(!response.ok())throw Error(endpoint+' failed: '+response.status());
 };
 if(await page.isEnabled('#stop'))await send('stop','stop');
 await page.locator('#scan:enabled').waitFor();
 await send('scan','scan');
 await page.locator('#progress:visible').waitFor();
 await page.locator('#progress:visible:not([value="0"])').waitFor({timeout:60000});
 console.log('Manual scan progress',await page.locator('#progress').getAttribute('value'));
 await send('stop','stop');
 await page.locator('#start:enabled').waitFor();
 await page.selectOption('#hours','2');
 await send('start','start');
 await page.locator('#robotStatus').filter({hasText:'ورود خودکار روشن'}).waitFor();
 await page.locator('#futuresBot:enabled').click();
 await page.selectOption('#leverage','3');
 await send('start','start');
 await page.locator('#futuresBot:enabled').filter({hasText:'روشن'}).waitFor();
 await page.locator('#spotBot:enabled').filter({hasText:'روشن'}).click();
 await send('stop','stop');
 await page.locator('#spotBot:enabled').filter({hasText:'خاموش'}).waitFor();
 await page.locator('#futuresBot:enabled').filter({hasText:'روشن'}).click();
 if(await page.inputValue('#leverage')!=='3')throw Error('Futures settings lost');
 await send('stop','stop');
 await page.locator('#start:enabled').waitFor();
 await send('emergencyButton','emergency');
 await page.locator('#emergencyStatus').filter({hasText:'فعال است'}).waitFor();
 if(await page.isEnabled('#start'))throw Error('Emergency did not block start');
 await send('emergencyButton','resume');
 await page.locator('#start:enabled').waitFor();
 console.log('Dual robots independent start and stop OK',width);
 await tabs.nth(6).click();
 const values=await page.evaluate(()=>{
 const copy=JSON.parse(JSON.stringify(last));
 copy.state.account.open=[{id:'P1',market:'FUTURES',symbol:'BTCUSDT',qty:0.001,margin:10,entry:30000,lastPrice:32000,leverage:3,side:'LONG'}];
 copy.positions=[{id:'P1',net:1.95,breakEven:30100,liquidation:20000}];
 render(copy);
 if(document.querySelectorAll('#management button').length!==5||!document.querySelector('#management').textContent.includes('19.5٪'))throw Error('Management card missing');
 return [...document.querySelectorAll('#positions tr:first-child td')].slice(2,6).map(x=>x.textContent);
 });
 if(values.join('|')!=='10|0.001 BTC|30|32')throw Error('Position size display mismatch '+values);
 console.log('Robot start/stop and simulated position display OK',width);
 if(errors.length)throw Error(errors.join(','));
 console.log('Dashboard navigation OK at width',width);
 await page.close();
 }
 }finally{await browser.close()}
})().catch(e=>{console.error(e.message);process.exitCode=1});
