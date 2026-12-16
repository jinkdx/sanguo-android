// 把多文件工程压成单文件 dist/index.html：零依赖、可直接 file:// 打开、也可塞进 Android WebView
import { readFileSync, writeFileSync, mkdirSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const read = (p) => readFileSync(resolve(root, p), 'utf8');

const MODULES = [
  'src/core/cards.js',
  'src/core/engine.js',
  'src/ai/simpleAI.js',
  'src/ui/main.js',
];

const strip = (code) => code
  .split('\n')
  .filter((line) => !/^\s*import\s/.test(line))
  .map((line) => line.replace(/^\s*export\s+(?=(const|let|var|function|class|async))/, ''))
  .join('\n');

const css = read('src/ui/style.css');
const js = MODULES.map((m) => `// ---- ${m} ----\n${strip(read(m))}`).join('\n\n');

const html = read('src/index.html')
  .replace('<link rel="stylesheet" href="./ui/style.css">', `<style>\n${css}\n</style>`)
  .replace('<script type="module" src="./ui/main.js"></script>',
    `<script>\n'use strict';\n${js}\n</script>`);

mkdirSync(resolve(root, 'dist'), { recursive: true });
writeFileSync(resolve(root, 'dist/index.html'), html, 'utf8');

const left = html.match(/^\s*(import|export)\s/mg);
console.log(`dist/index.html 生成完成：${(html.length / 1024).toFixed(1)} KB`);
if (left) console.log('⚠️ 仍有未处理的模块语句：', left.length);