// A guest joining by QR over slow, unreliable Wi-Fi: taps too early, files break off, then comes back a second time.
// NODE_PATH=$(npm root -g) node tests/join.cjs <dir> [Mbit/s] (same <dir> as e2e.cjs)
const {chromium}=require('playwright'),{spawn}=require('child_process'),fs=require('fs'),path=require('path'),R=path.resolve(__dirname,'..'),D=process.argv[2],U='https://127.0.0.1:47843/';
const ok=(c,m)=>{console.log((c?'ok   ':'FAIL ')+m);if(!c)process.exitCode=1};
(async()=>{const j=spawn('java',['-cp',fs.readFileSync(D+'/cp','utf8').trim(),'zira.DevHostKt',R+'/app/src/main/assets/www'],{cwd:R});await new Promise(r=>j.stdout.once('data',r));j.stdin.write('{"t":"hello","name":"host","key":"k1"}\n');
const b=await chromium.launch({args:['--use-fake-device-for-media-stream','--use-fake-ui-for-media-stream','--use-file-for-fake-video-capture='+D+'/cam.y4m']});
const c=await b.newContext({ignoreHTTPSErrors:true,viewport:{width:844,height:390},hasTouch:true,isMobile:true,permissions:['camera']});const p=await c.newPage();
let bytes=0,loads=0;const n=await c.newCDPSession(p);await n.send('Network.enable');n.on('Network.dataReceived',e=>bytes+=e.encodedDataLength);
await n.send('Network.emulateNetworkConditions',{offline:false,latency:20,downloadThroughput:(+process.argv[3]||20)*125000,uploadThroughput:1e6});
p.on('console',m=>{if(/load texture/.test(m.text()))ok(false,m.text())});p.on('pageerror',e=>ok(false,e.message));p.on('framenavigated',()=>loads++);
const broken=new Set();await p.route(/\.(wasm|task|glb|tflite)$/,r=>{const u=r.request().url();if(broken.has(u))return r.fallback();broken.add(u);r.abort('connectionreset')});
const enter=async()=>{const T=Date.now();await p.waitForSelector('#webJoin:not(:disabled)');await p.fill('#name','a');await p.tap('#webJoin');await p.waitForTimeout(1500);await p.screenshot({path:D+'/join.png'});await p.waitForSelector('#lobby',{state:'visible',timeout:50000});return Date.now()-T};
await p.goto(U,{waitUntil:'commit'});await p.waitForSelector('#webJoin');await p.evaluate(()=>{const f=document.querySelector('#who');f.requestSubmit?.()}).catch(()=>{});
console.log('first time ms',await enter(),(bytes/1e6).toFixed(1)+' MB');ok(loads===1,'an early tap does not restart the page');ok(broken.size>=7,'every big file broke once, and still got here');
await p.waitForTimeout(6000);const before=bytes;await p.reload();console.log('second time ms',await enter(),((bytes-before)/1e6).toFixed(1)+' MB');ok(bytes-before<2e6,'nothing big is downloaded twice');
await b.close();j.kill()})().catch(e=>{console.log('CRASH',e.message);process.exit(1)});
