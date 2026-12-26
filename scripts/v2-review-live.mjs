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
const log=console.log
async function control(i){
  const a=account();await a.register()
  const send=(content,projectId)=>a.api('/chat/send',{content,projectId,requestId:id()})
  const r=await send('帮我制定法语入门计划，无截止日，时间不固定，不想回答更多问题，请你建议周期。')
  log(i,'建议',r.status,r.message?.slice(0,110))
  const p=await send('新建英语入门学习项目，零基础，目标是会打招呼，从今天起连续两天每天20分钟，直接生成待审画像。')
  assert.ok(p.projectId)
  const read=()=>a.api('/v2/projects/'+p.projectId)
  const h=(await read()).pending?.contentHash
  for(const msg of ['别取消，保留当前画像，先解释 hello 的意思。','请现在暂停整个学习项目。']){
    const t=await send(msg,p.projectId);assert.ok(h);assert.equal(h,(await read()).pending?.contentHash);assert.equal(t.status,msg.startsWith("别")?"PROFILE_REVIEW":"PAUSED");log(i,t.status,t.message?.slice(0,50),!!h&&h===(await read()).pending?.contentHash)
  }
}
async function setup(n){
  const a=account(),b=account(),api=a.api;await a.register();await b.register()
  const p=await api('/chat/send',{requestId:id(),content:n?`新建小学数学项目，零基础，目标是学会20以内整数加减法，今天起连续${n}天每天20分钟，无资料，直接生成待审画像。`:'新建会计学项目。我零基础，不懂资产与负债，只需能区分资产负债和所有者权益。今天起连续两天每天30分钟，无资料，用小店生活场景教我，直接生成待审画像。'})
  const projectId=p.projectId,root='/v2/projects/'+projectId
  log('start',p.status)
  async function wait(fn,ok){for(let i=0;i<400;i++){const x=await fn();if(ok(x))return x;if(x.canRetry||x.status==='FAILED')throw Error('job failed');await sleep(1500)}throw Error('timeout')}
  for(const kind of ['profile','path','plan']){
    const v=await wait(()=>api(root),v=>v.pending?.kind===kind)
    const {draftId,contentHash,version}=v.pending
    const d=await api(root+'/drafts/'+draftId)
    log(kind,d.phases?.map(x=>x.weightPercent),d.days?.map(x=>[x.minutes,x.units.reduce((s,u)=>s+u.minutes,0),x.assessment.minutes,x.reviewMinutes]))
    if(n&&kind==='plan'){
      assert.equal(d.days.length,n)
      for(const day of d.days){
        assert.equal(day.units.reduce((s,u)=>s+u.minutes,0)+day.assessment.minutes+day.reviewMinutes,20)
        for(const u of day.units)assert.ok(u.activities?.length&&u.criterion&&u.ordinal)
      }
      log('budget ok',n)
      if(n>2)return {}
    }
    const body={projectId,draftId,contentHash,expectedVersion:version,kind,requestId:id()},url='/agent/runs/'+draftId+'/confirm'
    const res=await api(url,body);assert.equal(res.revision,(await api(url,body)).revision)
    if(kind==='profile')await api(root+'/materials',{requestId:id(),materials:[],designPath:true,expectedVersion:res.revision},'PUT')
  }
  const dayId=(await api('/v2/projects')).items[0].dayId,day=await api('/v2/days/'+dayId),unitId=day.units[0].unitId
  const report=()=>api(root+'/report?scope=day&dayId='+dayId)
  return {a,b,api,projectId,root,dayId,day,unitId,report,wait}
}

async function live(examOnly=false){
  const {a,b,api,projectId,root,dayId,day,unitId,report,wait}=await setup()
  log('empty',(await report()).evidence.length)
  if(!examOnly) for(const u of day.units){
    const url='/v2/units/'+u.unitId,job=await api(url+'/prepare',{requestId:id(),projectId})
    await wait(()=>api('/v2/jobs/'+job.jobId),j=>j.state==='READY')
    const {blocks}=await api(url)
    log('lesson',blocks.filter(b=>b.type==='case').map(b=>[b.origin,b.body.text?.length]),blocks.some(b=>b.body.collapsed&&blocks.some(q=>q.id===b.body.checkFor)))
    for(const kind of ['START_UNIT','COMPLETE_UNIT'])await api('/v2/study-events',{kind,projectId,dayId,unitId:u.unitId,eventId:id()})
  }
  for(let i=examOnly?5:0;i<6;i++){
    const exam=i===5,body={projectId,dayId,scope:exam?'day':'unit',requestId:id(),...exam?{}:{unitId,questionType:'single'}}
    const create=()=>api('/v2/practices',body)
    let q;try{q=await create()}catch(e){log('retry',i,e.message);q=await create()}
    assert.equal(q.practiceId,(await create()).practiceId)
    const path='/v2/practices/'+q.practiceId
    log('q',i,q.questions.map(x=>[x.questionType,x.slotCount,x.prompt.slice(0,48)]))
    if(i===1){await api(path+'/hints',{requestId:id()});log('history',(await api(path)).hintHistory.length,(await api(path)).questions[0].mode)}
    const answers=q.questions.map(x=>{
      const key=x.options?.[i===0?1:0]?.key
      if(x.questionType==='multiple'&&key)return [key]
      if(x.questionType==='single')return key??null
      return null
    })
    if(exam){await api(path+'/hints',{requestId:id()},'POST',[403]);await api(path+'/answers',{requestId:id(),answers});await a.login();assert.deepEqual((await api(path)).answers,answers)}
    const post={requestId:id(),answers},res=await api(path+'/submit',post)
    assert.equal(res.score,(await api(path+'/submit',post)).score)
    log('score',res.score)
  }
  const r=await report();const next=(await api(root+'/calendar')).days[1];log('next',next.shortReview?.new?.minutes,next.minutes)
  log('evidence',r.evidence.map(e=>[e.nodeId,e.hints,e.score,e.errorType,!!e.submittedAt,!!e.questionId,e.nextStep]),r.adjustments.map(x=>[x.new.minutes,x.budgetDeltaMinutes]))
  await b.api(root+'/report',undefined,'GET',[403,404]);await a.login();assert.deepEqual((await report()).evidence,r.evidence);log('isolation refresh ok')
}

async function course(n){
  const {a,api,dayId,projectId,report}=await setup(n)
  if(n>2)return
  const req={scope:'day',projectId,dayId,requestId:id()}
  let q
  for(let i=1;i<=3;i++)try{q=await api('/v2/practices',req);log('created',i);break}catch(e){log('failed',i,e.message)}
  assert.ok(q,'未生成可跳过的测验')
  await api('/v2/practices/'+q.practiceId+'/skip',{requestId:id()})
  await a.login()
  const r=await report()
  assert.equal(r.days[0].assessment.status,'SKIPPED');assert.equal(r.evidence.length,0);log('skip',r.days[0].assessment.status,r.evidence.length,r.gradedAssessments)
}

const scenario=process.argv[2]
if(scenario==='accounting') await live()
else if(scenario==='exam') await live(true)
else if(scenario==='control') await Promise.all([1,2,3].map(control))
else if(['2','14','30'].includes(scenario)) await course(Number(scenario))
else throw Error('Specify accounting, exam, control, 2, 14 or 30')
