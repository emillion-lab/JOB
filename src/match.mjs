import { llm, warn, log, providerName } from './lib.mjs';

/** Visible in the report, so a silent fallback to keyword scores can be diagnosed without Actions logs. */
export const matchStats = { provider: '', batches: 0, failed: 0, firstError: '' };

const SYSTEM = `You match one candidate against job advertisements, conservatively.
Return JSON: {"matches":[{"id","score","fit","matched":[],"gaps":[],"disqualifiers":[],"reason","next_action"}]}
Rules:
- score 0-100. fit is one of: strong, plausible, stretch, weak.
- Separate evidence from assumption. Only cite skills the CV profile actually evidences.
- A missing must-have is a major penalty and belongs in disqualifiers.
- Respect the candidate's stated constraints (location, work permit, language, seniority).
- reason: max 2 sentences, concrete. next_action: one imperative sentence.
- Never assess protected traits (age, gender, nationality, health, family status).
- Return one entry per input job id, and nothing else.`;

const BATCH_PAID = 10;
const BATCH_FREE = 5; // the free model is slower: smaller batches stay inside the request timeout
const TRIM = 1800;

/** LLM scoring in batches; a failed batch falls back to the deterministic score. */
export async function matchJobs(jobs, profile, { maxJobs = 60 } = {}) {
  const subject = jobs.slice(0, maxJobs);
  matchStats.provider = providerName();
  // smaller batches also protect the fallback to the free model, which is slower
  const BATCH = BATCH_FREE;
  const brief = {
    headline: profile.headline,
    seniority: profile.seniority,
    years_total: profile.years_total,
    skills: (profile.skills || []).map(s => (typeof s === 'string' ? s : `${s.name}${s.level ? ` (${s.level})` : ''}`)),
    domains: profile.domains, languages: profile.languages,
    certifications: profile.certifications, constraints: profile.constraints,
    transferable_strengths: profile.transferable_strengths,
    target_roles: (profile.target_roles || []).map(r => r.title)
  };

  const verdicts = new Map();
  for (let i = 0; i < subject.length; i += BATCH) {
    const batch = subject.slice(i, i + BATCH);
    const payload = batch.map(j => ({
      id: j.id, title: j.title, company: j.company, location: j.location,
      remote: j.remote, description: j.description.slice(0, TRIM)
    }));
    matchStats.batches++;
    try {
      const out = await llm([
        { role: 'system', content: SYSTEM },
        { role: 'user', content: JSON.stringify({ candidate: brief, jobs: payload }) }
      ]);
      for (const m of out.matches || []) verdicts.set(String(m.id), m);
      log(`  scored ${Math.min(i + BATCH, subject.length)}/${subject.length}`);
    } catch (e) {
      matchStats.failed++;
      if (!matchStats.firstError) matchStats.firstError = String(e.message).slice(0, 200);
      warn(`batch ${i / BATCH + 1} failed, keeping keyword score: ${e.message}`);
    }
  }

  return subject.map(job => {
    const v = verdicts.get(job.id);
    if (!v) return keywordVerdict(job, 'Keyword score only — the model returned no verdict for this advertisement.');
    return {
      ...job,
      score: clampScore(v.score), fit: v.fit || 'unrated',
      matched: arr(v.matched), gaps: arr(v.gaps), disqualifiers: arr(v.disqualifiers),
      reason: String(v.reason || ''), next_action: String(v.next_action || ''),
      scoredBy: 'llm'
    };
  });
}

/** The cheap verdict: used when a job never reaches the model, and when a batch fails. */
export function keywordVerdict(job, reason = 'Keyword score only — below the threshold for model scoring.') {
  return {
    ...job,
    score: job.prefilter?.score ?? 0,
    fit: 'unscored',
    matched: job.prefilter?.hits || [],
    gaps: [], disqualifiers: [],
    reason,
    next_action: 'Read the advertisement yourself before deciding.',
    scoredBy: 'prefilter'
  };
}

const arr = v => (Array.isArray(v) ? v.map(String) : []);
const clampScore = v => Math.max(0, Math.min(100, Math.round(Number(v) || 0)));
