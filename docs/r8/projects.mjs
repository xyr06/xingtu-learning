import {randomInt,randomUUID as id} from 'node:crypto'
import {appendFileSync,writeFileSync} from 'node:fs'
const port=Number(process.argv[2])
if(!Number.isInteger(port)||port<1||port>65535) throw Error('local port')
const base='http://127.0.0.1:'+port,sleep=ms=>new Promise(r=>setTimeout(r,ms))
async function run(n){
 const output='target/r8-'+n+'.jsonl'
 writeFileSync(output,'')
 const log=(...items)=>appendFileSync(output,JSON.stringify([Date.now(),...items])+'\n')
 const names=process.env.XINGTU_NEW_CASES?[['白榆','鹿鸣'],['锦渡','南浦'],['桃溪','翠微'],['谷风','莲池'],['平川','冬青']][n]:[['青湖','松岭'],['青湖','松岭'],['柳湾','竹溪'],['石桥','金桂'],['云港','西岭']][n]
 const change=s=>s.replaceAll('青湖',names[0]).replaceAll('松岭',names[1]).replaceAll('实际乘客',process.env.XINGTU_NEW_CASES?'实际载客':'实际乘客').replaceAll('平方可以避免正负相抵',process.env.XINGTU_NEW_CASES?'逐项平方再相加能保留异号偏差的贡献':'平方可以避免正负相抵')
 let failed=false
 const u={mobile:'139'+randomInt(10000000,99999999),password:'Xt8'+id().slice(0,10)}
 let auth=''
 async function api(path,body,method=body?'POST':'GET'){
  const res=await fetch(base+path,{method,headers:{Token:auth,'X-Xingtu-Version':'2','Content-Type':'application/json'},body:JSON.stringify(body),signal:AbortSignal.timeout(150000)})
  const v=await res.json()
  if(v.code!==200)throw Error(path+' '+v.code)
  return v.data
 }
 const a={api,register:()=>api('/user/register',{...u,confirmPassword:u.password}),login:async()=>{const x=await api('/user/login',u);auth=x.token;return x}}
 try{
async function setup(content){
const api=a.api
const r=await api('/chat/send',{content,requestId:id()})
const projectId=r.projectId,root='/v2/projects/'+projectId
for(const kind of ['profile','path','plan']){
 let v
 for(let i=0;i<400;i++){
 v=await api(root);if(v.pending?.kind===kind)break
 if(v.planningJob&&i%8===7){const j=await api('/v2/jobs/'+v.planningJob);log("计划轮询",kind,i,j.state,j.canRetry);if(j.canRetry&&i<210){log('retry',kind,i);await api('/v2/jobs/'+v.planningJob+'/retry',{})}};if(v.status==='FAILED')throw Error(kind+' failed')
 await sleep(1500)}
 if(!v.pending)throw Error(kind+' timeout')
 log(kind,"draft");const {draftId,contentHash,version}=v.pending
 const res=await api('/agent/runs/'+draftId+'/confirm',{projectId,draftId,contentHash,expectedVersion:version,kind,requestId:id()})
 log(kind,res.status)
 if(kind==='profile')await api(root+'/materials',{requestId:id(),materials,designPath:true,expectedVersion:res.revision},'PUT')
}
return projectId}
await a.register();const {token}=await a.login()
const materials=[]
const pair=[['lake.txt','计量经济学讲义。青湖校车样本：实际乘客23人，预测乘客19人。残差等于实际值减预测值，23减19等于4，正残差表示低估。负残差表示高估。'],['hill.txt','计量经济学练习。松岭快线的实际人数为14，预测为17，残差为负3。两条线的残差分别为4和负3，残差平方和为16加9等于25。平方可以避免正负相抵。']]
if(n%2)pair.reverse()
for(const [name,original] of pair){
 const text=change(original)
 const data=new FormData();data.append('file',new Blob([text],{type:'text/plain'}),name)
 const root='/agent/materials'
 const v=await (await fetch(base+root,{method:'POST',headers:{Token:token},body:data})).json()
 log('upload',name,v.code,v.data?.id);if(v.code!==200)throw Error('upload '+v.code)
 let retryOcr=false
 for(let i=0;i<70;i++){
 await sleep(1800)
 const list=(await a.api(root)).records
 const f=list.find(x=>x.id===v.data?.id)||list.find(x=>!materials.some(m=>m.sourceId===x.id))
 if(!f||f.status==='PROCESSING')continue
 log('extract',name,f.status,f.failureCode)
 const path=root+'/'+f.id
 if(f.status==='FAILED'&&f.failureCode==='OCR_FAILED'&&!retryOcr){
  retryOcr=true
  log('ocrRetry',name,f.id)
  await a.api(path+'/retry',{})
  continue
 }
 let pg;try{pg=await a.api(path+'/pages/1')}catch(e){log('preview unavailable',name,e.message);if(f.status!=='READY')throw e;pg={}};log('page',pg.route,pg.regions?.map(x=>[x.blockType,x.text]))
 if(f.failureCode==='REVIEW_REQUIRED'&&i<15&&pg.regions?.length===1){
 await a.api(path+'/pages/1',{texts:[text],reviewId:pg.reviewId,fileRev:pg.fileRev},'PUT');await a.api(path+'/retry',{});continue}
 if(f.status!=='READY')throw Error(f.status)
 if(pg.regions?.map(x=>x.text).join('').replace(/\s/g,'')!==text.replace(/\s/g,''))throw Error('literal mismatch')
 materials.push({sourceId:f.id,fileRev:(await a.api(path)).fileRev,role:materials.length?'supplement':'primary',priority:materials.length+1});break
 }
}
if(materials.length!==2)throw Error('not ready')
const pid=await setup(change('请新建计量经济学学习画像。我只会四则运算，今天一天45分钟，目标能判断残差方向并计算残差平方和。已有青湖与松岭两份校车资料，分两个单元依次教学，举例必须引用两份资料的数字。直接生成待审画像。'))
const project=(await a.api('/v2/projects')).items.find(x=>x.projectId===pid)
const day=await a.api('/v2/days/'+project.dayId);log("day",pid,day.minutesPlanned,day.units.map(x=>[x.unitId,x.title,x.criterion]));if(day.units.length!==2||day.minutesPlanned!==45)throw Error("schedule")
for(const u of day.units){
 const path='/v2/units/'+u.unitId
 const job=await a.api(path+'/prepare',{projectId:pid,requestId:id()})
 for(let i=0;i<600;i++){
  const j=await a.api('/v2/jobs/'+job.jobId)
  if(j.state==='READY'||j.state==='STALE'||j.state==='FAILED'||i%20===0)log('job',j)
  if(j.state==='READY'||j.state==='STALE')break
  if(j.canRetry&&j.manualRetries<1)log('retry',await a.api('/v2/jobs/'+job.jobId+'/retry',{revision:j.revision,manualRetries:j.manualRetries}))
  else if(j.state==='FAILED')break
  await sleep(1800)
 }
 const blocks=(await a.api(path)).blocks
 log('unit',u.unitId,blocks)
 if(!blocks?.length||blocks.filter(b=>b.type==='practice').length!==1||
    new Set(blocks.map(b=>b.body?.materialId).filter(Boolean)).size!==2)failed=true
}
if(failed)throw Error('body')
 log('complete')
 }catch(e){log('failure',e.message.slice(0,120));process.exitCode=1}
}
await Promise.all([0,1,2,3,4].map(run))
