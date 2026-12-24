// Three phones against a real host. node tests/e2e.cjs <dir>, where <dir> has cam.y4m (a fake camera clip with a person
// in the centre) and cp (a file with the runtime classpath of :core tests). Screenshots land in <dir>.
const {chromium,devices}=require('playwright'),{spawn}=require('child_process'),fs=require('fs');
const path=require('path'),R=path.resolve(__dirname,'..'),D=process.argv[2],U='https://127.0.0.1:47843/';
const ok=(c,m)=>{console.log((c?'ok   ':'FAIL ')+m);if(!c)process.exitCode=1};
let phones=()=>[];
(async()=>{
 const j=spawn('java',['-Dstdin.encoding=UTF-8','-Dstdout.encoding=UTF-8','-Dsun.stdout.encoding=UTF-8','-cp',fs.readFileSync(D+'/cp','utf8').trim(),'zira.DevHostKt',R+'/app/src/main/assets/www'],{cwd:R});
 j.stdout.setEncoding('utf8');let onLine=()=>{},buf='';const up=new Promise(r=>j.stdout.on('data',d=>{buf+=d;let i;while((i=buf.indexOf('\n'))>=0){const l=buf.slice(0,i);buf=buf.slice(i+1);if(l.startsWith('> '))onLine(l.slice(2));else r()}}));j.stderr.on('data',d=>{if(!/JAVA/.test(d))console.log('J',''+d)});await up;
 const b=await chromium.launch({args:['--use-fake-device-for-media-stream','--use-fake-ui-for-media-stream','--use-file-for-fake-video-capture='+D+'/cam.y4m','--autoplay-policy=no-user-gesture-required']});
 const phone=async(name,app)=>{const c=await b.newContext({ignoreHTTPSErrors:true,viewport:{width:844,height:390},hasTouch:true,isMobile:true,permissions:['camera']});const p=await c.newPage();p.on('request',r=>{if(!/^(https:\/\/127\.0\.0\.1:47843|data:|blob:)/.test(r.url()))c.on('response',x=>x.request()===r&&ok(false,'left the phone: '+r.url()))});
  p.on('pageerror',e=>{ok(false,name+' '+e.message)});p.on('console',m=>{if(/load texture/.test(m.text()))ok(false,name+' '+m.text());if(m.type()=='error'&&!/XNNPACK|INFO:|GL Driver/.test(m.text()))console.log(name,m.text().slice(0,200))});
  if(app){await p.exposeFunction('_send',l=>j.stdin.write(l+'\n'));await p.addInitScript(()=>{window.ZiraApp={host:()=>'{"ip":"192.168.43.1","port":47843,"code":"1"}',send:l=>window._send(l),leave(){},search(){setTimeout(()=>ziraEvent('found',{name:'דנה',ip:'192.168.43.7'}),100)},stopSearch(){},join:()=>false,openSettings(){}}});
   onLine=l=>p.evaluate(m=>window.ziraEvent('line',m),JSON.parse(l)).catch(()=>{})}
  else await p.addInitScript(()=>{const raf=requestAnimationFrame.bind(window);window.requestAnimationFrame=f=>setTimeout(()=>raf(f),400)}); // no graphics card here: guests draw slowly so the host can keep up
  await p.goto(U);await p.fill('#name',name);return p};
 const shot=(p,n)=>p.screenshot({path:`${D}/${n}.png`});
 phones=()=>[a,g,h];const [a,g,h]=await Promise.all([phone('יוסי',true),phone('דנה'),phone('אורי')]);
 await shot(a,'1home');await a.tap('#toJoin');await a.waitForTimeout(300);await shot(a,'2join');await a.tap('#join .back');
 const T=Date.now();
 await a.tap('#create');await a.waitForSelector('#lobby',{state:'visible',timeout:25000});console.log('load ms',Date.now()-T);
 await g.tap('#webJoin');await g.waitForSelector('#lobby',{state:'visible',timeout:25000});
 await h.tap('#webJoin');await h.waitForSelector('#lobby',{state:'visible',timeout:25000});
 await a.waitForFunction(()=>zira.state.players.length==3);ok(true,'three phones in one lobby');await shot(a,'3lobby');
 await a.tap('#start');await a.waitForTimeout(300);ok((await a.textContent('#lobbyNote')).includes('לסרוק'),'start refused until scanned');
 const scan=async(p,n)=>{await p.locator('.row',{hasText:n}).locator('button').tap();await p.waitForSelector('#frame.ok',{timeout:20000});if(n=='דנה')await shot(p,'4scan');await p.tap('#snap');await p.waitForTimeout(300);await p.waitForSelector('#snap:not(:disabled)');await p.tap('#snap');await p.waitForSelector('#lobby',{state:'visible'})};
 await scan(a,'דנה');await scan(g,'יוסי');await a.waitForFunction(()=>zira.state.similar.length==1);ok(true,'same shirt is flagged');await shot(a,'5similar');
 await h.close();await a.waitForFunction(()=>zira.state.players.length==2,null,{timeout:20000});ok(true,'a closed browser leaves the lobby');
 await a.tap('#start');await g.waitForSelector('#hud',{state:'visible'});await g.waitForTimeout(500);await shot(g,'6count');
 await a.waitForFunction(()=>zira.state.phase=='play',null,{timeout:15000});await a.waitForTimeout(800);
 ok(await a.evaluate(async()=>(await import("./sfx.js")).ready())===8,"recordings are loaded");
 console.log('vision',await a.evaluate(()=>[zira.vision.stats(),zira.vision.target()&&zira.vision.target().part]));await shot(a,'7hip');
 const f=await a.locator('#fire').boundingBox();
 await a.locator('#fire').dispatchEvent('pointerdown',{pointerId:5,bubbles:true});await a.waitForTimeout(350);await Promise.all([shot(a,'8fire'),shot(g,'9hurt')]);
 await a.evaluate(()=>dispatchEvent(new PointerEvent('pointerup',{pointerId:5})));await a.waitForTimeout(200);
 const hp=await g.evaluate(()=>+document.querySelector('#hp b').textContent);ok(hp<300,'guest was hit, hp '+hp);
 await a.dispatchEvent('#aim','pointerdown');await a.waitForTimeout(700);await shot(a,'10ads');await a.dispatchEvent('#aim','pointerdown');
 await a.dispatchEvent('#reload','pointerdown',{pointerId:6});await a.waitForTimeout(1500);await shot(a,'11reload');await a.waitForTimeout(1500);
 ok((await a.textContent('#ammo b')).startsWith('30 /2'),'reload used one magazine');
 await a.evaluate(()=>{window._o=setInterval(()=>dispatchEvent(new DeviceOrientationEvent('deviceorientation',{alpha:0,beta:5,gamma:5})),50)});
 await a.waitForFunction(()=>document.querySelector('#ammo b').textContent.endsWith('/3'),null,{timeout:6000});ok(true,'pointing at the floor gives a magazine');await a.evaluate(()=>{clearInterval(_o);dispatchEvent(new DeviceOrientationEvent('deviceorientation',{beta:90,gamma:0}))});
 await a.dispatchEvent('#swap','pointerdown',{pointerId:7});await a.waitForTimeout(500);await shot(a,'12pistol');
 await a.dispatchEvent('#swap','pointerdown',{pointerId:7});await a.waitForTimeout(500);await a.dispatchEvent('#aim','pointerdown');await a.waitForTimeout(600);await shot(a,'13scope');
 for(let i=0;i<4;i++){if(await g.evaluate(()=>!zira.state.players.find(p=>p.name=='דנה').alive))break;await a.waitForTimeout(1700);await a.dispatchEvent('#fire','pointerdown',{pointerId:5})}
 await g.waitForFunction(()=>!zira.state.players.find(p=>p.name=='דנה').alive,null,{timeout:4000});await g.waitForTimeout(600);await shot(g,'14down');ok(true,'guest goes down');
 await g.waitForFunction(()=>zira.state.players.find(p=>p.name=='דנה').alive,null,{timeout:9000});ok(true,'guest is back');
 await g.reload();await g.fill('#name','דנה');await g.tap('#webJoin');await g.waitForSelector('#hud',{state:'visible',timeout:30000});ok(await g.evaluate(()=>zira.state.players.length==2&&zira.state.players.find(p=>p.name=='דנה').deaths==1),'reloaded browser keeps its score');
 await a.tap('#menu');await a.waitForTimeout(200);await shot(a,'15menu');await a.tap('#finish');await g.waitForSelector('#end',{state:'visible'});await a.waitForTimeout(200);await shot(a,'16end');
 await a.tap('#again');await g.waitForSelector('#lobby',{state:'visible'});ok(true,'back to the lobby');
 j.kill();await g.waitForSelector('#wait.on');ok(true,'guest notices the host is gone');
 await b.close()})().catch(async e=>{console.log('CRASH',e.message);for(const p of phones())if(!p.isClosed())console.log(await Promise.race([p.evaluate(()=>[document.querySelector('.screen.on')?.id,document.querySelector('#wait.on')?.innerText,zira.state?.phase].join(' | ')),new Promise(r=>setTimeout(r,3000,'page does not answer'))]).catch(x=>x.message));process.exit(1)});
