const $=s=>document.querySelector(s), all=s=>[...document.querySelectorAll(s)]
const paths={logo:'M2 11L22 2 14 22 10 14 2 11ZM10 14L22 2M4 17L2 19M7 20L5 22',heart:'M12 21L3 12C-3 4 7 0 12 7C17 0 27 4 21 12Z',plus:'M12 4V20M4 12H20',search:'M17 10A7 7 0 1 1 3 10A7 7 0 1 1 17 10M15 15L21 21',arrow:'M3 12H21M14 5L21 12 14 19',down:'M12 2V16M6 10L12 16 18 10M3 16V21H21V16'}
const icon=k=>'<svg aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="'+paths[k]+'"/></svg>'
all('i').forEach(i=>i.innerHTML=icon(i.dataset.i))
const esc=s=>s.replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;')
let items=[],tab=0,filter=0,index=0,featured=[],timer
const dialog=$('dialog'),body=$('#body'),q=$('input'),mode=a=>a.mode=='side'?'支线剧情':'后日谈'
function notify(s){$('#toast').textContent=s;clearTimeout(timer);timer=setTimeout(()=>$('#toast').textContent='',2600)}
async function api(path,data){
 let r=await fetch('/'+path,data?{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(data)}:{})
 let v=await r.json()
 if(!r.ok)throw Error(v.error||'作品不可用，请刷新页面')
 return v
}
window.onunhandledrejection=e=>{e.preventDefault();if(dialog.open && $('output'))$('output').textContent=e.reason.message;else notify(e.reason.message)}
function show(html){body.innerHTML=html+'<output role="alert"></output>';if(!dialog.open)dialog.showModal();dialog.scrollTop=0}
$('#close').onclick=()=>dialog.close()
dialog.onclose=()=>body.replaceChildren()
function hero(){
 $('#hero').hidden=!!tab||!featured.length||!!q.value
 if($('#hero').hidden)return
 let a=featured[index]||featured[0]
 $('h1').textContent=a.title;$('article p').textContent=a.source.summary
 paint($('#hero canvas'),a.id)
 $('#read').onclick=()=>preview(a)
 $('#dots').innerHTML=featured.map(x=>'<button aria-label="'+x.title+'" class="'+(a==x?'now':'')+'"></button>').join('')
 all('#dots button').forEach((b,i)=>b.onclick=()=>{index=i;hero()})
}
function draw(){
 let word=q.value.trim().toLowerCase()
 let list=items.filter(a=>(!tab||(tab==1?a.starred:a.mine))&&(!filter||a.mode==['','side','after'][filter])&&[a.title,a.author,a.source.scene,a.source.summary].some(x=>x.toLowerCase().includes(word)))
 let key=['id','likes','downloads'][$('#sort').selectedIndex]
 list.sort((a,b)=>b[key]-a[key])
 all('nav button').forEach((b,i)=>b.className=i==tab?'on':'')
 all('#filters button').forEach((b,i)=>b.className=i==filter?'active':'')
 $('#tools h2').textContent=['探索作品','我的收藏','我的发布'][tab]
 $('#filters span').textContent=list.length+' 部作品'
 $('#grid').innerHTML=list.map(a=>`<div class="card"><div class="cover"><canvas></canvas><span class="tag">${mode(a)}</span><button class="heart ${a.starred?'liked':''}" aria-label="${a.starred?'取消收藏':'收藏'}" aria-pressed="${!!a.starred}">${icon('heart')}</button></div><div class="info"><h3><button style="padding:0;text-align:left">${esc(a.title)}</button></h3><p>${esc(a.source.summary)}</p><div class="line"><button class="author"><span class="avatar">${esc([...a.author][0])}</span>${esc(a.author)}</button><span class="end"></span>${icon('heart')}${a.likes}　${icon('down')}${a.downloads}</div></div></div>`).join('')||'<p>暂无作品，试试其他筛选条件。</p>'
 all('.card').forEach((el,i)=>{
 let a=list[i];paint(el.querySelector('canvas'),a.id)
 el.onclick=async e=>{
 if(e.target.closest('.heart')){await api('star',{id:a.id});await reload();notify(a.starred?'已取消收藏':'已加入收藏')}
 else if(e.target.closest('.author')){q.value=a.author;go(0,false)}
 else preview(a)
 }
 })
}
async function reload(){items=(await api('list')).items;featured=items.filter(a=>[7,4,3].includes(a.id));hero();draw()}
function go(i,reset=true){tab=i;filter=0;if(reset)q.value='';hero();draw()}
all('nav button').forEach((b,i)=>b.onclick=()=>go(i))
all('#filters button').forEach((b,i)=>b.onclick=()=>{filter=i;draw()})
q.oninput=()=>{hero();draw()};$('#sort').onchange=draw
async function preview(a){
 let s=await api('preview/'+a.id)
 show(`<h2>${esc(s.title)}</h2><div class="line">${esc(a.author)} · ${mode(a)} · ${a.size} 条对白 · ${a.rights=='original'?'原创声明':'已获授权声明'}</div><b>${esc(s.source.scene)}</b><p>${esc(s.source.summary)}</p><div class="line"><a class="primary" href="/download/${a.id}" download>${icon('down')} 下载 .gwl</a><button class="secondary" id="report">举报 / 版权申诉</button>${a.mine?'<button id="remove">撤回</button>':''}</div><h3>剧情预览</h3>${s.turns.map(t=>'<div class="turn"><b>'+esc(t.speaker)+'</b>'+esc(t.text)+'</div>').join('')}`)
 $('dialog a').onclick=()=>setTimeout(reload,500)
 if(a.mine)$('#remove').onclick=async()=>{if(confirm('撤回后将停止展示和下载，确认撤回？')){await api('withdraw',{id:a.id});dialog.close();await reload();notify('已撤回')}}
 $('#report').onclick=()=>{
 show('<h2>举报作品</h2><p>'+esc(a.title)+'</p><form><select aria-label="举报原因"><option>版权侵权</option><option>违规内容</option><option>其他</option></select><textarea required maxlength="500" placeholder="说明问题、权属及作品出处，请勿填写隐私信息"></textarea><button class="primary">提交举报</button></form>')
 $('form').onsubmit=async e=>{e.preventDefault();await api('report',{id:a.id,reason:$('dialog select').value,detail:$('textarea').value});dialog.close();notify('已提交本地审核')}
 }
}
$('#add').onclick=()=>{
 show(`<h2>发布作品</h2><p>仅接收无素材的 .gwl v1 剧情，最大 1 MiB。选择后在浏览器读取，确认发布时才提交至本机工坊。</p><form><input required type="file" accept=".gwl"><div id="hint"></div><input required maxlength="32" placeholder="作者署名" id="name"><select required aria-label="权利声明"><option value="">请选择版权声明</option><option value="original">本人原创并同意分享</option><option value="licensed">已获得权利人分享授权</option></select><button class="primary" disabled>确认发布</button></form>`)
 let input=$('[type=file]'),btn=$('form button'),file
 input.onchange=async()=>{
 try{let f=input.files[0];btn.disabled=true;$('#hint').textContent='';$('output').textContent=''
 if(!f)return
 if(!/\.gwl$/i.test(f.name)||f.size>1048576)throw Error('请选择 1 MiB 以内的 .gwl 文件')
 let raw=new TextDecoder('utf-8',{fatal:true,ignoreBOM:true}).decode(await f.arrayBuffer())
 if(!input.isConnected||f!==input.files[0])return
 let s=JSON.parse(raw)
 if(s?.kind!=='story')throw Error('仅接收 story，私人 save 禁止分享')
 if(s.format!=='gwl'||s.version!==1||typeof s.title!=='string'||!Array.isArray(s.turns))throw Error('不是有效的 GWL v1 剧情')
 file=raw;$('#hint').textContent=s.title+' · '+s.turns.length+' 条对白';btn.disabled=false
 }catch(err){if(input.isConnected)$('output').textContent=err instanceof SyntaxError?'文件不是有效 JSON':err.message}
 }
 $('form').onsubmit=async e=>{
 e.preventDefault();if(btn.disabled)return;btn.disabled=true
 try{await api('publish',{file,author:$('#name').value.trim(),rights:$('dialog select').value});dialog.close();await reload();go(2);notify('发布成功')}finally{btn.disabled=false}
 }
}
$('#help').onclick=()=>show('<h2>格式与版权说明</h2><p>下载任一示例即可查看 UTF-8 JSON 格式。source 包含 scene 和 summary，每个 turn 包含 speaker 和 text，cursor 从 0 开始。禁止私人存档、脚本、原作文件和素材。</p><p>仅可分享原创或有授权的文本。署名和授权为发布者自述。请在作品预览中举报侵权，由本机管理员审核。已下载副本无法追回。</p><p>收藏和撤回权限绑定当前浏览器 Cookie。清除 Cookie 后无法恢复。本站不读取游戏目录。</p>')
reload()
