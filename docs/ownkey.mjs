// Anyone can search with an AI of their own. The key goes straight from this browser to the chosen service.
// BgGPT alone passes through the AI Workshop, because it accepts no calls from web pages; nothing is stored there.
const WORKSHOP = 'https://ai-workshop.mihov-emil.workers.dev';
export const SERVICES = {
  openai: { name: 'ChatGPT (OpenAI)', base: 'https://api.openai.com/v1', vendor: 'openai/', keys: 'https://platform.openai.com/api-keys', only: /^(gpt|o\d|chatgpt)/ },
  anthropic: { name: 'Claude (Anthropic)', base: 'https://api.anthropic.com/v1', vendor: 'anthropic/', keys: 'https://console.anthropic.com/settings/keys' },
  gemini: { name: 'Gemini (Google)', base: 'https://generativelanguage.googleapis.com/v1beta/openai', vendor: 'google/', keys: 'https://aistudio.google.com/apikey', only: /gem(ini|ma)/ },
  openrouter: { name: 'OpenRouter', base: 'https://openrouter.ai/api/v1', vendor: '', keys: 'https://openrouter.ai/keys', prefer: [/gemma.*31b.*:free$/, /(gemma|glm|nemotron).*:free$/, /:free$/] },
  groq: { name: 'Groq', base: 'https://api.groq.com/openai/v1', keys: 'https://console.groq.com/keys', prefer: [/gpt-oss-120b/, /llama-3\.3-70b/] },
  mistral: { name: 'Mistral', base: 'https://api.mistral.ai/v1', vendor: 'mistralai/', keys: 'https://console.mistral.ai/api-keys' },
  deepseek: { name: 'DeepSeek', base: 'https://api.deepseek.com', vendor: 'deepseek/', keys: 'https://platform.deepseek.com/api_keys' },
  bggpt: { name: 'BgGPT (INSAIT)', keys: 'https://models.bggpt.ai', fixed: ['BgGPT-4-G4-31B', 'BgGPT-4-Q3.8-27B'] },
  other: { name: '', custom: true }
};
/** The service a key belongs to, when its beginning tells; otherwise "". */
export function guess(key) {
  return /^sk-ant-/.test(key) ? 'anthropic' : /^sk-or-/.test(key) ? 'openrouter' : /^AIza/.test(key) ? 'gemini' : /^gsk_/.test(key) ? 'groq' : /^sk-(proj|svcacct|admin)-/.test(key) ? 'openai' : '';
}
const fail = (code, status) => Object.assign(new Error(code), { code, status });
const baseOf = c => (c.service === 'other' ? String(c.base || '').replace(/\/+$/, '') : SERVICES[c.service].base);
function headers(c) {
  if (c.service === 'anthropic') return { 'x-api-key': c.key, 'anthropic-version': '2023-06-01', 'anthropic-dangerous-direct-browser-access': 'true' };
  return { authorization: `Bearer ${c.key}` };
}
async function call(url, options) {
  let r;
  try { r = await fetch(url, { ...options, redirect: 'error', referrerPolicy: 'no-referrer' }); } catch (e) { if (options.signal?.aborted) throw e; throw fail('no_answer', 0); }
  const text = await r.text(); let d = {};
  try { d = JSON.parse(text); } catch {}
  if (r.ok) return d;
  if (r.status === 402 || /insufficient_quota|credit balance|insufficient balance/i.test(text)) throw fail('no_credit', r.status);
  if (r.status === 401 || r.status === 403 || r.status === 400 && /api[ _]?key/i.test(text)) throw fail('bad_key', r.status);
  throw fail(r.status === 429 ? 'too_fast' : 'refused', r.status);
}

const NOT_CHAT = /image|audio|tts|speech|whisper|transcri|realtime|live|embed|moderation|guard|safety|cyber|codex|coder|instruct-0|ocr|vision|banana|omni|dall|sora|veo|imagen|lyria|robotics|computer|search|research|:batch|:tee|^~|-pro$|toolcall/i;
const TINY = /nano|tiny|lite\b|(?<!\d)[1-8](\.\d)?b\b/i;   // too small to judge an advertisement; still in the list
const short = id => id.toLowerCase().replace(/^models\//, '').replace(/^.*\//, '').replace(/-(20\d{6}|20\d\d-\d\d-\d\d)$/, '').replace(/\./g, '-');
/** One advertisement is about 4000 tokens in and 1200 out. */
const perAd = p => Number(p?.prompt) * 4000 + Number(p?.completion) * 1200;
const LIMIT = 0.012;            // US dollars for one advertisement: the default choice never costs more
/** Newest first; "best" is the newest one of a known, modest price. Prices come from the public list of OpenRouter. */
export function rank(service, ids, prices) {
  const s = SERVICES[service] || {}, known = new Map();
  for (const m of prices) if (service === 'openrouter' || s.vendor && m.id.startsWith(s.vendor)) { const k = service === 'openrouter' ? m.id : short(m.id); if (!known.has(k)) known.set(k, m); }
  const seen = new Set(), list = [];
  for (const raw of ids) {
    const id = raw.replace(/^models\//, ''), m = known.get(service === 'openrouter' ? id : short(id));
    if (NOT_CHAT.test(id) || s.only && !s.only.test(id) || seen.has(id)) continue;
    seen.add(id); const cost = m ? perAd(m.pricing) : NaN;
    list.push({ id, cost: cost >= 0 ? cost : null, made: m?.created || 0 });
  }
  list.sort((a, b) => b.made - a.made || a.id.length - b.id.length);
  const wanted = (s.prefer || []).flatMap(re => list.filter(m => re.test(m.id))), modest = list.filter(m => m.cost !== null && m.cost <= LIMIT).sort((a, b) => TINY.test(a.id) - TINY.test(b.id));
  const order = [...new Set([...wanted, ...modest, ...list])];
  return { list, best: order[0]?.id || '', second: order.find(m => m.id !== order[0]?.id && (m.cost === null ? wanted.includes(m) : m.cost <= LIMIT))?.id || order[0]?.id || '' };
}
export async function models(c, signal) {
  const s = SERVICES[c.service];
  if (s.fixed) return { list: s.fixed.map(id => ({ id, cost: null })), best: s.fixed[0], second: s.fixed[1] };
  if (s.custom && !/^https:\/\/[^\s/]+/.test(baseOf(c))) throw fail('bad_address', 0);
  const [mine, prices] = await Promise.all([
    call(baseOf(c) + '/models' + (c.service === 'anthropic' ? '?limit=100' : ''), { headers: headers(c), signal }),
    s.vendor === undefined ? [] : fetch('https://openrouter.ai/api/v1/models', { signal: AbortSignal.timeout(20000) }).then(r => r.json()).then(d => d.data || []).catch(() => [])
  ]);
  const found = rank(c.service, (mine.data || []).map(m => String(m.id || '')).filter(Boolean), prices);
  if (!found.best) throw fail('no_models', 0);
  return found;
}

/** One question; returns the text of the answer. */
export async function complete(c, model, messages, signal) {
  const post = (url, head, body) => call(url, { method: 'POST', signal, headers: { 'content-type': 'application/json', ...head }, body: JSON.stringify(body) });
  let text;
  if (c.service === 'bggpt') text = (await post(WORKSHOP + '/api/bggpt', { 'X-User-BgGPT-Key': c.key }, { model, messages })).text;
  else if (c.service === 'anthropic') {
    const d = await post(baseOf(c) + '/messages', headers(c), { model, max_tokens: 6000, system: messages.filter(m => m.role === 'system').map(m => m.content).join('\n'), messages: messages.filter(m => m.role !== 'system') });
    text = (d.content || []).filter(p => p.type === 'text').map(p => p.text).join('');
  } else {
    const d = await post(baseOf(c) + '/chat/completions', headers(c), { model, messages, [c.service === 'openai' ? 'max_completion_tokens' : 'max_tokens']: 6000 });
    const said = d.choices?.[0]?.message?.content; text = Array.isArray(said) ? said.map(p => p.text || '').join('') : said;
  }
  text = String(text || '').replace(/<think>[\s\S]*?<\/think>/gi, '').replace(/^[\s\S]*<\/think>/i, '').trim();
  if (!text) throw fail('empty', 0);
  return text;
}
