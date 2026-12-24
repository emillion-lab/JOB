import { clean, sleep, warn } from '../lib.mjs';
import { toJob } from '../normalize.mjs';

/**
 * jobswithoutgerman.de /switzerland/: English-friendly Swiss jobs, each card
 * carries a language label ("No German asked for", "English works, German
 * helps"). robots.txt allows crawling (Allow: /). Listing pages only, 1 request
 * per page, polite delay. The apply link to the employer's ATS lives on the
 * detail page and is not followed here.
 *
 * NOTE: the markup was reconstructed from the rendered page (job link
 * /job/<slug>/, employer link /employer/<slug>/, city link /jobs/<city>/),
 * not from raw HTML. The first real run must confirm it; the source throws if
 * it finds no job links, so a changed layout shows up as an error in the stats
 * instead of a silent zero.
 */
const BASE = 'https://www.jobswithoutgerman.de';
const MONTHS = ['jan', 'feb', 'mar', 'apr', 'may', 'jun', 'jul', 'aug', 'sep', 'oct', 'nov', 'dec'];

const LABEL = /No German[^<\n.]{0,40}|English works[^<\n.]{0,40}|German (?:is )?(?:required|needed|essential|preferred|helps)[^<\n.]{0,30}/i;

/** "First seen 24 Dec" -> ISO date. It is when the site saw the ad, not the employer's posting date. */
function firstSeen(text, now = new Date()) {
  const m = text.match(/First seen\s+(\d{1,2})\s+([A-Za-z]{3})/i);
  if (!m) return null;
  const month = MONTHS.indexOf(m[2].toLowerCase());
  if (month < 0) return null;
  let d = new Date(Date.UTC(now.getUTCFullYear(), month, Number(m[1])));
  if (d > now) d = new Date(Date.UTC(now.getUTCFullYear() - 1, month, Number(m[1])));
  return d.toISOString();
}

export function parseJobsWithoutGerman(html, now = new Date()) {
  const hits = [...html.matchAll(/<a\b[^>]*href="((?:https:\/\/www\.jobswithoutgerman\.de)?\/job\/[^"#?\s]+)"[^>]*>([\s\S]*?)<\/a>/gi)]
    .map(m => ({ path: m[1].replace(BASE, ''), text: clean(m[2]), start: m.index, end: m.index + m[0].length }));

  // A card can link the same job twice (image + title). Keep the first
  // occurrence that has text as the title and cut the card at the next other job.
  const cards = [];
  for (const h of hits) {
    const known = cards.find(c => c.path === h.path);
    if (known) { if (!known.title && h.text) { known.title = h.text; } continue; }
    cards.push({ path: h.path, title: h.text, start: h.end });
  }
  const jobs = [];
  cards.forEach((c, i) => {
    const nextStart = hits.find(h => h.path !== c.path && h.start >= c.start)?.start ?? html.length;
    const segment = html.slice(c.start, nextStart);
    const employer = segment.match(/<a\b[^>]*href="[^"]*\/employer\/[^"]*"[^>]*>([\s\S]*?)<\/a>/i);
    const places = [...segment.matchAll(/<a\b[^>]*href="[^"]*\/jobs\/[^"]+"[^>]*>([\s\S]*?)<\/a>/gi)]
      .map(m => clean(m[1])).filter(Boolean);
    const text = clean(segment);
    const label = (text.match(LABEL) || [])[0]?.trim() || null;
    const slugPart = c.path.replace(/\/$/, '').split('/').pop();
    const job = toJob({
      title: c.title, company: employer ? clean(employer[1]) : '',
      location: places.join(', '), remote: places.some(p => /remote/i.test(p)),
      description: `${label ? `Language label (jobswithoutgerman.de): ${label}. ` : ''}${text}`.slice(0, 600),
      url: `${BASE}${c.path}`, posted: firstSeen(text, now), sourceId: slugPart, country: 'ch'
    }, 'jobswithoutgerman');
    if (job) jobs.push(job);
  });
  return jobs;
}

/** Own fetch so a refusal shows up as "HTTP 403" in the run stats instead of a bare null. */
async function page(url) {
  const r = await fetch(url, {
    headers: { 'user-agent': 'universal-career-agent/0.7', accept: 'text/html,application/xhtml+xml', 'accept-language': 'en' },
    signal: AbortSignal.timeout(20000)
  });
  if (!r.ok) throw new Error(`HTTP ${r.status} for ${new URL(url).pathname}`);
  return r.text();
}

export default {
  id: 'jobswithoutgerman',
  country: 'ch',
  async collect({ config }) {
    const pages = Math.max(1, Math.min(config.pages ?? 10, 12));
    const jobs = [];
    for (let n = 1; n <= pages; n++) {
      let html;
      try {
        html = await page(`${BASE}/switzerland/${n > 1 ? `page/${n}/` : ''}`);
      } catch (e) {
        if (n === 1) throw e;
        warn(`jobswithoutgerman: page ${n} failed (${e.message}), stopping`);
        break;
      }
      const found = parseJobsWithoutGerman(html);
      if (!found.length) {
        if (n === 1) throw new Error('no job links found on page 1, the page layout may have changed');
        warn(`jobswithoutgerman: page ${n} had no jobs, stopping`);
        break;
      }
      jobs.push(...found);
      if (n < pages) await sleep(1000);
    }
    return jobs;
  }
};
