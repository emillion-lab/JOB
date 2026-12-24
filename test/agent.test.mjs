import { test } from 'node:test';
import assert from 'node:assert/strict';
import { toJob, dedupe, isFresh } from '../src/normalize.mjs';
import { prefilter, profileVocabulary } from '../src/prefilter.mjs';
import { splitSeen, rehydrate } from '../src/state.mjs';
import { detectLanguage, languageAllowed } from '../src/language.mjs';
import { clean, fingerprint, profileIsUsable, providerName } from '../src/lib.mjs';

const profile = {
  headline: 'Service delivery manager',
  target_roles: [{ title: 'Service Delivery Manager', queries: ['service delivery manager'] }],
  skills: [{ name: 'ITIL' }, { name: 'ServiceNow' }, { name: 'stakeholder management' }],
  domains: ['managed services'], languages: ['English']
};

const ad = (over = {}) => toJob({
  title: 'Service Delivery Manager', company: 'Acme AG', location: 'Zurich',
  description: 'ITIL, ServiceNow and stakeholder management in managed services.',
  url: 'https://example.com/1', posted: new Date().toISOString(), ...over
}, 'adzuna');

test('html and entities are stripped from source text', () => {
  assert.equal(clean('<p>Team&nbsp;lead &amp; owner</p>'), 'Team lead & owner');
});

test('a job without a url is rejected', () => {
  assert.equal(toJob({ title: 'X', url: '' }, 'feeds'), null);
});

test('the same vacancy from two sources collapses to one record', () => {
  const merged = dedupe([ad(), ad({ description: 'A much longer advertisement body for exactly the same role, repeated here so it clearly wins on length.', url: 'https://other/1' })]);
  assert.equal(merged.length, 1);
  assert.equal(merged[0].sources.length, 1);
  assert.match(merged[0].description, /much longer/);
});

test('fingerprints ignore formatting differences', () => {
  assert.equal(fingerprint({ title: 'Service Delivery Manager', company: 'Acme AG', location: 'Zurich, ZH' }),
               fingerprint({ title: 'service delivery  manager', company: 'ACME AG', location: 'zurich' }));
});

test('stale advertisements are dropped', () => {
  assert.equal(isFresh(ad({ posted: '2019-01-01' }), 30), false);
  assert.equal(isFresh(ad(), 30), true);
});

test('vocabulary is taken from the profile, not a fixed taxonomy', () => {
  const v = profileVocabulary(profile);
  assert.ok(v.skills.some(s => s.text === 'itil'));
  assert.ok(v.titles.some(t => t.text === 'service delivery manager'));
});

test('matching is by whole word, not by substring', () => {
  // "it" hides inside "facility", "sla" hides inside "translate".
  const decoy = ad({ title: 'Facility Services Manager', company: 'FM AG',
    description: 'Translate building requirements into service contracts.', url: 'https://example.com/9' });
  const { kept } = prefilter([decoy], profile, { prefilterKeep: 10 });
  assert.equal(kept[0].prefilter.score, 0);
});

test('excluded terms remove a job outright', () => {
  const { kept } = prefilter([ad({ title: 'Internship Service Delivery' })], profile, { excludedTerms: ['internship'], prefilterKeep: 10 });
  assert.equal(kept.length, 0);
});

test('a matching job outranks an unrelated one', () => {
  const other = ad({ title: 'Pastry Chef', company: 'Bakery', description: 'Croissants and early mornings.', url: 'https://example.com/2' });
  const { kept } = prefilter([other, ad()], profile, { prefilterKeep: 10 });
  assert.equal(kept[0].title, 'Service Delivery Manager');
  assert.ok(kept[0].prefilter.score > kept[1].prefilter.score);
});

test('a title match alone clears the default threshold', () => {
  const { kept } = prefilter([ad()], profile, { prefilterKeep: 10 });
  assert.ok(kept[0].prefilter.score >= 45);
});

test('a job already scored is not sent to the model again', () => {
  const job = ad();
  const state = { [job.id]: { firstSeen: '2026-01-01', lastSeen: '2026-01-02', by: 'llm', match: { score: 71, fit: 'plausible', matched: ['itil'] } } };
  const { fresh, known } = splitSeen([job], state);
  assert.equal(fresh.length, 0);
  assert.equal(rehydrate(known[0], state).score, 71);
});

test('the shipped placeholder is not treated as a profile', () => {
  assert.equal(profileIsUsable({ headline: 'Profile not built yet', target_roles: [] }), false);
  assert.equal(profileIsUsable(profile), true);
});

test('a stale keyword score is not reused after the formula changes', () => {
  const job = ad();
  const state = { [job.id]: { firstSeen: '2026-01-01', lastSeen: '2026-01-02', by: 'prefilter', v: 1, match: { score: 12, fit: 'unscored' } } };
  assert.equal(rehydrate(job, state), null);
});

test('a paid model verdict survives a scoring-formula change', () => {
  const job = ad();
  const state = { [job.id]: { firstSeen: '2026-01-01', lastSeen: '2026-01-02', by: 'llm', v: 1, match: { score: 88, fit: 'strong' } } };
  assert.equal(rehydrate(job, state).score, 88);
});

test('advertisement language is detected and filtered', () => {
  const de = 'Für unseren Kunden in Zürich suchen wir einen erfahrenen Service Manager. Sie stellen den stabilen Betrieb sicher und koordinieren die Aktivitäten mit den Fachbereichen im Unternehmen.';
  const en = 'We are looking for a Service Delivery Manager to join our team. You will own the service relationship with our clients and make sure that the agreed targets are met every single month.';
  const no = 'Vi ser etter en dyktig prosjektleder som vil jobbe med våre kunder i Oslo. Du har erfaring med IT prosjekter og er ikke redd for å ta ansvar. Vi tilbyr gode betingelser og et hyggelig arbeidsmiljø.';
  assert.equal(detectLanguage(de), 'de');
  assert.equal(detectLanguage(en), 'en');
  assert.equal(detectLanguage(no), 'no');
  assert.equal(languageAllowed({ language: 'de' }, ['en']), false);
  assert.equal(languageAllowed({ language: 'en' }, ['en']), true);
});

test('an unrecognised language is kept rather than silently dropped', () => {
  assert.equal(detectLanguage('Service Manager wanted.'), 'unknown');
  assert.equal(languageAllowed({ language: 'unknown' }, ['en']), true);
  assert.equal(languageAllowed({ language: 'de' }, []), true);
});

test('without an API key the free open model is used; a key keeps the paid provider', () => {
  const save = { k: process.env.LLM_API_KEY, p: process.env.LLM_PROVIDER, m: process.env.LLM_MODEL };
  delete process.env.LLM_API_KEY; delete process.env.LLM_PROVIDER; process.env.LLM_MODEL = 'claude-sonnet-4-5';
  assert.equal(providerName(), 'workers');
  process.env.LLM_API_KEY = 'x';
  assert.equal(providerName(), 'anthropic');
  for (const [k, v] of [['LLM_API_KEY', save.k], ['LLM_PROVIDER', save.p], ['LLM_MODEL', save.m]]) { if (v === undefined) delete process.env[k]; else process.env[k] = v; }
});

import { adFacts } from '../src/match.mjs';
import { salaryCheck } from '../src/salary.mjs';
import { jsonLdDescription, pageText, languageMentions } from '../src/enrich.mjs';

const salaryCfg = { floorEurNetMonth: { ch: 6500, default: 4000 }, fx: { EUR: 1, CHF: 1.06 }, netFactor: { ch: 0.8, bg: 0.78, default: 0.65 } };

test('model facts are normalised and English is never a demand', () => {
  const f = adFacts({ languages: [{ language: 'German', level: 'required' }, { language: 'English', level: 'required' }, { language: 'French', level: 'nice' }],
    work_mode: 'hybrid', salary: { min: 120000, max: 140000, currency: 'chf', period: 'year', basis: 'gross' }, ai: true, ai_note: 'LLM rollout' });
  assert.deepEqual(f.languages_required, [{ language: 'German', level: 'required' }, { language: 'French', level: 'preferred' }]);
  assert.equal(f.work_mode, 'hybrid');
  assert.equal(f.salary_stated.currency, 'CHF');
  assert.equal(f.ai, true);
  assert.equal(adFacts({ salary: { min: null, max: null } }).salary_stated, null);
});

test('Swiss pay is checked against the Swiss floor, remote pay against the Sofia floor', () => {
  const zurich = { country: 'ch', location: 'Zürich', work_mode: 'hybrid', salary_stated: { min: 110000, max: 130000, currency: 'CHF', period: 'year', basis: 'gross' } };
  const r = salaryCheck(zurich, salaryCfg);
  assert.equal(r.salary_floor, 6500);
  assert.equal(r.salary_net_eur_month, Math.round(130000 / 12 * 1.06 * 0.8));
  assert.equal(r.salary_check, 'meets');
  const remote = { country: 'de', location: 'Remote', work_mode: 'remote', salary_stated: { min: 45000, max: 50000, currency: 'EUR', period: 'year', basis: 'gross' } };
  assert.equal(salaryCheck(remote, salaryCfg).salary_floor, 4000);
  assert.equal(salaryCheck(remote, salaryCfg).salary_check, 'below');
  assert.equal(salaryCheck({ country: 'ch' }, salaryCfg).salary_check, 'unknown');
});

test('the JobPosting description is preferred over page chrome', () => {
  const html = '<nav>Menu</nav><script type="application/ld+json">{"@graph":[{"@type":"JobPosting","description":"<p>Fluent German is required.</p>"}]}</script><p>Cookie banner</p>';
  assert.equal(jsonLdDescription(html), 'Fluent German is required.');
  assert.doesNotMatch(pageText('<nav>Menu</nav><p>Body</p><script>x()</script>'), /Menu|x\(\)/);
});

test('language mentions carry their sentence so a person can judge them', () => {
  const m = languageMentions('We work in English. Fluent in Swedish and English, both written and spoken. Great team.');
  assert.equal(m.length, 1);
  assert.equal(m[0].language, 'Swedish');
  assert.match(m[0].context, /Fluent in Swedish/);
});

test('an old model verdict without advertisement facts is scored once more', () => {
  const job = ad();
  const state = { [job.id]: { firstSeen: '2026-01-01', lastSeen: '2026-01-02', by: 'llm', match: { score: 70 } } };
  assert.equal(rehydrate(job, state, { wantLlm: true }), null);
  state[job.id].facts = { work_mode: 'remote', factsBy: 'llm' };
  assert.equal(rehydrate(job, state, { wantLlm: true }).work_mode, 'remote');
});

test('a small source salary is not read as annual pay', () => {
  assert.equal(salaryCheck({ country: 'ch', salary_min: 300, salary_max: 400 }, salaryCfg).salary_check, 'unknown');
  assert.equal(salaryCheck({ country: 'ch', salary_min: 140000, salary_max: 160000 }, salaryCfg).salary_check, 'meets');
});

const { parsePersonioXml } = await import('../src/sources/personio.mjs');
const { parseTeamtailorRss } = await import('../src/sources/teamtailor.mjs');
test('Personio authorized public XML becomes employer jobs', () => {
  const xml = '<workzag-jobs><position><id>42</id><name>IT Service Delivery Lead</name><office>Sofia</office><jobdescriptions><jobdescription><value><![CDATA[<p>ITIL / ServiceNow</p>]]></value></jobdescription></jobdescriptions></position></workzag-jobs>';
  const jobs = parsePersonioXml(xml, 'Acme', 'acme');
  assert.equal(jobs.length, 1);
  assert.equal(jobs[0].title, 'IT Service Delivery Lead');
  assert.equal(jobs[0].description, 'ITIL / ServiceNow');
  assert.equal(jobs[0].url, 'https://acme.jobs.personio.de/job/42');
});
test('Teamtailor authorized RSS yields job link and employer', () => {
  const xml = '<rss><channel><item><title>Incident Manager</title><link>https://example.teamtailor.com/jobs/25</link><description><![CDATA[ITSM incident role]]></description></item></channel></rss>';
  const jobs = parseTeamtailorRss(xml, 'Example');
  assert.equal(jobs.length, 1);
  assert.equal(jobs[0].company, 'Example');
  assert.equal(jobs[0].url, 'https://example.teamtailor.com/jobs/25');
});

test('jobswithoutgerman cards give title, employer, city, language label and date', async () => {
  const { parseJobsWithoutGerman } = await import('../src/sources/jobswithoutgerman.mjs');
  const html = `
    <article><a href="https://www.jobswithoutgerman.de/job/team-lead-invoices-blp-digital-b6a66aa0/">Team Lead - Invoices</a>
      <a href="https://www.jobswithoutgerman.de/employer/blp-digital/">BLP Digital</a>
      <a href="https://www.jobswithoutgerman.de/jobs/zurich/">Zurich</a> No German asked for <span>New</span> First seen 24 Dec</article>
    <article><a href="/job/it-project-manager-crypto-finance-be25/"><img alt=""></a><a href="/job/it-project-manager-crypto-finance-be25/">IT Project Manager</a>
      <a href="/employer/crypto-finance/">Crypto Finance</a>
      <a href="/jobs/zurich/">Zürich</a><a href="/jobs/remote/">Remote</a> English works, German helps First seen 23 Dec</article>`;
  const jobs = parseJobsWithoutGerman(html, new Date('2026-12-24T12:00:00Z'));
  assert.equal(jobs.length, 2);
  assert.equal(jobs[0].company, 'BLP Digital');
  assert.match(jobs[0].description, /No German asked for/);
  assert.equal(jobs[0].posted.slice(0, 10), '2026-12-24');
  assert.equal(jobs[1].title, 'IT Project Manager');
  assert.equal(jobs[1].remote, true);
  assert.equal(jobs[1].country, 'ch');
  assert.match(jobs[1].description, /English works, German helps/);
  assert.deepEqual(parseJobsWithoutGerman('<html>nothing</html>'), []);
});
