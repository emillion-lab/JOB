import { getJson } from '../lib.mjs';
import { toJob } from '../normalize.mjs';

/** Jobicy public API: remote roles worldwide, searched by keyword (tag). No key required. */
export default {
  id: 'jobicy',
  async collect({ queries, config }) {
    const jobs = [];
    for (const search of queries.slice(0, config.maxQueries ?? 5)) {
      const u = new URL('https://jobicy.com/api/v2/remote-jobs');
      u.searchParams.set('count', '50');
      u.searchParams.set('tag', search);
      const data = await getJson(u, { label: `jobicy:${search}`, retries: 2 });
      for (const j of data?.jobs || []) {
        const job = toJob({
          title: j.jobTitle, company: j.companyName, location: j.jobGeo || 'Remote', remote: true,
          description: j.jobDescription || j.jobExcerpt, url: j.url, posted: j.pubDate,
          salary_min: j.annualSalaryMin, salary_max: j.annualSalaryMax, salary_text: j.salaryCurrency ? `${j.annualSalaryMin || ''}-${j.annualSalaryMax || ''} ${j.salaryCurrency}` : '',
          sourceId: j.id, query: search
        }, 'jobicy');
        if (job) jobs.push(job);
      }
    }
    return jobs;
  }
};
