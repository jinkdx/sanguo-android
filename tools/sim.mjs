// 无界面模拟：用 AI 打完整局，验证规则内核不崩、不出死循环、胜率合理
import { Game } from '../src/core/engine.js';
import { AI } from '../src/ai/simpleAI.js';

const N = Number(process.argv[2] || 200);
const stats = { lord: 0, rebel: 0, spy: 0, draw: 0 };
let minTurns = 1e9, maxTurns = 0, totalTurns = 0;
const errors = [];

for (let i = 0; i < N; i++) {
  const seed = 1000 + i;
  const logs = [];
  const g = new Game({ seed, onUpdate: () => {} });
  g.setup([new AI(), new AI(), new AI(), new AI(), new AI()]);
  // 记录日志量，防止日志爆炸
  const origLog = g.log.bind(g);
  g.log = (t) => { logs.push(t); origLog(t); if (logs.length > 5000) throw new Error('日志异常膨胀'); };
  try {
    const w = await g.start();
    stats[w] = (stats[w] || 0) + 1;
    totalTurns += g.turnCount;
    minTurns = Math.min(minTurns, g.turnCount);
    maxTurns = Math.max(maxTurns, g.turnCount);
    // 一致性检查
    for (const p of g.players) {
      if (p.alive && p.hp > p.maxHp) errors.push(`seed ${seed}: ${p.name} 体力超上限`);
      if (p.hp <= 0 && p.alive) errors.push(`seed ${seed}: ${p.name} 血量非正却存活`);
    }
    const total = g.deck.length + g.discard.length
      + g.players.reduce((s, p) => s + p.hand.length + Object.values(p.equips).filter(Boolean).length + p.judgeZone.length, 0);
    if (total !== 90) errors.push(`seed ${seed}: 牌数不守恒（${total}）`);
  } catch (e) {
    errors.push(`seed ${seed}: ${e.message}`);
  }
}

console.log(`\n模拟 ${N} 局`);
console.log(`胜方分布：主公/忠臣 ${stats.lord} | 反贼 ${stats.rebel} | 内奸 ${stats.spy} | 平局 ${stats.draw}`);
console.log(`回合数：平均 ${(totalTurns / N).toFixed(1)}，最少 ${minTurns}，最多 ${maxTurns}`);
if (errors.length) {
  console.log(`\n发现 ${errors.length} 个问题：`);
  console.log(errors.slice(0, 12).join('\n'));
  process.exitCode = 1;
} else {
  console.log('一致性检查全部通过');
}