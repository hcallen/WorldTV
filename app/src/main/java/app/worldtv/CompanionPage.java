package app.worldtv;

/**
 * The companion website: settings, your own channels, backup, restore and diagnostics, for a phone or computer on
 * the home network. The settings are drawn from SettingsModel, so they are always laid out like the app's.
 */
final class CompanionPage {
    private CompanionPage() {}

    /** The logo as the TV app shows it: its bare lines, with no dark tile lost on the dark page (owner, 2026-12-29). */
    private static final String LOGO = "<svg class='logo' viewBox='28 28 136 136' aria-hidden='true'><path d='" + LogoDrawable.GLOBE
            + "'/><path d='" + LogoDrawable.SIGNAL + "'/></svg>";
    /** The browser tab's icon: bolder, in white on the app's blue, to be seen on a dark tab and a light one. */
    private static final String FAVICON = ("data:image/svg+xml,<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 192 192\">"
            + "<rect width=\"192\" height=\"192\" rx=\"42\" fill=\"" + String.format("#%06X", Palette.PILL_ON & 0xFFFFFF) + "\"/>"
            + "<path d=\"" + LogoDrawable.GLOBE + LogoDrawable.SIGNAL + "\" fill=\"none\" stroke=\"#fff\" stroke-width=\"13\" stroke-linecap=\"round\"/></svg>")
            .replace("#", "%23").replace("<", "%3C").replace(">", "%3E").replace("\"", "%22").replace(" ", "%20");

    /** The page, its texts in English, each in double curly brackets ({@link #TEXT}). */
    static final String TEMPLATE = colours("""
<!doctype html><html lang='PAGE_LANG'><head><meta charset='utf-8'>
<meta name='viewport' content='width=device-width,initial-scale=1'>
<meta name='theme-color' content='BG_COLOR'><title>WorldTV</title>
<link rel='icon' type='image/svg+xml' href='FAVICON'><link rel='apple-touch-icon' href='/worldtv/icon.png'>
<style>
:root{color-scheme:dark;--arrow:url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 12 8'%3E%3Cpath d='M1 1.5l5 5 5-5' fill='none' stroke='ARROW_COLOR' stroke-width='1.8'/%3E%3C/svg%3E");--bg:BG_COLOR;--panel:MENU_COLOR;--field:#0F1318;--ink:#0C0F13;--card:CARD_COLOR;--card2:OPEN_COLOR;--edge:#1F262F;--line:LINE_COLOR;--text:TEXT_COLOR;--muted:MUTED_COLOR;--acc:ACCENT_COLOR;--ice:VALUE_COLOR;--btn:BUTTON_COLOR;--bad:#FF6B6B;--inset:#11161B;--soft:#CDD5DE;--bar:#3D4858}
html{overflow-y:scroll;scrollbar-color:var(--bar) var(--bg)}
*{box-sizing:border-box}[hidden]{display:none!important}
body{margin:0;font:16px/1.45 Roboto,system-ui,-apple-system,'Segoe UI',sans-serif;color:var(--text);background:var(--bg);background:linear-gradient(90deg,var(--panel) max(290px,calc(50% - 300px)),var(--bg) 0)}
.app{display:grid;grid-template-columns:290px minmax(0,1fr);max-width:1180px;margin:0 auto;min-height:100vh}
aside{position:sticky;top:0;align-self:start;height:100vh;overflow:hidden auto;scrollbar-width:thin;padding:26px 18px 20px 26px;box-shadow:1px 0 var(--line)}
.brand{display:flex;align-items:center;gap:7px;padding-left:11px}.brand b{font-size:24px}
.logo{width:52px;height:52px;flex:none;display:block;fill:none;stroke:var(--text);stroke-width:9;stroke-linecap:round}.logo path+path{stroke:var(--acc)}.brand .logo{width:34px;height:34px;stroke-width:11}.offc .logo{width:80px;height:80px;margin:0 auto 18px}
.tv{margin:18px 0 14px;padding:10px 14px;border:2px solid var(--line);border-radius:12px;font-size:13px;color:var(--muted);line-height:1.4;overflow-wrap:anywhere}
.tv b{display:block;font-size:16px;color:var(--text)}.dot{display:inline-block;width:8px;height:8px;margin-right:6px;border-radius:50%;background:var(--acc)}
svg{width:1.25em;height:1.25em;fill:none;stroke:currentColor;stroke-width:2;stroke-linecap:round;stroke-linejoin:round;vertical-align:-.27em}svg path+path{stroke:var(--acc)}
nav{display:flex;flex-direction:column;gap:4px}
nav a{display:flex;align-items:center;gap:12px;padding:9px 14px;border-radius:12px;border:2px solid transparent;color:var(--text);text-decoration:none;font-weight:700;font-size:17px}
nav a i{font-style:normal;width:24px;height:24px;flex:none}nav a i svg{width:100%;height:100%;display:block}
nav a:hover{background:var(--card)}nav a.on{background:linear-gradient(var(--acc) 0 0) no-repeat 0/3px calc(100% - 14px) border-box var(--card2)}nav a:focus-visible{background-color:var(--btn);outline:none}nav a:focus-visible svg path+path{stroke:currentColor}
nav span{font-size:12px;font-weight:700;letter-spacing:.12em;text-transform:uppercase;color:var(--muted);padding:14px 14px 2px}
main{padding:26px 30px 80px;min-width:0;max-width:820px}
h1{display:flex;align-items:center;gap:12px;font-size:30px;margin:4px 0 6px}h1 i{flex:none;width:1em;height:1em}h1 i svg{display:block;width:100%;height:100%}h2{margin:0 0 2px;font-size:18px}h3{margin:20px 0 6px;font-size:16px}
p{color:var(--muted);margin:0 0 10px;font-size:14px}.desc{margin:0 0 6px}
.grp{color:var(--muted);font-weight:700;font-size:13px;letter-spacing:1.4px;text-transform:uppercase;margin:24px 4px 8px}
.card{background:var(--card);border:2px solid transparent;border-radius:14px;padding:16px 20px 18px;margin-top:10px;box-shadow:0 0 0 1px var(--edge)}.card:focus-within{border-color:var(--acc)}.card>:last-child{margin-bottom:0}.card .card{padding:0;margin-top:16px;box-shadow:none}
.hrow{display:flex;align-items:center;justify-content:space-between;gap:12px;padding:10px 0;border-top:1px solid var(--line);overflow-wrap:anywhere}.hrow:first-child,h2+.hrow{border-top:0}.hrow:first-child{padding-top:0}.hrow:last-child{padding-bottom:0}.hrow>div{min-width:0;flex:1}.hrow p{margin:2px 0 0;font-size:14px}.hrow button{margin:0;flex:none}.hrow>b{flex:none;font-variant-numeric:tabular-nums}
.link{color:var(--ice);font-weight:700;overflow-wrap:anywhere}.item{margin-top:16px}.item:first-child{margin-top:4px}.item p{margin:0 0 2px;font-size:14px}
.set{display:flex;align-items:center;justify-content:space-between;gap:28px;padding:14px 0;border-top:1px solid var(--line);font-size:16px;line-height:24px}.set:first-child{border-top:0;padding-top:2px}.set:last-child{padding-bottom:0}label.set{cursor:pointer}
.set>div{flex:1;min-width:0;font-weight:700}.set p{margin:2px 0 0;font-size:14px;font-weight:400;line-height:1.45}.set button.plain{flex:none;max-width:50%;margin:0;background:none;border-color:var(--line)}.set button.plain:hover{border-color:var(--acc)}.set .link{flex:none;max-width:50%}
.set select{flex:none;width:250px;max-width:50%;font-size:16px;text-overflow:ellipsis;padding-right:40px;cursor:pointer;-webkit-appearance:none;appearance:none;background:var(--field) var(--arrow) no-repeat right 14px center/12px 8px}
input[type=checkbox].sw{-webkit-appearance:none;appearance:none;position:relative;width:44px;height:26px;margin:0;border-radius:8px;background:var(--bar);transition:background .15s}.sw::after{content:'';position:absolute;left:3px;top:3px;width:20px;height:20px;border-radius:6px;background:var(--text);transition:transform .15s}input[type=checkbox].sw:checked{background:var(--btn)}.sw:checked::after{transform:translateX(18px)}
.set>.opts{flex:none;max-width:100%}.set.wide{flex-wrap:wrap}.set.wide>div:first-child{flex:1 1 220px}
.set.many{display:block;margin:0;background:none;border-radius:0}.many summary{display:flex;align-items:center;gap:14px;cursor:pointer;color:var(--text)}.many summary:after{content:'';flex:none;width:12px;height:8px;background:var(--arrow) center/contain no-repeat}.many[open]>summary:after{transform:rotate(180deg)}.many summary>div{flex:1;min-width:0;font-weight:700}.many .count{color:var(--muted)}
.ticks{display:grid;grid-template-columns:repeat(auto-fill,minmax(180px,1fr));gap:8px 16px;margin-top:12px}.ticks label{display:flex;align-items:center;gap:8px;font-weight:400;cursor:pointer}.ticks.ordered{display:block;max-width:420px}.ordered>div{display:flex;align-items:center;gap:8px;padding:4px 0}.ordered label{flex:1;min-width:0}.set .ordered button.plain{padding:6px 12px;font-size:12px;line-height:20px}.ordered button:disabled{opacity:.35;cursor:default}
.opts{display:flex;padding:3px;border:1px solid var(--line);border-radius:11px;background:var(--field)}.opts label{position:relative;cursor:pointer}.opts input[type=radio]{position:absolute;inset:0;width:100%;height:100%;margin:0;opacity:0}.opts label{flex:1 0 auto}.opts span{display:block;text-align:center;white-space:nowrap;padding:8px 14px;border-radius:8px;color:var(--muted);font-size:14px;font-weight:700}.opts :checked+span{background:var(--btn);color:var(--text)}.opts :focus-visible+span{box-shadow:0 0 0 2px var(--acc)}
@media(max-width:560px){.set{gap:16px}.set.one{display:block}.set.one select{width:100%;max-width:100%;margin-top:8px}.opts{margin-top:8px}.opts label{flex:1 1 auto;min-width:0}.opts span{white-space:normal;overflow-wrap:anywhere;padding:8px 6px}}
input[type=checkbox],input[type=radio]{flex:none;width:22px;height:22px;margin:1px 0 0;accent-color:var(--btn);cursor:pointer}
.lbl{display:block;margin:14px 0 6px;color:var(--muted);font-size:14px;font-weight:700}.set .lbl{margin:0;color:var(--text);font-size:16px;line-height:24px;font-weight:700}
input[type=text],input[type=url],select{width:100%;font:inherit;font-size:17px;padding:12px 14px;border-radius:10px;border:1px solid var(--line);background:var(--field);color:var(--text);outline:none}
input[type=text]:focus,input[type=url]:focus,select:focus{border-color:var(--acc)}
.pick{display:flex;align-items:center;gap:6px;flex-wrap:wrap;overflow-wrap:anywhere}.pick span{margin-top:12px;min-width:0}
button{display:inline-flex;align-items:center;justify-content:center;gap:6px;font:inherit;font-weight:700;padding:11px 16px;border-radius:10px;border:2px solid transparent;margin:12px 8px 0 0;background:var(--btn);color:var(--text);cursor:pointer}
button.plain{background:var(--card2);color:var(--text)}button:hover{border-color:var(--acc)}button:disabled{opacity:.4;cursor:default;border-color:transparent}
:focus-visible{outline:2px solid var(--acc);outline-offset:2px}
.kind{width:fit-content;max-width:100%;margin:0 0 4px}
pre{background:var(--ink);padding:10px;margin:0;border-radius:8px;font-size:12px;white-space:pre-wrap;overflow-wrap:anywhere;max-height:420px;overflow:auto}
details{margin-top:10px;background:var(--inset);border-radius:10px;padding:12px 14px}summary{cursor:pointer;font-weight:700;color:var(--ice);overflow-wrap:anywhere}details pre{margin-top:8px}
details>b{display:block;margin-top:8px}.bad{color:var(--bad)}.dim{color:var(--muted)}#sessions pre,#crashes pre{margin:8px 0 0}
[role=status]{font-size:14px;color:var(--ice);min-height:21px;margin-top:8px}[role=status]:empty{min-height:0;margin:0}
#off,#lock{position:fixed;inset:0;z-index:30;background:var(--bg);display:none;padding:24px;overflow:auto}body.off,body.locked{overflow:hidden}body.locked #lock{display:flex}body.locked .app{visibility:hidden}#lock{z-index:29}#lock input{text-align:center;font-size:26px;letter-spacing:.2em}body.off #off{display:flex}body.off .dot{background:var(--bad)}
.offc{max-width:440px;margin:auto;text-align:center}#lock button{margin:0}.offc h2{font-size:22px;margin:18px 0 6px}.offc ol{text-align:left;color:var(--soft);padding-left:22px;margin:18px 0}.offc li{margin:8px 0}.offc b{color:var(--text)}
.spin{width:44px;height:44px;margin:0 auto;border-radius:50%;border:4px solid var(--card2);border-top-color:var(--acc);animation:sp 1s linear infinite}@keyframes sp{to{transform:rotate(360deg)}}@media(prefers-reduced-motion:reduce){.spin{animation-duration:4s}}
.pair{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(275px,100%),1fr));gap:0 12px}
.plot{display:flex;gap:8px;margin:14px 0 4px}
.scale{display:flex;flex-direction:column;justify-content:space-between;height:144px;margin:-7px 0;font-size:12px;line-height:14px;color:var(--muted);text-align:right;font-variant-numeric:tabular-nums;white-space:nowrap}
.chart{flex:1;min-width:0;display:flex;height:130px;border-bottom:1px solid var(--line);background:linear-gradient(var(--line) 1px,transparent 1px) 0 0/100% 25%}
.chart>div{flex:1;min-width:0;display:flex;justify-content:center;align-items:end;padding:0 2px}
.chart span{width:100%;max-width:22px;min-height:2px;background:var(--card2);border-radius:3px}
.reading{display:flex;gap:4px 12px;flex-wrap:wrap;font-size:14px;font-variant-numeric:tabular-nums}
.reading span:first-of-type{color:TV_COLOR}.reading span:last-of-type{color:RADIO_COLOR}
#peers .hrow{flex-wrap:wrap;gap:8px}#peers .hrow>div{flex-basis:180px}
@media(max-width:820px){body{background:var(--bg)}.app{display:block}aside{height:auto;z-index:5;box-shadow:none;background:var(--bg);background:color-mix(in srgb,var(--bg) 94%,transparent);backdrop-filter:blur(10px);-webkit-backdrop-filter:blur(10px);padding:14px 16px 10px;border-bottom:1px solid var(--line)}
.brand b{font-size:20px}.brand{padding-left:0}.tv{margin:10px 0 8px;padding:6px 12px}nav{flex-direction:row;align-items:center;overflow-x:auto;scrollbar-width:none}nav::-webkit-scrollbar{display:none}nav span{padding:0 8px}
nav a{flex:none;padding:8px 12px;font-size:15px;gap:6px}nav a i{width:20px;height:20px}main{padding:12px 16px 70px}h1{font-size:26px}}
</style></head><body>
<div class='app'><aside><div class='brand'>LOGO_SVG<b translate='no'>WorldTV</b></div>
<div class='tv'><b id='tvName' translate='no'></b><span id='tvModel' translate='no'></span><div><i class='dot'></i>{{Connected}}</div></div>
<nav id='nav'><a href='#channels'><i>➕</i>{{Add channels}}</a><a href='#diagnostics'><i>🩺</i>{{Diagnostics}}</a><a href='#stats'><i>📊</i>{{Stats}}</a><span>{{Settings}}</span></nav></aside><main>

<section id='t_channels' hidden><h1><i>➕</i>{{Add channels}}</h1><p class='desc'>{{Add your own TV channels and radio stations. They appear in My channels and My stations on the TV.}}</p>
<div class='card'><div class='opts kind' role='radiogroup' aria-label='{{What to add}}'><label><input type='radio' name='kind' value='tv' checked><span>{{TV channel}}</span></label><label><input type='radio' name='kind' value='radio'><span>{{Radio station}}</span></label></div>
<label class='lbl' for='link'>{{Link}}</label><input id='link' type='url' placeholder='https://…' autocomplete='off' autocapitalize='none' spellcheck='false'>
<p style='margin-top:6px'>{{A stream link or an .m3u playlist to add many at once}}</p>
<label class='lbl' for='name'>{{Name (optional)}}</label><input id='name' type='text' maxlength='120' autocomplete='off'>
<button id='add'>{{Add}}</button>
<h3>{{Or from a playlist file}}</h3>
<div class='pick'><button id='list-pick' aria-describedby='list-name'>{{Choose file}}</button><span id='list-name'>{{No file chosen}}</span></div>
<input id='list' type='file' hidden autocomplete='off' accept='.m3u,.pls,.txt,audio/x-mpegurl,audio/x-scpls' aria-label='{{Playlist file}}'>
<button id='addFile' class='plain'>{{Add everything in the file}}</button>
<div id='addMsg' role='status'></div></div>
<div id='mine'></div></section>

<section id='t_stats' hidden><button class='plain' style='float:right;margin:4px 0 0' id='refreshStats'>{{Refresh}}</button>
<h1><i>📊</i>{{Stats}}</h1><p>{{Time spent watching and listening on this TV}}</p><div id='statsMsg' role='status'></div><div id='statsRows'></div></section>
<section id='t_settings' hidden><h1><i id='setIcon'></i><span id='setTitle'></span></h1>
<div id='setup' hidden>
<div class='grp'>{{Sync with another TV}}</div>
<div class='card' id='syncBox'><h2>{{Other TVs on your home network}}</h2>
<p>{{Open WorldTV on the other TV on your home network.}} {{Choose which setup to keep and select Allow on the other TV.}}</p>
<button id='findTvs'>{{Find TVs}}</button><button class='plain' id='cancelSync' hidden>{{Cancel}}</button>
<div id='syncMsg' role='status'></div><div id='peers'></div></div>
<div class='grp'>{{Save}}</div>
<div class='card'><h2>{{Download a backup}}</h2><p>{{Saves your settings and groups and your own channels and stations. Recent and stats are saved too. Keep the file somewhere safe. It includes your own channels' links and what was watched. Links from paid services can contain your password.}}</p>
<button id='save'>{{Download a backup}}</button></div>
<div class='grp'>{{Restore from a file}}</div>
<div class='card'><h2>{{Restore a backup}}</h2><p>{{Replaces what's on this TV with a backup from this TV or another one}}</p>
<div class='pick'><button id='file-pick' aria-describedby='file-name'>{{Choose file}}</button><span id='file-name'>{{No file chosen}}</span></div>
<input id='file' type='file' hidden autocomplete='off' accept='.json,application/json' aria-label='{{Backup file}}'>
<button id='restore' class='plain'>{{Upload and restore}}</button></div>
<div id='backupMsg' role='status'></div></div>
<div id='setRows'></div><div id='setMsg' role='status'></div></section>

<section id='t_diagnostics' hidden><h1><i>🩺</i>{{Diagnostics}}</h1>
<p class='desc'>{{See and download the session logs and crash reports. They stay on the TV until you download them.}}</p>
<div class='card'><h2>{{Download diagnostics}}</h2><p>{{Includes details about the TV and the channels played with their stream ids and addresses. The names and addresses of your own channels and stations are hidden.}}</p>
<button id='export'>{{Download}}</button>
<div id='diagMsg' role='status'></div>
</div>
<div id='diag' hidden>
<div class='grp'>{{Session logs}}</div><div class='card'><div id='sessions'></div><div id='sessionsMsg' role='status'></div><button id='refreshSessions' class='plain'>{{Refresh}}</button><button id='clearSessions' class='plain' hidden>{{Delete session logs}}</button></div>
<div class='grp'>{{Crash reports}}</div><div class='card'><div id='crashes'></div><div id='crashesMsg' role='status'></div><button id='refreshCrashes' class='plain'>{{Refresh}}</button><button id='clearCrashes' class='plain' hidden>{{Delete crash reports}}</button></div>
<div id='tv' hidden><div class='grp'>{{This TV}}</div><div class='card'><pre id='system' tabindex='0' translate='no'></pre></div></div>
</div></section>
</main></div>

<div id='off'><div class='offc'>LOGO_SVG<div class='spin'></div><h2>{{Reconnecting to the TV…}}</h2><p role='status'>{{The TV isn't answering. This page reconnects by itself.}}</p>
<ol><li>{{Turn on the TV and open WorldTV.}}</li><li>{{This page only works when WorldTV is open on the TV.}}</li><li>{{Make sure the companion website is enabled in the TV's settings.}}</li><li>{{Make sure this phone or computer is on the same home network as the TV.}}</li><li>{{The TV's address may have changed if it still doesn't connect. See %s on the TV}}</li></ol>
<p id='offt' translate='no'></p><button id='now'>{{Try now}}</button></div></div>
<div id='lock'><div class='offc'>LOGO_SVG<h2>{{Enter the code from the TV}}</h2>
<ol><li>{{Open WorldTV on the TV}}</li><li>{{Open %s in the side menu}}</li><li>{{Choose %s}}</li><li>{{Enter the code you see there}}</li></ol>
<p><input id='code' type='text' inputmode='numeric' autocomplete='off' autocorrect='off' spellcheck='false' data-1p-ignore data-lpignore='true' data-bwignore data-form-type='other' aria-label='{{Code}}'></p><button id='unlock'>{{Continue}}</button><div id='lockMsg' role='status'></div></div></div>
<script>
const $=id=>document.getElementById(id);
// The TV writes its icons as emojis: each is drawn as the TV's own picture for it, in the text's colour.
const ICONS=ICON_TABLE,EMOJI=new RegExp('('+Object.keys(ICONS).join('|')+')\\uFE0F?');
const svg=(tag,set)=>{const e=document.createElementNS('http://www.w3.org/2000/svg',tag);for(const k in set)e.setAttribute(k,set[k]);return e};
const icon=emoji=>{const e=svg('svg',{viewBox:'0 0 24 24','aria-hidden':'true'});for(const d of ICONS[emoji])if(d)e.append(svg('path',{d}));return e};
const put=(e,text)=>e.replaceChildren(...String(text??'').split(EMOJI).map((part,i)=>i%2?icon(part):part));
const el=(tag,text,cls)=>{const e=document.createElement(tag);if(text!==undefined)put(e,text);if(cls)e.className=cls;return e};
for(const i of document.querySelectorAll('nav i,.tv>i,h1 i'))put(i,i.textContent);
const REFUSED='{{The TV refused. Reload this page and try again.}}',LOST='{{No answer from the TV.}}',FAILED="{{That didn't work.}}";
// The TV wrote this page's texts in its menu language, LANG. f fills in what a text leaves open (%s, %d; %2$s for the second).
const LANG='PAGE_LANG';
function f(text,...values){let i=0;return text.replace(/%(?:(\\d)\\$)?[sd]/g,(all,n)=>values[n?n-1:i++])}
// A phone's browser may translate the page: it rewrites the texts where they stand. So what is shown is never read back
// to decide anything (what was last said is kept here), and names, addresses and logs are marked to be left as they are.
const own=e=>{e.translate=false;return e},trouble={};
let sending=0; // what is under way with the TV just now: a file sent (read, too) or downloaded, a change, a sync
// The page is loaded again for another menu language, or once the TV is back: not under something being sent, a link
// or name typed or a file chosen. It waits then, and every poll asks again.
let stale=false;
const draft=()=>['link','name'].some(id=>$(id).value)||['list','file'].some(id=>$(id).files&&$(id).files.length);
function reload(){stale=true;if(sending||draft())return false;location.reload();return true}
async function whileSending(work){sending++;try{return await work()}finally{sending--}}
// How often the page was locked: what was asked for before that isn't shown any more, whenever its answer comes.
let locks=0;
async function get(path,msg,options){
 const before=locks,sends=options&&options.method==='POST';if(sends)sending++;if(!options||!options.signal)delete trouble[msg];
 try{const r=await fetch('/worldtv'+path,Object.assign({cache:'no-store'},options,{headers:Object.assign({'X-WorldTV-Page':'1'},options&&options.headers)}));
 if(before!==locks)return null;
 if(r.status===403){$(msg).textContent=REFUSED;trouble[msg]=1}if(r.status===401){$(msg).textContent='';lock(true);return null}return r}catch(e){if(before===locks){$(msg).textContent=LOST;trouble[msg]=1;poll()}return null}finally{if(sends)sending--}}
// Until its answer is read, not only until it begins: the page isn't loaded again in between.
const ask=(path,msg,body,signal)=>body?whileSending(()=>answer(path,msg,body)):answer(path,msg,body,signal);
async function answer(path,msg,body,signal){
 const before=locks,r=await get(path,msg,body?{method:'POST',headers:{'Content-Type':'application/json'},body:typeof body==='string'?body:JSON.stringify(body)}:{signal});
 if(!r||r.status===403)return null;
 if(!r.ok){$(msg).textContent=FAILED;trouble[msg]=1;return null}
 try{const data=await r.json();if(before!==locks)return null;
  if(signal&&trouble[msg]){$(msg).textContent='';delete trouble[msg]}
  return data}catch(e){if(before===locks){$(msg).textContent=LOST;trouble[msg]=1}return null}}

// Sections: this page's own, then the app's Settings in the app's order.
let settings=[],tab='';
// Each part's revision on the TV, as last fetched, and what is drawn of it: a part is fetched only when its
// revision moves, and drawn again only when it differs.
const revision={settings:'',channels:''},drawn={};
function differs(part,data){const j=JSON.stringify(data);if(drawn[part]===j)return false;drawn[part]=j;return true}
function show(){
 // #backup was a page of its own until 2026-12-28: the settings with the TV's setup.
 const h=decodeURIComponent(location.hash.slice(1)),setup=h==='backup';const n=setup?settings.findIndex(s=>s.setup):h.startsWith('settings-')?+h.slice(9):-1;
 const t=n>=0||setup?'settings':['diagnostics','stats'].includes(h)?h:'channels';
 for(const x of ['channels','settings','diagnostics','stats'])$('t_'+x).hidden=x!==t;
 for(const a of $('nav').querySelectorAll('a')){const on=a.hash==='#'+(n>=0?'settings-'+n:t),was=a.classList.contains('on');a.classList.toggle('on',on);if(on){a.setAttribute('aria-current','page');if(!was)a.scrollIntoView({block:'nearest',inline:'center'})}else a.removeAttribute('aria-current')}
 if(h!==tab){window.scrollTo(0,0);$('setMsg').textContent='';if(t==='diagnostics')load();if(t==='stats')stats()}
 tab=h;if(n>=0)drawSettings(n)}
window.addEventListener('hashchange',show);

function duration(ms){
 const m=Math.floor(ms/60000);
 return m>=60?f('{{%d h %d min}}',Math.floor(m/60),m%60):m||!ms?f('{{%d min}}',m):'{{under a minute}}'}
function days(n){return n===1?'{{1 day}}':f('{{%d days}}',n)} // as the app says it: "1 day"
function card(title,rows,names){ // names: the rows are channels, stations: not words to translate
 const box=el('div',undefined,'card');box.append(el('h2',title));
 for(const [label,value] of rows){
  const row=el('div',undefined,'hrow');row.append(names?own(el('span',label)):el('span',label),el('b',value));box.append(row)}
 return box}
function chart(title,{bars:series,step},monthly){
 // Only to read, as in the app (owner, 2026-12-17): the bars can't be chosen; under them, today's (or this month's) time.
 // Beside them, a time scale in the app's steps (owner, 2026-12-17: without one, a bar's height said nothing).
 const box=card(title,[]),plot=el('div',undefined,'plot'),scale=el('div',undefined,'scale'),bars=el('div',undefined,'chart'),reading=el('div',undefined,'reading');
 bars.setAttribute('role','group');bars.setAttribute('aria-label',title);scale.setAttribute('aria-hidden','true');
 const marks=Math.max(1,Math.ceil(Math.max(...series.map(([a,b])=>a+b))/step)),peak=marks*step;
 for(let i=marks;i>=0;i--){const m=i*step/60000;scale.append(el('span',!m?'0':m%60?duration(i*step):f('{{%d h}}',m/60)))}
 bars.style.backgroundSize='100% '+100/marks+'%';
 const now=monthly?new Date().getMonth():series.length-1;
 series.forEach(([a,b],i)=>{
  const day=monthly?new Date(2026,i,1).toLocaleDateString(LANG,{month:'short'}):i===13?'{{Today}}':i===12?'{{Yesterday}}':f('{{%d days ago}}',13-i);
  const col=el('div'),bar=el('span'),tv='{{TV}} '+duration(a),radio='{{Radio}} '+duration(b);
  col.setAttribute('role','img');col.setAttribute('aria-label',day+' · '+tv+' · '+radio);
  bar.style.height=100*(a+b)/peak+'%';
  if(a+b)bar.style.background='linear-gradient(to top,TV_COLOR '+100*a/(a+b)+'%,RADIO_COLOR 0)';
  col.append(bar);bars.append(col);
  if(i===now)reading.append(el('b',day),el('span',tv),el('span',radio))});
 plot.append(scale,bars);box.append(plot,reading);return box}
function renderStats(box,d){
 const times=rows=>rows.map(([name,ms])=>[name,duration(ms)]);
 const pair=(a,b)=>{const row=el('div',undefined,'pair');row.append(a,b);box.append(row)};
 function mode(m,year){
  const tv=m===d.tv,rows=year?[['{{Total}}',duration(m.year)]]:[['{{Total}}',duration(m.total)],['{{Last 7 days}}',duration(m.week)],[tv?'{{Channels}}':'{{Stations}}',m.count]];
  const panel=card(tv?'{{TV}}':'{{Radio}}',rows),top=year?m.yearTop:m.top;
  if(top.length)panel.append(card(tv?'{{Most watched channels}}':'{{Most played stations}}',times(top),true));
  return panel}
 pair(mode(d.tv),mode(d.radio));
 box.append(chart('{{Last 14 days}}',d.days,false));
 const u=[['{{Today}}',d.data.today],['{{Last 7 days}}',d.data.week],['{{This month}}',d.data.month],['{{Total}}',d.data.total]];
 if(d.data.split)u.push(['{{TV}} / {{Radio}}',d.data.split]);
 pair(card('{{Habits}}',[['{{Current streak}}',days(d.streak)],['{{Longest streak}}',days(d.best)],['{{Daily average}} · {{on days you tune in}}',duration(d.average)]]),card('{{Data used}}',u));
 if(d.countries.length){
  // The app's own Top countries (owner, 2026-12-26): each as the app wrote it, its flag before its name.
  box.append(card('{{Top countries}}',times(d.countries.map(([,ms,place])=>[place,ms]))))}
 box.append(el('h2',f('{{Your %d in WorldTV}}',d.year),'grp'),chart('{{Month by month}}',d.months,true));
 const recap=[['{{Data used}}',d.data.year],['{{Active days}}',d.active],['{{Longest streak}}',days(d.yearBest)]]; // as in the app's recap
 if(d.busiest)recap.push(['{{Busiest day}} · '+new Date(d.busiest+'T00:00').toLocaleDateString(LANG,{dateStyle:'long'}),duration(d.peak)]);
 box.append(card('{{Year highlights}}',recap));pair(mode(d.tv,true),mode(d.radio,true))}
async function stats(){
 const button=$('refreshStats'),box=$('statsRows');
 if(button.disabled)return;
 button.disabled=true;$('statsMsg').textContent='{{Loading…}}';box.replaceChildren();
 try{const data=await ask('/stats.json','statsMsg');if(!data)return;
  renderStats(box,data);$('statsMsg').textContent=''}
 catch(e){$('statsMsg').textContent=FAILED}finally{button.disabled=false}}
$('refreshStats').onclick=stats;

async function loadSettings(signal){
 const d=await ask('/settings.json','setMsg',null,signal);if(!d)return;
 if(d.lang!==LANG&&reload())return; // another menu language on the TV: the page is written in it
 revision.settings=String(d.rev);showTv(d.tv);
 if(!differs('settings',d.sections))return;settings=d.sections;
 // The menu's entries are made again only when the sections themselves are other ones (this TV has others),
 // not for every setting that changes.
 if(differs('sections',settings.map(s=>[s.icon,s.title]))){
  const nav=$('nav'),from=document.activeElement,at=from&&from.classList.contains('s')&&nav.contains(from)&&from.hash;
  nav.querySelectorAll('.s').forEach(a=>a.remove());
  settings.forEach((s,i)=>{const a=el('a',undefined,'s');a.href='#settings-'+i;a.append(el('i',s.icon),s.title);nav.appendChild(a);if(a.hash===at)a.focus({preventScroll:true})})}
 show()}
// The TV this page belongs to, beside the name, as on Rewind's website.
function showTv(tv){
 if(!tv||!differs('tv',tv))return;
 put($('tvName'),tv.name);
 $('tvModel').textContent=tv.model+(tv.ip?' · '+tv.ip:'');
 document.title='WorldTV · '+tv.name}
// The list of choices that is being picked from, or null. One that only has the focus, as after a choice, isn't.
let picking=null;
// A setting is one row: what it is on the left, its switch, choices or button at the right edge, a line between two,
// as on Sidestream's website (owner, 2026-12-29).
// One row of a section: a heading, notes, or a setting with its control. sync puts the control back to what the TV says.
function rowNode(r,i){
 if(r.type==='heading')return {node:el('div',r.title,'grp')};
 if(r.type==='notes'){const c=el('div',undefined,'card');for(const n of r.notes){const d=el('div',undefined,'item');d.append(el('h2',n[0]),el('p',n[1]));c.append(d)}return {node:c}}
 const about=el('p',r.desc),id='r'+i;let row,c=null,sync;
 // Many switches in one setting, folded away until they are asked for: a box to tick for each.
 if(r.type==='switches'){
  row=el('details',undefined,'set many');const top=el('summary'),text=el('div',r.title),box=el('div',undefined,'ticks'),n=r.options.filter(o=>o[2]).length;
  text.append(about);top.dataset.id=r.id;top.append(text,el('span',n+' / '+r.options.length,'count'));row.append(top,box);
  // Where their order can be changed they stand under each other, each with a button up and one down.
  if(r.ordered)box.classList.add('ordered');
  const moves=[],all=r.options.map((o,k)=>{const l=el('label'),b=el('input');b.type='checkbox';b.dataset.id=o[0];b.checked=o[2];b.onchange=()=>change('/settings/set',{id:o[0],value:b.checked?'on':'off'});l.append(b,el('span',o[1]));
   if(!r.ordered){box.append(l);return b}
   const line=el('div');line.append(l);box.append(line);
   for(const [to,sign,says,end] of [['up','▲','{{Move up}}',0],['down','▼','{{Move down}}',r.options.length-1]]){
    const m=el('button',sign,'plain');m.dataset.id=o[0]+'.'+to;m.disabled=k===end;m.title=says;m.setAttribute('aria-label',says+': '+o[1]);m.onclick=()=>change('/settings/set',{id:o[0],value:to});line.append(m);moves.push(m)}
   return b});
  // The button that was pressed keeps the focus; at the end of the list, where it can't be, the one beside it.
  return {node:row,sync:()=>r.options.forEach((o,k)=>{if(all[k].checked!==o[2])all[k].checked=o[2]}),at:id=>{if(id===r.id)return top;const k=moves.findIndex(m=>m.dataset.id===id);return k<0?all.find(b=>b.dataset.id===id):moves[k].disabled?moves[k^1]:moves[k]}}}
 if(r.type==='choice'){
  const set=value=>change('/settings/set',{id:r.id,value});
  if(r.options.length===2&&r.options.every(o=>o[0]==='on'||o[0]==='off')){
   row=el('label',undefined,'set');c=el('input',undefined,'sw');c.type='checkbox';c.onchange=()=>set(c.checked?'on':'off');
   sync=()=>{const on=r.now==='on';if(c.checked!==on)c.checked=on};sync();
   const text=el('div',r.title);text.append(about);row.append(text,c)
  }else if(r.beside){
   // The TV shows these beside each other too: the one in use on a blue tile (owner, 2026-12-29).
   row=el('div',undefined,'set one wide');const name=el('b',r.title),text=el('div'),box=el('div',undefined,'opts');name.id=id;text.append(name,about);
   box.setAttribute('role','radiogroup');box.setAttribute('aria-labelledby',id);
   const all=r.options.map(o=>{const l=el('label'),b=el('input');b.type='radio';b.name=id;b.value=o[0];b.dataset.id=r.id;b.onchange=()=>set(b.value);l.append(b,el('span',o[1]));box.append(l);return b});
   sync=()=>{for(const b of all)if(b.checked!==(b.value===r.now))b.checked=b.value===r.now};sync();
   row.append(text,box);return {node:row,sync,at:()=>all.find(b=>b.checked)||all[0]}
  }else{
   row=el('div',undefined,'set one');c=el('select');c.id=id;for(const o of r.options){const e=el('option',o[1]);e.value=o[0];c.appendChild(e)}c.onchange=()=>{picking=null;return set(c.value)};
   c.onpointerdown=c.onkeydown=()=>{picking=c};c.onblur=()=>{picking=null};
   sync=()=>{if(c.value!==r.now)c.value=r.now};sync();
   const name=el('label',r.title,'lbl');name.htmlFor=id;const text=el('div');text.append(name,about);
   if(r.value&&!r.options.some(o=>o[1]===r.value)&&!r.options.find(o=>o[0]===r.now)?.[1].includes(r.value))text.append(el('p',r.value));
   row.append(text,c)}
 }else{
  row=el('div',undefined,'set');const name=el('b',r.title),text=el('div');name.id=id;text.append(name,about);row.append(text);
  if(r.type==='link'){c=r.url[0]==='/'?el('a','↗','link'):own(el('a',r.url.replace('https://',''),'link'));c.href=r.url;c.target='_blank';c.rel='noopener noreferrer';c.setAttribute('aria-labelledby',id);row.append(c)}
  if(r.type==='page'){c=el('button','{{Diagnostics}}','plain');c.setAttribute('aria-describedby',id);c.onclick=()=>{location.hash=r.page};row.append(c)}
  if(r.type==='action'&&r.available){
   c=el('button',r.value||(r.onTv?'{{Open on the TV}}':r.title),'plain');c.setAttribute('aria-describedby',id);
   c.onclick=()=>{if(r.confirm&&!confirm(f('{{%s?}}',r.title)))return;change('/settings/run',{id:r.id},r.onTv?'{{Carry on on the TV.}}':'')};
   row.append(c)}}
 if(c)c.dataset.id=r.id;return {node:row,sync}}
// The section on screen: the kinds of its rows, and what each row was made from. A setting that changes has
// only its own row made again, in its place: the rest stays, and so does where the page was scrolled to (found
// by the owner, 2026-12-18: the whole section was emptied and filled, and the page jumped up). Another section
// with rows of the same kinds is drawn the same way, row by row.
let section=null;
function drawSettings(n){
 const s=settings[n],box=$('setRows');if(!s)return;
 const at=document.activeElement&&document.activeElement.dataset.id;
 const kinds=s.rows.map(r=>r.type==='heading'||r.type==='notes'?r.type:'row').join();
 const made=(r,i,from)=>Object.assign(rowNode(r,i),{from});
 const focus=(r,row)=>{if(at!==r.id&&!(at&&at.startsWith(r.id+'.')))return;const c=row.at?row.at(at):row.node.querySelector('[data-id]');if(c)c.focus({preventScroll:true})};
 if(differs('title',s.title))$('setTitle').textContent=s.title;
 if(differs('titleIcon',s.icon))put($('setIcon'),s.icon);
 if($('setup').hidden===!!s.setup)$('setup').hidden=!s.setup; // syncing, backups
 if(section&&section.kinds===kinds){
  s.rows.forEach((r,i)=>{const was=section.rows[i],from=JSON.stringify(r);
   if(was.from===from){if(was.sync)was.sync();return}
   const now=made(r,i,from);if(was.node.open)now.node.open=true;was.node.replaceWith(now.node);section.rows[i]=now;focus(r,now)});
  return}
 // Rows of other kinds: all of it, the page no shorter meanwhile. Should a row fail to draw, nothing is taken
 // for drawn.
 section=null;box.style.minHeight=box.offsetHeight+'px';box.textContent='';
 let card=null;const rows=[];
 try{s.rows.forEach((r,i)=>{
  const row=made(r,i,JSON.stringify(r));rows.push(row);
  if(r.type==='heading'||r.type==='notes'){card=null;box.appendChild(row.node);return}
  // The rows under a heading share a card.
  if(!card)card=box.appendChild(el('div',undefined,'card'));
  card.appendChild(row.node);focus(r,row)})}finally{box.style.minHeight=''}
 section={kinds,rows}}
async function change(path,body,done){
 $('setMsg').textContent='';const d=await ask(path,'setMsg',body);
 if(d)$('setMsg').textContent=d.ok?done||'':FAILED;
 // Not taken, as far as is known: the control shows what the TV last said. And whatever became of it, every poll asks
 // for the settings until they were read once.
 if(!(d&&d.ok)&&section)for(const row of section.rows)if(row.sync)row.sync();
 revision.settings=drawn.settings='';await loadSettings();next=Date.now()+1500}

const VPN='{{VPN detected. Turn off your VPN before attempting to sync.}}'; // a VPN on the TV is what stops it
function syncBusy(busy){
 $('findTvs').disabled=busy;
 for(const button of $('peers').querySelectorAll('button'))button.disabled=busy}
async function findTvs(){
 if($('findTvs').disabled)return;
 syncBusy(true);$('peers').replaceChildren();$('syncMsg').textContent='{{Looking for other TVs…}}';
 try{
  const d=await ask('/sync/find','syncMsg',{});if(!d)return;
  if(!d.peers){$('syncMsg').textContent='{{A search is already running. Try again in a moment.}}';return}
  $('findTvs').textContent='{{Scan again}}';
  $('syncMsg').textContent=d.peers.length?'{{This TV}} · '+d.name:d.vpn?VPN:'{{No other TVs found. Open WorldTV on both TVs and scan again.}}';
  for(const peer of d.peers){
   const row=el('div',undefined,'hrow'),info=el('div');
   info.append(own(el('b',peer.name)),el('p',[peer.model!==peer.name?peer.model:'',peer.address,'{{Groups}}: '+peer.groups].filter(Boolean).join(' · ')));
   row.append(info);
   for(const direction of ['copy','send']){
    const b=el('button',direction==='copy'?'{{Copy here}}':'{{Send there}}',direction==='copy'?'plain':'');
    b.onclick=()=>copyTv(d.name,peer,direction);row.append(b)}
   $('peers').append(row)}
 }finally{syncBusy(false)}}
async function copyTv(local,peer,direction){
 const send=direction==='send',here=f('{{%s (this TV)}}',local),there=peer.name+' ('+peer.address+')';
 const from=send?here:there,to=send?there:here;
 if(!confirm(f('{{Copy from %s to %s? This replaces the settings and groups and own channels and stations on %s. Recent and stats stay as they are.}}',from,to,to)))return;
 syncBusy(true);$('cancelSync').hidden=false;$('cancelSync').disabled=false;
 $('syncMsg').textContent=f('{{Waiting for %s… Select Allow or Decline on that TV.}}',peer.name);
 try{
  const d=await ask('/sync/copy','syncMsg',{id:peer.id,direction});if(!d)return;
  const messages={done:send?'{{Setup sent.}}':'{{Setup copied. WorldTV is reloading.}}',declined:f('{{%s declined}}',peer.name),
   no_answer:f('{{No answer from %s}}',peer.name),busy:'{{A TV is busy. Try again in a moment.}}',missing:'{{Scan again to find this TV.}}',
   cancelled:'{{Sync cancelled.}}',vpn:VPN,failed:f("{{Couldn't sync with %s}}",peer.name)};
  $('syncMsg').textContent=messages[d.result]||FAILED;
  if(d.result==='done')$('peers').replaceChildren()
 }finally{$('cancelSync').hidden=true;syncBusy(false)}}
$('findTvs').onclick=findTvs;
$('cancelSync').onclick=async()=>{
 $('cancelSync').disabled=true;
 await ask('/sync/cancel','syncMsg',{})};

async function loadMine(signal){
 const d=await ask('/channels.json','addMsg',null,signal);if(!d)return;revision.channels=String(d.rev);
 if(!differs('channels',[d.tv,d.radio]))return;const box=$('mine');box.textContent='';
 for(const [list,title,one,many] of [[d.tv,'{{My channels}}','{{1 channel}}','{{%d channels}}'],[d.radio,'{{My stations}}','{{1 station}}','{{%d stations}}']]){if(!list.length)continue;
  box.appendChild(el('div',title+' · '+(list.length===1?one:f(many,list.length)),'grp'));
  const all=box.appendChild(el('div',undefined,'card'));
  for(const c of list){const row=el('div',undefined,'hrow'),text=el('div'),b=el('button','{{Remove}}','plain');text.append(own(el('b',c.name)),el('p',c.about));b.setAttribute('aria-label','{{Remove}}: '+c.name);
   b.onclick=async()=>{if(!confirm(f('{{Remove %s from the TV?}}',c.name)))return;const r=await ask('/channels/remove','addMsg',{key:c.key});if(r){$('addMsg').textContent=r.ok?f('{{Removed %s}}',c.name):FAILED;loadMine()}};
   row.append(text,b);all.appendChild(row)}}}
const WHY={link:'{{Enter a link that starts with http:// or https://}}',read:"{{Couldn't read that link}}",file:'{{No channels were found in that file.}}'};
const kind=()=>document.querySelector('[name=kind]:checked').value==='radio';
async function add(body,button,json=body){ // json: the same, written out already
 const m=$('addMsg'),name=body.name;
 button.disabled=true;m.textContent='{{Adding…}}';let d;try{d=await ask('/channels/add','addMsg',json)}finally{button.disabled=false}if(!d)return false;
 m.textContent=d.ok?(!d.added?'{{Nothing new}}':d.added===1?f('{{Added %s}}',d.name):f(body.radio?'{{Added %d stations}}':'{{Added %d channels}}',d.added)):WHY[d.error]||FAILED;
 if(d.ok){if(name&&$('name').value===name)$('name').value='';if(d.added)loadMine()}return d.ok||d.error==='file'} // whether what was given is done with
$('add').onclick=async()=>{const link=$('link').value;if(await add({link:link.trim(),name:$('name').value,radio:kind()},$('add'))&&$('link').value===link)$('link').value=''};
for(const i of ['link','name'])$(i).onkeydown=e=>{if(e.key==='Enter')$('add').click()};
// The browser's own file button speaks the browser's language: these are the page's.
for(const id of ['list','file']){
 $(id+'-pick').onclick=()=>$(id).click();
 $(id).onchange=()=>{const f=$(id).files[0],name=$(id+'-name');name.translate=!f;name.textContent=f?f.name:'{{No file chosen}}'}}
// A file that was sent, or can't be, is let go of: it would hold the page back like one still to send. Not another one chosen meanwhile.
function done(id,f){if($(id).files[0]===f){$(id).value='';$(id).onchange()}}
// What a file holds, or null when the browser can't read it (moved or deleted since it was chosen).
const READ="{{Couldn't read that file}}";
async function read(f,as){try{return await f[as]()}catch(e){return null}}
// Once, and as what was chosen then: reading the file can take a while, and what is typed or chosen meanwhile is for the next one.
$('addFile').onclick=()=>$('addFile').disabled||whileSending(async()=>{const f=$('list').files[0],radio=kind();if(!f){$('addMsg').textContent='{{Choose a playlist file first.}}';return}
 const stop=why=>{done('list',f);$('addMsg').textContent=why},large='{{That file is too large.}}';if(f.size>MAX_BYTES/2)return stop(large);
 $('addFile').disabled=true;$('addMsg').textContent='{{Adding…}}';
 try{const b=await read(f,'arrayBuffer');if(!b)return stop(READ);const body={playlist:asBytes(new Uint8Array(b)),bytes:true,name:'',radio},json=JSON.stringify(body);
 if(new Blob([json]).size>MAX_BYTES)return stop(large); // as it is sent, most letters outside English take twice their room
 if(await add(body,$('addFile'),json))done('list',f)}finally{$('addFile').disabled=false}});
// A file's bytes, a character each: the TV reads them, as it reads a playlist from a link (older files aren't UTF-8).
function asBytes(b){let s='';for(let i=0;i<b.length;i+=8192)s+=String.fromCharCode.apply(null,b.subarray(i,i+8192));return s}

const download=(...what)=>whileSending(()=>fetchFile(...what));
async function fetchFile(path,name,msg){$(msg).textContent='{{Downloading…}}';const r=await get(path,msg);if(!r||r.status===403)return;
 if(!r.ok){$(msg).textContent=r.status===413?'{{The backup is too large to be restored later. Reduce the saved data and try again.}}':FAILED;return}
 try{const a=el('a');a.href=URL.createObjectURL(await r.blob());a.download=name;document.body.appendChild(a);a.click();a.remove();setTimeout(()=>URL.revokeObjectURL(a.href),10000);$(msg).textContent='{{Downloaded.}}'}catch(e){$(msg).textContent=LOST}}
const day=()=>{const d=new Date(),two=n=>String(n).padStart(2,'0');return d.getFullYear()+'-'+two(d.getMonth()+1)+'-'+two(d.getDate())}; // the date here, not in UTC
$('save').onclick=()=>download('/backup.json','worldtv-backup-'+day()+'.json','backupMsg');
$('export').onclick=()=>download('/diagnostics.txt','worldtv-diagnostics-'+day()+'.txt','diagMsg');
$('restore').onclick=async()=>{const f=$('file').files[0],m=$('backupMsg');if(!f){m.textContent='{{Choose a backup file first.}}';return}
 if(f.size>MAX_BYTES){done('file',f);m.textContent='{{That file is too large.}}';return}
 if(!confirm('{{Replace the setup on the TV with this backup?}}'))return;m.textContent='{{Uploading…}}';
 const body=await whileSending(()=>read(f,'text'));if(body===null){done('file',f);m.textContent=READ;return}
 const r=await get('/restore','backupMsg',{method:'POST',headers:{'Content-Type':'application/json'},body});
 if(r&&(r.ok||r.status===400))done('file',f);
 if(r&&r.status!==403)m.textContent=r.ok?'{{Restored. WorldTV is reloading on the TV.}}':"{{Couldn't restore that file}}"};

// Only the newest answer counts: one asked for before something was deleted still has it.
let diagAsked=0,diagShown=0,diag=null;
async function load(msg='sessionsMsg'){const n=++diagAsked,d=await ask('/diagnostics.json',msg);
 if(n!==diagAsked){if(!d&&diagShown>n)$(msg).textContent='';return false}
 $('diag').hidden=false; // with nothing loaded too: its buttons try again
 if(!d)return false;
 diagShown=n;drawDiag(d);for(const m of ['sessionsMsg','crashesMsg'])$(m).textContent='';return true}
function drawDiag(d){diag=d;$('system').textContent=d.system.trim();$('tv').hidden=false;
 const box=$('sessions'),crashes=$('crashes');
 // What is being read stays open.
 const open=[box,crashes].map(l=>[...l.children].filter(e=>e.open).map(e=>e.at));box.textContent=crashes.textContent='';
 const at=t=>new Date(t).toLocaleString(LANG,{dateStyle:'medium',timeStyle:'short'});
 // Turned off isn't the same as nothing saved.
 for(const [list,to,button,off,none] of [[d.sessions,box,'clearSessions',d.sessionsOff&&'{{Session logs are off.}}','{{No session logs saved.}}'],[d.crashes,crashes,'clearCrashes',d.crashesOff&&'{{Crash reports are off.}}','{{No crash reports saved.}}']]){
  $(button).hidden=!list.length;if(!list.length)to.appendChild(el('p',off||none))}
 for(const c of d.crashes){const x=el('details');x.at=c.time;x.open=open[1].includes(c.time);x.append(el('summary',at(c.time)+' · '+c.headline),own(el('pre',c.text)));crashes.appendChild(x)}
 d.sessions.forEach(s=>{const e=el('details');e.at=s.start;e.open=open[0].includes(s.start);const lines=s.events.trim()?s.events.trim().split(String.fromCharCode(10)).length:0;
  const title=at(s.start)+' – '+new Date(s.end).toLocaleTimeString(LANG,{timeStyle:'short'});
  const sum=el('summary',title);sum.append(el('span',' {{Events}}: '+lines,'dim'));if(s.crashes)sum.appendChild(el('b',' {{Crashes}}: '+s.crashes,'bad'));e.appendChild(sum);
  if(lines){const p=own(el('pre',s.events.trim()));p.tabIndex=0;e.appendChild(p)}
  for(const x of s.exits)e.appendChild(el('pre','{{Ended}}: '+x));
  if(s.version)e.appendChild(el('p','WorldTV '+s.version));box.appendChild(e)});
}
$('refreshSessions').onclick=()=>load('sessionsMsg');$('refreshCrashes').onclick=()=>load('crashesMsg');
// Each kind by itself, and its button only while there is something to delete.
function clears(button,route,msg,question,done){
 $(button).onclick=async()=>{if(!confirm(question))return;
  $(msg).textContent='';
  const r=await get('/diagnostics/clear/'+route,msg,{method:'POST'});if(!r||r.status===403)return;
  if(!r.ok){$(msg).textContent=FAILED;return}
  diagAsked++;if(diag)drawDiag({...diag,[route]:[]});
  if(await load(msg))$(msg).textContent=done}}
clears('clearSessions','sessions','sessionsMsg','{{Delete all session logs on the TV?}}','{{Session logs deleted}}');
clears('clearCrashes','crashes','crashesMsg','{{Delete all crash reports on the TV?}}','{{Crash reports deleted}}');

let offline=false,next=0,polling=null,locked=false;
const WRONG="{{That code isn't right. Try again.}}";
// The TV asks for its code before it tells this browser anything.
function lock(on){if(on===locked)return;locked=on;document.body.classList.toggle('locked',on);
 if(on){clearViews();$('code').focus()}else{$('code').value='';$('lockMsg').textContent='';tab='';show()}} // Stats and Diagnostics ask again
// Nothing the TV told stays in the page behind the lock: all of it is asked for again after the code. What was typed or
// chosen here stays, and can't be reached meanwhile (the style of body.locked).
function clearViews(){
 locks++;settings=[];section=picking=diag=null;revision.settings=revision.channels='';for(const part in drawn)delete drawn[part];
 document.title='WorldTV';$('diag').hidden=true;$('refreshStats').disabled=false; // one still asking for Stats doesn't hold up the next
 for(const id of ['tvName','tvModel','mine','addMsg','statsRows','statsMsg','setIcon','setTitle','setRows','setMsg','peers','syncMsg','backupMsg','sessions','sessionsMsg','crashes','crashesMsg','system','diagMsg'])$(id).textContent=''}
// Pasted with spaces too: only its digits stay, and no more than it has. The box has no maxlength, which would cut it with them.
$('code').oninput=()=>{const i=$('code'),code=i.value.replace(/\\D/g,'').slice(0,CODE_DIGITS);if(i.value!==code)i.value=code};
$('unlock').onclick=async()=>{$('code').oninput();const code=$('code').value;if(code.length<CODE_DIGITS){if(code)$('lockMsg').textContent=WRONG;$('code').focus();return}$('unlock').disabled=true;$('lockMsg').textContent='';
 const stop=new AbortController(),t=setTimeout(()=>stop.abort(),4000);
 try{const r=await fetch('/worldtv/unlock',{method:'POST',cache:'no-store',signal:stop.signal,headers:{'X-WorldTV-Page':'1','Content-Type':'application/json'},body:JSON.stringify({code})});
  // A poll from before the code may still be answered that it isn't known: it is let go of.
  if(r.ok){if(polling){polling.abort();polling=null}if((stale||offline)&&reload())return;offline=false;document.body.classList.remove('off');lock(false);poll()}
  else if(r.status===404){if(!reload())poll()} // turned off on the TV meanwhile
  else{$('lockMsg').textContent=r.status===429?'{{Too many wrong codes. Wait a minute and try again.}}':WRONG;$('code').value='';$('code').focus()}}
 catch(e){$('lockMsg').textContent=LOST}finally{clearTimeout(t);$('unlock').disabled=false}};
$('code').onkeydown=e=>{if(e.key==='Enter')$('unlock').click()};
async function poll(){if(polling)return;const stop=polling=new AbortController(),t=setTimeout(()=>stop.abort(),4000);
 try{const before=locks,r=await fetch('/worldtv/status',{cache:'no-store',signal:stop.signal});if(polling!==stop||before!==locks)return;if(r.status===404&&reload())return; // turned off on the TV, which says so then
  if(r.status===401){if(offline)stale=true;offline=false;document.body.classList.remove('off');lock(true);return}if(!r.ok)throw 0;const [s,c]=(await r.text()).split(' ');
  if(stale||offline){if(reload())return;offline=false;document.body.classList.remove('off')}lock(false); // only then: it asks for Stats and Diagnostics again
  // Something changed on the TV: only that part is fetched. An open list here isn't redrawn under the finger.
  // Only successful loads advance revisions. Keep this poll active until both reads finish or time out.
  await Promise.all([s!==revision.settings&&!(picking&&picking===document.activeElement)&&loadSettings(stop.signal),
                     c!==revision.channels&&loadMine(stop.signal)])}
 catch(e){if(polling===stop){offline=true;document.body.classList.add('off')}}finally{clearTimeout(t);if(polling===stop){polling=null;next=Date.now()+5000}}}
setInterval(()=>{if(document.hidden)return;const left=Math.max(0,Math.ceil((next-Date.now())/1000));
 if(offline){const t=polling||!left?'{{Trying to connect…}}':f('{{Trying again in %d s}}',left);if(differs('waiting',t))$('offt').textContent=t}
 if(!left)poll()},500);
document.addEventListener('visibilitychange',()=>{if(!document.hidden)poll()});$('now').onclick=poll;
show();poll();
</script></body></html>
""").replace("MAX_BYTES", String.valueOf(BackupServer.MAX_BODY_BYTES)).replace("CODE_DIGITS", String.valueOf(WebAccess.DIGITS))
            // Its own menu's, the TV's name's, Settings' sections' and, in what it says about TVs and channels, 📁 and 🔒.
            .replace("LOGO_SVG", LOGO).replace("FAVICON", FAVICON).replace("ICON_TABLE", Icons.script("➕📁📡💾🗄🩺📊🎚📋🎬💬ℹ🔒"));

    /**
     * What the address opens while the website is turned off (owner, 2026-12-29): the way to the setting step by step,
     * like Sidestream's page. It looks again by itself, for when it is turned on.
     */
    static final String OFF_TEMPLATE = TEMPLATE.substring(0, TEMPLATE.indexOf("</head>"))
            + "</head><body class='off'><div id='off'><div class='offc'>" + LOGO
            + "<h2>{{The companion website is turned off}}</h2><p>{{Enable it on the TV:}}</p>"
            + "<ol><li>{{Open WorldTV on the TV}}</li><li>{{Open %s in the side menu}}</li><li>{{Choose %s}}</li><li>{{Choose %s}}</li>"
            + "<li>{{If prompted, enter the code shown on the TV}}</li></ol><p>{{The companion website will load automatically once it's on}}</p>"
            + "</div></div><script>let asking=false;const look=async()=>{if(document.hidden||asking)return;asking=true;"
            + "const stop=new AbortController(),t=setTimeout(()=>stop.abort(),4000);" // one at a time: a TV that is gone may never answer
            + "try{const r=await fetch('/worldtv/status',{cache:'no-store',signal:stop.signal});if(r.ok||r.status===401)location.reload()}catch(e){}"
            + "finally{clearTimeout(t);asking=false}};setInterval(look,5000);document.addEventListener('visibilitychange',look)</script></body></html>";

    /** A text of the page to be written in the menu language. */
    static final java.util.regex.Pattern TEXT = java.util.regex.Pattern.compile("\\{\\{(.+?)\\}\\}");

    /** The page in the menu language, as the TV sends it. */
    @androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class) // MainActivity's, for the path
    static String html() {
        return html(TEMPLATE, MainActivity.settingsPath("Companion website", "Open on a phone or computer").replace("⚙ ", ""),
                I18n.t("Settings"), I18n.t("Companion website"));
    }

    static String offHtml() {
        return html(OFF_TEMPLATE, I18n.t("Settings"), I18n.t("Companion website"), I18n.t("Enable the companion website"));
    }

    /** @param names what each %s of the page's HTML stands for, in turn: entries of the TV's menus, or the way to one, in the menu language */
    private static String html(String template, String... names) {
        int script = template.indexOf("<script>"), at = 0, name = 0;
        java.util.regex.Matcher m = TEXT.matcher(template);
        StringBuilder b = new StringBuilder(template.length() + 4096);
        while (m.find()) {
            String text = I18nWebsite.t(m.group(1));
            boolean html = m.start() < script;
            b.append(template, at, m.start()).append(html ? inHtml(text) : inScript(text));
            if (html && text.contains("%s")) {
                int s = b.lastIndexOf("%s");
                b.replace(s, s + 2, "<b>" + inHtml(names[name++]) + "</b>");
            }
            at = m.end();
        }
        return b.append(template, at, template.length()).toString().replace("PAGE_LANG", I18n.locale().toLanguageTag());
    }

    private static String inHtml(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("'", "&#39;").replace("\"", "&quot;");
    }

    /** Between either kind of quotes of the page's script. */
    private static String inScript(String text) {
        return text.replace("\\", "\\\\").replace("'", "\\'").replace("\"", "\\\"").replace("<", "\\x3c").replace("\n", "\\n");
    }

    /**
     * The app's own colours, taken from its Palette (owner, 2026-12-29: the website goes together with the app's new
     * look): slate surfaces, ice for highlights and words, TV and radio in the charts as in its Stats. The sizes and
     * layout are still those of Rewind's website. Each colour is named once, in :root, with the
     * few shades only the page has, but for the charts' two.
     */
    private static String colours(String page) {
        Object[][] names = {{"BG", Palette.BG}, {"MENU", Palette.MENU}, {"CARD", Palette.PANEL}, {"OPEN", Palette.PANEL2},
                {"LINE", Palette.MENU_EDGE}, {"TEXT", Palette.TEXT}, {"MUTED", Palette.MUTED}, {"ACCENT", Palette.ACCENT},
                {"VALUE", Palette.VALUE}, {"BUTTON", Palette.PILL_ON}, {"TV", Palette.TV}, {"RADIO", Palette.RADIO}};
        for (Object[] name : names) page = page.replace(name[0] + "_COLOR", Palette.css((int) name[1]));
        return page.replace("ARROW_COLOR", Palette.css(Palette.MUTED).replace("#", "%23")); // inside an image's address
    }
}
