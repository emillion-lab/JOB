import { getJson } from '../lib.mjs';
import { toJob } from '../normalize.mjs';

/** Himalayas public API: recent remote roles with location restrictions. No key. */
export default {
  id: 'himalayas',
  async collect() {
    const data = await getJson('https://himalayas.app/jobs/api?limit=100', { label: 'himalayas', retries: 2 });
    const jobs = [];
    for (const j of data?.jobs || []) {
      const job = toJob({
        title: j.title, company: j.companyName, location: (j.locationRestrictions || []).join(', ') || 'Remote', remote: true,
        description: j.description || j.excerpt, url: j.applicationLink || j.guid, posted: j.pubDate,
        salary_min: j.minSalary, salary_max: j.maxSalary, sourceId: j.guid
      }, 'himalayas');
      if (job) jobs.push(job);
    }
    return jobs;
  }
};
