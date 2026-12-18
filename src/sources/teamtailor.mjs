import { getText, clean } from '../lib.mjs';
import { toJob } from '../normalize.mjs';

const pick = (xml, name) => {
  const result = xml.match(new RegExp(`<${name}[^>]*>([\\s\\S]*?)<\\/${name}>`, 'i'));
  return result ? clean(result[1].replace(/<!\[CDATA\[|\]\]>/g, '')) : '';
};
const pickLink = xml => pick(xml, 'link') || xml.match(/<link\s+[^>]*href=["']([^"']+)["']/i)?.[1] || '';

export function parseTeamtailorRss(xml, company) {
  return [...xml.matchAll(/<item\b[^>]*>([\s\S]*?)<\/item>/gi)].map(([, item]) => {
    return toJob({
      title: pick(item, 'title'), company,
      location: pick(item, 'tt:location') || pick(item, 'location'),
      description: pick(item, 'description') || pick(item, 'content:encoded'),
      remote: /remote/i.test(pick(item, 'tt:remote_status')),
      posted: pick(item, 'pubDate'), url: pickLink(item),
      sourceId: pick(item, 'guid')
    }, 'teamtailor');
  }).filter(Boolean);
}

export default {
  id: 'teamtailor',
  async collect({ config }) {
    const jobs = [];
    for (const entry of config.feeds || []) {
      const source = typeof entry === 'string' ? { url: entry } : entry;
      let url;
      try { url = new URL(source.url); } catch { continue; }
      if (url.protocol !== 'https:' || !url.pathname.endsWith('/jobs.rss') || url.username || url.password) continue;
      const company = source.company || url.hostname;
      // Feed access is controlled by the owner. Never scrape HTML as a fallback.
      const xml = await getText(url.href, { label: `teamtailor:${company}`, retries: 1 });
      if (xml) jobs.push(...parseTeamtailorRss(xml, company));
    }
    return jobs;
  }
};
