/* ---- feature toggles: permission & setup flow ---- */
const NN=()=>{try{const p=window.Capacitor&&window.Capacitor.Plugins&&window.Capacitor.Plugins.NexaNative;if(p)return p}catch(e){}return window.NexaNative||null};
const isNative=()=>!!NN();
const pstate={acc:false,ovl:false,ntf:false,bat:false,lis:false,accSvc:false,lisSvc:false,wake:false,mic:false,call:false};
const nn=(m,a)=>{const p=NN();if(!p||typeof p[m]!=='function')return null;try{const r=p[m](a||{});return r&&typeof r.then==='function'?r.catch(()=>null):r}catch(e){return null}};
const PM={
  sr:{icon:'M3 6h18M3 12h18M3 18h18',title:'Allow Accessibility',sub:'NEXA reads the screen and taps, types or scrolls only when you ask it to.',
    why:'<b>NEXA will not</b> read passwords or OTPs, and never works inside payment or banking apps. Screen text is processed on your phone and only used for the request you made.',
    rows:[{k:'acc',label:'Accessibility service',desc:'Required to read the screen and act for you',open:'openAccessibilitySettings'},{k:'ovl',label:'Display over other apps',desc:'Shows what NEXA is doing while it helps',open:'openOverlaySettings'}],
    steps:['Tap “Open the setting” and close any “App was denied access” warning.','Tap “Open app info”, then the three dots at the top right, choose “Allow restricted settings” and confirm.','Go back to Accessibility settings and turn NEXA on.'],
    note:'On Realme, Oppo and Xiaomi you must allow restricted settings first. If UPI apps such as Google Pay or PhonePe block payments, switch this off before paying.',
    go:'Open the setting',open:'openAccessibilitySettings',extra:[['Open app info','openAppInfo']]},
  sc:{icon:'M4 4h16v12H4zM8 20h8M12 16v4',title:'Allow Screen control',sub:'NEXA can tap, type and scroll for you, but only while you are watching.',
    why:'<b>NEXA will not</b> read passwords or OTPs, never taps inside payment or banking apps, and stops the moment you say “stop” or close the app.',
    rows:[{k:'acc',label:'Accessibility service',desc:'Required to tap, type and scroll for you',open:'openAccessibilitySettings'},{k:'ovl',label:'Display over other apps',desc:'Lets NEXA show its progress while it works',open:'openOverlaySettings'}],
    steps:['Tap “Open the setting” and close any “App was denied access” warning.','Tap “Open app info”, then the three dots at the top right, choose “Allow restricted settings” and confirm.','Return to Accessibility settings and turn NEXA on.'],
    note:'Screen control uses the same accessibility service as screen reading. Turning one off turns both off.',
    go:'Open the setting',open:'openAccessibilitySettings',extra:[['Open app info','openAppInfo']]},
  hey:{icon:'M12 3a3 3 0 0 1 3 3v6a3 3 0 0 1-6 0V6a3 3 0 0 1 3-3zM5 11a7 7 0 0 0 14 0M12 18v3',title:'Turn on Hey NEXA',sub:'NEXA listens on-device for “Hey NEXA” and answers without you opening the app.',
    why:'Wake-word audio is processed on your phone and never uploaded. The microphone indicator stays visible while NEXA listens, and the listener uses a little battery.',
    rows:[{k:'ntf',label:'Allow notifications',desc:'Keeps the listening service alive (Android 13+)',open:'requestNotifications'},{k:'ovl',label:'Display over other apps',desc:'Shows the wake reply over other apps',open:'openOverlaySettings'},{k:'bat',label:'Battery unrestricted',desc:'Stops Android from killing the listener',open:'openBatterySettings'}],
    steps:['Allow notifications so the background listener stays visible.','Allow display over other apps for the wake reply.','Open battery & auto-start settings and set NEXA to unrestricted.'],
    note:'Realme, Xiaomi and Oppo need auto-start plus “no battery restrictions”, otherwise Android stops the listener after a while.',
    go:'Turn on Hey NEXA',extra:[['Open battery & auto-start settings','openBatterySettings'],['Open app info','openAppInfo']]},
  bub:{icon:'M12 3a9 9 0 1 1 0 18 9 9 0 0 1 0-18zM8 12h.01M12 12h.01M16 12h.01',title:'Bubble on Hey NEXA',sub:'NEXA answers in a small floating bubble instead of taking over the screen.',
    why:'The bubble only appears after you say “Hey NEXA”. It shows the reply and disappears when you close it, and never draws over the keyboard or lock screen.',
    rows:[{k:'ovl',label:'Display over other apps',desc:'Required to show the floating bubble',open:'openOverlaySettings'}],
    steps:['Tap “Allow overlay” to open the overlay permission screen.','Turn NEXA on in the “Display over other apps” list.','Come back to NEXA and say “Hey NEXA” to see the bubble.'],
    note:'Some phones hide this permission under Special app access. If you cannot find it, search “Display over other apps” in Settings.',
    go:'Allow overlay',open:'openOverlaySettings',extra:[['Open app info','openAppInfo']]},
  call:{icon:'M6 3h3l2 5-2.5 1.5a11 11 0 0 0 5 5L15 12l5 2v3a2 2 0 0 1-2 2A16 16 0 0 1 4 5a2 2 0 0 1 2-2z',title:'Call assistant',sub:'NEXA announces who is calling and can answer or end calls by voice.',
    why:'NEXA only sees the caller name and call state while a call is ringing. It does not record calls, read messages, or upload your contacts.',
    rows:[{k:'lis',label:'Call & notification access',desc:'Needed to see incoming calls and reply',open:'openNotificationSettings'},{k:'ovl',label:'Display over other apps',desc:'Shows the caller card on top of the call screen',open:'openOverlaySettings'}],
    steps:['Grant notification access so NEXA can see incoming calls.','Allow display over other apps for the caller card.','Call your phone to test the announcement.'],
    note:'Answering and ending calls by voice depends on the dialer on your phone; some manufacturers block it.',
    go:'Grant permissions',open:'openNotificationSettings',extra:[['Open app info','openAppInfo']]},
  notif:{icon:'M18 8a6 6 0 1 0-12 0c0 7-3 8-3 8h18s-3-1-3-8M13.7 21a2 2 0 0 1-3.4 0',title:'Notification access',sub:'NEXA reads notifications and controls media only when you ask.',
    why:'<b>NEXA will not</b> read one-time passwords or bank alerts, and never replies to messages on its own. Notifications stay on your phone.',
    rows:[{k:'lis',label:'Notification listener access',desc:'Required to read notifications and media controls',open:'openNotificationSettings'}],
    steps:['Tap “Open notification settings”.','Find NEXA in the list and turn it on.','Confirm the “allow access” dialog, then come back.'],
    note:'On Android 13+ you also need to allow notifications for NEXA so the listener keeps running.',
    go:'Open notification settings',open:'openNotificationSettings',extra:[['Open app info','openAppInfo']]}};
let pmKey=null,pending=null;
document.body.insertAdjacentHTML('beforeend','<div class="pm" id="permModal" aria-hidden="true"><div class="pmb" role="dialog" aria-modal="true" aria-labelledby="pmTitle"><div class="pmg"></div><button class="pmx" id="pmClose" aria-label="Close">'+ico(pa('M6 6l12 12M18 6L6 18'))+'</button><div class="pmbody"><div class="pmh"><div class="pmi" id="pmIcon"></div><div><h3 id="pmTitle"></h3><p id="pmSub"></p></div></div><div class="pmw" id="pmWhy"></div><div class="pmr" id="pmRows"></div><div class="pms"><h4>SETUP STEPS</h4><ol id="pmSteps"></ol></div><div class="pmn" id="pmNote"></div><div class="pmsec" id="pmSec"></div></div><div class="pmf"><button id="pmCancel">Cancel</button><button class="prim" id="pmGo"></button></div></div></div>');
function renderPerm(){const m=PM[pmKey];if(!m)return;const nat=isNative();
  $('pmIcon').innerHTML=ico(pa(m.icon));$('pmTitle').textContent=m.title;$('pmSub').textContent=m.sub;$('pmWhy').innerHTML=m.why;
  $('pmRows').innerHTML=m.rows.map(r=>{const ok=!!pstate[r.k];
    return '<div class="pmrow"><div class="txt"><b>'+r.label+'</b><small>'+r.desc+'</small></div>'+(ok?'<span class="pill ok">✓ Allowed</span>':'<button class="pill '+(nat?'go':'wait')+'" data-ask="'+r.k+'">'+(nat?'Allow':'Android only')+'</button>')+'</div>'}).join('');
  $('pmSteps').innerHTML=m.steps.map(s=>'<li>'+s+'</li>').join('');
  const live=[];
  if(pmKey==='sr'||pmKey==='sc')live.push('Screen service '+(pstate.accSvc?'running':'not connected'));
  if(pmKey==='notif'||pmKey==='call')live.push('Notification listener '+(pstate.lisSvc?'running':'not connected'));
  if(pmKey==='hey')live.push('Wake listener '+(pstate.wake?'running':'stopped'),'Microphone '+(pstate.mic?'allowed':'not allowed'));
  if(pmKey==='call')live.push('Call screening role '+(pstate.call?'on':'off'));
  $('pmNote').textContent=(m.note||'')+(live.length?(m.note?'  ·  ':'')+live.join(' · '):'');
  $('pmSec').innerHTML=(m.extra||[]).map(e=>'<button data-nn="'+e[1]+'">'+e[0]+'</button>').join('');
  $('pmGo').textContent=m.go;
  if(!nat)$('pmWhy').innerHTML='<b>Browser preview.</b> '+m.why.replace(/<\/?b>/g,'')+' OS permissions can only be granted in the NEXA Android app.'}
function openPerm(k){pmKey=k;pending=null;renderPerm();refreshPerm();pop.classList.remove('show');$('permModal').classList.add('show');$('permModal').setAttribute('aria-hidden','false')}
function closePerm(){$('permModal').classList.remove('show');$('permModal').setAttribute('aria-hidden','true');pmKey=null}
async function refreshPerm(){
  if(isNative()){const r=await nn('getPermissionStates');
    if(r&&typeof r==='object'){pstate.acc=!!r.accessibility;pstate.ovl=!!r.overlay;pstate.ntf=!!r.notifications;pstate.bat=!!r.battery;pstate.lis=!!r.listener;
      pstate.accSvc=!!r.accessibilityService;pstate.lisSvc=!!r.listenerService;pstate.wake=!!r.wakeService;pstate.mic=!!r.microphone;pstate.call=!!r.callScreening}}
  else if(typeof Notification!=='undefined'){pstate.ntf=Notification.permission==='granted'}
  if(pmKey)renderPerm()}
function setToggle(k,v){prefs[k]=v;sv('nexa-prefs',prefs);syncUI();gest=true;
  if(k==='hey'){if(v){toast('Hey NEXA is on. Say “Hey NEXA”');wakeStart();if(isNative())nn('startWakeService')}else{stopWake();if(isNative())nn('stopWakeService')}}
  else if(v)toast(isNative()?'On':'Saved. This needs the NEXA Android app and has no effect in the browser')}
document.querySelectorAll('.tg').forEach(t=>t.onclick=()=>{const k=t.dataset.k;
  if(prefs[k]){setToggle(k,false);return}
  if(PM[k]){openPerm(k);return}
  setToggle(k,true)});
$('pmClose').onclick=closePerm;$('pmCancel').onclick=closePerm;
$('permModal').onclick=e=>{if(e.target===$('permModal'))closePerm()};
document.addEventListener('keydown',e=>{if(e.key==='Escape'&&pmKey)closePerm()});
$('pmRows').onclick=e=>{const b=e.target.closest('[data-ask]');if(!b)return;const row=PM[pmKey].rows.find(r=>r.k===b.dataset.ask);
  if(!isNative()){toast('Grant this in the NEXA Android app');return}
  if(row&&row.open)nn(row.open);toast('Turn it on in the settings screen, then come back')};
$('pmSec').onclick=e=>{const b=e.target.closest('[data-nn]');if(!b)return;if(!isNative()){toast('Available in the NEXA Android app');return}nn(b.dataset.nn)};
$('pmGo').onclick=()=>{const m=PM[pmKey],k=pmKey;if(!m)return;
  if(isNative()){if(k==='hey')nn('requestMicrophone');if(k==='call')nn('requestCallScreeningRole');if(m.open)nn(m.open);pending=k;setToggle(k,true);closePerm();toast('Finish the steps, then come back to NEXA')}
  else{setToggle(k,true);closePerm()}};
document.addEventListener('visibilitychange',()=>{if(document.visibilityState!=='visible')return;
  refreshPerm().then(()=>{if(!pending)return;const m=PM[pending],k=pending;pending=null;
    if(isNative()&&m.rows.some(r=>!pstate[r.k])){setToggle(k,false);toast('Permission still off — the switch stays off')}})});
