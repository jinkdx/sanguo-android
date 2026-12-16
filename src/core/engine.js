// 规则内核：与界面完全解耦，可被 UI / AI / 模拟测试 三种方式驱动
import { META, buildDeck, shuffle, mulberry32, cardLabel, isRed } from './cards.js';

export const ROLE_NAME = { lord: '主公', loyal: '忠臣', rebel: '反贼', spy: '内奸' };

const NAMES = ['你', '曹操', '孙权', '张飞', '貂蝉'];

export class Game {
  constructor({ seed, onUpdate } = {}) {
    this.seed = seed ?? Math.floor(Math.random() * 1e6);
    this.rng = mulberry32(this.seed);
    this.onUpdate = onUpdate || (() => {});
    this.deck = [];
    this.discard = [];
    this.turnCount = 0;
    this.state = {
      seed: this.seed,
      players: [],
      log: [],
      events: [],
      winner: null,
      winnerText: '',
      currentSeat: 0,
      turn: 0,
      deckCount: 0,
      discardCount: 0,
      finished: false,
    };
  }

  // ---------- 初始化 ----------
  setup(agents = []) {
    const rolePool = shuffle(['loyal', 'rebel', 'rebel', 'spy'], this.rng);
    const roles = ['lord', ...rolePool];
    this.deck = shuffle(buildDeck(), this.rng);
    this.state.players = roles.map((role, i) => ({
      id: i,
      seat: i,
      name: NAMES[i],
      role,
      alive: true,
      hp: role === 'lord' ? 5 : 4,
      maxHp: role === 'lord' ? 5 : 4,
      hand: [],
      equips: { weapon: null, armor: null, plusHorse: null, minusHorse: null },
      judgeZone: [],
      shaCount: 0,
      skipPlay: false,
      revealed: role === 'lord',
      agent: agents[i],
    }));
    for (const p of this.state.players) this.draw(p, 4);
    this.sync();
  }

  async start() {
    this.log(`牌局开始（随机种子 ${this.seed}）`);
    this.log('你是【主公】，清剿反贼与内奸即可获胜');
    this.sync();
    while (!this.state.winner) {
      if (++this.turnCount > 400) {
        this.state.winner = 'draw';
        this.state.winnerText = '对局超时（平局）';
        break;
      }
      const p = this.players[this.state.currentSeat];
      if (!p || !p.alive) {
        this.advanceSeat();
        continue;
      }
      this.sync();
      await this.takeTurn(p);
    }
    this.state.finished = true;
    this.log(`对局结束：${this.state.winnerText}`);
    this.sync();
    return this.state.winner;
  }

  get players() { return this.state.players; }
  get me() { return this.players[0]; }

  // ---------- 座位与距离 ----------
  aliveList() { return this.players.filter(p => p.alive); }

  advanceSeat() {
    let seat = this.state.currentSeat;
    for (let i = 0; i < 5; i++) {
      seat = (seat + 1) % this.players.length;
      if (this.players[seat].alive) break;
    }
    this.state.currentSeat = seat;
  }

  nextAlive(p) {
    let seat = p.seat;
    for (let i = 0; i < 5; i++) {
      seat = (seat + 1) % this.players.length;
      const q = this.players[seat];
      if (q.alive && q !== p) return q;
    }
    return null;
  }

  // 从 p 的下家开始，按座位顺序列出所有存活的其他玩家
  othersFrom(p) {
    const out = [];
    let seat = p.seat;
    for (let i = 0; i < this.players.length - 1; i++) {
      seat = (seat + 1) % this.players.length;
      const q = this.players[seat];
      if (q.alive) out.push(q);
    }
    return out;
  }

  circleDistance(a, b) {
    const alive = this.aliveList().sort((x, y) => x.seat - y.seat);
    if (alive.length < 2) return 99;
    const ia = alive.findIndex(p => p.id === a.id);
    const ib = alive.findIndex(p => p.id === b.id);
    if (ia < 0 || ib < 0) return 99;
    const d = Math.abs(ia - ib);
    return Math.min(d, alive.length - d);
  }

  distance(src, tgt) {
    let d = this.circleDistance(src, tgt);
    if (src.equips.minusHorse) d -= 1;
    if (tgt.equips.plusHorse) d += 1;
    return Math.max(1, d);
  }

  attackRange(p) {
    const w = p.equips.weapon;
    return w ? META[w.name].range ?? 1 : 1;
  }

  inRange(src, tgt) { return this.distance(src, tgt) <= this.attackRange(src); }

  shaLimit(p) { return p.equips.weapon?.name === '诸葛连弩' ? Infinity : 1; }

  // ---------- 牌堆 ----------
  drawOne() {
    if (!this.deck.length) {
      if (!this.discard.length) return null;
      this.deck = shuffle(this.discard, this.rng);
      this.discard = [];
      this.log('弃牌堆洗回牌堆');
    }
    return this.deck.pop();
  }

  draw(p, count) {
    const got = [];
    const n = typeof count === 'function' ? count() : count;
    for (let i = 0; i < n; i++) {
      const c = this.drawOne();
      if (!c) break;
      p.hand.push(c);
      got.push(c);
    }
    return got;
  }

  toDiscard(card) { if (card) this.discard.push(card); }
  removeFromHand(p, card) { p.hand = p.hand.filter(c => c.uid !== card.uid); }

  judgeReveal() { return this.drawOne(); }

  // ---------- 输出 ----------
  log(text) {
    this.state.log.push(text);
    if (this.state.log.length > 400) this.state.log.shift();
  }

  sync() {
    this.state.deckCount = this.deck.length;
    this.state.discardCount = this.discard.length;
    this.state.turn = this.turnCount;
    this.onUpdate(this.state);
  }

  recordEvent(a, b, kind) {
    if (!a || !b || a === b) return;
    this.state.events.push({ a: a.id, b: b.id, kind });
  }

  ask(p, req) {
    this.sync();
    return Promise.resolve(p.agent.choose(p.id, req, this.state));
  }

  // ---------- 回合流程 ----------
  async takeTurn(p) {
    this.state.currentSeat = p.seat;
    p.shaCount = 0;
    p.skipPlay = false;
    this.log(`── ${p.name} 的回合 ──`);
    this.sync();

    await this.judgePhase(p);
    if (!p.alive || this.state.winner) return;

    this.draw(p, 2);
    this.log(`${p.name} 摸两张牌`);
    this.sync();

    if (!p.skipPlay) await this.playPhase(p);
    if (!p.alive || this.state.winner) return;

    await this.discardPhase(p);
    this.advanceSeat();
  }

  async judgePhase(p) {
    const zone = [...p.judgeZone];
    for (const card of zone) {
      if (!p.alive || this.state.winner) return;
      p.judgeZone = p.judgeZone.filter(c => c.uid !== card.uid);
      const judge = this.judgeReveal();
      if (!judge) return;
      this.log(`${p.name} 判定（${card.name}）：${cardLabel(judge)}`);
      this.toDiscard(judge);

      if (card.name === '乐不思蜀') {
        this.toDiscard(card);
        if (judge.suit === 'heart') {
          this.log('红桃，【乐不思蜀】失效');
        } else {
          p.skipPlay = true;
          this.log('非红桃，跳过出牌阶段');
        }
      } else if (card.name === '闪电') {
        if (judge.suit === 'spade' && judge.rank >= 2 && judge.rank <= 9) {
          this.toDiscard(card);
          this.log('黑桃 2~9，【闪电】命中！');
          await this.damage(null, p, 3, 'thunder');
        } else {
          const nxt = this.nextAlive(p);
          if (nxt) {
            nxt.judgeZone.push(card);
            this.log(`【闪电】移动到 ${nxt.name} 的判定区`);
          } else {
            this.toDiscard(card);
          }
        }
      } else {
        this.toDiscard(card);
      }
      this.sync();
    }
  }

  // ---------- 出牌阶段 ----------
  legalPlayActions(p) {
    const acts = [];
    for (const c of p.hand) {
      const meta = META[c.name];
      if (!meta) continue;
      if (c.name === '闪' || c.name === '桃') continue; // 不能主动使用

      if (c.name === '杀') {
        if (p.shaCount >= this.shaLimit(p)) continue;
        for (const t of this.players) {
          if (t.alive && t !== p && this.inRange(p, t)) {
            acts.push({ type: 'play', cardId: c.uid, targets: [t.id] });
          }
        }
      } else if (meta.type === 'equip') {
        acts.push({ type: 'play', cardId: c.uid, targets: [] });
      } else if (c.name === '无中生有' || c.name === '桃园结义'
        || c.name === '万箭齐发' || c.name === '南蛮入侵') {
        acts.push({ type: 'play', cardId: c.uid, targets: [] });
      } else if (c.name === '过河拆桥') {
        for (const t of this.players) {
          if (t.alive && t !== p && this.cardCount(t) > 0) {
            acts.push({ type: 'play', cardId: c.uid, targets: [t.id] });
          }
        }
      } else if (c.name === '顺手牵羊') {
        for (const t of this.players) {
          if (t.alive && t !== p && this.cardCount(t) > 0 && this.distance(p, t) <= 1) {
            acts.push({ type: 'play', cardId: c.uid, targets: [t.id] });
          }
        }
      } else if (c.name === '决斗') {
        for (const t of this.players) {
          if (t.alive && t !== p) acts.push({ type: 'play', cardId: c.uid, targets: [t.id] });
        }
      } else if (c.name === '闪电') {
        if (!p.judgeZone.some(x => x.name === '闪电')) {
          acts.push({ type: 'play', cardId: c.uid, targets: [p.id] });
        }
      } else if (c.name === '乐不思蜀') {
        for (const t of this.players) {
          if (t.alive && t !== p && !t.judgeZone.some(x => x.name === '乐不思蜀')) {
            acts.push({ type: 'play', cardId: c.uid, targets: [t.id] });
          }
        }
      }
    }
    return acts;
  }

  cardCount(p) {
    return p.hand.length + Object.values(p.equips).filter(Boolean).length;
  }

  async playPhase(p) {
    while (p.alive && !this.state.winner) {
      const actions = this.legalPlayActions(p);
      const ans = await this.ask(p, { kind: 'play', actions, canEnd: true });
      if (!ans || ans.type === 'end') break;
      const card = p.hand.find(c => c.uid === ans.cardId);
      if (!card) continue;
      const target = ans.targets?.length ? this.players[ans.targets[0]] : null;
      await this.playCard(p, card, target);
      if (p.hand.length === 0) break;
    }
  }

  async playCard(p, card, target) {
    const meta = META[card.name];

    if (meta.type === 'equip') {
      this.removeFromHand(p, card);
      const slot = meta.slot;
      const old = p.equips[slot];
      p.equips[slot] = card;
      if (old) this.toDiscard(old);
      this.log(`${p.name} 装备【${card.name}】${old ? `（替换【${old.name}】）` : ''}`);
      this.sync();
      return;
    }

    if (card.name === '杀') {
      this.removeFromHand(p, card);
      this.toDiscard(card);
      p.shaCount++;
      this.log(`${p.name} 对 ${target.name} 使用【杀】`);
      this.recordEvent(p, target, 'harm');
      this.sync();
      const ignoreArmor = p.equips.weapon?.name === '青釭剑';
      const dodged = await this.requireCard(target, '闪', `【杀】来自 ${p.name}`, { ignoreArmor });
      if (dodged) this.log(`${target.name} 闪避成功`);
      else await this.damage(p, target, 1);
      return;
    }

    if (card.name === '决斗') {
      this.removeFromHand(p, card);
      this.toDiscard(card);
      this.log(`${p.name} 对 ${target.name} 使用【决斗】`);
      this.recordEvent(p, target, 'harm');
      this.sync();
      let atk = target, def = p;
      while (true) {
        const ok = await this.requireCard(atk, '杀', `【决斗】中需打出【杀】`);
        if (!ok) {
          await this.damage(def, atk, 1, 'normal', `${atk.name} 未能打出【杀】`);
          break;
        }
        [atk, def] = [def, atk];
      }
      return;
    }

    this.removeFromHand(p, card);
    if (meta.type !== 'delayed') this.toDiscard(card); // 延时锦囊进判定区，暂不进弃牌堆
    await this.resolveTrick(p, card, target);
  }

  async resolveTrick(p, card, target) {
    switch (card.name) {
      case '无中生有':
        this.log(`${p.name} 使用【无中生有】`);
        this.draw(p, 2);
        this.sync();
        break;

      case '桃园结义': {
        this.log(`${p.name} 使用【桃园结义】`);
        for (const q of this.players) {
          if (q.alive && q.hp < q.maxHp) {
            q.hp++;
            this.log(`${q.name} 回复 1 点体力`);
            this.recordEvent(p, q, 'help');
          }
        }
        this.sync();
        break;
      }

      case '万箭齐发':
        this.log(`${p.name} 使用【万箭齐发】`);
        for (const q of this.othersFrom(p)) {
          if (!q.alive) continue;
          this.recordEvent(p, q, 'harm');
          const ok = await this.requireCard(q, '闪', '【万箭齐发】');
          if (!ok) await this.damage(p, q, 1);
          if (this.state.winner) break;
        }
        break;

      case '南蛮入侵':
        this.log(`${p.name} 使用【南蛮入侵】`);
        for (const q of this.othersFrom(p)) {
          if (!q.alive) continue;
          this.recordEvent(p, q, 'harm');
          const ok = await this.requireCard(q, '杀', '【南蛮入侵】');
          if (!ok) await this.damage(p, q, 1);
          if (this.state.winner) break;
        }
        break;

      case '过河拆桥':
      case '顺手牵羊': {
        const isSteal = card.name === '顺手牵羊';
        this.log(`${p.name} 对 ${target.name} 使用【${card.name}】`);
        this.recordEvent(p, target, 'harm');
        this.sync();
        const picked = await this.pickCardFrom(p, target, isSteal ? '拿' : '弃');
        if (!picked) break;
        if (isSteal) {
          if (picked.zone === 'hand') target.hand = target.hand.filter(c => c.uid !== picked.card.uid);
          else target.equips[picked.zone] = null;
          p.hand.push(picked.card);
          this.log(`${p.name} 获得${picked.zone === 'hand' ? '一张手牌' : `【${picked.card.name}】`}`);
        } else {
          if (picked.zone === 'hand') target.hand = target.hand.filter(c => c.uid !== picked.card.uid);
          else target.equips[picked.zone] = null;
          this.toDiscard(picked.card);
          this.log(`弃置${target.name}的${picked.zone === 'hand' ? '一张手牌' : `【${picked.card.name}】`}`);
        }
        this.sync();
        break;
      }

      case '乐不思蜀':
        target.judgeZone.push(card);
        this.log(`${p.name} 对 ${target.name} 使用【乐不思蜀】`);
        this.sync();
        break;

      case '闪电':
        p.judgeZone.push(card);
        this.log(`${p.name} 使用【闪电】`);
        this.sync();
        break;

      default:
        break;
    }
  }

  // 从目标处选一张牌（手牌随机，装备可见）
  async pickCardFrom(actor, target, verb) {
    const options = [];
    if (target.hand.length) options.push({ id: 'hand', label: '手牌（随机一张）', zone: 'hand' });
    for (const [slot, c] of Object.entries(target.equips)) {
      if (c) options.push({ id: slot, label: `${c.name}`, zone: slot, card: c });
    }
    if (!options.length) return null;
    if (options.length === 1) {
      const o = options[0];
      const card = o.zone === 'hand'
        ? target.hand[Math.floor(this.rng() * target.hand.length)]
        : o.card;
      return { zone: o.zone, card };
    }
    const ans = await this.ask(actor, {
      kind: 'pick', prompt: `${verb} ${target.name} 的哪张牌？`, targetId: target.id, options,
    });
    const opt = options.find(o => o.id === ans?.optionId) || options[0];
    const card = opt.zone === 'hand'
      ? target.hand[Math.floor(this.rng() * target.hand.length)]
      : opt.card;
    return { zone: opt.zone, card };
  }

  // 请求打出某类牌（闪/杀/桃），返回是否成功
  async requireCard(p, need, reason, opt = {}) {
    while (true) {
      const actions = p.hand.filter(c => c.name === need).map(c => ({ type: 'play', cardId: c.uid }));
      if (need === '闪' && !opt.ignoreArmor && p.equips.armor?.name === '八卦阵') {
        actions.push({ type: 'bagua' });
      }
      if (!actions.length) return false;
      actions.push({ type: 'pass' });
      const ans = await this.ask(p, { kind: 'respond', need, reason, actions });
      if (!ans || ans.type === 'pass') return false;

      if (ans.type === 'bagua') {
        const j = this.judgeReveal();
        this.log(`${p.name} 发动【八卦阵】判定：${cardLabel(j)}`);
        this.toDiscard(j);
        if (isRed(j.suit)) {
          this.log('判定为红色，视为打出【闪】');
          return true;
        }
        this.log('判定为黑色，八卦阵失效');
        continue;
      }

      const card = p.hand.find(c => c.uid === ans.cardId);
      if (!card) continue;
      this.removeFromHand(p, card);
      this.toDiscard(card);
      this.log(`${p.name} 打出【${card.name}】`);
      this.sync();
      return true;
    }
  }

  // ---------- 伤害 / 回复 / 死亡 ----------
  async damage(src, tgt, amount, nature = 'normal', reason = '') {
    if (!tgt.alive) return;
    tgt.hp -= amount;
    this.log(`${tgt.name} 受到 ${amount} 点${nature === 'thunder' ? '雷电' : ''}伤害（${tgt.hp}/${tgt.maxHp}）${reason ? '，' + reason : ''}`);
    if (src) this.recordEvent(src, tgt, 'harm');
    this.sync();
    if (tgt.hp <= 0) await this.dying(tgt, src);
  }

  async heal(p, amount, src) {
    if (p.hp >= p.maxHp) return;
    p.hp = Math.min(p.maxHp, p.hp + amount);
    this.log(`${p.name} 回复 ${amount} 点体力（${p.hp}/${p.maxHp}）`);
    if (src) this.recordEvent(src, p, 'help');
    this.sync();
  }

  async dying(p, killer) {
    this.log(`${p.name} 濒死！`);
    this.sync();
    const order = [p, ...this.othersFrom(p)];
    for (const q of order) {
      if (!q.alive) continue;
      while (p.hp <= 0) {
        const hasTao = q.hand.some(c => c.name === '桃');
        if (!hasTao) break;
        const ans = await this.ask(q, {
          kind: 'respond',
          need: '桃',
          reason: `${p.name} 濒死，是否使用【桃】`,
          dyingId: p.id,
          actions: [
            ...q.hand.filter(c => c.name === '桃').map(c => ({ type: 'play', cardId: c.uid })),
            { type: 'pass' },
          ],
        });
        if (!ans || ans.type === 'pass') break;
        const card = q.hand.find(c => c.uid === ans.cardId);
        if (!card) break;
        this.removeFromHand(q, card);
        this.toDiscard(card);
        this.log(`${q.name} 使用【桃】救 ${p.name}`);
        if (q !== p) this.recordEvent(q, p, 'help');
        await this.heal(p, 1);
        if (p.hp > 0) {
          this.log(`${p.name} 脱离濒死`);
          return;
        }
      }
      if (p.hp > 0) return;
    }
    await this.killPlayer(p, killer);
  }

  async killPlayer(p, killer) {
    p.alive = false;
    p.hp = 0;
    p.revealed = true;
    for (const c of p.hand) this.toDiscard(c);
    for (const c of Object.values(p.equips)) if (c) this.toDiscard(c);
    for (const c of p.judgeZone) this.toDiscard(c);
    p.hand = [];
    p.equips = { weapon: null, armor: null, plusHorse: null, minusHorse: null };
    p.judgeZone = [];
    this.log(`${p.name} 阵亡，身份是【${ROLE_NAME[p.role]}】`);
    this.sync();

    if (killer && killer.alive) {
      if (p.role === 'rebel') {
        this.draw(killer, 3);
        this.log(`${killer.name} 击杀反贼，摸三张牌`);
      } else if (p.role === 'loyal' && killer.role === 'lord') {
        for (const c of killer.hand) this.toDiscard(c);
        for (const c of Object.values(killer.equips)) if (c) this.toDiscard(c);
        killer.hand = [];
        killer.equips = { weapon: null, armor: null, plusHorse: null, minusHorse: null };
        this.log('主公误杀忠臣，弃置所有手牌与装备');
      }
    }
    this.sync();
    this.checkWin();
  }

  checkWin() {
    const lord = this.players.find(p => p.role === 'lord');
    const alive = this.aliveList();
    if (!lord.alive) {
      if (alive.length === 1 && alive[0].role === 'spy') {
        this.state.winner = 'spy';
        this.state.winnerText = '内奸获胜！';
      } else {
        this.state.winner = 'rebel';
        this.state.winnerText = '反贼获胜！';
      }
      return;
    }
    const evil = alive.filter(p => p.role === 'rebel' || p.role === 'spy');
    if (!evil.length) {
      this.state.winner = 'lord';
      this.state.winnerText = '主公与忠臣获胜！';
    }
  }

  // ---------- 弃牌阶段 ----------
  async discardPhase(p) {
    const limit = Math.max(0, p.hp);
    if (p.hand.length <= limit) return;
    let need = p.hand.length - limit;
    while (need > 0) {
      const ans = await this.ask(p, {
        kind: 'discard',
        count: need,
        cards: p.hand.map(c => c.uid),
      });
      const ids = (ans?.cardIds || []).slice(0, need);
      if (!ids.length) break;
      for (const id of ids) {
        const c = p.hand.find(x => x.uid === id);
        if (!c) continue;
        this.removeFromHand(p, c);
        this.toDiscard(c);
      }
      this.log(`${p.name} 弃置 ${ids.length} 张牌`);
      need = p.hand.length - limit;
      this.sync();
    }
  }
}