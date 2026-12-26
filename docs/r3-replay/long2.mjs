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
const t0=Date.now();const log=(...x)=>{x.push({ms:Date.now()-t0});appendFileSync(process.argv[1]+'.jsonl',JSON.stringify(x,mask)+'\n');console.log(x[0],JSON.stringify(x.slice(1),mask).slice(0,125))}
async function wait(fn,ok){for(let i=0;i<1700;i++){const v=await fn();if(ok(v))return v;if(v.canRetry)throw Error('job failed');await sleep(1600)}throw Error('timeout')}
async function advance(api,pid,kind){
 const root='/v2/projects/'+pid
 let manual=0;const v=await wait(async()=>{const x=await api(root);if(!x.pending&&x.planningJob){const j=await api('/v2/jobs/'+x.planningJob);if(j.canRetry){if(manual++>=3)throw Error('failed '+kind);log('retry '+kind,await api('/v2/jobs/'+x.planningJob+'/retry',{}))}}return x},v=>v.pending?.kind===kind)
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
 let retries=0;const review=await wait(async()=>{const v=await api(root);if(v.status==='DESIGNING'&&(await api('/v2/jobs/'+v.planningJob)).canRetry){if(retries++)throw Error('path failed');log('retry path',await api('/v2/jobs/'+v.planningJob+'/retry',{}))};return v},x=>x.status==='PATH_REVIEW')
 await api(root+'/materials',{...body,expectedVersion:review.version,requestId:id()},'PUT',[409])
 assert.equal((await api(root)).pending.contentHash,review.pending.contentHash)
 await advance(api,pid,'path')
 await advance(api,pid,'plan')
 const dayId=(await api(root)).dayId
 return await api('/v2/days/'+dayId)
}
async function sample(n){
 const a=account(),api=a.api;await a.register()
 const pid=await init(a,n===14?'新建小学数学项目，已会数数，想学会20以内加减法，凑十法、破十法、小棒图和口述理由，从今天开始连续14个自然日每天15分钟，无资料，请直接生成待审画像。':'新建会计学项目，零基础，需要独立掌握会计要素、会计等式、借贷记账法、主要业务分录与试算平衡，今天起连续30个自然日每天20分钟，无资料，用小店情境，直接生成待审画像。')
 await activate(a,pid)
 const days=(await api('/v2/projects/'+pid+'/calendar')).days
 assert.equal(days.length,n)
 const titles=new Set()
 for(const d of days){
  assert.equal(d.minutesPlanned,n===14?15:20)
  assert.equal(d.units.reduce((s,u)=>s+u.minutes,0)+d.assessment.minutes+d.reviewMinutes,d.minutesPlanned)
  titles.add(d.title)
 }
 log('budget',n,days.length,titles.size,days.reduce((s,d)=>s+d.minutesPlanned,0))
 for(const i of [n-1,Math.floor(n*.75)]){
  const u=days[i].units[0],url='/v2/units/'+u.unitId
  try{
   const job=await api(url+'/prepare',{requestId:id(),projectId:pid})
   let tries=0
   await wait(async()=>{let x=await api('/v2/jobs/'+job.jobId);if(x.canRetry&&tries++<1){log('retryLesson',n,i+1);await api('/v2/jobs/'+job.jobId+'/retry',{});return {}}return x},x=>x.state==='READY')
   const b=(await api(url)).blocks
   log('lesson',n,i+1,u.title,b.map(x=>[x.type,x.body.text,x.body.collapsed]))
   assert.ok(b.some(x=>x.body.collapsed&&b.some(y=>y.id===x.body.checkFor)))
  }catch(e){log('lessonFailed',n,i+1,e.message)}
 }
}
await Promise.all([14,30].map(n=>sample(n).catch(e=>log('failed',n,e.message))))
