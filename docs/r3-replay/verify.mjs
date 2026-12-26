// Run offline with Node, passing the path to the anonymized R3 evidence directory.
import {readFileSync} from 'node:fs'
import {join} from 'node:path'
import assert from 'node:assert/strict'
const root=process.argv[2] || '.'
const lines=file=>readFileSync(join(root,file),'utf8').replace(/^\uFEFF/,'').trim().split(/\r?\n/).map(x=>JSON.parse(x))
const rows=lines(process.argv[3] || 'live6.jsonl')
const live=new Map(rows.map(x=>[x.label,x.data]))
function finalSubmission(name){
  const series=rows.filter(x=>x.label.startsWith(name+'-'))
  assert.ok(series.length>0&&series.length<=3,name)
  const first=series[0].data
  for(const [i,{label,data}] of series.entries()){
    assert.equal(label,name+'-'+i)
    assert.equal(data.revision,first.revision+i)
    for(const key of ['answers','attachmentIds','attachmentHash']) assert.deepEqual(data[key],first[key])
    if(i===series.length-1){
      assert.equal(data.state,'GRADED')
      if(data.evidenceRows!==undefined) assert.equal(data.evidenceRows,data.answers.length)
      console.log(name,'retries',i)
      return data
    }
    assert.equal(data.state,'IN_PROGRESS')
    assert.equal(data.gradingStatus,'REVIEW_PENDING')
    assert.equal(data.canRetry,true)
    assert.equal(data.result,undefined)
    if(data.evidenceRows!==undefined) assert.equal(data.evidenceRows,0)
  }
}
const get=k=>{assert.ok(live.has(k),k);return live.get(k)}
for(const [label,score] of Object.entries({'daily-0':100,'guided-0':0,'accounting0-0':100,'accounting1-0':50,'accounting2-0':0,'python0-0':100,'python1-0':50,'python2-0':0})){
  const {state,result}=finalSubmission(label.slice(0,-2))
  assert.equal(state,'GRADED')
  assert.equal(result.score,score)
  for(const mark of result.results){
    assert.equal(new Set(mark.criteria.map(x=>x.id)).size,mark.criteria.length)
    for(const [key,field] of [['earned','rawScore'],['max','maxScore']])
      assert.equal(mark.criteria.reduce((s,x)=>s+x[key],0),mark[field])
    assert.equal(Math.floor(100*mark.rawScore/mark.maxScore),mark.score)
    assert.equal(mark.correct,mark.rawScore===mark.maxScore)
  }
}
assert.deepEqual(finalSubmission('daily').result.results.map(m=>m.score),[100,100,100])
assert.equal(get('report').evidence.filter(x=>!x.correct).length,1)
assert.equal(get('appeal').result.score,100)
assert.equal(get('corrected').evidence.length,3)
assert.equal(get('corrected').adjustments.length,0)
assert.equal(get('corrected').records.length,0)
assert.ok(get('dayAudit').issue)
const plans=lines('long2.mjs.jsonl').filter(x=>x[0]==='plan').map(x=>x[3].days)
assert.deepEqual(plans.map(x=>x.length).sort(),[14,30])
for(const days of plans){
  assert.equal(new Set(days.map(d=>d.title)).size,days.length)
  for(const d of days){
    assert.equal(d.minutesPlanned,days.length===14?15:20)
    assert.equal(d.units.reduce((s,u)=>s+u.minutes,0)+d.assessment.minutes+d.reviewMinutes,d.minutesPlanned)
  }
}
for(const round of [2,3,4,5]){
  const rows=lines('accounting'+round+'.mjs.jsonl')
  const success=rows.filter(r=>r[0]==='created')
  const failures=rows.filter(r=>r[0]==='failure')
  assert.equal(new Set(success.map(r=>r[5].practiceId)).size,success.length)
  assert.equal(rows.find(x=>x[0]==='time')[1],4)
  assert.equal(rows.find(x=>x[0]==='done')[1],success.length)
  console.log({round,first:success.filter(r=>!r[2]).length,recovered:success.filter(r=>r[2]).length,
    failedRequests:failures.length,ms:success.map(r=>r[3])})
}
console.log('R3 evidence checks passed')
