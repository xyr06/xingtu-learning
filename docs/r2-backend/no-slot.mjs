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
 let retries=0;const review=await wait(async()=>{const v=await api(root);if(v.status==='DESIGNING'&&(await api('/v2/jobs/'+v.planningJob)).canRetry){if(retries++)throw Error('path failed');log('retry path',await api('/v2/jobs/'+v.planningJob+'/retry',{}))};return v},x=>x.status==='PATH_REVIEW')
 await api(root+'/materials',{...body,expectedVersion:review.version,requestId:id()},'PUT',[409])
 assert.equal((await api(root)).pending.contentHash,review.pending.contentHash)
 await advance(api,pid,'path')
 await advance(api,pid,'plan')
 const dayId=(await api(root)).dayId
 return await api('/v2/days/'+dayId)
}
const a=account(),b=account(),api=a.api
await a.register();await b.register()
const pid=await init(a,'新建会计学项目。我零基础，不懂资产与负债，只需能区分资产负债和所有者权益。只有今天30分钟，无资料，用小店生活场景教我，直接生成待审画像。')
const day=await activate(a,pid),dayId=day.dayId,root='/v2/projects/'+pid,unitId=day.units[0].unitId
const report=()=>api(root+'/report?scope=day&dayId='+dayId)
log('empty',await report())

const q=await api('/v2/practices',{projectId:pid,dayId,unitId,requestId:id(),scope:'unit',questionType:'single'})
log('wrong',await api('/v2/practices/'+q.practiceId+'/submit',{answers:[null],requestId:id()}))
for(const u of day.units)for(const kind of ['START_UNIT','COMPLETE_UNIT'])await api('/v2/study-events',{kind,dayId,projectId:pid,unitId:u.unitId,eventId:id()})
await api('/v2/study-events',{kind:'SKIP_TEST',dayId,projectId:pid,eventId:id()})
await a.login()
const r=await report()
log('last',r)
assert.equal(r.reviewHistory[0].state,'NOT_APPLIED')
