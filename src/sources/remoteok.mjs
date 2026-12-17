import { getJson } from '../lib.mjs';
import { toJob } from '../normalize.mjs';

/** RemoteOK public API: the latest ~100 remote roles (first element is a legal notice). No key. */
export default {
  id: 'remoteok',
  async collect() {
    const data = await getJson('https://remoteok.com/api', { label: 'remoteok', retries: 2 });
    const jobs = [];
    for (const j of Array.isArray(data) ? data : []) {
      if (!j?.id || !j.position) continue;
      const job = toJob({
        title: j.position, company: j.company, location: j.location || 'Remote', remote: true,
        description: j.description, url: j.url, posted: j.date || j.epoch,
        salary_min: j.salary_min || null, salary_max: j.salary_max || null, sourceId: j.id
      }, 'remoteok');
      if (job) jobs.push(job);
    }
    return jobs;
  }
};
