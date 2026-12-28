<template>
 <view v-if="showPanel || error || busy" class="project-step">
   <view v-if="showPanel" class="panel">
    <text class="title">{{project.title}}</text>
    <template v-if="project.pending">
     <text>第 {{step}} / 3 步 · {{label}}待确认</text>
     <view class="primary" @click="review">核对{{label}} →</view>
    </template>
    <template v-else-if="project.status==='MATERIALS'">
     <text>画像已确认。选择已解析的资料，或直接规划。</text>
     <view class="row" v-for="f in materials" :key="f.id" @click="toggle(f)">
      {{selected.includes(f.id)?'☑':'☐'}} {{f.title || f.fileName}} · {{f.status==='READY'?'可选':f.failureCode==='REVIEW_REQUIRED'?'核对原页 ›':f.status==='FAILED'?'解析失败，点击重试':'解析中'}}
     </view>
     <view v-if="check" class="panel">
      <text>核对第 {{check.page}} 页识别结果</text>
      <image :src="check.preview" mode="widthFix" style="width:100%" @click="previewCheck"/>
      <textarea v-for="(v,i) in texts" :key="i" v-model="texts[i]" auto-height maxlength="12000" style="width:100%;border-bottom:1px solid #eee"/>
      <view class="link" @click="confirmPage">确认本页文字</view>
     </view>
     <text v-if="!office" class="hint">本机暂不支持 Office 文件转换，课件可先导出为 PDF。</text>
     <view class="actions"><text class="link" @click="upload">上传资料</text><text class="link" @click="files">刷新解析状态</text></view>
     <view class="primary" @click="design">{{selected.length?'用所选资料生成路径':'无资料，直接生成路径'}}</view>
    </template>
    <template v-else-if="building">
     <text>{{project.status==='PLANNING'?'正在编排每日单元':'正在设计学习路径'}}，可以稍后从学习页继续。</text>
     <text v-if="failed" class="link" @click="retry">重新生成</text><text v-else class="link" @click="refresh">刷新进度</text>
    </template>
    <view v-else-if="project.status==='ACTIVE'" class="primary" @click="openProject(project)">查看学习安排 →</view>
    <text v-if="intentHint" class="hint">{{intentHint}}</text>

   </view>
   <text v-if="busy" class="hint">正在同步学习项目…</text>
   <view class="hint error" v-if="error">{{error}} <text class="link" @click="refresh">刷新</text></view>
 </view>
</template>
<script setup>
import {ref,computed,onMounted,onUnmounted,nextTick} from 'vue'
import request from '@/api/request.js'
import {getProject,retryJob} from '@/api/v2/index.js'
import {getAgentMaterial,getMaterialCapabilities,retryAgentMaterial,listAgentMaterials,uploadAgentMaterial} from '@/api/developer.js'
import {openReview,openProject} from '@/utils/nav.js'
const props=defineProps({entry:Object})
const emit=defineEmits(['messages','scroll','ready'])
const failed=ref(null)
const project=ref(null),busy=ref(false),error=ref('')
const materials=ref([]),selected=ref([]),office=ref(false),check=ref(null),texts=ref([])
const step=computed(()=>['profile','path','plan'].indexOf(project.value?.pending?.kind)+1)
const label=computed(()=>['','学习画像','学习路径','每日计划'][step.value])
const intentHint=computed(()=>({
 profile_update:'请在下方输入希望调整的学习画像内容，星图将基于当前版本生成更新草稿。',
 path_update:'请在下方输入希望调整的学习路径或阶段要求，星图将基于当前版本重新规划。',
 daily_plan_update:'请在下方输入希望调整的每日计划或时间安排，已完成进度将保留。'
}[props.entry?.intentMode]||''))
const building=computed(()=>['DESIGNING','PLANNING'].includes(project.value?.status))
const isUnitAsk=computed(()=>props.entry?.intent==='ask_unit' && Boolean(props.entry?.unitId))
const showPanel=computed(()=> Boolean(project.value?.pending || building.value || ['MATERIALS','ACTIVE'].includes(project.value?.status)))
let pid='',sid='',timer,alive=true,attempt,jobIds=[],polls=0
const key=()=> 'ui-'+Date.now()+'-'+Math.random().toString(36).slice(2)
async function call(url,data,method='GET'){
 const r=await request({url,data,method,header:{'X-Xingtu-Version':'2'},cache:false,timeout:150000,hideToast:true})
 return r.data
}
function bottom(){nextTick(()=>{if(alive)emit('scroll')})}
async function run(fn){
 if(busy.value)return
 busy.value=true;error.value=''
 try{await fn()}catch(e){error.value=e.message||'暂时无法连接星图，请重试'}
 finally{busy.value=false;if(alive)bottom()}
}
async function reload(){
 clearTimeout(timer)
 if(!pid)return
 failed.value=null
 const p=await getProject(pid)
 if(!alive)return
 project.value=p
 if(!isUnitAsk.value) sid=sid||p.sessionId
 if(p.status==='MATERIALS')await loadFiles()
 if(building.value){
  for(const id of (p.planningJob?[p.planningJob]:jobIds)){
   const job=await call('/v2/jobs/'+encodeURIComponent(id))
   if(job.canRetry){failed.value=id;throw Error('内容未通过核验或生成失败，可重新生成。')}
  }
  if(alive && polls++<150)timer=setTimeout(refresh,2500)
  else error.value='生成时间较长，请稍后刷新。'
 }else{polls=0;jobIds=[]}
}
function refresh(){return run(reload)}
function retry(){run(async()=>{await retryJob(failed.value);polls=0;await reload()})}
async function send(content){
 if(!content || busy.value)throw Error('请稍候，正在同步学习项目')
 clearTimeout(timer)
 error.value=''
 if(!attempt||attempt.content!==content){
  const body={content,requestId:key(),...(pid?{projectId:pid}:{}),...(sid?{sessionId:sid}:{})}
  if(isUnitAsk.value){
   const e=props.entry||{}
   const ctx={projectId:pid,unitId:e.unitId}
   if(e.dayId)ctx.dayId=e.dayId
   if(e.unitRev!==undefined&&e.unitRev!==null&&e.unitRev!=='')ctx.unitRev=e.unitRev
   if(e.blockId)ctx.blockId=e.blockId
   if(e.selectedCell)ctx.selectedCell=e.selectedCell
   if(e.quote)ctx.quote=e.quote
   body.contextRef=ctx
   if(project.value?.version!==undefined&&project.value?.version!==null)body.expectedVersion=Number(project.value.version)
  }
  attempt=body
 }
 const result=await call('/chat/send',attempt,'POST')
 attempt=null
 if(!alive)return
 pid=result.projectId||pid
 sid=result.sessionId||sid
 jobIds=result.jobIds||[]
 await refresh()
 return result
}
function review(){const d=project.value.pending;openReview({projectId:pid,draftId:d.draftId,kind:d.kind})}
async function loadFiles(){
 const [items,caps]=await Promise.all([listAgentMaterials(),getMaterialCapabilities()])
 office.value=!!caps.data.officeRendererConfigured
 materials.value=items.data.records||[]
 selected.value=selected.value.filter(id=>materials.value.some(m=>m.id===id&&m.status==='READY'))
}
function files(){run(loadFiles)}
async function readPage(id){
 const {data}=await getAgentMaterial(id)
 const page=data.pageProgress?.REVIEW?.[0]
 if(!page){await retryAgentMaterial(id);await loadFiles();return}
 const detail=await call('/agent/materials/'+encodeURIComponent(id)+'/pages/'+page)
 texts.value=detail.regions.map(r=>r.text)
 check.value={...detail,page}
}
function confirmPage(){
 run(async()=>{
  const {sourceId,page,fileRev,reviewId}=check.value
  await call('/agent/materials/'+encodeURIComponent(sourceId)+'/pages/'+page,{fileRev,reviewId,texts:texts.value},'PUT')
  check.value=null;await readPage(sourceId)
 })
}
function toggle(f){
 if(f.status==='FAILED')return run(async()=>{
  if(f.failureCode==='REVIEW_REQUIRED')await readPage(f.id)
  else{await retryAgentMaterial(f.id);await loadFiles()}
 })
 if(f.status!=='READY'||busy.value)return
 selected.value=selected.value.includes(f.id)?selected.value.filter(x=>x!==f.id):[...selected.value,f.id]
}
function previewCheck(){if(check.value?.preview)uni.previewImage({urls:[check.value.preview]})}
function upload(){
 if(busy.value)return
 const choose=uni.chooseFile||uni.chooseImage
 choose({count:1,success:r=>run(async()=>{
  const file=r.tempFiles?.[0]
  const path=r.tempFilePaths?.[0]||file?.path
  await uploadAgentMaterial({file:typeof File!=='undefined'&&file instanceof File?file:undefined,filePath:path})
  await loadFiles()
 }),fail:e=>{if(!String(e.errMsg).includes('cancel'))error.value='选择文件失败，请重试'}})
}
function design(){
 run(async()=>{
  const sources=await Promise.all(selected.value.map(async(id,i)=>{
   const f=materials.value.find(x=>x.id===id)
   const {data}=await getAgentMaterial(id)
   if(!data.fileRev||f?.status!=='READY'||data.status!=='READY')throw Error('资料版本已变化，请重新选择')
   return {sourceId:id,fileRev:data.fileRev,role:'primary',priority:i+1}
  }))
  const result=await call('/v2/projects/'+encodeURIComponent(pid)+'/materials',{requestId:key(),expectedVersion:project.value.version,materials:sources,designPath:true},'PUT')
  jobIds=result.jobIds||[]
  await reload()
 })
}
onMounted(async()=>{
 const entry=props.entry||{}
 pid=entry.projectId||''
 sid=entry.sessionId||''
 if(pid||sid)await run(async()=>{
  await reload()
  const turns=sid?await call('/chat/messages',{sessionId:sid}):[]
  if(alive)emit('messages',{sid,turns})
 })
 if(alive)emit('ready')
})
onUnmounted(()=>{alive=false;clearTimeout(timer)})
defineExpose({refresh,send,busy})
</script>
<style scoped>
.project-step{max-width:760px;margin:0 auto;padding:0 32rpx 32rpx;font-size:28rpx;line-height:1.65;overflow-wrap:anywhere;color:var(--a3-text-main,#202942)}
.panel{display:flex;flex-direction:column;gap:18rpx;padding:24rpx 28rpx;background:rgba(255,255,255,.94);border:1px solid var(--a3-border-light,#e3e7f1);border-radius:28rpx;box-shadow:var(--a3-shadow-card)}
.title{font-size:32rpx;font-weight:650}
.row{padding:14rpx 0;border-bottom:1px solid #edf0f7}
.actions{display:flex;justify-content:space-between}
.link{color:var(--a3-primary,#475cb7)}
.primary{padding:16rpx 26rpx;color:white;background:var(--a3-primary,#1a1a1a);border-radius:22rpx;text-align:center;font-weight:600}
.hint{display:block;margin-top:16rpx;color:#6c7790}.error{color:#a53828}
</style>
