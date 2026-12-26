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
const prompts=['帮我新建小学数学学习画像，我会数数但不会进位，目标是学会20以内的整数加法，今天开始连续两个自然日每天20分钟，无资料，请用凑十法和小棒讲解，直接生成待审画像。','新建会计学项目。我零基础，不懂资产与负债，只需能区分资产负债和所有者权益。今天起连续两天每天30分钟，无资料，用小店生活场景教我，直接生成待审画像。','新建Python编程学习画像，已学变量和比较运算，目标是能独立用if判断整数奇偶，只有手机，今天起连续两天每天25分钟，无资料，请直接生成待审画像。']
async function subject(i){
const a=account();await a.register()
const pid=await init(a,prompts[i])
const first=await activate(a,pid);const second=(await a.api("/v2/projects/"+pid+"/calendar")).days[1];for(const day of [first,await a.api("/v2/days/"+second.dayId)]){
log('day',day)
for(const u of day.units){
 const url='/v2/units/'+u.unitId,job=await a.api(url+'/prepare',{requestId:id(),projectId:pid})
 let tries=0
 await wait(async()=>{let x=await a.api('/v2/jobs/'+job.jobId);if(x.canRetry&&tries++<1){log('retryLesson',i,u.title);await a.api('/v2/jobs/'+job.jobId+'/retry',{});return {}}return x},x=>x.state==='READY')
 const b=(await a.api(url)).blocks
 log('lesson',i,u.title,b.map(x=>[x.type,x.body.text,x.body.checkFor,x.body.collapsed]))
 assert.ok(b.some(x=>x.body.collapsed&&b.some(y=>y.id===x.body.checkFor)))
}
log('complete',i,day.units.length)}
}
await Promise.all([0,1,2].map(i=>subject(i).catch(e=>log('failed',i,e.message))))
