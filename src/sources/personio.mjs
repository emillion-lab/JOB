import { getText, clean } from '../lib.mjs';
import { toJob } from '../normalize.mjs';

/** Personio provides opt-in public company XML feeds. Each board must be verified. */
const pick = (xml, name) => {
  const match = xml.match(new RegExp(`<${name}[^>]*>([\\s\\S]*?)<\\/${name}>`, 'i'));
  return match ? clean(match[1].replace(/<!\[CDATA\[|\]\]>/g, '')) : '';
};

export function parsePersonioXml(xml, company, board) {
  if (!/<workzag-jobs[\s>]/i.test(xml)) return [];
  return [...xml.matchAll(/<position\b[^>]*>([\s\S]*?)<\/position>/gi)].map(([, element]) => {
    const id = pick(element, 'id');
    const text = [...element.matchAll(/<value[^>]*>([\s\S]*?)<\/value>/gi)]
      .map(m => m[1].replace(/<!\[CDATA\[|\]\]>/g, '')).join(' ');
    return toJob({
      title: pick(element, 'name'), company, location: pick(element, 'office'),
      description: text, posted: pick(element, 'createdAt'),
      url: id ? `https://${board}.jobs.personio.de/job/${encodeURIComponent(id)}` : '',
      sourceId: id
    }, 'personio');
  }).filter(Boolean);
}

export default {
  id: 'personio',
  async collect({ config }) {
    const jobs = [];
    for (const entry of config.boards || []) {
      const board = String(entry).trim();
      if (!/^[a-z0-9][a-z0-9-]{0,62}$/i.test(board)) continue;
      const xml = await getText(`https://${board}.jobs.personio.de/xml?language=en`,
        { label: `personio:${board}`, retries: 1 });
      if (xml) jobs.push(...parsePersonioXml(xml, board, board));
    }
    return jobs;
  }
};
