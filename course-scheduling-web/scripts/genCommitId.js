// 每次构建生成 public/about.json，用于核对线上产物对应的 git commit
import { execFileSync } from 'node:child_process';
import { mkdirSync, writeFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const target = resolve(here, '../public/about.json');

let commitId = 'unknown';
try {
  commitId = execFileSync('git', ['rev-parse', 'HEAD'], {
    cwd: here,
    encoding: 'utf8',
  }).trim();
} catch (err) {
  console.warn('[genCommitId] 读取 git commit 失败:', err.message);
}

const jsonData = {
  commitId,
  date: new Date().toISOString(),
};

mkdirSync(dirname(target), { recursive: true });
writeFileSync(target, JSON.stringify(jsonData), 'utf8');
console.log(`[genCommitId] ${target} -> ${commitId} @ ${jsonData.date}`);
