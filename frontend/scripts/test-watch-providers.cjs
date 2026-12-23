const assert = require('assert').strict;
const fs = require('fs');
const path = require('path');
const ts = require('typescript');
const vm = require('vm');

const requests = [];
let tmdb;
let movie;
const sandbox = {
  process: { env: { TMDB_KEY: 'tmdb-test' } },
  URL, AbortController, setTimeout, clearTimeout,
  fetch: async input => {
    requests.push(new URL(input));
    return tmdb();
  }
};
vm.createContext(sandbox);

// Loads a TypeScript module with its relative imports, so the route runs with the real lib code.
const modules = new Map();
function load(file) {
  if (modules.has(file)) return modules.get(file).exports;
  const module = { exports: {} };
  modules.set(file, module);
  const { outputText } = ts.transpileModule(fs.readFileSync(file, 'utf8'), {
    compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2019, esModuleInterop: true }
  });
  const require = name => load(path.resolve(path.dirname(file), name) + '.ts');
  vm.runInContext(`(function (exports, require, module) {${outputText}\n})`, sandbox)(module.exports, require, module);
  return module.exports;
}
const root = path.join(__dirname, '..');
// Only the backend call is stubbed; the error class stays the real one.
load(path.join(root, 'lib/backend.ts')).backendRequest = async () => movie;
const handler = load(path.join(root, 'pages/api/movies/[id]/providers.ts')).default;

async function get(id = '1', method = 'GET') {
  const res = {
    setHeader() {},
    status(code) { this.code = code; return this; },
    json(body) { this.body = JSON.parse(JSON.stringify(body)); }
  };
  await handler({ method, query: { id } }, res);
  return res;
}
const reply = body => async () => ({ ok: true, json: async () => body });
const empty = { link: null, groups: { stream: [], rent: [], buy: [] } };

async function run() {
  movie = { id: 1, tmdbId: 157336 };
  const netflix = { provider_id: 8, provider_name: 'Netflix', logo_path: '/n.jpg' };
  const local = { provider_id: 1, provider_name: 'Local', logo_path: '/l.jpg' };
  const many = Array.from({ length: 10 }, (_, i) => ({ provider_id: 100 + i, provider_name: 'Shop ' + i, logo_path: '/s.jpg' }));
  tmdb = reply({ results: {
    US: { flatrate: [local, netflix], rent: many },
    TH: { flatrate: [netflix, { ...local, provider_id: 2 }, { provider_id: 9, provider_name: 'No logo' }] },
    JP: { flatrate: [netflix] }
  } });
  let res = await get();
  assert.equal(res.code, 200);
  assert.equal(res.body.link, 'https://www.themoviedb.org/movie/157336/watch');
  assert.deepEqual(res.body.groups.stream.map(item => item.name), ['Netflix', 'Local']);
  assert.deepEqual(res.body.groups.stream[0], { id: 8, name: 'Netflix', logoPath: '/n.jpg' });
  assert.equal(res.body.groups.rent.length, 8);
  assert.deepEqual(res.body.groups.buy, []);
  assert.equal(requests[0].pathname, '/3/movie/157336/watch/providers');

  tmdb = reply({ results: {} });
  res = await get();
  assert.equal(res.code, 200);
  assert.deepEqual(res.body, empty);

  for (const failing of [
    async () => ({ ok: false, status: 500 }),
    async () => { throw new Error('request to https://api.themoviedb.org/?api_key=tmdb-test failed'); }
  ]) {
    tmdb = failing;
    res = await get();
    assert.equal(res.code, 502);
    assert.equal(JSON.stringify(res.body).includes('tmdb-test'), false);
  }

  const before = requests.length;
  movie = { id: 1, tmdbId: null };
  assert.deepEqual((await get()).body, empty);
  movie = { id: 1, tmdbId: 157336 };
  delete sandbox.process.env.TMDB_KEY;
  assert.deepEqual((await get()).body, empty);
  assert.equal((await get('abc')).code, 400);
  assert.equal((await get('1', 'POST')).code, 405);
  assert.equal(requests.length, before);
  console.log('Watch providers: PASS (merged countries, group limit, no data, TMDB failure, no tmdbId/key, validation)');
}
run().catch(error => { console.error(error); process.exitCode = 1; });
