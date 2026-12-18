import { http, clean, log, warn } from './lib.mjs';
import { detectLanguage } from './language.mjs';

const MAX_TEXT = 6000;
const CONCURRENCY = 4;

/**
 * Sources hand over a snippet (Adzuna: 500 characters). Language demands and
 * pay usually sit further down, so for the jobs worth a model call the page
 * itself is fetched. Best effort: a page that cannot be read keeps the snippet.
 */
export async function enrich(jobs) {
  let improved = 0;
  const queue = [...jobs];
  const worker = async () => {
    for (let job = queue.shift(); job; job = queue.shift()) {
      const text = await fetchAdText(job.url).catch(e => { warn(`enrich ${job.url}: ${e.message}`); return ''; });
      if (text.length > (job.description || '').length + 200) {
        job.description = text.slice(0, MAX_TEXT);
        job.fullText = true;
        improved++;
      }
      job.adLanguage = detectLanguage(job.description);
      job.languageMentions = languageMentions(`${job.title} ${job.description}`);
    }
  };
  await Promise.all(Array.from({ length: Math.min(CONCURRENCY, jobs.length) }, worker));
  log(`Full text fetched for ${improved} of ${jobs.length}`);
  return jobs;
}

async function fetchAdText(url) {
  const r = await http(url, { retries: 1, timeout: 15000, label: 'enrich', headers: { accept: 'text/html,*/*' } });
  if (!r) return '';
  const html = await r.text();
  return jsonLdDescription(html) || pageText(html);
}

/** Most job pages embed schema.org JobPosting: the cleanest copy of the advertisement. */
export function jsonLdDescription(html) {
  for (const m of html.matchAll(/<script[^>]+application\/ld\+json[^>]*>([\s\S]*?)<\/script>/gi)) {
    try {
      const found = findPosting(JSON.parse(m[1].trim()));
      if (found?.description) return clean(found.description);
    } catch { /* malformed block: try the next one */ }
  }
  return '';
}

function findPosting(node) {
  if (!node || typeof node !== 'object') return null;
  if (Array.isArray(node)) { for (const n of node) { const f = findPosting(n); if (f) return f; } return null; }
  const type = [].concat(node['@type'] || []);
  if (type.includes('JobPosting')) return node;
  return findPosting(node['@graph']);
}

/** Visible text without scripts, styles and page chrome. */
export function pageText(html) {
  return clean(String(html)
    .replace(/<(script|style|noscript|svg|nav|header|footer|form)\b[\s\S]*?<\/\1>/gi, ' ')
    .replace(/<br\s*\/?>|<\/(p|li|h\d|div)>/gi, '. '));
}

/**
 * Cheap fallback for jobs the model never sees: the sentence around a language
 * name, so the reader can judge it. Not a verdict on required vs preferred.
 */
const LANGS = {
  German: /\b(german|deutsch\w*)\b/i,
  French: /\b(french|französisch\w*|français|francais)\b/i,
  Italian: /\b(italian|italienisch\w*|italiano)\b/i,
  Swedish: /\b(swedish|svenska|schwedisch\w*)\b/i,
  Norwegian: /\b(norwegian|norsk|norwegisch\w*)\b/i,
  Dutch: /\b(dutch|nederlands|niederländisch\w*)\b/i
};

export function languageMentions(text) {
  const sentences = String(text).split(/(?<=[.!?•])\s+/);
  const out = [];
  for (const [language, re] of Object.entries(LANGS)) {
    const s = sentences.find(x => re.test(x));
    if (s) out.push({ language, context: s.trim().slice(0, 160) });
  }
  return out;
}
