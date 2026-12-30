import { test } from 'node:test';
import assert from 'node:assert/strict';
import * as M from '../docs/match.mjs';

const who = { goal: 'IT service management и ИИ', about: '', languages: 'български, английски', words: ['service manager', 'IT operations'], exclude: ['engineer'], places: ['bg', 'ch'], remote: true, days: 30 };
const now = Date.parse('2026-12-30'), ad = (title, more = {}) => ({ title, company: 'A', place: 'Sofia, Bulgaria', date: now, text: '', ...more });
const why = j => M.check(who, j, now).why;

test('titles, places, age and language decide what is kept', () => {
  assert.equal(why(ad('IT Service Manager')), '');
  assert.equal(why(ad('Head of Service Management')), '');
  assert.equal(why(ad('ServiceNow Developer')), 'words');
  assert.equal(why(ad('Service Manager Engineer')), 'excluded');
  assert.equal(why(ad('Service Manager', { place: 'Tokyo, Japan' })), 'place');
  assert.equal(why(ad('Service Manager', { date: now - 40 * 864e5 })), 'old');
  assert.equal(why(ad('Service Manager', { text: 'Fluent German is required for this role.' })), 'language');
  assert.equal(why(ad('Service Manager', { text: 'German is a plus.' })), '');
});

test('contact details never reach the AI', () => {
  const t = M.withoutContacts('Ana ana@x.bg +359 88 123 4567 linkedin.com/in/ana 2005 - 2010');
  assert.doesNotMatch(t, /ana@|4567|linkedin/); assert.match(t, /2005 - 2010/);
});

test('an advertisement is dropped only when both models say no', () => {
  const v = score => ({ score, partial: false, unsure: [] });
  assert.equal(M.together(v(20), v(30)).verdict, 'no');
  assert.equal(M.together(v(20), v(70)).verdict, 'maybe');
  assert.equal(M.together(v(70), v(20)).verdict, 'maybe');
  assert.equal(M.together(v(80), v(75)).verdict, 'yes');
  assert.equal(M.together(null, null), null);
});

test('a foreign language counts only when its quote stands in the advertisement', () => {
  const ai = quote => ({ role_fit: 9, requirements: [], languages: [{ language: 'German', level: 'required', quote }] });
  const job = ad('Service Manager', { text: 'You speak fluent German. '.padEnd(1000, 'x') });
  assert.deepEqual(M.verdict(ai('You speak fluent German'), job, who).asks, ['немски']);
  assert.deepEqual(M.verdict(ai('Deutsch zwingend'), job, who).asks, []);
});
