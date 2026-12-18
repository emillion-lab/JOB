import { readJson, writeJson } from './lib.mjs';

const PATH = 'data/seen.json';
const KEEP_DAYS = 120;

// Bump this whenever the keyword scoring formula changes. Cached keyword scores
// are then recomputed, while paid model verdicts survive untouched.
const SCORER_VERSION = 4;

const FACT_KEYS = ['languages_required', 'work_mode', 'remote_region', 'salary_stated', 'ai', 'ai_note', 'factsBy', 'fullText', 'languageMentions'];

/**
 * Memory between runs. Two jobs it does: never pay the LLM twice for the same
 * vacancy, and know which results are actually new since yesterday.
 */
export async function loadState() {
  const raw = await readJson(PATH, {});
  return raw && typeof raw === 'object' ? raw : {};
}

export function splitSeen(jobs, state) {
  const fresh = [];
  const known = [];
  for (const job of jobs) (state[job.id] ? known : fresh).push(job);
  return { fresh, known };
}

/**
 * Reuse a stored verdict so a repeat sighting still shows up ranked. A cached
 * keyword score from an older formula is not reused: it is cheap to redo, and
 * stale scores would silently outlive any tuning.
 */
export function rehydrate(job, state, { wantLlm = false } = {}) {
  const prev = state[job.id];
  if (!prev?.match) return null;
  // With a model available, a keyword-only verdict is not final: send the job back for scoring.
  if (wantLlm && prev.by !== 'llm') return null;
  if (prev.by !== 'llm' && prev.v !== SCORER_VERSION) return null;
  // Verdicts from before the model read language, pay and work mode are redone once.
  if (wantLlm && prev.by === 'llm' && !prev.facts) return null;
  return { ...job, ...prev.match, ...(prev.facts || {}), firstSeen: prev.firstSeen, isNew: false };
}

export async function saveState(state, scored, { redact = false } = {}) {
  const now = new Date().toISOString();
  for (const job of scored) {
    const prev = state[job.id];
    state[job.id] = {
      firstSeen: prev?.firstSeen || now,
      lastSeen: now,
      title: job.title,
      company: job.company,
      by: job.scoredBy || null,
      v: SCORER_VERSION,
      // Facts about the advertisement are not about the candidate, so they are never redacted.
      ...(job.factsBy === 'llm' ? { facts: FACT_KEYS.reduce((o, k) => ({ ...o, [k]: job[k] }), {}) } : {}),
      // seen.json is committed too, so it is redacted on the same rule as the report.
      match: redact
        ? { score: job.score ?? null, fit: job.fit ?? null, matched: [], gaps: [], disqualifiers: [], reason: '', next_action: '' }
        : {
            score: job.score ?? null, fit: job.fit ?? null,
            matched: job.matched || [], gaps: job.gaps || [],
            disqualifiers: job.disqualifiers || [], reason: job.reason || '',
            next_action: job.next_action || ''
          }
    };
  }
  const cutoff = Date.now() - KEEP_DAYS * 86400000;
  for (const [id, entry] of Object.entries(state)) {
    if (new Date(entry.lastSeen || 0).getTime() < cutoff) delete state[id];
  }
  await writeJson(PATH, state);
  return state;
}
