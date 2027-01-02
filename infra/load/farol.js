// k6 scenarios L1 to L5 (#282; the loads and the pass criteria are those of architecture.md §10.1).
// Run it with run.py, which makes the accounts, the event and the AI stub first (README.md).
//
// Open model: requests arrive at a set rate, whatever the time of each answer. The accounts take turns, so each one
// stays under the gateway's real limit (120 requests a minute, ADR-013 L-1), which is not raised for the test.
import http from 'k6/http';
import exec from 'k6/execution';
import { check, sleep } from 'k6';
import { SharedArray } from 'k6/data';
import { Counter, Trend } from 'k6/metrics';

const NAME = __ENV.SCENARIO;
const SCALE = Number(__ENV.SCALE || 1); // 1 is the whole load; less is a trial, never evidence
const RAMP = Number(__ENV.RAMP_S || 180);
const HOLD = Number(__ENV.HOLD_S || 600);
const STEP = Number(__ENV.STEP_S || 120); // L4
const WARM = 60; // seconds, L4: a JVM that just started is slow, and would end the run at its first step
const TARGET = Number(__ENV.PEAK || 200); // NFR-05
const PEAK = Math.ceil(TARGET * SCALE);
const DRAIN = 35; // seconds after the last request: the AI's 30 s are up (API outline §4.1)
const DROP = __ENV.SCENARIO === 'L5';

const accounts = new SharedArray('accounts', () => JSON.parse(open('/state/run.json')).accounts);
const run = JSON.parse(open('/state/run.json')).run;
const event = `${run.gateway}/api/v1/events/${run.eventId}`;

const helpCreated = new Counter('help_created');
const helpShown = new Counter('help_shown');
const helpSuggested = new Counter('help_suggested');
const helpNotTriaged = new Counter('help_not_triaged');
const helpVisible = new Trend('help_visible_ms', true); // SC2, NFR-02: from the send to the operator's list
const helpSuggestion = new Trend('help_suggestion_ms', true); // SC3
const announcementVisible = new Trend('announcement_visible_ms', true); // SC6, NFR-04

const read = (rate) => ({
  executor: 'ramping-arrival-rate', exec: 'participant', startRate: 0, timeUnit: '1s',
  preAllocatedVUs: Math.ceil(rate / 5), maxVUs: Math.ceil(rate),
  stages: [{ target: rate, duration: `${RAMP}s` }, { target: rate, duration: `${HOLD}s` }],
});
const publishing = {
  publisher: { executor: 'constant-arrival-rate', exec: 'publisher', rate: 1, timeUnit: '60s',
    duration: `${RAMP + HOLD}s`, preAllocatedVUs: 1 },
  // Phones that wait 10 s between two polls, as the page does, for SC6: the open model above never waits
  watchers: { executor: 'constant-vus', exec: 'watcher', vus: 20, duration: `${RAMP + HOLD + 15}s` },
};
const helpDuringThePeak = {
  help: { executor: 'constant-arrival-rate', exec: 'help', rate: 1, timeUnit: '1s', startTime: `${RAMP}s`,
    duration: `${HOLD}s`, preAllocatedVUs: 10, maxVUs: 60 },
  operator: { executor: 'constant-vus', exec: 'operator', vus: 1, startTime: `${RAMP}s`,
    duration: `${HOLD + DRAIN}s` },
  limits: { executor: 'per-vu-iterations', exec: 'limits', vus: 1, iterations: 1, startTime: `${RAMP + HOLD / 2}s` },
};
// 300 is the stress goal, 1.5 times the target; then 400, 600 ... to 3,000/s
const STEPS = [200, 300].concat(Array.from({ length: 14 }, (_, i) => 200 * (i + 2))).map((rate) => Math.ceil(rate * SCALE));

const scenarios = {
  L1: { smoke: { executor: 'constant-vus', exec: 'smoke', vus: 1, duration: __ENV.SMOKE_S ? `${__ENV.SMOKE_S}s` : '60s' } },
  L2: { read: read(PEAK), ...publishing },
  L3: { read: read(PEAK), ...publishing, ...helpDuringThePeak },
  L4: { stress: { executor: 'ramping-arrival-rate', exec: 'stress', startRate: STEPS[0] / 2, timeUnit: '1s',
    preAllocatedVUs: Math.ceil(200 * SCALE), maxVUs: Math.ceil(2500 * SCALE),
    stages: [{ target: STEPS[0] / 2, duration: `${WARM}s` }].concat(STEPS.flatMap((rate) => [{ target: rate, duration: '0s' }, { target: rate, duration: `${STEP}s` }])) } },
  L5: { read: read(PEAK), ...publishing, ...helpDuringThePeak },
};

const seen = ['p(95)>=0']; // no criterion: only makes the summary show it
const thresholds = {
  'http_req_duration{service:events}': seen, 'http_req_duration{service:transports}': seen,
  'http_req_duration{service:auth-users}': seen, 'http_req_duration{service:badges}': seen,
  'http_req_duration{service:reports}': seen,
};
if (NAME === 'L1') {
  Object.assign(thresholds, { http_req_failed: ['rate==0'], checks: ['rate==1'] });
} else if (NAME === 'L4') {
  for (const [i, rate] of STEPS.entries()) { // the limit is the first step that fails one of these: the run ends there
    // k6 counts the delay from the start of the run, so each step needs its own
    const stop = { abortOnFail: true, delayAbortEval: `${WARM + STEP * i + STEP / 4}s` };
    thresholds[`http_req_duration{step:${rate}}`] = [{ threshold: 'p(95)<1000', ...stop }];
    thresholds[`http_req_failed{step:${rate}}`] = [{ threshold: 'rate<0.05', ...stop }];
  }
} else {
  Object.assign(thresholds, {
    'http_req_failed{kind:read}': ['rate<0.01'],
    'http_req_duration{kind:read}': ['p(95)<500', 'p(99)<1500'],
    'dropped_iterations': [`count<${Math.ceil(PEAK * (RAMP / 2 + HOLD) * 0.01)}`], // k6 kept up with the rate
    'announcement_visible_ms': ['max<=15000'], // of the ones published, so all must be
    'checks{kind:publish}': ['rate==1'],
  });
  if (NAME !== 'L2') {
    Object.assign(thresholds, {
      'http_req_failed{kind:help}': ['rate==0'], 'help_visible_ms': ['p(95)<=5000'],
      'http_req_duration{kind:help}': seen, 'checks{kind:limit}': ['rate==1'],
    });
  }
  if (NAME === 'L3') {
    thresholds.help_suggestion_ms = seen; // SC3 is reported, not a criterion at this rate (NFRs §7.1)
  }
}

export const options = {
  scenarios: scenarios[NAME],
  thresholds,
  discardResponseBodies: true,
  batchPerHost: 50,
  batch: 50,
  summaryTrendStats: ['min', 'med', 'avg', 'p(90)', 'p(95)', 'p(99)', 'max', 'count'],
  setupTimeout: '60s',
  teardownTimeout: '120s',
};

const as = (account, tags, more) => ({ headers: { Authorization: `Bearer ${account.token}` }, tags, ...more });
const turn = () => accounts[exec.scenario.iterationInTest % accounts.length];
const json = (account, tags, more) => {
  const params = as(account, tags, { responseType: 'text', ...more });
  params.headers['Content-Type'] = 'application/json';
  return params;
};
const pick = (list) => list[Math.floor(Math.random() * list.length)];

let cursor; // each virtual user's own, as each phone's
function pollAnnouncements(account, tags) {
  const answer = http.get(`${event}/announcements${cursor === undefined ? '' : `?after=${cursor}`}`,
    json(account, { service: 'events', name: 'announcements', ...tags }));
  if (answer.status !== 200) {
    return [];
  }
  const first = cursor === undefined;
  const body = answer.json();
  cursor = body.cursor;
  return first ? [] : body.items;
}

/** One request of the end of a concert: 85 % announcements, 8 % transport, 5 % map, 2 % other. */
function oneRead(account, tags) {
  const get = (service, name, url) => http.get(url, as(account, { service, name, ...tags }));
  const dice = Math.random() * 100;
  if (dice < 85) {
    pollAnnouncements(account, tags);
  } else if (dice < 93) {
    const name = pick(['transport-options', 'bus-observations']);
    get('transports', name, `${event}/${name}`);
  } else if (dice < 98) {
    // The image is immutable per version and cached by the browser: one download in ten opens of the map
    if (Math.random() < 0.1) {
      get('events', 'map-image', `${event}/map-versions/${run.mapVersion}/image`);
    } else {
      get('events', 'map', `${event}/map-versions/current`);
    }
  } else {
    pick([
      () => get('auth-users', 'memberships', `${run.gateway}/api/v1/me/memberships`),
      () => get('badges', 'badges', `${run.gateway}/api/v1/me/badges`),
      () => get('reports', 'my-requests', `${event}/help-requests?mine=true`),
      () => get('reports', 'reports', `${event}/reports`),
    ])();
  }
}

export function participant() {
  oneRead(turn(), { kind: 'read' });
}

export function stress() {
  const step = Math.min(STEPS.length - 1, Math.floor((Date.now() - exec.scenario.startTime - WARM * 1000) / (STEP * 1000)));
  oneRead(turn(), { kind: 'read', step: step < 0 ? 'warm-up' : String(STEPS[step]) });
}

export function publisher() {
  const answer = http.post(`${event}/announcements`, JSON.stringify({ message: `k6 ${Date.now()}` }),
    json(run.admin, { kind: 'publish', service: 'events', name: 'publish' }));
  check(answer, { 'announcement published': (r) => r.status === 201 }, { kind: 'publish' });
}

export function watcher() {
  for (const item of pollAnnouncements(run.watchers[exec.vu.idInTest % run.watchers.length], { kind: 'watch' })) {
    announcementVisible.add(Date.now() - Number(item.message.split(' ')[1]));
  }
  sleep(10);
}

const uuid = () => 'xxxxxxxx-xxxx-4xxx-8xxx-xxxxxxxxxxxx'.replace(/x/g, () => Math.floor(Math.random() * 16).toString(16));

function ask(account, text, tags, more) {
  const body = { clientRequestId: uuid(), description: text,
    location: { mapVersion: run.mapVersion, x: Math.random(), y: Math.random() } };
  return http.post(`${event}/help-requests`, JSON.stringify(body),
    json(account, { service: 'reports', name: 'help-create', ...tags }, more));
}

export function help() {
  if (ask(turn(), `k6 ${Date.now()} friend fainted near the stage`, { kind: 'help' }).status === 201) {
    helpCreated.add(1);
  }
}

const mine = (item) => typeof item.description === 'string' && item.description.startsWith('k6 ');
const sentAt = (item) => Number(item.description.split(' ')[1]);

function controlRoom(since) {
  const query = since ? `?updatedSince=${encodeURIComponent(since)}` : '';
  const answer = http.get(`${event}/help-requests${query}`,
    json(run.admin, { kind: 'operator', service: 'reports', name: 'operator-list' }));
  return answer.status === 200 ? answer.json() : undefined;
}

let since;
const shown = new Set();
const suggested = new Set();
/** The control room's page: a poll every 2 s. */
export function operator() {
  const list = controlRoom(since);
  if (list) {
    since = list.serverTime;
    for (const item of list.items.filter(mine)) {
      if (!shown.has(item.id)) {
        shown.add(item.id);
        helpVisible.add(Date.now() - sentAt(item));
      }
      if (item.triage.state === 'Suggested' && !suggested.has(item.id)) {
        suggested.add(item.id);
        helpSuggestion.add(Date.now() - sentAt(item));
      }
    }
  }
  sleep(2);
}

/** NFR-17 during the run: at each limit, 429 with Retry-After. Its accounts do nothing else. */
export function limits() {
  const tags = { kind: 'limit' };
  const expected = { responseCallback: http.expectedStatuses(200, 201, 429) };
  const refused = (r) => r.status === 429 && Number(r.headers['Retry-After']) > 0;
  const asked = Array.from({ length: 6 }, () => ask(run.limited[0], 'limit check', tags, expected));
  check(asked, {
    'five help requests are saved': (all) => all.slice(0, 5).every((r) => r.status === 201),
    'the sixth is 429 with Retry-After': (all) => refused(all[5]),
  }, tags);
  let last; // 50 at a time: one by one, slow answers never reach 120 a minute
  for (let i = 0; i < 6 && !last; i++) {
    last = http.batch(Array.from({ length: 50 }, () => ['GET', `${event}/announcements`, null,
      as(run.limited[1], { service: 'gateway', name: 'limit', ...tags }, expected)])).find(refused);
  }
  check(last, { 'past 120 calls a minute is 429 with Retry-After': Boolean }, tags);
}

/** L1: the reads the participant's and the operator's pages poll or open first, and one of each write a participant sends. */
export function smoke() {
  const participant = turn();
  const ok = (name, answer, status = 200) => check(answer, { [`${name} answers ${status}`]: (r) => r.status === status });
  const get = (service, name, url, account = participant) => ok(name, http.get(url, as(account, { service, name })));
  get('auth-users', 'me', `${run.gateway}/api/v1/me`);
  get('auth-users', 'memberships', `${run.gateway}/api/v1/me/memberships`);
  get('badges', 'badges', `${run.gateway}/api/v1/me/badges`);
  get('events', 'event', event);
  get('events', 'announcements', `${event}/announcements`);
  get('events', 'map', `${event}/map-versions/current`);
  get('events', 'map-image', `${event}/map-versions/${run.mapVersion}/image`);
  get('transports', 'transport-options', `${event}/transport-options`);
  get('transports', 'bus-observations', `${event}/bus-observations`);
  get('reports', 'my-requests', `${event}/help-requests?mine=true`);
  get('reports', 'reports', `${event}/reports`);
  get('reports', 'operator-list', `${event}/help-requests`, run.admin);
  get('reports', 'triage-status', `${event}/triage-status`, run.admin);
  get('reports', 'field-tasks', `${event}/field-tasks`, run.admin);
  get('events', 'teams', `${event}/teams`, run.admin);
  if (exec.scenario.iterationInTest < 5) { // under the limits of the accounts it uses
    ok('help-create', ask(participant, 'smoke', {}), 201);
    ok('report-create', http.post(`${event}/reports`, JSON.stringify({ type: 'WcProblem', clientRequestId: uuid(),
      location: { mapVersion: run.mapVersion, x: 0.5, y: 0.5 } }),
    json(participant, { service: 'reports', name: 'report-create' })), 201);
  }
  sleep(2); // the EventAdmin makes 4 calls each time: at most 30 times a minute, under its limit of 120
}

/** After the last request's 30 s: what the control room shows, read again from the start. */
export function teardown() {
  if (NAME !== 'L3' && NAME !== 'L5') {
    return;
  }
  let list = controlRoom();
  for (let i = 0; i < 5 && !list; i++) { // one 503 here is not a lost help request
    sleep(2);
    list = controlRoom();
  }
  const items = (list || { items: [] }).items.filter(mine);
  helpShown.add(items.length);
  helpSuggested.add(items.filter((item) => item.triage.state === 'Suggested').length);
  helpNotTriaged.add(items.filter((item) => item.triage.state === 'NotTriaged').length);
}

export function handleSummary(data) {
  const count = (name) => (data.metrics[name] ? data.metrics[name].values.count : 0);
  if (NAME === 'L4') { // it always ends at a failed step: the result is the last one that held (NFR-05: 1.5 times the target)
    const held = (rate) => ['http_req_duration', 'http_req_failed'].every((metric) => {
      const m = data.metrics[`${metric}{step:${rate}}`];
      return m && Object.values(m.thresholds).every((t) => t.ok);
    }) && count(`http_req_duration{step:${rate}}`) >= rate * STEP * 0.95; // and k6 did send that rate
    const broken = STEPS.findIndex((rate) => !held(rate));
    const sustained = broken === 0 ? 0 : STEPS[(broken === -1 ? STEPS.length : broken) - 1];
    return { '/state/summary.json': JSON.stringify({ sustained, summary: data,
      failed: sustained < 1.5 * TARGET ? [`sustained ${sustained} requests/s, under ${1.5 * TARGET}`] : [] }, null, 1) };
  }
  const failed = Object.entries(data.metrics).flatMap(([metric, m]) => Object.entries(m.thresholds || {})
    .filter(([, t]) => !t.ok).map(([t]) => `${metric}: ${t}`));
  if (NAME !== 'L1') { // each of the 20 watchers gets each announcement, but the ones of its first poll
    const delivered = count('announcement_visible_ms');
    const due = Math.floor(0.95 * 20 * Math.floor((RAMP + HOLD) / 60));
    if (delivered < due) {
      failed.push(`announcements: ${delivered} deliveries, under ${due}`);
    }
  }
  if (NAME === 'L3' || NAME === 'L5') {
    const created = count('help_created');
    const expected = Math.floor(HOLD);
    if (created < expected - 1 || count('help_shown') !== created) {
      failed.push(`help requests: ${expected} due, ${created} saved, ${count('help_shown')} shown`);
    }
    if (DROP && count('help_not_triaged') !== created) {
      failed.push(`Not triaged: ${count('help_not_triaged')} of ${created}`);
    }
  }
  return { '/state/summary.json': JSON.stringify({ failed, summary: data }, null, 1) };
}
