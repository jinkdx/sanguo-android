// AI：只读公开信息 + 自己的身份，通过「行为证据」推测敌友，绝不偷看他人身份
import { META } from '../core/cards.js';

const VALUE = {
  '桃': 5, '闪': 4, '杀': 3, '无中生有': 3.5, '八卦阵': 3,
  '决斗': 2.5, '顺手牵羊': 2.5, '过河拆桥': 2.5, '诸葛连弩': 2.5, '青釭剑': 2.5,
  '乐不思蜀': 2, '南蛮入侵': 2, '万箭齐发': 2, '桃园结义': 2,
  '的卢': 1.5, '赤兔': 1.5, '闪电': 1,
};

const aliveSeats = (state) => state.players.filter(p => p.alive).sort((a, b) => a.seat - b.seat);

function dist(state, a, b) {
  const alive = aliveSeats(state);
  if (alive.length < 2) return 99;
  const ia = alive.findIndex(p => p.id === a.id);
  const ib = alive.findIndex(p => p.id === b.id);
  if (ia < 0 || ib < 0) return 99;
  const d = Math.abs(ia - ib);
  let r = Math.min(d, alive.length - d);
  if (a.equips.minusHorse) r -= 1;
  if (b.equips.plusHorse) r += 1;
  return Math.max(1, r);
}

const range = (p) => (p.equips.weapon ? META[p.equips.weapon.name].range ?? 1 : 1);

// 敌意：+1 是死敌，-1 是盟友，基于公开事件推断
export function hostility(me, other, state) {
  if (other.id === me.id) return -1;
  const lord = state.players.find(p => p.role === 'lord');

  if (me.role === 'rebel' && other.id === lord.id) return 1;
  if (me.role === 'loyal' && other.id === lord.id) return -0.8;

  let s = 0;
  for (const e of state.events) {
    if (e.a === other.id && e.b === me.id && e.kind === 'harm') s += 3;
    if (e.a === other.id && e.b === me.id && e.kind === 'help') s -= 2;
    if (e.a === other.id && e.b === lord.id) {
      if (me.role === 'rebel' || me.role === 'spy') s -= e.kind === 'harm' ? 1 : -1.5;
      else s += e.kind === 'harm' ? 2.2 : -2.2;
    }
  }
  // 内奸：谁强打谁，保持场上平衡
  if (me.role === 'spy') {
    const lordSide = state.players.filter(p => p.alive && (p.role === 'lord')).length;
    const others = state.players.filter(p => p.alive && p.id !== me.id && p.role !== 'lord').length;
    const lordWeak = lord.hp <= 2;
    if (other.id === lord.id) return lordWeak ? -0.4 : 0.5;
    const raw = Math.tanh(s / 2.5);
    return others > 2 ? Math.max(raw, 0.2) : raw;
  }
  return Math.tanh(s / 2.5);
}

export class AI {
  constructor(level = 'normal') { this.level = level; }

  choose(pid, req, state) {
    const me = state.players[pid];
    switch (req.kind) {
      case 'play': return this.play(me, req, state);
      case 'respond': return this.respond(me, req, state);
      case 'discard': return this.discard(me, req);
      case 'pick': return this.pick(me, req, state);
      default: return null;
    }
  }

  play(me, req, state) {
    let best = null, bestScore = 0.9;
    for (const a of req.actions) {
      const card = me.hand.find(c => c.uid === a.cardId);
      if (!card) continue;
      const tgt = a.targets.length ? state.players[a.targets[0]] : null;
      const score = this.scoreCard(me, card, tgt, state);
      if (score > bestScore) { bestScore = score; best = a; }
    }
    if (!best) return { type: 'end' };
    return { type: 'play', cardId: best.cardId, targets: best.targets };
  }

  scoreCard(me, card, tgt, state) {
    const h = tgt ? hostility(me, tgt, state) : 0;
    const others = state.players.filter(p => p.alive && p.id !== me.id);

    switch (card.name) {
      case '杀': {
        if (!tgt) return 0;
        if (h < -0.2) return -5;
        let s = 3 + h * 4;
        if (tgt.hp <= 1) s += 3;
        if (tgt.equips.armor?.name === '八卦阵') s -= 0.8;
        if (h > 0.6) s += 1;
        return s;
      }
      case '决斗': {
        if (!tgt) return 0;
        const mySha = me.hand.filter(c => c.name === '杀').length;
        return (h > 0.1 ? 3 + h * 4 : -5) + (mySha >= 2 ? 1.5 : -1);
      }
      case '过河拆桥':
      case '顺手牵羊': {
        if (!tgt) return 0;
        if (h < 0) return -4;
        const hasGoodEquip = tgt.equips.weapon || tgt.equips.armor;
        return 2.5 + h * 3 + (hasGoodEquip ? 1.5 : 0);
      }
      case '无中生有': return 6.5;
      case '桃园结义': {
        const myGain = (me.maxHp - me.hp) * 2.2;
        const enemyGain = others.filter(o => hostility(me, o, state) > 0.2)
          .reduce((s, o) => s + (o.maxHp - o.hp), 0) * 1.6;
        return myGain - enemyGain;
      }
      case '万箭齐发':
      case '南蛮入侵': {
        let s = 0;
        for (const o of others) {
          s += hostility(me, o, state) * 2.2;
          if (o.hp <= 1 && hostility(me, o, state) > 0.2) s += 1.5;
        }
        return s;
      }
      case '乐不思蜀':
        if (!tgt) return 0;
        return h > 0.2 ? 2.5 + h * 3 : -4;
      case '闪电': return 0.6;
      case '诸葛连弩': return me.equips.weapon ? 3.5 : 4.5;
      case '青釭剑': return me.equips.weapon ? 2.8 : 4.2;
      case '八卦阵': return me.equips.armor ? 1 : 5;
      case '的卢':
      case '赤兔': return 2.6;
      default: return 0;
    }
  }

  respond(me, req, state) {
    const actions = req.actions;
    const playable = actions.filter(a => a.type !== 'pass');
    if (!playable.length) return { type: 'pass' };

    if (req.need === '闪') {
      const a = playable[0];
      return a.type === 'bagua' ? { type: 'bagua' } : { type: 'play', cardId: a.cardId };
    }

    if (req.need === '杀') {
      // 决斗中：有杀就出，除非明知打不过（保留也无意义）
      return { type: 'play', cardId: playable[0].cardId };
    }

    if (req.need === '桃') {
      const dying = state.players[req.dyingId];
      if (!dying) return { type: 'pass' };
      const h = hostility(me, dying, state);
      if (dying.id === me.id) return { type: 'play', cardId: playable[0].cardId };
      if (h < -0.15) return { type: 'play', cardId: playable[0].cardId };
      // 内奸希望场上两败俱伤：残局才救人
      return { type: 'pass' };
    }
    return { type: 'pass' };
  }

  discard(me, req) {
    const hand = [...me.hand].sort((a, b) => (VALUE[a.name] ?? 2) - (VALUE[b.name] ?? 2));
    return { type: 'discard', cardIds: hand.slice(0, req.count).map(c => c.uid) };
  }

  pick(me, req, state) {
    const tgt = state.players[req.targetId];
    const equip = req.options.find(o => o.zone !== 'hand');
    const h = hostility(me, tgt, state);
    if (equip && (h > 0 || req.options.length === 1)) return { type: 'pick', optionId: equip.id };
    return { type: 'pick', optionId: req.options[0].id };
  }
}