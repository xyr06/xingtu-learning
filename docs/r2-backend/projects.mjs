import {randomInt,randomUUID as id} from 'node:crypto'
import assert from 'node:assert/strict'
// Use a disposable local backend. Creates accounts and sends real model requests.
const port=Number(process.env.XINGTU_AUDIT_PORT)
if(!Number.isInteger(port)||port<1||port>65535) throw Error('Set XINGTU_AUDIT_PORT to the isolated backend port')
const base='http://127.0.0.1:'+port
const sleep=t=>new Promise(r=>setTimeout(r,t))
function account(){
  const u={mobile:'139'+randomInt(10000000,99999999),password:id()}
  let token=''
  async function api(path,data,method=data?'POST':'GET',expect=[200]){
    const r=await fetch(base+path,{method,headers:{'Content-Type':'application/json','X-Xingtu-Version':'2',Token:token},body:JSON.stringify(data),signal:AbortSignal.timeout(150000)})
    const v=await r.json()
    if(!expect.includes(v.code))throw Error(path.replace(/[a-f0-9]{20,}/g,'ID')+' HTTP '+r.status+' business '+v.code+' '+String(v.message).slice(0,90))
    return v.data
  }
  async function login(){const x=await api('/user/login',u);token=x.token;return x}
  return {api,login,async register(){await api('/user/register',{...u,confirmPassword:u.password});await login()}}
}
await wait(async()=>{try{return (await fetch(base+'/ready')).ok}catch{return false}},x=>x)
import {appendFileSync} from 'node:fs'
const labels=new Map()
function mask(k,v){
 if(typeof v==='string'&&/^[a-f0-9-]{28,}$/i.test(v)){
 if(!labels.has(v))labels.set(v,'ref'+(labels.size+1))
 return labels.get(v)}
 return v
}
const log=(...x)=>{appendFileSync(process.argv[1]+'.jsonl',JSON.stringify(x,mask)+'\n');console.log(x[0],JSON.stringify(x.slice(1),mask).slice(0,125))}
async function wait(fn,ok){for(let i=0;i<300;i++){const v=await fn();if(ok(v))return v;if(v.canRetry)throw Error('job failed');await sleep(1600)}throw Error('timeout')}
async function advance(api,pid,kind){
 const root='/v2/projects/'+pid
 const v=await wait(async()=>{const x=await api(root);if(!x.pending&&x.planningJob){const j=await api('/v2/jobs/'+x.planningJob);if(j.canRetry)throw Error('failed '+kind)}return x},v=>v.pending?.kind===kind)
 const {draftId,contentHash,version}=v.pending
 const draft=await api(root+'/drafts/'+draftId)
 const req={projectId:pid,draftId,kind,contentHash,expectedVersion:version,requestId:id()},url='/agent/runs/'+draftId+'/confirm'
 const r=await api(url,req)
 assert.equal(r.revision,(await api(url,req)).revision)
 log(kind,req,r.status,draft)
 return r
}
async function init(a,content){
 const p=await a.api('/chat/send',{requestId:id(),content})
 log('chat',content,p.status,p.projectId)
 assert.ok(p.projectId)
 return p.projectId
}
async function activate(a,pid){
 const api=a.api,root='/v2/projects/'+pid
 const r=await advance(api,pid,'profile')
 const body={materials:[],designPath:true,expectedVersion:r.revision,requestId:id()}
 const call=()=>api(root+'/materials',body,'PUT')
 const [x,y]=await Promise.all([call(),call()])
 assert.deepEqual(x.jobIds,y.jobIds)
 log('materials',body,x)
 await advance(api,pid,'path')
 await advance(api,pid,'plan')
 const dayId=(await api(root)).dayId
 return await api('/v2/days/'+dayId)
}
const a=account(),b=account(),api=a.api
await a.register();await b.register()
const ids=[]
for(const mins of [120,180]){
 const pid=await init(a,'新建小学数学项目，我零基础想掌握两位数加法，从今天起连续两天，每天'+mins+'分钟，无资料，请直接生成待审画像。')
 ids.push(pid)
}
await a.login()
const list=await api('/v2/projects')
log('projects',list)
assert.equal(list.items.length,2)
for(const pid of ids){
 const p=await api('/v2/projects/'+pid)
 log('detail',p)
 await b.api('/v2/projects/'+pid,undefined,'GET',[404])
 await api('/v2/projects/'+pid+'/materials',{materials:[],designPath:true,requestId:id(),expectedVersion:p.version},'PUT',[409])
}
const first='/v2/projects/'+ids[0],second=await api('/v2/projects/'+ids[1])
const p=await api(first)
assert.notEqual(p.sessionId,second.sessionId)
await api('/chat/send',{projectId:p.projectId,sessionId:second.sessionId,content:'继续',requestId:id()},'POST',[404])
const fact=p.pending.facts.find(f=>f.factId==='goal')||p.pending.facts[0]
const url=first+'/drafts/'+p.pending.draftId
const changes=await Promise.allSettled([1,2].map(i=>api(url,{expectedVersion:p.pending.version,requestId:id(),factId:fact.factId,patch:{typedValue:fact.typedValue+'，用生活情境练习'+i}},'PATCH')))
log('patchRace',changes.map(x=>x.status==='fulfilled'?x.value.version:x.reason.message))
assert.equal(changes.filter(x=>x.status==='fulfilled').length,1)
const days=await Promise.all(ids.map(pid=>activate(a,pid)))
const active=await api(first)
log('active',active)
assert.equal(active.profileDraftId,p.pending.draftId)
assert.equal(active.sessionId,p.sessionId)
await api(first+'/materials',{requestId:id(),expectedVersion:active.version,materials:[],designPath:true},'PUT',[422,409])
const today=await api('/v2/today')
log('today',today)
assert.equal(today.totalMinutesPlanned,300)
for(const day of days)log('day',day)
const {dayId,projectId,units}=days[0]
for(const kind of ['START_UNIT','COMPLETE_UNIT'])await api('/v2/study-events',{kind,dayId,projectId,unitId:units[0].unitId,eventId:id()})
await a.login()
const t=await api('/v2/today')
log('progress',t.projects.map(p=>[p.projectId,p.todayCompletedUnits]))
assert.equal(t.projects.find(p=>p.projectId===ids[1]).todayCompletedUnits,0)
assert.equal(t.projects.find(p=>p.projectId===ids[0]).todayCompletedUnits,1)
assert.equal((await b.api('/v2/today')).projects.length,0)
let v=await api(first)
await api(first+'/lifecycle',{requestId:id(),expectedVersion:v.version,action:'PAUSE'})
const paused=await api('/v2/today');log('paused',paused.totalMinutesPlanned);assert.equal(paused.totalMinutesPlanned,180)
