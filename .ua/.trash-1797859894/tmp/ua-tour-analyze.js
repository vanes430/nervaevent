#!/usr/bin/env node
'use strict';

const fs = require('fs');

function main() {
  const [, , inputPath, outputPath] = process.argv;
  if (!inputPath || !outputPath) {
    console.error('Usage: node ua-tour-analyze.js <input.json> <output.json>');
    process.exit(1);
  }
  const raw = JSON.parse(fs.readFileSync(inputPath, 'utf8'));
  const nodes = Array.isArray(raw.nodes) ? raw.nodes : [];
  const edges = Array.isArray(raw.edges) ? raw.edges : [];
  const layers = Array.isArray(raw.layers) ? raw.layers : [];

  const nodeById = new Map();
  for (const n of nodes) nodeById.set(n.id, n);

  // Only edges whose endpoints both exist in the provided node set are usable
  // for file-level topology (class/function nodes are intentionally excluded).
  const knownEdges = edges.filter((e) => nodeById.has(e.source) && nodeById.has(e.target));

  const fanIn = new Map();
  const fanOut = new Map();
  const outAdj = new Map();
  const inAdj = new Map();
  for (const n of nodes) {
    fanIn.set(n.id, 0);
    fanOut.set(n.id, 0);
    outAdj.set(n.id, []);
    inAdj.set(n.id, []);
  }
  for (const e of knownEdges) {
    fanOut.set(e.source, (fanOut.get(e.source) || 0) + 1);
    fanIn.set(e.target, (fanIn.get(e.target) || 0) + 1);
    outAdj.get(e.source).push(e);
    inAdj.get(e.target).push(e);
  }

  // A. Fan-in ranking
  const fanInRanking = nodes
    .map((n) => ({ id: n.id, fanIn: fanIn.get(n.id), name: n.name, type: n.type }))
    .sort((a, b) => b.fanIn - a.fanIn || a.name.localeCompare(b.name))
    .slice(0, 20);

  // B. Fan-out ranking
  const fanOutRanking = nodes
    .map((n) => ({ id: n.id, fanOut: fanOut.get(n.id), name: n.name, type: n.type }))
    .sort((a, b) => b.fanOut - a.fanOut || a.name.localeCompare(b.name))
    .slice(0, 20);

  // C. Entry point candidates
  const codeNames = new Set([
    'index.ts', 'index.js', 'main.ts', 'main.js', 'app.ts', 'app.js',
    'server.ts', 'server.js', 'mod.rs', 'main.go', 'main.py', 'main.rs',
    'manage.py', 'app.py', 'wsgi.py', 'asgi.py', 'run.py', '__main__.py',
    'Application.java', 'Main.java', 'Program.cs', 'config.ru', 'index.php',
    'App.swift', 'Application.kt', 'main.cpp', 'main.c',
  ]);
  const fanOutSorted = [...fanOut.values()].sort((a, b) => a - b);
  const top10Idx = Math.floor(fanOutSorted.length * 0.9);
  const highFanOutThreshold = fanOutSorted[Math.min(top10Idx, fanOutSorted.length - 1)] || 0;
  const fanInSorted = [...fanIn.values()].sort((a, b) => a - b);
  const bottom25Idx = Math.floor(fanInSorted.length * 0.25);
  const lowFanInThreshold = fanInSorted[Math.min(bottom25Idx, fanInSorted.length - 1)] || 0;

  const entryCandidates = [];
  for (const n of nodes) {
    const fp = n.filePath || '';
    const base = fp.split('/').pop() || n.name || '';
    let score = 0;
    if (n.type === 'document') {
      if (base.toLowerCase() === 'readme.md' && !fp.includes('/')) score += 5;
      else if (base.toLowerCase().endsWith('.md') && !fp.includes('/')) score += 2;
    } else if (n.type === 'file') {
      if (codeNames.has(base)) score += 3;
      const depth = fp.split('/').length;
      if (depth <= 2) score += 1;
      if (fanOut.get(n.id) >= highFanOutThreshold && fanOut.get(n.id) > 0) score += 1;
      if (fanIn.get(n.id) <= lowFanInThreshold) score += 1;
    }
    if (score > 0) {
      entryCandidates.push({ id: n.id, score, name: n.name, type: n.type, summary: n.summary || '' });
    }
  }
  entryCandidates.sort((a, b) => b.score - a.score || (fanOut.get(b.id) || 0) - (fanOut.get(a.id) || 0));
  const entryPointCandidates = entryCandidates.slice(0, 5);

  // D. BFS from top code entry point (skip documents and nodes with no outgoing dependency edges)
  const bfsTypes = new Set(['imports', 'calls', 'depends_on']);
  const hasOutgoingDep = (id) => (outAdj.get(id) || []).some((e) => bfsTypes.has(e.type));
  const topCodeEntry =
    entryCandidates.find((c) => c.type !== 'document' && nodeById.get(c.id).type === 'file' && hasOutgoingDep(c.id)) ||
    entryCandidates.find((c) => c.type !== 'document' && nodeById.get(c.id).type === 'file');
  let bfsTraversal = { startNode: null, order: [], depthMap: {}, byDepth: {} };
  if (topCodeEntry) {
    const start = topCodeEntry.id;
    const depthMap = {};
    const order = [];
    const queue = [start];
    depthMap[start] = 0;
    while (queue.length) {
      const cur = queue.shift();
      order.push(cur);
      for (const e of outAdj.get(cur) || []) {
        if (!bfsTypes.has(e.type)) continue;
        if (depthMap[e.target] === undefined) {
          depthMap[e.target] = depthMap[cur] + 1;
          queue.push(e.target);
        }
      }
    }
    const byDepth = {};
    for (const id of order) {
      const d = String(depthMap[id]);
      (byDepth[d] = byDepth[d] || []).push(id);
    }
    bfsTraversal = { startNode: start, order, depthMap, byDepth };
  }

  // E. Non-code file inventory
  const nonCodeFiles = { documentation: [], infrastructure: [], data: [], config: [] };
  for (const n of nodes) {
    const item = { id: n.id, name: n.name, type: n.type, summary: n.summary || '' };
    if (n.type === 'document') nonCodeFiles.documentation.push(item);
    else if (['service', 'pipeline', 'resource'].includes(n.type)) nonCodeFiles.infrastructure.push(item);
    else if (['table', 'schema', 'endpoint'].includes(n.type)) nonCodeFiles.data.push(item);
    else if (n.type === 'config') nonCodeFiles.config.push(item);
  }

  // F. Tightly coupled clusters (bidirectional links, expanded by 2+ members)
  const bidirPairs = new Map(); // canonical key -> edgeCount
  const pairEdgeCount = new Map();
  for (const e of knownEdges) {
    if (!['imports', 'calls', 'depends_on'].includes(e.type)) continue;
    const a = e.source < e.target ? e.source : e.target;
    const b = e.source < e.target ? e.target : e.source;
    const key = a + '||' + b;
    pairEdgeCount.set(key, (pairEdgeCount.get(key) || 0) + 1);
  }
  const hasForward = (a, b) => (outAdj.get(a) || []).some((e) => e.target === b && ['imports', 'calls', 'depends_on'].includes(e.type));
  const seedSet = new Set();
  for (const key of pairEdgeCount.keys()) {
    const [a, b] = key.split('||');
    if (hasForward(a, b) && hasForward(b, a)) seedSet.add(key);
  }
  // Union-find over bidirectional pairs
  const parent = new Map();
  const find = (x) => {
    if (!parent.has(x)) parent.set(x, x);
    let r = x;
    while (parent.get(r) !== r) r = parent.get(r);
    while (parent.get(x) !== r) { const nx = parent.get(x); parent.set(x, r); x = nx; }
    return r;
  };
  const union = (a, b) => {
    const ra = find(a), rb = find(b);
    if (ra !== rb) parent.set(ra, rb);
  };
  for (const key of seedSet) {
    const [a, b] = key.split('||');
    union(a, b);
  }
  const groups = new Map();
  for (const key of seedSet) {
    const [a, b] = key.split('||');
    const r = find(a);
    if (!groups.has(r)) groups.set(r, new Set());
    groups.get(r).add(a);
    groups.get(r).add(b);
  }
  const clusters = [];
  for (const members of groups.values()) {
    // expand: add nodes connecting to 2+ existing members
    let changed = true;
    while (changed && members.size < 5) {
      changed = false;
      for (const n of nodes) {
        if (members.has(n.id)) continue;
        let cnt = 0;
        for (const m of members) {
          if (pairEdgeCount.has(n.id < m ? n.id + '||' + m : m + '||' + n.id)) cnt++;
        }
        if (cnt >= 2 && members.size < 5) {
          members.add(n.id);
          changed = true;
        }
      }
    }
    const arr = [...members].slice(0, 5);
    let edgeCount = 0;
    for (const e of knownEdges) {
      if (arr.includes(e.source) && arr.includes(e.target) && ['imports', 'calls', 'depends_on'].includes(e.type)) edgeCount++;
    }
    clusters.push({ nodes: arr, edgeCount });
  }
  clusters.sort((a, b) => b.edgeCount - a.edgeCount || b.nodes.length - a.nodes.length);
  const topClusters = clusters.slice(0, 10);

  // G. Layers
  const layerInfo = {
    count: layers.length,
    list: layers.map((l) => ({ id: l.id, name: l.name, description: l.description })),
  };

  // H. Node summary index
  const nodeSummaryIndex = {};
  for (const n of nodes) {
    nodeSummaryIndex[n.id] = { name: n.name, type: n.type, summary: n.summary || '' };
  }

  const result = {
    scriptCompleted: true,
    entryPointCandidates,
    fanInRanking,
    fanOutRanking,
    bfsTraversal,
    nonCodeFiles,
    clusters: topClusters,
    layers: layerInfo,
    nodeSummaryIndex,
    totalNodes: nodes.length,
    totalEdges: edges.length,
  };
  fs.writeFileSync(outputPath, JSON.stringify(result, null, 2));
  console.log('OK: wrote ' + outputPath);
}

try {
  main();
} catch (err) {
  console.error(err && err.stack ? err.stack : String(err));
  process.exit(1);
}
