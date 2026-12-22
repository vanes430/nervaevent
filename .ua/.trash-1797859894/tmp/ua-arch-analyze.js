#!/usr/bin/env node
'use strict';

const fs = require('fs');

function fail(msg) {
  console.error(msg);
  process.exit(1);
}

const inputPath = process.argv[2];
const outputPath = process.argv[3];
if (!inputPath || !outputPath) fail('Usage: node ua-arch-analyze.js <input.json> <output.json>');

let data;
try {
  data = JSON.parse(fs.readFileSync(inputPath, 'utf8'));
} catch (e) {
  fail(`Failed to read input: ${e.message}`);
}

const fileNodes = Array.isArray(data.fileNodes) ? data.fileNodes : [];
const importEdges = Array.isArray(data.importEdges) ? data.importEdges : [];
const allEdges = Array.isArray(data.allEdges) ? data.allEdges : [];

const nodeById = new Map();
for (const n of fileNodes) nodeById.set(n.id, n);

const normalizePath = (p) => String(p || '').replace(/\\/g, '/').replace(/^\.\//, '');

// ---------- A. Directory Grouping ----------
function commonDirPrefix(paths) {
  const dirs = paths.map((p) => {
    const parts = normalizePath(p).split('/');
    parts.pop();
    return parts;
  });
  if (dirs.length === 0) return [];
  let prefix = dirs[0].slice();
  for (const d of dirs) {
    let i = 0;
    while (i < prefix.length && i < d.length && prefix[i] === d[i]) i++;
    prefix = prefix.slice(0, i);
    if (prefix.length === 0) break;
  }
  return prefix;
}

const allPaths = fileNodes.map((n) => normalizePath(n.filePath || n.name));
const commonPrefix = commonDirPrefix(allPaths);
const commonPrefixLen = commonPrefix.length;

function groupFor(node) {
  const p = normalizePath(node.filePath || node.name);
  const parts = p.split('/');
  if (parts.length > 1) {
    const rel = parts.slice(0, -1);
    if (rel.length > commonPrefixLen) return rel[commonPrefixLen];
    // file sits directly in common prefix or root
    return 'root';
  }
  return 'root';
}

const directoryGroups = {};
for (const n of fileNodes) {
  const g = groupFor(n);
  if (!directoryGroups[g]) directoryGroups[g] = [];
  directoryGroups[g].push(n.id);
}

// ---------- B. Node Type Grouping ----------
const nodeTypeGroups = {};
for (const n of fileNodes) {
  const t = n.type || 'unknown';
  if (!nodeTypeGroups[t]) nodeTypeGroups[t] = [];
  nodeTypeGroups[t].push(n.id);
}

// ---------- C. Import Adjacency Matrix ----------
const fanIn = {};
const fanOut = {};
for (const n of fileNodes) {
  fanIn[n.id] = 0;
  fanOut[n.id] = 0;
}
const groupOf = new Map();
for (const [g, ids] of Object.entries(directoryGroups)) {
  for (const id of ids) groupOf.set(id, g);
}

const validImports = [];
for (const e of importEdges) {
  if (!nodeById.has(e.source) || !nodeById.has(e.target)) continue;
  if (e.source === e.target) continue;
  validImports.push(e);
  fanOut[e.source] = (fanOut[e.source] || 0) + 1;
  fanIn[e.target] = (fanIn[e.target] || 0) + 1;
}

const groupAdjacency = {};
for (const g of Object.keys(directoryGroups)) {
  groupAdjacency[g] = { imports: {}, importedBy: {} };
}
for (const e of validImports) {
  const gs = groupOf.get(e.source);
  const gt = groupOf.get(e.target);
  if (!gs || !gt) continue;
  if (gs !== gt) {
    groupAdjacency[gs].imports[gt] = (groupAdjacency[gs].imports[gt] || 0) + 1;
    groupAdjacency[gt].importedBy[gs] = (groupAdjacency[gt].importedBy[gs] || 0) + 1;
  }
}

// ---------- D. Cross-Category Dependency Analysis ----------
const crossMap = new Map();
for (const e of allEdges) {
  const s = nodeById.get(e.source);
  const t = nodeById.get(e.target);
  if (!s || !t) continue; // file-level edges only
  const key = `${s.type}|${t.type}|${e.type || 'related'}`;
  crossMap.set(key, (crossMap.get(key) || 0) + 1);
}
const crossCategoryEdges = [...crossMap.entries()].map(([k, count]) => {
  const [fromType, toType, edgeType] = k.split('|');
  return { fromType, toType, edgeType, count };
}).sort((a, b) => b.count - a.count);

// ---------- E. Inter-Group Import Frequency ----------
const interMap = new Map();
for (const e of validImports) {
  const gs = groupOf.get(e.source);
  const gt = groupOf.get(e.target);
  if (!gs || !gt || gs === gt) continue;
  const key = `${gs}|${gt}`;
  interMap.set(key, (interMap.get(key) || 0) + 1);
}
const interGroupImports = [...interMap.entries()].map(([k, count]) => {
  const [from, to] = k.split('|');
  return { from, to, count };
}).sort((a, b) => b.count - a.count);

// ---------- F. Intra-Group Import Density ----------
const intraGroupDensity = {};
for (const g of Object.keys(directoryGroups)) {
  let internalEdges = 0;
  let totalEdges = 0;
  for (const e of validImports) {
    const gs = groupOf.get(e.source);
    const gt = groupOf.get(e.target);
    if (gs === g || gt === g) totalEdges++;
    if (gs === g && gt === g) internalEdges++;
  }
  intraGroupDensity[g] = {
    internalEdges,
    totalEdges,
    density: totalEdges > 0 ? Number((internalEdges / totalEdges).toFixed(3)) : 0,
  };
}

// ---------- G. Directory Pattern Matching ----------
const DIR_PATTERNS = {
  routes: 'api', api: 'api', controllers: 'api', controller: 'api', endpoints: 'api',
  handlers: 'api', routers: 'api', blueprints: 'api', serializers: 'api',
  services: 'service', core: 'service', lib: 'service', domain: 'service', logic: 'service',
  internal: 'service', signals: 'service', composables: 'service', mailers: 'service',
  jobs: 'service', channels: 'service',
  models: 'data', db: 'data', data: 'data', persistence: 'data', repository: 'data',
  entities: 'data', entity: 'data', migrations: 'data', sql: 'data', database: 'data',
  schema: 'data',
  components: 'ui', views: 'ui', pages: 'ui', ui: 'ui', layouts: 'ui', screens: 'ui',
  middleware: 'middleware', plugins: 'middleware', interceptors: 'middleware', guards: 'middleware',
  utils: 'utility', helpers: 'utility', common: 'utility', shared: 'utility', tools: 'utility',
  pkg: 'utility', templatetags: 'utility',
  config: 'config', constants: 'config', env: 'config', settings: 'config',
  management: 'config', commands: 'config',
  __tests__: 'test', test: 'test', tests: 'test', spec: 'test', specs: 'test',
  types: 'types', interfaces: 'types', schemas: 'types', contracts: 'types', dtos: 'types',
  dto: 'types', request: 'types', response: 'types',
  hooks: 'hooks',
  store: 'state', state: 'state', reducers: 'state', actions: 'state', slices: 'state',
  assets: 'assets', static: 'assets', public: 'assets',
  cmd: 'entry', bin: 'entry',
  docs: 'documentation', documentation: 'documentation', wiki: 'documentation',
  deploy: 'infrastructure', deployment: 'infrastructure', infra: 'infrastructure',
  infrastructure: 'infrastructure', k8s: 'infrastructure', kubernetes: 'infrastructure',
  helm: 'infrastructure', charts: 'infrastructure', terraform: 'infrastructure', tf: 'infrastructure',
  docker: 'infrastructure',
  '.github': 'ci-cd', '.gitlab': 'ci-cd', '.circleci': 'ci-cd',
};

function patternForGroup(g) {
  const lower = g.toLowerCase();
  if (DIR_PATTERNS[lower]) return DIR_PATTERNS[lower];
  if (lower === 'root') return 'root';
  return 'unknown';
}

const patternMatches = {};
for (const g of Object.keys(directoryGroups)) {
  patternMatches[g] = patternForGroup(g);
}

// ---------- H. Deployment Topology Detection ----------
function baseName(p) { return normalizePath(p).split('/').pop(); }
const allFilePaths = fileNodes.map((n) => normalizePath(n.filePath || n.name));
const infraFiles = [];
let hasDockerfile = false, hasCompose = false, hasK8s = false, hasTerraform = false, hasCI = false;
for (const p of allFilePaths) {
  const b = baseName(p);
  const lp = p.toLowerCase();
  if (/^dockerfile(\.|$)/.test(b.toLowerCase())) { hasDockerfile = true; infraFiles.push(p); }
  else if (/^docker-compose.*\.ya?ml$/.test(b.toLowerCase())) { hasCompose = true; infraFiles.push(p); }
  else if (/\.(tf|tfvars)$/.test(lp)) { hasTerraform = true; infraFiles.push(p); }
  else if (/(^|\/)(k8s|kubernetes|helm|charts)\//.test(lp) && /\.ya?ml$/.test(lp)) { hasK8s = true; infraFiles.push(p); }
  else if (/^\.github\/workflows\//.test(p) || /^\.gitlab-ci\.ya?ml$/.test(b) || b === 'Jenkinsfile' || b === 'Makefile') {
    hasCI = /^\.github\/workflows\//.test(p) || b === '.gitlab-ci.yml' || b === 'Jenkinsfile';
    infraFiles.push(p);
  }
}
const deploymentTopology = { hasDockerfile, hasCompose, hasK8s, hasTerraform, hasCI, infraFiles };

// ---------- I. Data Pipeline Detection ----------
const schemaFiles = [];
const migrationFiles = [];
const dataModelFiles = [];
const apiHandlerFiles = [];
for (const n of fileNodes) {
  const p = normalizePath(n.filePath || n.name);
  const lp = p.toLowerCase();
  const tags = Array.isArray(n.tags) ? n.tags : [];
  if (/\.(sql|graphql|gql|proto|prisma)$/.test(lp) || /(^|\/)schema/.test(lp)) schemaFiles.push(p);
  if (/(^|\/)migrations?\//.test(lp)) migrationFiles.push(p);
  if (/(^|\/)(models?|entities|entity|dto|types?)\//.test(lp) || tags.includes('data-model') || tags.includes('model')) dataModelFiles.push(p);
  if (/(^|\/)(routes?|controllers?|handlers?|endpoints?|api)\//.test(lp) || tags.includes('api-handler') || tags.includes('command')) apiHandlerFiles.push(p);
}
const dataPipeline = { schemaFiles, migrationFiles, dataModelFiles, apiHandlerFiles };

// ---------- J. Documentation Coverage ----------
const docFiles = fileNodes.filter((n) => n.type === 'document' || /\.(md|rst)$/i.test(n.filePath || n.name));
const docMentions = new Map();
for (const d of docFiles) {
  const text = `${d.summary || ''} ${(d.tags || []).join(' ')}`;
  for (const g of Object.keys(directoryGroups)) {
    if (new RegExp(`\\b${g.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}\\b`, 'i').test(text)) {
      docMentions.set(g, (docMentions.get(g) || 0) + 1);
    }
  }
}
const groupsWithDocsList = [];
const undocumentedGroups = [];
for (const g of Object.keys(directoryGroups)) {
  const hasReadme = allFilePaths.some((p) => normalizePath(p).toLowerCase() === `${g.toLowerCase()}/readme.md`);
  const mentions = docMentions.get(g) || 0;
  if (hasReadme || mentions > 0) groupsWithDocsList.push(g);
  else undocumentedGroups.push(g);
}
const totalGroups = Object.keys(directoryGroups).length;
const docCoverage = {
  groupsWithDocs: groupsWithDocsList.length,
  totalGroups,
  coverageRatio: totalGroups > 0 ? Number((groupsWithDocsList.length / totalGroups).toFixed(2)) : 0,
  undocumentedGroups,
};

// ---------- K. Dependency Direction ----------
const pairCounts = new Map();
for (const e of validImports) {
  const gs = groupOf.get(e.source);
  const gt = groupOf.get(e.target);
  if (!gs || !gt || gs === gt) continue;
  const a = gs < gt ? gs : gt;
  const b = gs < gt ? gt : gs;
  const key = `${a}|${b}`;
  const rec = pairCounts.get(key) || { a, b, aToB: 0, bToA: 0 };
  if (gs === a) rec.aToB++;
  else rec.bToA++;
  pairCounts.set(key, rec);
}
const dependencyDirection = [];
for (const { a, b, aToB, bToA } of pairCounts.values()) {
  if (aToB === bToA) continue;
  if (aToB > bToA) dependencyDirection.push({ dependent: a, dependsOn: b, count: aToB, reverseCount: bToA });
  else dependencyDirection.push({ dependent: b, dependsOn: a, count: bToA, reverseCount: aToB });
}
dependencyDirection.sort((x, y) => y.count - x.count);

// ---------- File stats ----------
const filesPerGroup = {};
for (const [g, ids] of Object.entries(directoryGroups)) filesPerGroup[g] = ids.length;
const nodeTypeCounts = {};
for (const [t, ids] of Object.entries(nodeTypeGroups)) nodeTypeCounts[t] = ids.length;

const result = {
  scriptCompleted: true,
  directoryGroups,
  nodeTypeGroups,
  crossCategoryEdges,
  interGroupImports,
  intraGroupDensity,
  patternMatches,
  deploymentTopology,
  dataPipeline,
  docCoverage,
  dependencyDirection,
  fileStats: {
    totalFileNodes: fileNodes.length,
    filesPerGroup,
    nodeTypeCounts,
  },
  fileFanIn: fanIn,
  fileFanOut: fanOut,
  groupAdjacency,
};

try {
  fs.writeFileSync(outputPath, JSON.stringify(result, null, 2));
} catch (e) {
  fail(`Failed to write output: ${e.message}`);
}
process.exit(0);
