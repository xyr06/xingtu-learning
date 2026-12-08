// D10 受限中继（真实供应商的唯一受控入口）。
//
// 继承 D9 的两处硬边界（按批准范围拦截每次请求；额度台账只分配一份预算），D10 只加一件事：
//
//  3) **受控型号目录** `GET /v1/<provider>/models`
//     - 只回本次批准的那一个型号（外加供应商名与批准用途），不是「把上游目录原样透传」；
//     - 供应商不匹配 → 403 PROVIDER_NOT_APPROVED；缺 Authorization → 401 AUTH_MISSING；
//       未写供应商范围（直接 GET /models）→ 400 PROVIDER_SCOPE_REQUIRED；
//     - **目录查询不转上游、不占额度**（只记 catalogRequests 审计计数，不动 attemptCount/预算）；
//     - 短生成（`POST /v1/<provider>/chat/completions`）照旧走额度台账：预留 → 检查上限 → 落盘，
//       失败与限流也各计一次尝试。因此「测试连接」= 1 次目录查询（免费）+ 1 次短生成（计 1 次尝试）。
//
// 用法（离线自检，不需要网络与真实 Key）：
//   node d10-budget-relay.mjs --self-test
//
// 用法（真实模式，需批准）：
//   D10_APPROVAL_ID=... D10_PROVIDER=deepseek D10_UPSTREAM=https://api.deepseek.com/chat/completions \
//   D10_MODEL=... D10_API_KEY=... D10_MAX_REQUESTS=4 D10_COST_CEILING_MICROS=1000000 \
//   D10_RESERVED_PER_REQUEST_MICROS=250000 D10_STATE_FILE=... D10_PORT=19389 \
//   node d10-budget-relay.mjs --execute-approved
//
// 控制面：
//   GET  /relay/health        存活 + 版本
//   GET  /relay/state         批准标识、版本、额度状态、目录口径（脱敏，不含 Key）
//   POST /relay/shutdown      优雅停止（自检与回滚用）
import { createServer } from 'node:http';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import crypto from 'node:crypto';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const DELIVERY = path.resolve(HERE, '..');

/** 候选与版本标识：启动器据此核对「候选 / 中继 / 启动器」是同一版。 */
export const CANDIDATE_ID = 'D10-1';
export const RELAY_VERSION = 'd10-relay-1.0.0';
const SCHEMA_VERSION = 3;
/** 批准的供应商范围；不在其中的供应商不得出现在请求路径上。 */
const APPROVED_PROVIDERS = new Set(['deepseek', 'qwen-long', 'qwen-vl']);
const MAX_ATTEMPT_LOG = 200;
/** 计费口径（写进 /relay/state 与交付文档，代码与文档必须一致）。 */
export const BILLING = Object.freeze({
  catalogPath: '/v1/<provider>/models',
  catalogBilled: false,
  catalogNote: '目录查询不转发上游、不占用请求次数与费用额度，只记审计计数',
  generationPath: '/v1/<provider>/chat/completions',
  generationBilled: true,
  generationNote: '生成（含短生成 / 连接测试）每次转发预留一份 reservedPerRequest，失败与限流同样计数'
});

/** 严格解析正整数上限：空值、非数值、非整数、0 与负数全部视为无效。 */
const parseLimit = (name, raw) => {
  if (raw === undefined || raw === null || String(raw).trim() === '') {
    throw new Error(`${name} 不能为空`);
  }
  const text = String(raw).trim();
  if (!/^\d+$/.test(text)) {
    throw new Error(`${name} 必须是正整数，实际是 "${text}"`);
  }
  const value = Number(text);
  if (!Number.isSafeInteger(value) || value <= 0) {
    throw new Error(`${name} 必须是正整数，实际是 "${text}"`);
  }
  return value;
};

/** 键排序后的稳定序列化：批准指纹与校验和都依赖它，保证跨进程一致。 */
export const stableStringify = (value) => {
  if (Array.isArray(value)) return `[${value.map(stableStringify).join(',')}]`;
  if (value && typeof value === 'object') {
    const entries = Object.keys(value).sort().map((key) => `${JSON.stringify(key)}:${stableStringify(value[key])}`);
    return `{${entries.join(',')}}`;
  }
  return JSON.stringify(value === undefined ? null : value);
};

const sha256 = (text) => crypto.createHash('sha256').update(text).digest('hex');

/** 读取批准参数。D10 的环境变量前缀是 D10_；同时兼容 D9_ 前缀（独立验收仍可能用旧变量名）。 */
const readEnv = (env, name) => {
  const current = env[`D10_${name}`];
  if (current !== undefined && String(current).trim() !== '') return current;
  const legacy = env[`D9_${name}`];
  return legacy === undefined ? undefined : legacy;
};

export const parseApproval = (env, options = {}) => {
  const approvalId = String(readEnv(env, 'APPROVAL_ID') || '').trim();
  if (!approvalId) throw new Error('D10_APPROVAL_ID 不能为空（必须是可以追溯的批准编号）');
  const purpose = String(readEnv(env, 'PURPOSE') || '').trim();
  if (!purpose) throw new Error('D10_PURPOSE 不能为空（必须写明获准用途）');
  const provider = String(readEnv(env, 'PROVIDER') || '').trim();
  if (!provider) throw new Error('D10_PROVIDER 不能为空（必须写明供应商）');
  if (!APPROVED_PROVIDERS.has(provider)) {
    throw new Error(`D10_PROVIDER 不在批准范围内：${provider}（可用：${[...APPROVED_PROVIDERS].join(' / ')}）`);
  }
  const upstream = String(readEnv(env, 'UPSTREAM') || '').trim();
  if (!upstream) throw new Error('D10_UPSTREAM 不能为空（必须写明批准的目标地址）');
  let url;
  try { url = new URL(upstream); } catch { throw new Error(`D10_UPSTREAM 不是合法 URL：${upstream}`); }
  if (!['https:', 'http:'].includes(url.protocol)) throw new Error('D10_UPSTREAM 必须是 http(s) 地址');
  if (url.username || url.password) throw new Error('D10_UPSTREAM 不能内嵌凭据');
  const model = String(readEnv(env, 'MODEL') || '').trim();
  if (!model) throw new Error('D10_MODEL 不能为空（必须写明模型）');
  const apiKey = String(readEnv(env, 'API_KEY') || '').trim();
  if (!apiKey) throw new Error('D10_API_KEY 不能为空');
  const maxRequests = parseLimit('D10_MAX_REQUESTS', readEnv(env, 'MAX_REQUESTS'));
  const costCeiling = parseLimit('D10_COST_CEILING_MICROS', readEnv(env, 'COST_CEILING_MICROS'));
  const reservedPerRequest = parseLimit('D10_RESERVED_PER_REQUEST_MICROS', readEnv(env, 'RESERVED_PER_REQUEST_MICROS'));
  if (reservedPerRequest > costCeiling) {
    throw new Error(`单次预留 ${reservedPerRequest} 超过费用上限 ${costCeiling}，批准参数不成立`);
  }
  const allowInsecure = options.allowInsecureUpstream
    || String(readEnv(env, 'ALLOW_INSECURE_UPSTREAM') || '') === '1';
  // 目标地址的形状永远校验；只有「必须 https」这一条对显式声明的回环替身豁免。
  if (!url.pathname.endsWith('/chat/completions')) {
    throw new Error(`D10_UPSTREAM 必须指向 /chat/completions，实际是 ${url.pathname}`);
  }
  if (!allowInsecure && url.protocol !== 'https:') {
    throw new Error('D10_UPSTREAM 必须是 https 地址（回环替身请显式设置 D10_ALLOW_INSECURE_UPSTREAM=1）');
  }
  const maxByCost = Math.floor(costCeiling / reservedPerRequest);
  const approval = {
    approvalId, purpose, provider, upstream: url.toString(), model, apiKey,
    maxRequests, costCeiling, reservedPerRequest, maxByCost,
    effectiveMaxRequests: Math.min(maxRequests, maxByCost)
  };
  approval.fingerprint = sha256(stableStringify({
    approvalId: approval.approvalId,
    purpose: approval.purpose,
    provider: approval.provider,
    upstream: approval.upstream,
    model: approval.model,
    maxRequests: approval.maxRequests,
    costCeiling: approval.costCeiling,
    reservedPerRequest: approval.reservedPerRequest
  }));
  return approval;
};

/** 台账级错误：带可读原因码，全部映射为「拒绝启动」或「拒绝该请求」。 */
export class LedgerError extends Error {
  constructor(code, message) {
    super(message);
    this.code = code;
  }
}

export const limitConfig = (env) => ({
  lockTimeoutMs: Number(env.D10_LOCK_TIMEOUT_MS || env.D9_LOCK_TIMEOUT_MS || 8000),
  lockStaleMs: Number(env.D10_LOCK_STALE_MS || env.D9_LOCK_STALE_MS || 10000)
});

const pidAlive = (pid) => {
  if (!Number.isInteger(pid) || pid <= 0) return false;
  try {
    process.kill(pid, 0);
    return true;
  } catch (error) {
    return error.code === 'EPERM';
  }
};

export const lockDirFor = (stateFile) => `${stateFile}.lock`;

const readLockOwner = (lockDir) => {
  try {
    return JSON.parse(fs.readFileSync(path.join(lockDir, 'owner.json'), 'utf8'));
  } catch {
    return null;
  }
};

/** 原子 mkdir 锁 + 持有者存活判定：进程崩溃留下的锁会在持有者消失或超过 staleMs 后被回收。 */
const acquireLock = ({ stateFile, writerId, timeoutMs, staleMs, stats }) => {
  const lockDir = lockDirFor(stateFile);
  fs.mkdirSync(path.dirname(lockDir), { recursive: true });
  const deadline = Date.now() + timeoutMs;
  for (;;) {
    try {
      fs.mkdirSync(lockDir);
      fs.writeFileSync(path.join(lockDir, 'owner.json'), `${JSON.stringify({
        writerId, pid: process.pid, host: os.hostname(), at: new Date().toISOString()
      })}\n`);
      return lockDir;
    } catch (error) {
      if (error.code !== 'EEXIST') throw error;
      const owner = readLockOwner(lockDir);
      let ageMs = Number.POSITIVE_INFINITY;
      try { ageMs = Date.now() - fs.statSync(lockDir).mtimeMs; } catch { /* 锁刚被释放 */ }
      const sameHost = Boolean(owner) && owner.host === os.hostname();
      const ownerGone = sameHost && !pidAlive(owner.pid);
      const tooOld = ageMs > staleMs;
      if (ownerGone || tooOld) {
        // 回收：先原子改名占位再删除，避免两个进程同时清理同一把锁。
        const graveyard = `${lockDir}.stale.${process.pid}.${Date.now()}`;
        try {
          fs.renameSync(lockDir, graveyard);
          fs.rmSync(graveyard, { recursive: true, force: true });
          if (stats) stats.stolen += 1;
        } catch { /* 别的进程已经回收，继续抢 */ }
        continue;
      }
      if (Date.now() >= deadline) {
        throw new LedgerError('ledger_locked',
          `额度台账被另一进程持有超过 ${timeoutMs}ms（持有者 ${owner?.writerId || '?'} pid=${owner?.pid || '?'}），`
          + '拒绝在不确定状态下扣减额度');
      }
      // 同步小睡，保持「检查并预留」在单线程里是原子的。
      Atomics.wait(new Int32Array(new SharedArrayBuffer(4)), 0, 0, 15);
    }
  }
};

const releaseLock = (lockDir) => {
  try { fs.unlinkSync(path.join(lockDir, 'owner.json')); } catch { /* 已被回收 */ }
  try { fs.rmdirSync(lockDir); } catch {
    try { fs.rmSync(lockDir, { recursive: true, force: true }); } catch { /* 下次按过期回收 */ }
  }
};

const emptyState = (approval) => ({
  schemaVersion: SCHEMA_VERSION,
  candidateId: CANDIDATE_ID,
  relayVersion: RELAY_VERSION,
  approval: {
    approvalId: approval.approvalId,
    purpose: approval.purpose,
    provider: approval.provider,
    model: approval.model,
    upstreamHost: new URL(approval.upstream).host,
    fingerprint: approval.fingerprint,
    maxRequests: approval.maxRequests,
    costCeiling: approval.costCeiling,
    reservedPerRequest: approval.reservedPerRequest,
    effectiveMaxRequests: approval.effectiveMaxRequests
  },
  generation: 0,
  attemptCount: 0,
  deniedCount: 0,
  reservedMicros: 0,
  denialReasons: {},
  policyDenials: [],
  providers: {},
  attempts: [],
  writers: {},
  // D10：目录查询不占额度，但仍留审计计数，便于证明「目录 ≠ 消费」。
  catalog: { requests: 0, denied: 0, models: [], lastAt: null, billed: false },
  createdAt: new Date().toISOString(),
  updatedAt: new Date().toISOString()
});

const checksumOf = (state) => {
  const clone = { ...state };
  delete clone.checksum;
  return sha256(stableStringify(clone));
};

export const readState = (stateFile, approval) => {
  if (!stateFile || !fs.existsSync(stateFile)) return emptyState(approval);
  const raw = fs.readFileSync(stateFile, 'utf8');
  let parsed;
  try {
    parsed = JSON.parse(raw);
  } catch (error) {
    throw new LedgerError('ledger_corrupt', `额度台账不是合法 JSON（${stateFile}），拒绝启动：${error.message}`);
  }
  if (parsed.checksum !== checksumOf(parsed)) {
    throw new LedgerError('ledger_corrupt',
      `额度台账校验和不匹配（${stateFile}），说明文件被截断或外部改写，拒绝启动以免额度被重置`);
  }
  if (parsed.schemaVersion !== SCHEMA_VERSION) {
    throw new LedgerError('ledger_schema',
      `额度台账结构版本 ${parsed.schemaVersion} 与中继 ${SCHEMA_VERSION} 不一致，拒绝启动`);
  }
  if (parsed.approval?.approvalId !== approval.approvalId) {
    throw new LedgerError('approval_mismatch',
      `额度台账的批准编号 ${parsed.approval?.approvalId} 与本次 ${approval.approvalId} 不一致，`
      + '拒绝启动（防止跨批准复用或重置）');
  }
  if (parsed.approval?.fingerprint !== approval.fingerprint) {
    const ledger = parsed.approval || {};
    const diffs = [];
    if (ledger.provider !== approval.provider) diffs.push(`供应商 ${ledger.provider} != ${approval.provider}`);
    if (ledger.model !== approval.model) diffs.push(`模型 ${ledger.model} != ${approval.model}`);
    if (ledger.upstreamHost !== new URL(approval.upstream).host) {
      diffs.push(`上游 ${ledger.upstreamHost} != ${new URL(approval.upstream).host}`);
    }
    if (Number(ledger.maxRequests) !== Number(approval.maxRequests)) {
      diffs.push(`请求上限 ${ledger.maxRequests} != ${approval.maxRequests}`);
    }
    if (Number(ledger.costCeiling) !== Number(approval.costCeiling)) {
      diffs.push(`费用上限 ${ledger.costCeiling} != ${approval.costCeiling}`);
    }
    if (Number(ledger.reservedPerRequest) !== Number(approval.reservedPerRequest)) {
      diffs.push(`单次预留 ${ledger.reservedPerRequest} != ${approval.reservedPerRequest}`);
    }
    if (!diffs.length) diffs.push('批准用途不一致');
    throw new LedgerError('approval_params_changed',
      `同一批准编号 ${approval.approvalId} 的批准参数与台账不一致（${diffs.join('；')}），拒绝启动：`
      + '额度不能因为改参数而被重新分配');
  }
  return parsed;
};

const writeState = (stateFile, state) => {
  state.generation = (state.generation || 0) + 1;
  state.updatedAt = new Date().toISOString();
  state.checksum = checksumOf(state);
  const tmp = `${stateFile}.tmp.${process.pid}.${Date.now()}`;
  fs.mkdirSync(path.dirname(stateFile), { recursive: true });
  fs.writeFileSync(tmp, `${JSON.stringify(state, null, 2)}\n`);
  fs.renameSync(tmp, stateFile);
  return state;
};

/** 在跨进程锁内读-改-写：任何决策都基于磁盘上的最新额度。 */
const withState = ({ stateFile, approval, writerId, limits, stats }, mutate) => {
  const lockDir = acquireLock({
    stateFile, writerId, timeoutMs: limits.lockTimeoutMs, staleMs: limits.lockStaleMs, stats
  });
  try {
    const state = readState(stateFile, approval);
    const result = mutate(state);
    if (result?.mutated) writeState(stateFile, state);
    return result;
  } finally {
    releaseLock(lockDir);
  }
};

const touchWriter = (state, writerId) => {
  const writer = state.writers[writerId]
    || { pid: process.pid, host: os.hostname(), attempts: 0, denials: 0, firstSeen: new Date().toISOString() };
  writer.pid = process.pid;
  writer.host = os.hostname();
  writer.lastSeen = new Date().toISOString();
  state.writers[writerId] = writer;
  return writer;
};

/** 预留一次尝试（检查 + 扣减 + 落盘，全程持锁；跨进程原子）。 */
export const reserveAttempt = ({ stateFile, approval, writerId, limits, stats, provider, model, kind }) =>
  withState({ stateFile, approval, writerId, limits, stats }, (state) => {
    const writer = touchWriter(state, writerId);
    const bucket = state.providers[provider] || { attempts: 0, denied: 0, reservedMicros: 0, models: [] };
    const reason = state.attemptCount >= approval.effectiveMaxRequests ? 'max_requests'
      : state.reservedMicros + approval.reservedPerRequest > approval.costCeiling ? 'cost_ceiling'
        : null;
    if (reason) {
      state.deniedCount += 1;
      state.denialReasons[reason] = (state.denialReasons[reason] || 0) + 1;
      bucket.denied += 1;
      state.providers[provider] = bucket;
      writer.denials += 1;
      return { ok: false, reason, mutated: true, state };
    }
    state.attemptCount += 1;
    state.reservedMicros += approval.reservedPerRequest;
    bucket.attempts += 1;
    bucket.reservedMicros += approval.reservedPerRequest;
    if (model && !bucket.models.includes(model)) bucket.models.push(model);
    state.providers[provider] = bucket;
    writer.attempts += 1;
    const entry = {
      seq: state.attemptCount,
      kind: kind || 'chat',
      provider,
      model,
      reservedMicros: approval.reservedPerRequest,
      status: 'sent',
      writerId,
      pid: process.pid,
      at: new Date().toISOString()
    };
    state.attempts.push(entry);
    if (state.attempts.length > MAX_ATTEMPT_LOG) {
      state.attempts.splice(0, state.attempts.length - MAX_ATTEMPT_LOG);
    }
    return { ok: true, entry, mutated: true, state };
  });

/** 策略拒绝（模型/供应商不在批准范围）：不计尝试、不动预算，但要留审计记录。 */
const recordPolicyDenial = ({ stateFile, approval, writerId, limits, stats }, reason, detail) =>
  withState({ stateFile, approval, writerId, limits, stats }, (state) => {
    const writer = touchWriter(state, writerId);
    state.deniedCount += 1;
    state.denialReasons[reason] = (state.denialReasons[reason] || 0) + 1;
    writer.denials += 1;
    if (!state.catalog) state.catalog = { requests: 0, denied: 0, models: [], lastAt: null, billed: false };
    state.catalog.denied = (state.catalog.denied || 0) + 1;
    if (!Array.isArray(state.policyDenials)) state.policyDenials = [];
    state.policyDenials.push({
      at: new Date().toISOString(),
      reason,
      detail: String(detail || '').slice(0, 160),
      pid: process.pid
    });
    if (state.policyDenials.length > 100) {
      state.policyDenials.splice(0, state.policyDenials.length - 100);
    }
    return { mutated: true, state };
  });

/** 目录查询成功：只记审计计数，**不动 attemptCount 与 reservedMicros**。 */
const recordCatalogHit = ({ stateFile, approval, writerId, limits, stats }, model) =>
  withState({ stateFile, approval, writerId, limits, stats }, (state) => {
    touchWriter(state, writerId);
    if (!state.catalog) state.catalog = { requests: 0, denied: 0, models: [], lastAt: null, billed: false };
    state.catalog.requests = (state.catalog.requests || 0) + 1;
    state.catalog.lastAt = new Date().toISOString();
    state.catalog.billed = false;
    if (model && !state.catalog.models.includes(model)) state.catalog.models.push(model);
    return { mutated: true, state };
  });

const readBody = async (request, limitBytes) => {
  let text = '';
  for await (const chunk of request) {
    text += chunk;
    if (text.length > limitBytes) return { tooLarge: true, text: '' };
  }
  return { tooLarge: false, text };
};

const json = (response, status, payload, extraHeaders = {}) => {
  response.writeHead(status, { 'content-type': 'application/json; charset=utf-8', ...extraHeaders });
  response.end(JSON.stringify(payload));
};

export const relayHeaders = (approval) => ({
  'x-d10-relay-version': RELAY_VERSION,
  'x-d10-candidate-id': CANDIDATE_ID,
  'x-d10-approval-id': approval.approvalId,
  // 独立验收脚本仍可能读 D9 头名，两个都发，值一致。
  'x-d9-relay-version': RELAY_VERSION,
  'x-d9-candidate-id': CANDIDATE_ID,
  'x-d9-approval-id': approval.approvalId
});

/** 只有「批准的那一个型号」出现在目录里；不是把上游目录原样透传。 */
const catalogPayload = (approval) => ({
  object: 'list',
  data: [{
    id: approval.model,
    object: 'model',
    owned_by: approval.provider,
    purpose: approval.purpose,
    approved: true,
    billing: 'catalog-query-free'
  }],
  candidateId: CANDIDATE_ID,
  relayVersion: RELAY_VERSION,
  approvalId: approval.approvalId,
  provider: approval.provider,
  purpose: approval.purpose,
  scope: {
    provider: approval.provider,
    models: [approval.model],
    note: '目录只列出本次批准范围内的型号；其他型号的生成请求会被 403 拒绝，上游到达数保持 0'
  },
  billing: {
    catalog: { billed: BILLING.catalogBilled, note: BILLING.catalogNote },
    generation: {
      billed: BILLING.generationBilled,
      reservedPerRequestMicros: approval.reservedPerRequest,
      note: BILLING.generationNote
    }
  }
});

const providerFromPath = (pathname) => {
  const scoped = /^\/v1\/([A-Za-z0-9._-]+)\/chat\/completions$/.exec(pathname);
  if (scoped) return { provider: scoped[1].toLowerCase(), scoped: true };
  if (pathname === '/chat/completions') return { provider: null, scoped: false };
  return { provider: null, scoped: false, unknown: true };
};

const catalogProviderFromPath = (pathname) => {
  const scoped = /^\/v1\/([A-Za-z0-9._-]+)\/models\/?$/.exec(pathname);
  if (scoped) return { provider: scoped[1].toLowerCase(), scoped: true };
  return null;
};

export const startRelay = ({ approval, stateFile, port, writerId, limits, stats, forward, onRecord }) => {
  const relayStats = stats || { stolen: 0 };
  const server = createServer(async (request, response) => {
    try {
      const pathname = (request.url || '').split('?')[0];
      if (request.method === 'GET' && pathname === '/relay/health') {
        return json(response, 200, { ok: true, relayVersion: RELAY_VERSION, candidateId: CANDIDATE_ID, port });
      }
      if (request.method === 'GET' && pathname === '/relay/state') {
        let state;
        try {
          state = readState(stateFile, approval);
        } catch (error) {
          return json(response, 503, { error: { code: error.code || 'ledger_unreadable', message: error.message } });
        }
        return json(response, 200, {
          relayVersion: RELAY_VERSION,
          candidateId: CANDIDATE_ID,
          approvalId: approval.approvalId,
          purpose: approval.purpose,
          provider: approval.provider,
          model: approval.model,
          upstreamHost: new URL(approval.upstream).host,
          approvalFingerprint: approval.fingerprint,
          limits: {
            maxRequests: approval.maxRequests,
            effectiveMaxRequests: approval.effectiveMaxRequests,
            costCeilingMicros: approval.costCeiling,
            reservedPerRequestMicros: approval.reservedPerRequest
          },
          catalog: {
            path: BILLING.catalogPath,
            approvedModels: [approval.model],
            provider: approval.provider,
            purpose: approval.purpose,
            billed: BILLING.catalogBilled,
            note: BILLING.catalogNote,
            requests: state.catalog?.requests || 0,
            denied: state.catalog?.denied || 0
          },
          billing: BILLING,
          state,
          lock: { dir: lockDirFor(stateFile), owner: readLockOwner(lockDirFor(stateFile)), stolen: relayStats.stolen },
          pid: process.pid,
          writerId
        });
      }
      if (request.method === 'POST' && pathname === '/relay/shutdown') {
        json(response, 200, { stopping: true });
        server.close(() => process.exit(0));
        return;
      }

      // —————————— 受控型号目录 ——————————
      if (request.method === 'GET' && pathname === '/models') {
        return json(response, 400, {
          error: {
            code: 'PROVIDER_SCOPE_REQUIRED',
            message: '目录查询必须写明供应商范围：GET /v1/<provider>/models；本次批准供应商 '
              + `${approval.provider}，请求未进入上游，也未占用额度`,
            approvedProvider: approval.provider,
            approvedModels: [approval.model]
          }
        }, relayHeaders(approval));
      }
      const catalogScope = request.method === 'GET' ? catalogProviderFromPath(pathname) : null;
      if (catalogScope) {
        if (catalogScope.provider !== approval.provider) {
          recordPolicyDenial({ stateFile, approval, writerId, limits, stats: relayStats },
            'catalog_provider_not_approved', `${catalogScope.provider} != ${approval.provider}`);
          return json(response, 403, {
            error: {
              code: 'PROVIDER_NOT_APPROVED',
              message: `目录请求的供应商 ${catalogScope.provider} 不在本次批准范围内`
                + `（批准供应商：${approval.provider}）；未返回任何型号，上游到达数 0`,
              approvedProvider: approval.provider,
              approvedModels: [approval.model]
            }
          }, relayHeaders(approval));
        }
        const authorization = String(request.headers.authorization || '').trim();
        const token = authorization.toLowerCase().startsWith('bearer ') ? authorization.slice(7).trim() : '';
        if (!token) {
          recordPolicyDenial({ stateFile, approval, writerId, limits, stats: relayStats },
            'catalog_auth_missing', `authorization="${authorization.slice(0, 16)}"`);
          return json(response, 401, {
            error: {
              code: 'AUTH_MISSING',
              message: '目录请求缺少 Authorization: Bearer <key>；未返回型号，上游到达数 0，额度未扣减',
              approvedProvider: approval.provider,
              approvedModels: [approval.model]
            }
          }, relayHeaders(approval));
        }
        recordCatalogHit({ stateFile, approval, writerId, limits, stats: relayStats }, approval.model);
        if (onRecord) onRecord(readState(stateFile, approval), { catalog: approval.model });
        return json(response, 200, catalogPayload(approval), {
          ...relayHeaders(approval),
          'x-d10-catalog': 'approved-only',
          'x-d10-billing': 'catalog-free'
        });
      }

      const scoped = providerFromPath(pathname);
      if (request.method !== 'POST' || scoped.unknown) {
        response.writeHead(404, relayHeaders(approval)).end();
        return;
      }
      // —— 供应商校验：请求路径上的供应商必须与批准供应商一致 ——
      if (scoped.scoped && scoped.provider !== approval.provider) {
        recordPolicyDenial({ stateFile, approval, writerId, limits, stats: relayStats },
          'provider_not_approved', `${scoped.provider} != ${approval.provider}`);
        return json(response, 403, {
          error: {
            code: 'PROVIDER_NOT_APPROVED',
            message: `供应商 ${scoped.provider} 不在本次批准范围内（批准供应商：${approval.provider}）；请求未转发，上游到达数 0`,
            approvedProvider: approval.provider
          }
        }, relayHeaders(approval));
      }
      const body = await readBody(request, 350_000);
      if (body.tooLarge) {
        json(response, 413, { error: { code: 'REQUEST_TOO_LARGE', message: '请求体超过 350KB，未转发' } },
          relayHeaders(approval));
        return;
      }
      let input;
      try {
        input = JSON.parse(body.text || '{}');
      } catch {
        return json(response, 400, {
          error: { code: 'REQUEST_NOT_JSON', message: '请求体不是合法 JSON；请求未转发，上游到达数 0' }
        }, relayHeaders(approval));
      }
      // —— 模型校验：缺失即拒、不符即拒，且都在预留之前 ——
      const requestedModel = typeof input.model === 'string' ? input.model.trim() : '';
      if (!requestedModel) {
        recordPolicyDenial({ stateFile, approval, writerId, limits, stats: relayStats }, 'model_missing', 'no model field');
        return json(response, 400, {
          error: {
            code: 'MODEL_MISSING',
            message: `请求缺少 model 字段，本次批准只允许模型 ${approval.model}；请求未转发，上游到达数 0`,
            approvedModel: approval.model
          }
        }, relayHeaders(approval));
      }
      if (requestedModel !== approval.model) {
        recordPolicyDenial({ stateFile, approval, writerId, limits, stats: relayStats },
          'model_not_approved', requestedModel);
        return json(response, 403, {
          error: {
            code: 'MODEL_NOT_APPROVED',
            message: `模型 ${requestedModel} 不在本次批准范围内（批准模型：${approval.model}）；请求未转发，上游到达数 0`,
            approvedModel: approval.model
          }
        }, relayHeaders(approval));
      }
      // —— 预留额度（跨进程原子）——
      const reserved = reserveAttempt({
        stateFile, approval, writerId, limits, stats: relayStats,
        provider: approval.provider, model: requestedModel,
        kind: scoped.scoped ? `chat:${approval.provider}` : 'chat'
      });
      if (!reserved.ok) {
        if (onRecord) onRecord(reserved.state, { denied: reserved.reason });
        return json(response, 429, {
          error: {
            code: 'BUDGET_EXCEEDED',
            reason: reserved.reason,
            message: reserved.reason === 'max_requests'
              ? `已达批准请求上限 ${approval.effectiveMaxRequests} 次，本次请求未转发`
              : `已达批准费用上限 ${approval.costCeiling} 微元，本次请求未转发`,
            attempts: reserved.state.attemptCount,
            maxRequests: approval.effectiveMaxRequests,
            reservedMicros: reserved.state.reservedMicros,
            costCeilingMicros: approval.costCeiling
          }
        }, relayHeaders(approval));
      }
      const entry = reserved.entry;
      // —— 目标地址与实发模型：只用批准参数，转发体里强制改写为批准模型 ——
      const forwardBody = { ...input, model: approval.model };
      const result = await forward({ input: forwardBody, approval, entry });
      const settled = withState({ stateFile, approval, writerId, limits, stats: relayStats }, (state) => {
        const stored = state.attempts.find((item) => item.seq === entry.seq);
        if (stored) {
          stored.status = result.transportError ? 'transport_error' : String(result.status);
          stored.upstreamStatus = result.status;
        }
        return { mutated: true, state };
      });
      if (onRecord) onRecord(settled.state, { attempt: entry });
      const headers = { ...relayHeaders(approval), 'x-d10-request-seq': String(entry.seq) };
      if (result.transportError) {
        response.writeHead(502, headers).end();
        return;
      }
      response.writeHead(result.status, { 'content-type': 'application/json; charset=utf-8', ...headers })
        .end(result.body);
    } catch (error) {
      if (!response.headersSent) {
        json(response, 500, {
          error: {
            code: error instanceof LedgerError ? error.code : 'RELAY_ERROR',
            message: String(error.message || error)
          }
        });
      }
    }
  });
  return new Promise((resolve) => server.listen(port, '127.0.0.1', () => resolve(server)));
};

export const forwardToUpstream = async ({ input, approval, entry }) => {
  try {
    const vendor = await fetch(approval.upstream, {
      method: 'POST',
      redirect: 'error',
      headers: { Authorization: `Bearer ${approval.apiKey}`, 'content-type': 'application/json' },
      body: JSON.stringify(input),
      signal: AbortSignal.timeout(60_000)
    });
    const text = await vendor.text();
    entry.upstreamStatus = vendor.status;
    return { status: vendor.status, body: text };
  } catch (error) {
    entry.transportErrorSample = String(error).slice(0, 160);
    return { transportError: true };
  }
};

// ============================ 离线自检 ============================

const runSelfTest = async () => {
  const checks = [];
  const evidenceDir = path.join(DELIVERY, '06-证据/额度');
  fs.mkdirSync(evidenceDir, { recursive: true });
  const stateFile = path.join(evidenceDir, 'd10-selftest-ledger.json');
  for (const stale of [stateFile, lockDirFor(stateFile)]) fs.rmSync(stale, { recursive: true, force: true });

  // 上游替身：可切换 200 / 500 / 429，并统计真实到达数。
  let upstreamMode = 'ok';
  let upstreamHits = 0;
  const upstreamSeen = [];
  const upstream = createServer(async (request, response) => {
    upstreamHits += 1;
    let raw = '';
    for await (const chunk of request) raw += chunk;
    upstreamSeen.push({ path: request.url, body: raw.slice(0, 200), at: new Date().toISOString() });
    if (upstreamMode === 'fail') { response.writeHead(500).end('{}'); return; }
    if (upstreamMode === 'limited') { response.writeHead(429).end('{"error":"rate_limit"}'); return; }
    response.writeHead(200, { 'content-type': 'application/json' })
      .end(JSON.stringify({ usage: { total_tokens: 3 } }));
  });
  await new Promise((resolve) => upstream.listen(0, '127.0.0.1', () => resolve()));
  const upstreamPort = upstream.address().port;

  const baseEnv = (overrides = {}) => ({
    D10_APPROVAL_ID: 'SELFTEST-D10-0001',
    D10_PURPOSE: '离线自检：批准范围拦截、受控目录与跨进程额度预留',
    D10_PROVIDER: 'deepseek',
    D10_UPSTREAM: `http://127.0.0.1:${upstreamPort}/chat/completions`,
    D10_MODEL: 'deepseek-flash',
    D10_API_KEY: 'local-only-placeholder',
    D10_MAX_REQUESTS: '3',
    D10_COST_CEILING_MICROS: '1000',
    D10_RESERVED_PER_REQUEST_MICROS: '100',
    D10_ALLOW_INSECURE_UPSTREAM: '1',
    ...overrides
  });
  const approvalFor = (env) => parseApproval(env, { allowInsecureUpstream: true });
  const limits = { lockTimeoutMs: 8000, lockStaleMs: 10000 };

  // 1) 参数校验：这些都必须拒绝启动
  const invalidCases = [
    ['空费用上限', { D10_COST_CEILING_MICROS: '' }],
    ['非数值费用上限', { D10_COST_CEILING_MICROS: 'not-a-number' }],
    ['零值请求数', { D10_MAX_REQUESTS: '0' }],
    ['负数单次预留', { D10_RESERVED_PER_REQUEST_MICROS: '-5' }],
    ['小数请求数', { D10_MAX_REQUESTS: '2.5' }],
    ['上限小于单次预留', { D10_COST_CEILING_MICROS: '50', D10_RESERVED_PER_REQUEST_MICROS: '100' }],
    ['缺批准编号', { D10_APPROVAL_ID: '' }],
    ['缺用途', { D10_PURPOSE: '' }],
    ['缺供应商', { D10_PROVIDER: '' }],
    ['供应商不在批准范围', { D10_PROVIDER: 'openai' }],
    ['缺模型', { D10_MODEL: '' }],
    ['缺上游地址', { D10_UPSTREAM: '' }],
    ['上游不是 /chat/completions', { D10_UPSTREAM: 'http://127.0.0.1:1/v1/foo' }]
  ];
  for (const [name, overrides] of invalidCases) {
    let rejected = false;
    let message = '';
    try { approvalFor(baseEnv(overrides)); } catch (error) { rejected = true; message = error.message; }
    checks.push({ case: `参数校验-${name}`, expected: '拒绝启动', rejected, message, pass: rejected });
  }
  {
    let rejected = false;
    let message = '';
    try {
      parseApproval(baseEnv({
        D10_ALLOW_INSECURE_UPSTREAM: '',
        D10_UPSTREAM: 'http://example.com/chat/completions'
      }));
    } catch (error) { rejected = true; message = error.message; }
    checks.push({ case: '参数校验-正式模式要求 https 上游', expected: '拒绝启动', rejected, message, pass: rejected });
  }

  // 2) 并发预留：上限 3 次，发 6 个并发
  const approval = approvalFor(baseEnv());
  const writerId = `selftest-${process.pid}`;
  const server = await startRelay({ approval, stateFile, port: 0, writerId, limits, forward: forwardToUpstream });
  const port = server.address().port;
  const send = (options = {}) => {
    const model = 'model' in options ? options.model : approval.model;
    const target = options.path || `/v1/${approval.provider}/chat/completions`;
    const payload = model === null ? { messages: [{ role: 'user', content: 'ping' }] }
      : { model, messages: [{ role: 'user', content: 'ping' }] };
    const headers = { 'content-type': 'application/json' };
    if (options.authorization !== undefined) headers.authorization = options.authorization;
    else headers.authorization = `Bearer ${approval.apiKey}`;
    return fetch(`http://127.0.0.1:${port}${target}`, {
      method: 'POST', headers, body: JSON.stringify(payload)
    }).then(async (result) => ({ status: result.status, body: await result.text() }));
  };

  // 3) 受控目录：只回批准型号、不占额度、错误供应商/缺授权被拒
  const catalog = (options = {}) => {
    const target = options.path || `/v1/${approval.provider}/models`;
    const headers = {};
    if (options.authorization !== undefined) headers.authorization = options.authorization;
    else headers.authorization = `Bearer ${approval.apiKey}`;
    return fetch(`http://127.0.0.1:${port}${target}`, { method: 'GET', headers })
      .then(async (result) => ({ status: result.status, body: await result.text(), headers: result.headers }));
  };
  {
    const hitsBefore = upstreamHits;
    const result = await catalog();
    let body = {};
    try { body = JSON.parse(result.body); } catch { /* 忽略 */ }
    const ids = Array.isArray(body.data) ? body.data.map((row) => row.id) : [];
    checks.push({
      case: '受控目录-只列批准型号',
      expected: `200、data 只有 ${approval.model}、上游到达 0、catalogBilled=false`,
      status: result.status,
      ids,
      provider: body.provider,
      purpose: body.purpose,
      catalogHeader: result.headers.get('x-d10-catalog'),
      billingHeader: result.headers.get('x-d10-billing'),
      upstreamDelta: upstreamHits - hitsBefore,
      pass: result.status === 200 && ids.length === 1 && ids[0] === approval.model
        && body.provider === approval.provider && body.purpose === approval.purpose
        && body.billing?.catalog?.billed === false
        && result.headers.get('x-d10-catalog') === 'approved-only'
        && result.headers.get('x-d10-billing') === 'catalog-free'
        && upstreamHits - hitsBefore === 0
    });
  }
  {
    const before = readState(stateFile, approval);
    for (let index = 0; index < 5; index += 1) await catalog();
    const after = readState(stateFile, approval);
    checks.push({
      case: '受控目录-不占额度（连查 5 次）',
      expected: 'attemptCount/reservedMicros 不变，catalog.requests 增加 5',
      attemptCount: [before.attemptCount, after.attemptCount],
      reservedMicros: [before.reservedMicros, after.reservedMicros],
      catalogRequests: after.catalog.requests,
      pass: after.attemptCount === before.attemptCount && after.reservedMicros === before.reservedMicros
        && after.catalog.requests - (before.catalog.requests || 0) === 5
        && after.catalog.billed === false
    });
  }
  {
    const hitsBefore = upstreamHits;
    const result = await catalog({ path: '/v1/qwen-long/models' });
    let body = {};
    try { body = JSON.parse(result.body); } catch { /* 忽略 */ }
    checks.push({
      case: '受控目录-错误供应商被拒',
      expected: '403 PROVIDER_NOT_APPROVED、无型号、上游到达 0',
      status: result.status,
      code: body?.error?.code,
      upstreamDelta: upstreamHits - hitsBefore,
      pass: result.status === 403 && body?.error?.code === 'PROVIDER_NOT_APPROVED'
        && upstreamHits - hitsBefore === 0
    });
  }
  {
    const hitsBefore = upstreamHits;
    const result = await catalog({ authorization: '' });
    let body = {};
    try { body = JSON.parse(result.body); } catch { /* 忽略 */ }
    checks.push({
      case: '受控目录-缺授权被拒',
      expected: '401 AUTH_MISSING、上游到达 0',
      status: result.status,
      code: body?.error?.code,
      upstreamDelta: upstreamHits - hitsBefore,
      pass: result.status === 401 && body?.error?.code === 'AUTH_MISSING' && upstreamHits - hitsBefore === 0
    });
  }
  {
    const result = await catalog({ path: '/models' });
    let body = {};
    try { body = JSON.parse(result.body); } catch { /* 忽略 */ }
    checks.push({
      case: '受控目录-未写供应商范围被拒',
      expected: '400 PROVIDER_SCOPE_REQUIRED',
      status: result.status,
      code: body?.error?.code,
      pass: result.status === 400 && body?.error?.code === 'PROVIDER_SCOPE_REQUIRED'
    });
  }

  // 4) 短生成（连接测试用的 4 token 请求）也计一次尝试
  {
    const before = readState(stateFile, approval);
    const hitsBefore = upstreamHits;
    const result = await fetch(`http://127.0.0.1:${port}/v1/${approval.provider}/chat/completions`, {
      method: 'POST',
      headers: { 'content-type': 'application/json', authorization: `Bearer ${approval.apiKey}` },
      body: JSON.stringify({
        model: approval.model, stream: false, max_tokens: 4,
        messages: [{ role: 'user', content: 'Reply OK.' }]
      })
    }).then(async (response) => ({ status: response.status, body: await response.text(), hits: upstreamHits }));
    const after = readState(stateFile, approval);
    checks.push({
      case: '短生成-计一次尝试（max_tokens=4）',
      expected: '200、attemptCount+1、reservedMicros+100、上游到达 1',
      status: result.status,
      attemptCount: after.attemptCount,
      reservedMicros: after.reservedMicros,
      upstreamDelta: result.hits - hitsBefore,
      pass: result.status === 200 && after.attemptCount === before.attemptCount + 1
        && after.reservedMicros === before.reservedMicros + approval.reservedPerRequest
        && result.hits - hitsBefore === 1
    });
  }

  // 5) 并发预留：剩余额度只有 2 次（上限 3，短生成已用 1），发 6 个并发
  {
    const stateBefore = readState(stateFile, approval);
    const remaining = approval.effectiveMaxRequests - stateBefore.attemptCount;
    const hitsBeforeConcurrent = upstreamHits;
    const concurrent = (await Promise.all(Array.from({ length: 6 }, () => send())))
      .map((item) => item.status).sort();
    const concurrentOk = concurrent.filter((status) => status === 200).length;
    const concurrentDenied = concurrent.filter((status) => status === 429).length;
    checks.push({
      case: `并发 6 请求 / 剩余额度 ${remaining} 次（上限 ${approval.effectiveMaxRequests}，短生成已用 ${stateBefore.attemptCount} 次）`,
      expected: `${remaining}×200 + ${6 - remaining}×429，上游到达 ${remaining}`,
      statuses: concurrent,
      remaining,
      upstreamDelta: upstreamHits - hitsBeforeConcurrent,
      pass: concurrentOk === remaining && concurrentDenied === 6 - remaining
        && upstreamHits - hitsBeforeConcurrent === remaining
    });
  }

  // 6) 超限：额度用完后目录仍然可查，生成一律 429
  {
    const hitsBefore = upstreamHits;
    const catalogAfterLimit = await catalog();
    const denied = await send();
    let body = {};
    try { body = JSON.parse(denied.body); } catch { /* 忽略 */ }
    checks.push({
      case: '超限-目录仍可查、生成 429 且不转发',
      expected: 'catalog 200 + 生成 429 BUDGET_EXCEEDED、上游到达 0',
      catalogStatus: catalogAfterLimit.status,
      generationStatus: denied.status,
      code: body?.error?.code,
      upstreamDelta: upstreamHits - hitsBefore,
      pass: catalogAfterLimit.status === 200 && denied.status === 429
        && body?.error?.code === 'BUDGET_EXCEEDED' && upstreamHits - hitsBefore === 0
    });
  }

  // 7) 未批准模型 / 缺模型 / 未批准供应商：都必须拒绝且上游到达数不变
  await new Promise((resolve) => server.close(resolve));
  const stateFile2 = path.join(evidenceDir, 'd10-selftest-failures.json');
  for (const stale of [stateFile2, lockDirFor(stateFile2)]) fs.rmSync(stale, { recursive: true, force: true });
  const approval2 = approvalFor(baseEnv({ D10_APPROVAL_ID: 'SELFTEST-D10-0002', D10_MAX_REQUESTS: '5' }));
  const server2 = await startRelay({
    approval: approval2, stateFile: stateFile2, port: 0, writerId, limits, forward: forwardToUpstream
  });
  const port2 = server2.address().port;
  const send2 = (options = {}) => {
    const model = 'model' in options ? options.model : approval2.model;
    const payload = model === null ? { messages: [] } : { model, messages: [] };
    return fetch(`http://127.0.0.1:${port2}${options.path || `/v1/${approval2.provider}/chat/completions`}`, {
      method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify(payload)
    }).then(async (result) => ({ status: result.status, body: await result.text() }));
  };
  for (const [name, options] of [
    ['未批准模型', { model: 'gpt-4o-unapproved' }],
    ['请求缺少 model', { model: null }],
    ['未批准供应商路径', { path: '/v1/qwen-long/chat/completions' }]
  ]) {
    const before = upstreamHits;
    const result = await send2(options);
    let body = {};
    try { body = JSON.parse(result.body); } catch { /* 忽略 */ }
    checks.push({
      case: `按批准范围拦截-${name}`,
      expected: '4xx 且上游到达 0',
      status: result.status,
      code: body?.error?.code,
      message: body?.error?.message,
      upstreamDelta: upstreamHits - before,
      pass: result.status >= 400 && result.status < 500 && upstreamHits - before === 0
    });
  }
  {
    const state = readState(stateFile2, approval2);
    checks.push({
      case: '策略拒绝写入审计台账（不计尝试、不动预算）',
      expected: 'denialReasons 含 model_missing/model_not_approved/provider_not_approved，attemptCount=0',
      denialReasons: state.denialReasons,
      attemptCount: state.attemptCount,
      reservedMicros: state.reservedMicros,
      pass: (state.denialReasons.model_not_approved || 0) >= 1
        && (state.denialReasons.model_missing || 0) >= 1
        && (state.denialReasons.provider_not_approved || 0) >= 1
        && state.attemptCount === 0
        && state.reservedMicros === 0
    });
  }

  // 8) 失败与限流也各计一次尝试
  {
    const hitsBeforeFailures = upstreamHits;
    upstreamMode = 'fail';
    const failStatus = (await send2()).status;
    upstreamMode = 'limited';
    const limitedStatus = (await send2()).status;
    upstreamMode = 'ok';
    const okStatus = (await send2()).status;
    const stateAfterFailures = readState(stateFile2, approval2);
    checks.push({
      case: '上游 500 / 429 / 200 都计一次尝试',
      expected: '500,429,200 且 attemptCount=3、reservedMicros=300、上游到达 3',
      statuses: { failStatus, limitedStatus, okStatus },
      upstreamDelta: upstreamHits - hitsBeforeFailures,
      attemptCount: stateAfterFailures.attemptCount,
      reservedMicros: stateAfterFailures.reservedMicros,
      pass: failStatus === 500 && limitedStatus === 429 && okStatus === 200
        && stateAfterFailures.attemptCount === 3 && stateAfterFailures.reservedMicros === 300
        && upstreamHits - hitsBeforeFailures === 3
    });
  }
  await new Promise((resolve) => server2.close(resolve));

  // 9) 重启后额度不重置（同一磁盘台账重新打开），目录仍免费
  const server3 = await startRelay({
    approval: approval2, stateFile: stateFile2, port: 0, writerId, limits, forward: forwardToUpstream
  });
  {
    const port3 = server3.address().port;
    const stateBefore = readState(stateFile2, approval2);
    const catalogAfterRestart = await fetch(`http://127.0.0.1:${port3}/v1/deepseek/models`, {
      method: 'GET', headers: { authorization: `Bearer ${approval2.apiKey}` }
    }).then(async (result) => ({ status: result.status, body: await result.text() })).catch(() => ({ status: 'error' }));
    const stateMid = readState(stateFile2, approval2);
    const afterRestart = await fetch(`http://127.0.0.1:${port3}/v1/deepseek/chat/completions`, {
      method: 'POST', headers: { 'content-type': 'application/json' },
      body: JSON.stringify({ model: approval2.model, messages: [] })
    }).then((result) => result.status).catch(() => 'error');
    const stateAfter = readState(stateFile2, approval2);
    checks.push({
      case: '重启后从磁盘台账继续（不归零）+ 目录仍免费',
      expected: '目录 200 且不增 attemptCount；生成仍可用剩余 2 次（本次 200）',
      catalogStatus: catalogAfterRestart.status,
      attemptAfterCatalog: stateMid.attemptCount,
      attemptBefore: stateBefore.attemptCount,
      statusAfterRestart: afterRestart,
      attemptAfter: stateAfter.attemptCount,
      pass: catalogAfterRestart.status === 200 && stateMid.attemptCount === stateBefore.attemptCount
        && afterRestart === 200 && stateAfter.attemptCount === stateBefore.attemptCount + 1
    });
  }
  await new Promise((resolve) => server3.close(resolve));

  // 10) 同一批准编号：改预算、改模型、换批准编号、损坏台账都必须拒绝启动
  const expectStartRejected = (name, mutate) => {
    const file = path.join(evidenceDir, `d10-selftest-reuse-${checks.length}.json`);
    fs.copyFileSync(stateFile2, file);
    let rejected = false;
    let message = '';
    try {
      const candidateApproval = approvalFor(mutate());
      readState(file, candidateApproval);
      reserveAttempt({
        stateFile: file, approval: candidateApproval, writerId, limits,
        provider: candidateApproval.provider, model: candidateApproval.model
      });
    } catch (error) {
      rejected = true;
      message = error.message;
    }
    checks.push({ case: name, expected: '拒绝启动', rejected, message, pass: rejected });
  };
  expectStartRejected('同一批准编号改预算 → 拒绝启动',
    () => baseEnv({ D10_APPROVAL_ID: 'SELFTEST-D10-0002', D10_MAX_REQUESTS: '99' }));
  expectStartRejected('同一批准编号改模型 → 拒绝启动',
    () => baseEnv({ D10_APPROVAL_ID: 'SELFTEST-D10-0002', D10_MODEL: 'deepseek-reasoner' }));
  expectStartRejected('同一批准编号改用途 → 拒绝启动',
    () => baseEnv({ D10_APPROVAL_ID: 'SELFTEST-D10-0002', D10_PURPOSE: '另一个没批准过的用途' }));
  expectStartRejected('换批准编号 → 拒绝复用旧台账',
    () => baseEnv({ D10_APPROVAL_ID: 'SELFTEST-D10-0003' }));
  {
    const file = path.join(evidenceDir, 'd10-selftest-corrupt.json');
    fs.writeFileSync(file, '{"attemptCount": 0, "truncated');
    let rejected = false;
    let message = '';
    try { readState(file, approval2); } catch (error) { rejected = true; message = error.message; }
    checks.push({
      case: '损坏台账（截断 JSON）→ 拒绝启动', expected: '拒绝启动', rejected, message, pass: rejected
    });
  }
  {
    const file = path.join(evidenceDir, 'd10-selftest-tampered.json');
    const tampered = JSON.parse(fs.readFileSync(stateFile2, 'utf8'));
    tampered.attemptCount = 0;
    tampered.reservedMicros = 0;
    fs.writeFileSync(file, JSON.stringify(tampered, null, 2));
    let rejected = false;
    let message = '';
    try { readState(file, approval2); } catch (error) { rejected = true; message = error.message; }
    checks.push({
      case: '外部改写台账（校验和不符）→ 拒绝启动', expected: '拒绝启动', rejected, message, pass: rejected
    });
  }

  // 11) 持锁进程消失后锁可被回收（锁层面证据；进程级见 verify-d10-ledger-multiprocess.ps1）
  {
    const orphanLock = lockDirFor(stateFile2);
    fs.mkdirSync(orphanLock, { recursive: true });
    fs.writeFileSync(path.join(orphanLock, 'owner.json'), JSON.stringify({
      writerId: 'ghost-writer', pid: 999_999, host: os.hostname(), at: new Date().toISOString()
    }));
    const stats = { stolen: 0 };
    let recovered = false;
    let message = '';
    try {
      reserveAttempt({
        stateFile: stateFile2, approval: approval2, writerId, limits, stats,
        provider: 'deepseek', model: 'deepseek-flash'
      });
      recovered = true;
    } catch (error) {
      message = error.message;
    }
    checks.push({
      case: '持锁进程已消失 → 锁被回收并继续预留',
      expected: '回收成功（stolen>=1）',
      recovered, stolen: stats.stolen, message,
      pass: recovered && stats.stolen >= 1
    });
  }

  upstream.close();
  const failed = checks.filter((check) => check.pass !== true);
  const finalState = readState(stateFile, approval);
  const evidence = {
    generatedAt: new Date().toISOString(),
    candidateId: CANDIDATE_ID,
    relayVersion: RELAY_VERSION,
    note: '离线自检：上游为本地替身，不访问外网，不使用真实 Key。',
    billing: BILLING,
    realSupplierAttempts: 0,
    upstreamHitsTotal: upstreamHits,
    upstreamSeenSamples: upstreamSeen.slice(0, 5),
    ledgerSummary: {
      attemptCount: finalState.attemptCount,
      reservedMicros: finalState.reservedMicros,
      denialReasons: finalState.denialReasons,
      catalogRequests: finalState.catalog?.requests || 0,
      catalogBilled: false
    },
    checks,
    summary: { total: checks.length, failed: failed.length }
  };
  const out = path.join(evidenceDir, 'd10-relay-selftest.json');
  fs.writeFileSync(out, `${JSON.stringify(evidence, null, 2)}\n`);
  console.log(`self-test checks=${checks.length} failed=${failed.length} → ${out}`);
  for (const check of checks) console.log(`  ${JSON.stringify(check).slice(0, 220)}`);
  if (failed.length) process.exitCode = 1;
};

const main = async () => {
  if (process.argv.includes('--self-test')) {
    await runSelfTest();
    return;
  }
  if (!process.argv.includes('--execute-approved')) {
    console.error('用法：node d10-budget-relay.mjs --self-test（离线自检）或 --execute-approved（需批准）');
    process.exit(2);
    return;
  }
  let approval;
  try {
    approval = parseApproval(process.env);
  } catch (error) {
    console.error(`批准参数无效，拒绝启动：${error.message}`);
    process.exit(2);
    return;
  }
  const stateFile = readEnv(process.env, 'STATE_FILE')
    || path.join(DELIVERY, '06-证据/额度', `approved-ledger-${approval.approvalId}.json`);
  const limits = limitConfig(process.env);
  try {
    readState(stateFile, approval);
  } catch (error) {
    console.error(`额度台账不可用，拒绝启动：${error.message}`);
    process.exit(2);
    return;
  }
  const writerId = readEnv(process.env, 'WRITER_ID') || `${os.hostname()}#${process.pid}`;
  const port = Number(readEnv(process.env, 'PORT') || 19389);
  const stats = { stolen: 0 };
  await startRelay({ approval, stateFile, port, writerId, limits, stats, forward: forwardToUpstream });
  console.log(`D10 受限中继 ${RELAY_VERSION} http://127.0.0.1:${port} 批准=${approval.approvalId} 供应商=${approval.provider} 模型=${approval.model}`);
  console.log(`上限：请求 ${approval.effectiveMaxRequests} 次（批准 ${approval.maxRequests}）/ 费用 ${approval.costCeiling}（单次预留 ${approval.reservedPerRequest}）`);
  console.log(`目录：GET /v1/${approval.provider}/models 只列 ${approval.model}，不占额度（catalogBilled=false）`);
  console.log(`台账：${stateFile}（跨进程锁：${lockDirFor(stateFile)}）`);
  console.log(`写入者：${writerId}`);
};

main().catch((error) => {
  console.error('RELAY FAILED', error);
  process.exit(2);
});
