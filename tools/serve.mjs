// 零依赖静态服务器：本地调试用，node tools/serve.mjs 后访问 http://localhost:5173
import { createServer } from 'node:http';
import { readFile } from 'node:fs/promises';
import { resolve, extname, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const TYPES = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.css': 'text/css; charset=utf-8' };
const PORT = process.env.PORT || 5173;

createServer(async (req, res) => {
  const url = req.url === '/' ? '/src/index.html' : req.url.split('?')[0];
  try {
    const body = await readFile(resolve(root, '.' + url));
    res.writeHead(200, { 'Content-Type': TYPES[extname(url)] || 'application/octet-stream' });
    res.end(body);
  } catch {
    res.writeHead(404).end('not found');
  }
}).listen(PORT, () => console.log(`已启动：http://localhost:${PORT}`));