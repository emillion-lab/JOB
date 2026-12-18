/**
 * Is the stated pay above the candidate's floor? Rough by design: annual/12,
 * hourly*168, one fx table and one gross-to-net factor per country. Unstated
 * pay is "unknown", never a guess.
 */
const SWISS = /switzerland|schweiz|suisse|svizzera|zürich|zurich|zug|basel|bern|luzern|lausanne|geneva|genève|geneve/i;

export function marketOf(job) {
  if (job.country === 'ch' || SWISS.test(job.location || '')) return 'ch';
  if (/bulgaria|sofia|българия|софия/i.test(job.location || '')) return 'bg';
  return job.country || 'default';
}

export function salaryCheck(job, cfg = {}) {
  const floors = cfg.floorEurNetMonth || {};
  const market = marketOf(job);
  // Remote for a foreign employer is lived in Sofia, so the Sofia floor applies.
  const floorKey = market === 'ch' && job.work_mode !== 'remote' ? 'ch' : 'default';
  const floor = floors[floorKey] ?? null;

  const s = job.salary_stated || fromSource(job);
  if (!s || (s.min == null && s.max == null) || floor == null) {
    return { salary_check: 'unknown', salary_net_eur_month: null, salary_floor: floor };
  }
  const fx = (cfg.fx || {})[String(s.currency || 'EUR').toUpperCase()];
  if (!fx) return { salary_check: 'unknown', salary_net_eur_month: null, salary_floor: floor };

  const perMonth = { year: 1 / 12, month: 1, hour: 168, day: 21 }[s.period || 'year'] ?? 1 / 12;
  const taxMarket = job.work_mode === 'remote' ? 'bg' : market;
  const net = s.basis === 'net' ? 1 : ((cfg.netFactor || {})[taxMarket] ?? (cfg.netFactor || {}).default ?? 0.65);
  const top = s.max ?? s.min;
  const monthly = Math.round(top * perMonth * fx * net);
  return { salary_check: monthly >= floor ? 'meets' : 'below', salary_net_eur_month: monthly, salary_floor: floor };
}

/**
 * Adzuna sends figures without saying the period; small ones are monthly,
 * hourly or estimates. Only a clearly annual figure is trusted.
 */
function fromSource(job) {
  if (job.salary_min == null && job.salary_max == null) return null;
  if ((job.salary_max ?? job.salary_min) < 20000) return null;
  const currency = { ch: 'CHF', de: 'EUR', at: 'EUR', gb: 'GBP', us: 'USD' }[job.country] || 'EUR';
  return { min: job.salary_min, max: job.salary_max, currency, period: 'year', basis: 'gross' };
}
