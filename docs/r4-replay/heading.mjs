import {randomInt,randomUUID as id} from 'node:crypto'
import assert from 'node:assert/strict'
import {appendFileSync} from 'node:fs'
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
const labels=new Map()
function mask(k,v){
 if(typeof v==='string'&&/^[a-f0-9-]{28,}$/i.test(v)){
 if(!labels.has(v))labels.set(v,'ref'+(labels.size+1))
 return labels.get(v)}
 return v
}
const t0=Date.now()
const log=(...x)=>{x.push({ms:Date.now()-t0});appendFileSync(process.argv[1]+'.jsonl',JSON.stringify(x,mask)+'\n');console.log(x[0],JSON.stringify(x.slice(1),mask).slice(0,125))}
async function wait(fn,ok){for(let i=0;i<1200;i++){const v=await fn();if(ok(v))return v;if(v.canRetry)throw Error('job failed');await sleep(1600)}throw Error('timeout')}
await wait(async()=>{try{return (await fetch(base+'/ready')).ok}catch{return false}},x=>x)

async function advance(api,pid,kind,tag){
 const root='/v2/projects/'+pid
 let manual=0
 const v=await wait(async()=>{
  const x=await api(root)
  if(!x.pending&&x.planningJob){
   const j=await api('/v2/jobs/'+x.planningJob)
   if(j.canRetry){
    if(manual++>=2) throw Error(tag+' failed '+kind)
    log('retry',tag,kind,await api('/v2/jobs/'+x.planningJob+'/retry',{}))
   }
  }
  return x
 },v=>v.pending?.kind===kind)
 const {draftId,contentHash,version}=v.pending
 const req={projectId:pid,draftId,kind,contentHash,expectedVersion:version,requestId:id()}
 const r=await api('/agent/runs/'+draftId+'/confirm',req)
 log('confirm',tag,kind,r.status)
 return r
}

async function runCase(tag,prompt){
 const start=Date.now()
 const a=account();await a.register()
 const p=await a.api('/chat/send',{requestId:id(),content:prompt})
 assert.ok(p.projectId)
 log('chat',tag,p.status,p.projectId)
 const root='/v2/projects/'+p.projectId
 const r=await advance(a.api,p.projectId,'profile',tag)
 await a.api(root+'/materials',{materials:[],designPath:true,expectedVersion:r.revision,requestId:id()},'PUT')
 let retries=0
 await wait(async()=>{
  const v=await a.api(root)
  if(v.status==='DESIGNING'&&(await a.api('/v2/jobs/'+v.planningJob)).canRetry){
   if(retries++>=1) throw Error(tag+' path failed')
   log('retry',tag,'path',await a.api('/v2/jobs/'+v.planningJob+'/retry',{}))
  }
  return v
 },x=>x.status==='PATH_REVIEW')
 await advance(a.api,p.projectId,'path',tag)
 await advance(a.api,p.projectId,'plan',tag)
 const dayId=(await a.api(root)).dayId
 const day=await a.api('/v2/days/'+dayId)
 const units=[]
 for(const u of day.units){
  const url='/v2/units/'+u.unitId
  const job=await a.api(url+'/prepare',{requestId:id(),projectId:p.projectId})
  let tries=0
  await wait(async()=>{
   const x=await a.api('/v2/jobs/'+job.jobId)
   if(x.canRetry&&tries++<1){
    log('retry',tag,'lesson',u.title)
    await a.api('/v2/jobs/'+job.jobId+'/retry',{})
    return {}
   }
   return x
  },x=>x.state==='READY')
  const detail=await a.api(url)
  units.push({title:u.title,blocks:(detail.blocks||[]).map(b=>[b.type,b.body?.text||''])})
 }
 const summary={tag,dayTitle:day.title,objective:day.objective,unitTitles:units.map(u=>u.title),elapsedMs:Date.now()-start}
 log('caseDone',summary,units)
 return summary
}

const mathCases=[1,2,3].map(i=>['math-'+i,'新建小学数学项目，已会10以内加减法，今天1天共20分钟，无资料，想掌握20以内退位减法十几减几的破十法步骤与小棒图，直接生成待审画像。'])
const olsCases=[1,2].map(i=>['ols-'+i,'新建计量经济学项目，会基础代数，今天1天共20分钟，无资料，想掌握一元线性回归的残差定义、有符号方向与残差平方和计算，直接生成待审画像。'])

const results=[]
for(const batch of [mathCases,olsCases]){
 const settled=await Promise.allSettled(batch.map(([tag,prompt])=>runCase(tag,prompt)))
 for(let i=0;i<settled.length;i++){
  const s=settled[i]
  if(s.status==='fulfilled') results.push({ok:true,...s.value})
  else {
   log('caseError',batch[i][0],s.reason?.message||String(s.reason))
   results.push({ok:false,tag:batch[i][0],error:s.reason?.message||String(s.reason)})
  }
 }
}
log('summary',results)
