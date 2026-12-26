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
const pid=await init(a,'新建会计学项目。我零基础，第一天学习用日常交易判断现金与库存是否为资产，第二天练习区分存货和应付款。今天起连续两天每天30分钟，无资料，用小店生活场景教我，直接生成待审画像。')
const day=await activate(a,pid),dayId=day.dayId,root='/v2/projects/'+pid,unitId=day.units[0].unitId
const report=()=>api(root+'/report?scope=day&dayId='+dayId)
log('empty',await report())
const now=Date.now()
for(const [l,r] of [[300,120],[180,60]]){
 const event={kind:'EXTERNAL_TIME',dayId,projectId:pid,eventId:id(),payload:{start:new Date(now-l*1000).toISOString(),end:new Date(now-r*1000).toISOString()}}
 await api('/v2/study-events',event)
 await api('/v2/study-events',event)
}
await a.login()
const spent=await api('/v2/days/'+dayId)
log('time',spent.minutesDone,spent.intervals,(await api('/v2/projects')).items[0].updateTime,spent.timezone)
assert.equal(spent.minutesDone,4)
const sessions=await api('/chat/sessions?projectId='+pid)
const project=await api(root)
log('clock',spent.secondsDone,project.timezone,(await api('/v2/projects')).items[0].timezone,sessions.map(s=>[s.timezone,s.updatedAt]))
assert.equal(spent.secondsDone,240)
assert.ok(sessions.length && sessions.every(s=>s.timezone===project.timezone && s.updatedAt.endsWith('Z')))
const history=[]
for(let i=0;i<6;i++){
 const exam=i===5,body={projectId:pid,dayId,scope:exam?'day':'unit',requestId:id(),...exam?{}:{unitId,questionType:'single'}}
 if(exam)for(const u of day.units)for(const kind of ['START_UNIT','COMPLETE_UNIT'])await api('/v2/study-events',{kind,dayId,projectId:pid,unitId:u.unitId,eventId:id()})
 let q
 for(let k=0;k<2;k++){
   const start=Date.now()
   try{q=await api('/v2/practices',body);log('created',i,k,Date.now()-start,body,q);break}
   catch(e){log('failure',i,k,e.message,Date.now()-start)}
 }
 if(!q)continue
 assert.equal(q.practiceId,(await api('/v2/practices',body)).practiceId)
 assert.ok(!JSON.stringify(q).includes('expectedAnswer'))
 const path='/v2/practices/'+q.practiceId
 if(i===1){
  const req={requestId:id()}
  const hint=await api(path+'/hints',req)
  assert.deepEqual(hint,await api(path+'/hints',req))
  await a.login()
  const read=await api(path)
  assert.equal(read.hintHistory[0].text,hint.text)
  log('hints',hint,read.hintHistory,read.mode)
 }
 if(exam)await api(path+'/hints',{requestId:id()},'POST',[403])
 const answers=q.questions.map(x=>x.questionType==='single'?x.options[i===0?1:0].key:x.questionType==='multiple'?[x.options[0].key]:x.questionType==='fill'?Array(x.slotCount).fill('0'):null)
 await api(path+'/answers',{requestId:id(),answers})
 await a.login()
 assert.deepEqual((await api(path)).answers,answers)
 const req={requestId:id(),answers}
 let result=await api(path+'/submit',req)
 assert.equal((await api(path+'/submit',req)).revision,result.revision)
 for(let retry=1;result.gradingStatus==='REVIEW_PENDING'&&retry<=2;retry++){
   log('pending',i,retry,result)
   result=await api(path+'/submit',{requestId:id(),practiceRevision:result.practiceRevision})
 }
 assert.equal(result.state,'GRADED')
 history.push({path,answers,score:result.score})
 log('grade',i,req,result)
}
await a.login()
for(const h of history){const x=await api(h.path);assert.deepEqual(x.answers,h.answers);assert.equal(x.result.score,h.score)}
log('history',history.length,(await api('/v2/units/'+unitId)).practiceHistory)
const r=await report()
log('report',r)
for(const e of r.evidence){
 const q=await api('/v2/practices/'+e.instance)
 assert.equal(q.questions[e.questionIndex].questionId,e.questionId)
 assert.equal(q.result.results[e.questionIndex].questionId,e.questionId)
}
const next=(await api(root+'/calendar')).days[1]
const readNext=()=>api('/v2/days/'+next.dayId)
log('next',await readNext())
if(r.adjustments.length){
 const delta=r.adjustments[0],url='/v2/adjustments/'+delta.adjustmentId+'/undo'
 const req={projectId:pid,requestId:id(),expectedVersion:r.version}
 await api(url,{...req,requestId:id(),expectedVersion:r.version-1},'POST',[409])
 const done=await api(url,req);assert.deepEqual(done,await api(url,req))
 await a.login()
 const after=await report(),d=await readNext()
 log('undo',req,done,after.reviewHistory,d)
 assert.equal(after.adjustments.length,0);assert.equal(after.reviewHistory[0].state,'UNDONE')
 assert.ok(!d.shortReview);assert.equal(d.minutesPlanned,next.minutesPlanned)
}
await b.api(root+'/report',undefined,'GET',[403,404])
await a.login();assert.deepEqual((await report()).evidence,r.evidence)
log('done',history.length,r.evidence.length)
