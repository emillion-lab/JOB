import { test } from 'node:test';
import assert from 'node:assert/strict';
import * as O from '../docs/ownkey.mjs';

const price = (id, usd, created) => ({ id, created, pricing: { prompt: usd / 5200, completion: usd / 5200 } });
const answer = (body, status = 200) => { const seen = []; globalThis.fetch = async (u, o) => { seen.push([String(u), o]); return new Response(JSON.stringify(body), { status }); }; return seen; };
const ask = [{ role: 'system', content: 'S' }, { role: 'user', content: 'U' }];

test('the beginning of a key names its service', () => {
  assert.deepEqual(['sk-ant-api03-x', 'sk-or-v1-x', 'AIzaX', 'gsk_x', 'sk-proj-x', 'sk-x', 'abc'].map(O.guess), ['anthropic', 'openrouter', 'gemini', 'groq', 'openai', '', '']);
});

test('the default is the newest model of a modest price, never an expensive or a non-chat one', () => {
  const r = O.rank('openai', ['gpt-9-big', 'gpt-8-mid-2026-10-01', 'gpt-7-small', 'gpt-8-image', 'text-embedding-3', 'gpt-unknown'],
    [price('openai/gpt-9-big', 0.08, 9), price('openai/gpt-8-mid', 0.01, 8), price('openai/gpt-7-small', 0.001, 7), price('openai/gpt-8-image', 0.001, 9), price('google/gpt-unknown', 0.001, 99)]);
  assert.equal(r.best, 'gpt-8-mid-2026-10-01'); assert.equal(r.second, 'gpt-7-small');
  assert.deepEqual(r.list.map(m => m.id), ['gpt-9-big', 'gpt-8-mid-2026-10-01', 'gpt-7-small', 'gpt-unknown']);
  assert.equal(O.rank('anthropic', ['claude-small-5-5', 'claude-big-5-6'], [price('anthropic/claude-small-5.5', 0.001, 1), price('anthropic/claude-big-5.6', 0.04, 2)]).best, 'claude-small-5-5');
});

test('every service gets its own address and header, and nothing else sees the key', async () => {
  let seen = answer({ choices: [{ message: { content: '<think>a</think>{"a":1}' } }] });
  assert.equal(await O.complete({ service: 'openai', key: 'K' }, 'm', ask), '{"a":1}');
  assert.equal(seen[0][0], 'https://api.openai.com/v1/chat/completions'); assert.equal(seen[0][1].headers.authorization, 'Bearer K');
  seen = answer({ content: [{ type: 'thinking', thinking: 'x' }, { type: 'text', text: 'OK' }] });
  assert.equal(await O.complete({ service: 'anthropic', key: 'K' }, 'm', ask), 'OK');
  const body = JSON.parse(seen[0][1].body);
  assert.equal(seen[0][0], 'https://api.anthropic.com/v1/messages'); assert.equal(seen[0][1].headers['x-api-key'], 'K'); assert.equal(body.system, 'S'); assert.equal(body.messages.length, 1);
});

test('refusals are told apart', async () => {
  for (const [status, body, code] of [[401, {}, 'bad_key'], [400, { error: 'API key not valid' }, 'bad_key'], [429, { error: { code: 'insufficient_quota' } }, 'no_credit'], [402, {}, 'no_credit'], [429, {}, 'too_fast'], [500, {}, 'refused']]) {
    answer(body, status); await assert.rejects(O.complete({ service: 'openai', key: 'K' }, 'm', ask), { code });
  }
  await assert.rejects(O.models({ service: 'other', key: 'K', base: 'http://plain.example' }), { code: 'bad_address' });
});
