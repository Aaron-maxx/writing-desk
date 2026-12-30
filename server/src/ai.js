import fs from 'node:fs';
import path from 'node:path';
import { errorResponse } from './util.js';

/**
 * P2-02 AI 辅助（生成/续写/润色）。
 * 配置由主人自行在应用设置里填写（OpenAI 兼容端点 + 模型 + 密钥），密钥只保存在
 * 服务端本机 0600 文件里，不回显、不入日志、不进备份 ZIP；绝不读取/复用 dsh 的
 * 模型凭据或环境变量。未配置时如实返回未配置。
 */

export const AI_ACTIONS = ['generate', 'continue', 'polish'];
export const MAX_AI_INPUT = 50_000;

export function defaultAiConfigPath(dataDir) {
  return path.join(dataDir, 'ai-config.json');
}

function validateEndpoint(raw) {
  let url;
  try {
    url = new URL(String(raw || '').trim());
  } catch {
    throw errorResponse('validation-failed', '模型端点不是有效 URL');
  }
  if (!['http:', 'https:'].includes(url.protocol)) throw errorResponse('validation-failed', '模型端点只支持 http/https');
  if (url.username || url.password) throw errorResponse('validation-failed', '模型端点 URL 不允许包含账号密码');
  return url.toString().replace(/\/+$/, '');
}

export function loadAiConfig(configPath) {
  try {
    const raw = fs.readFileSync(configPath, 'utf8');
    const parsed = JSON.parse(raw);
    if (!parsed || typeof parsed !== 'object') return null;
    if (!parsed.endpoint || !parsed.model) return null;
    return {
      endpoint: String(parsed.endpoint),
      model: String(parsed.model),
      apiKey: String(parsed.apiKey || ''),
      updatedAt: parsed.updatedAt || null,
    };
  } catch {
    return null;
  }
}

export function saveAiConfig(configPath, { endpoint, model, apiKey }, { clearKey = false } = {}) {
  const existing = loadAiConfig(configPath) || {};
  const nextEndpoint = endpoint === undefined ? existing.endpoint : validateEndpoint(endpoint);
  const nextModel = model === undefined ? existing.model : String(model || '').trim();
  if (!nextEndpoint) throw errorResponse('validation-failed', '缺少模型端点');
  if (!nextModel) throw errorResponse('validation-failed', '缺少模型名称');
  if (nextModel.length > 120) throw errorResponse('validation-failed', '模型名称过长');
  let nextKey = existing.apiKey || '';
  if (clearKey) nextKey = '';
  else if (typeof apiKey === 'string' && apiKey.trim() !== '') nextKey = apiKey.trim();
  if (nextKey.length > 400) throw errorResponse('validation-failed', '密钥过长');
  const config = { endpoint: nextEndpoint, model: nextModel, apiKey: nextKey, updatedAt: new Date().toISOString() };
  fs.mkdirSync(path.dirname(configPath), { recursive: true, mode: 0o700 });
  const tmp = `${configPath}.tmp-${process.pid}`;
  fs.writeFileSync(tmp, JSON.stringify(config, null, 2), { mode: 0o600 });
  fs.chmodSync(tmp, 0o600);
  fs.renameSync(tmp, configPath);
  return config;
}

export function clearAiConfig(configPath) {
  try { fs.unlinkSync(configPath); return true; } catch { return false; }
}

/** 对外状态：不含密钥，不回显任何密钥片段。 */
export function aiStatus(configPath) {
  const cfg = loadAiConfig(configPath);
  if (!cfg) return { configured: false, endpoint: '', model: '', hasKey: false, updatedAt: null };
  let host = '';
  try { host = new URL(cfg.endpoint).host; } catch { host = ''; }
  return {
    configured: true,
    endpoint: cfg.endpoint,
    endpointHost: host,
    model: cfg.model,
    hasKey: Boolean(cfg.apiKey),
    updatedAt: cfg.updatedAt,
  };
}

const SYSTEM_PROMPTS = {
  continue: '你是中文小说写作助手。请紧接用户给出的正文继续写，保持人称、语气、节奏和人物设定一致；只输出续写正文，不要解释，不要重复原文。',
  polish: '你是中文小说文字编辑。请润色用户给出的文字，保持原意、情节与人物设定不变，只输出润色后的文字，不要解释。',
  generate: '你是中文小说写作助手。请根据用户的要求和上下文生成小说片段；只输出正文，不要解释。',
};

export function buildAiMessages(action, { text = '', instruction = '', context = '' } = {}) {
  if (!AI_ACTIONS.includes(action)) throw errorResponse('validation-failed', '不支持的 AI 操作');
  const input = String(text ?? '').slice(0, MAX_AI_INPUT);
  const instr = String(instruction ?? '').slice(0, 2000);
  const ctx = String(context ?? '').slice(0, MAX_AI_INPUT);
  if (action === 'generate' && !instr.trim()) throw errorResponse('validation-failed', '生成需要填写要求');
  if (action !== 'generate' && !input.trim()) throw errorResponse('validation-failed', '缺少待处理的正文');
  const userParts = [];
  if (ctx.trim()) userParts.push(`【上下文】\n${ctx}`, '');
  if (action === 'generate') {
    userParts.push(`【要求】\n${instr}`);
    if (input.trim()) userParts.push('', `【已有正文】\n${input}`);
  } else if (action === 'continue') {
    userParts.push(`【已有正文】\n${input}`);
    if (instr.trim()) userParts.push('', `【额外要求】\n${instr}`);
  } else {
    userParts.push(`【待润色文字】\n${input}`);
    if (instr.trim()) userParts.push('', `【额外要求】\n${instr}`);
  }
  return [
    { role: 'system', content: SYSTEM_PROMPTS[action] },
    { role: 'user', content: userParts.join('\n') },
  ];
}

function upstreamEndpoint(endpoint) {
  const base = String(endpoint).replace(/\/+$/, '');
  if (/\/chat\/completions$/.test(base)) return base;
  return `${base}/chat/completions`;
}

export async function aiAssist(configPath, { action, text, instruction, context, fetchImpl = fetch, timeoutMs = 60000 } = {}) {
  const cfg = loadAiConfig(configPath);
  if (!cfg) throw errorResponse('service-unavailable', 'AI 辅助未配置：请先在设置里填写模型端点、模型名与密钥');
  const messages = buildAiMessages(action, { text, instruction, context });
  const headers = { 'Content-Type': 'application/json' };
  if (cfg.apiKey) headers.Authorization = `Bearer ${cfg.apiKey}`;
  const body = JSON.stringify({ model: cfg.model, messages, stream: false });
  let res;
  try {
    res = await fetchImpl(upstreamEndpoint(cfg.endpoint), {
      method: 'POST',
      headers,
      body,
      signal: AbortSignal.timeout(timeoutMs),
    });
  } catch (err) {
    const isTimeout = err?.name === 'TimeoutError' || err?.name === 'AbortError';
    throw errorResponse('service-unavailable', isTimeout ? '模型服务超时' : '模型服务连接失败');
  }
  if (!res.ok) {
    throw errorResponse('service-unavailable', `模型服务返回 ${res.status}`);
  }
  let data;
  try { data = await res.json(); } catch { throw errorResponse('service-unavailable', '模型服务返回了无法解析的内容'); }
  const content = data?.choices?.[0]?.message?.content;
  if (typeof content !== 'string' || !content.trim()) throw errorResponse('service-unavailable', '模型服务没有返回文本');
  return {
    ok: true,
    action,
    text: content.trim(),
    model: data?.model || cfg.model,
    usage: data?.usage ? { promptTokens: data.usage.prompt_tokens ?? null, completionTokens: data.usage.completion_tokens ?? null } : null,
  };
}
