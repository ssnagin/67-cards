import http from 'k6/http';
import { check, fail, sleep } from 'k6';
import exec from 'k6/execution';
import { Rate, Counter } from 'k6/metrics';
import encoding from 'k6/encoding';

if (!__ENV.BASE_URL) fail('Set BASE_URL to the backend API origin');
const base = __ENV.BASE_URL.replace(/\/$/, '');
const profile = __ENV.PROFILE || 'game';
const users = Number(__ENV.USERS || 1);
const fixture = JSON.parse(open(__ENV.FIXTURE || './fixture.json'));
const errors = new Rate('operation_errors');
const answers = new Counter('quiz_answers');
const edits = new Counter('card_updates');
if (!['game', 'edit', 'mixed'].includes(profile) || ![1, 10, 30, 100].includes(users)) fail('PROFILE must be game, edit or mixed; USERS must be 1, 10, 30 or 100');
const editorCount = profile === 'edit' ? users : profile === 'mixed' ? Math.max(1, Math.floor(users * 0.2)) : 0;
const playerCount = users - editorCount;
export const options = {
  setupTimeout: '5m',
  scenarios: { people: { executor: 'constant-vus', vus: users, duration: __ENV.DURATION || '2m', gracefulStop: '30s' } },
  thresholds: { operation_errors: ['rate<0.01'], http_req_duration: ['p(95)<1000'] },
};
function request(method, path, body, headers, name, expected = 200) {
  const res = http.request(method, base + path, body === null ? null : JSON.stringify(body), {
    headers: { 'Content-Type': 'application/json', ...headers }, tags: { name }, timeout: '15s',
  });
  const ok = res.status === expected;
  errors.add(!ok, { operation: name });
  check(res, { [`${name}: HTTP ${expected}`]: () => ok });
  return res;
}
function json(res, name) { try { return res.json(); } catch (_) { fail(`${name}: response was not JSON (HTTP ${res.status})`); } }
function login(user) {
  if (!user || !user.email || !user.password) fail('Missing test account in fixture');
  const res = request('POST', '/api/auth/login', { email: user.email, password: user.password }, {}, 'login');
  if (res.status !== 200) fail('Test account login failed');
  const token = json(res, 'login').accessToken;
  if (!token) fail('Login returned no access token');
  return { Authorization: `Bearer ${token}` };
}
function uuid() { return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, c => { const r = Math.random() * 16 | 0; return (c === 'x' ? r : (r & 3 | 8)).toString(16); }); }
function side(text) { return { blocks: [{ type: 'text', content: text }] }; }
function card(text) { return { front: side(text), back: side('Тестовый ответ'), quizOptions: ['Да', 'Нет'], correctOption: 0 }; }
let state = null;
export function setup() {
  const data = { players: [], rooms: [], editor: null };
  if (editorCount) data.editor = login(fixture.editor);
  if (playerCount && (!Array.isArray(fixture.rooms) || fixture.rooms.length < Math.ceil(playerCount / 30))) fail(`Need at least ${Math.ceil(playerCount / 30)} prepared rooms`);
  for (let i = 0; i < Math.ceil(playerCount / 30); i++) {
    const room = fixture.rooms[i], auth = login(room);
    const res = request('GET', `/api/sessions/${room.sessionId}`, null, auth, 'host_lobby');
    if (res.status !== 200) fail('Cannot read prepared room');
    const lobby = json(res, 'host_lobby');
    if (lobby.status !== 'LOBBY' || lobby.players.length) fail('Rooms must be empty and in LOBBY');
    data.rooms.push({ id: room.sessionId, auth, code: lobby.code, inviteId: lobby.inviteId });
  }
  // The backend permits 60 join attempts per source per minute; leave margin.
  for (let i = 0; i < playerCount; i++) {
    const room = data.rooms[Math.floor(i / 30)];
    const res = request('POST', '/api/lobby/join', { code: room.code, inviteId: room.inviteId, name: `Нагрузка ${i + 1}` }, { 'X-Join-Request-Id': uuid(), 'X-Join-Request-Secret': encoding.b64encode(uuid().replace(/-/g, ''), 'rawurl') }, 'join');
    if (res.status !== 200) fail(`Join failed for player ${i + 1}; check rate limit and room setup`);
    const joined = json(res, 'join');
    data.players.push({ room: room.id, token: joined.token });
    if (i + 1 < playerCount) sleep(1.2);
  }
  for (const room of data.rooms) {
    const res = request('POST', `/api/sessions/${room.id}/game/start`, null, room.auth, 'game_start');
    if (res.status !== 200) fail('Could not start quiz; publish a valid quiz first');
  }
  return data;
}
export default function (data) {
  const index = exec.vu.idInTest - 1;
  if (index >= playerCount) {
    if (!state) {
      const deck = request('POST', '/api/decks', { title: `Нагрузочный тест ${Date.now()} ${index}`, description: 'Удалить после теста', type: 'QUIZ', isPublic: false }, data.editor, 'deck_create', 201);
      if (deck.status !== 201) fail('Cannot create test deck');
      const deckId = json(deck, 'deck_create').id;
      const created = request('POST', `/api/decks/${deckId}/cards`, card('Первый вопрос'), data.editor, 'card_create', 201);
      if (created.status !== 201) fail('Cannot create test card');
      state = { deckId, cardId: json(created, 'card_create').id };
    }
    const root = `/api/decks/${state.deckId}/cards`;
    request('GET', '/api/decks?page=0&size=20', null, data.editor, 'deck_list');
    request('GET', root, null, data.editor, 'card_list');
    const updated = request('PUT', `${root}/${state.cardId}`, card(`Вопрос ${Date.now()}`), data.editor, 'card_update');
    if (updated.status === 200) edits.add(1);
    sleep(2 + Math.random() * 2);
    return;
  }
  const player = data.players[index], headers = { 'X-Player-Token': player.token };
  const result = request('GET', `/api/lobby/${player.room}/game`, null, headers, 'game_poll');
  if (result.status === 200) {
    const view = json(result, 'game_poll');
    if (view.type === 'QUIZ' && view.phase === 'OPEN' && view.roundId && (!state || state.round !== view.roundId)) {
      const reply = request('POST', `/api/lobby/${player.room}/game/answer`, { roundId: view.roundId, option: 0 }, headers, 'quiz_answer');
      if (reply.status === 200) { answers.add(1); state = { round: view.roundId }; }
    }
  }
  // One virtual participant advances completed rounds for all prepared rooms.
  if (index === 0) for (const room of data.rooms) {
    const res = request('GET', `/api/sessions/${room.id}/game`, null, room.auth, 'host_poll');
    if (res.status === 200) {
      const view = json(res, 'host_poll');
      if (view.status === 'RUNNING' && view.phase === 'RESULT' && view.roundId) request('POST', `/api/sessions/${room.id}/game/next`, { roundId: view.roundId }, room.auth, 'next_round');
    }
  }
  sleep(1.5 + Math.random());
}
