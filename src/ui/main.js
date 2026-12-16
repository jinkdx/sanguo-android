// 交互层：把手牌点击翻译成内核要求的 action 对象
import { Game, ROLE_NAME } from '../core/engine.js';
import { AI } from '../ai/simpleAI.js';
import { SUIT_TEXT, rankText } from '../core/cards.js';

const $ = (s) => document.querySelector(s);

class HumanAgent {
  constructor() { this.pending = null; this.onRequest = null; }
  choose(pid, req, state) {
    return new Promise((resolve) => {
      this.pending = { req, resolve };
      this.req = req;
      if (this.onRequest) this.onRequest(req, state);
    });
  }
  get request() { return this.pending?.req || null; }
  submit(ans) {
    const p = this.pending;
    if (!p) return;
    this.pending = null;
    selected = null;
    multi.clear();
    p.resolve(ans);
  }
}

const AUTOPLAY = typeof location !== 'undefined' && location.search.includes('autoplay');
const sleep = (ms) => new Promise(r => setTimeout(r, ms));

// 给 AI 加一点思考停顿，否则日志会瞬间刷屏，玩家跟不上
class PacedAI {
  constructor(ms = 420) { this.ms = ms; this.ai = new AI(); }
  async choose(pid, req, state) {
    if (this.ms) await sleep(this.ms);
    return this.ai.choose(pid, req, state);
  }
}

let game = null;
let human = null;
let state = null;
let selected = null;
let multi = new Set();
let req = null;

function newGame(seed) {
  req = null; selected = null; multi.clear();
  human = new HumanAgent();
  human.onRequest = (r) => { req = r; selected = null; multi.clear(); render(); };
  game = new Game({ seed, onUpdate: (s) => { state = s; render(); } });
  const pace = AUTOPLAY ? 0 : 420;
  game.setup([
    AUTOPLAY ? new PacedAI(0) : human,
    new PacedAI(pace), new PacedAI(pace), new PacedAI(pace), new PacedAI(pace),
  ]);
  if (typeof window !== 'undefined') window.__game = game;
  $('#overlay').classList.add('hide');
  game.start();
}

const suitSpan = (c) => `<i class="${'♥♦'.includes(SUIT_TEXT[c.suit]) ? 'red' : ''}">${SUIT_TEXT[c.suit]}${rankText(c)}</i>`;

function cardEl(c, extraClass = '') {
  return `<div class="card ${extraClass}" data-uid="${c.uid}">
    <span class="cs">${suitSpan(c)}</span><span class="cn">${c.name}</span>
  </div>`;
}

function renderTop() {
  $('#topbar').innerHTML = `
    <span>牌堆 ${state.deckCount}</span>
    <span>弃牌 ${state.discardCount}</span>
    <span>回合 ${state.turn || 1}</span>`;
}

function renderTable() {
  const others = state.players.filter(p => p.id !== 0);
  $('#table').innerHTML = others.map(p => {
    const turn = state.currentSeat === p.seat && !state.finished;
    const hp = '❤'.repeat(Math.max(0, p.hp)) + '·'.repeat(Math.max(0, p.maxHp - p.hp));
    const equips = Object.values(p.equips).filter(Boolean).map(c => c.name).join(' ');
    const judge = p.judgeZone.map(c => `<span class="jz">${c.name}</span>`).join('');
    return `<div class="seat ${p.alive ? '' : 'dead'} ${turn ? 'turn' : ''}">
      <div class="seat-top">
        <b>${p.name}</b>
        <span class="role">${p.revealed ? ROLE_NAME[p.role] : '未知'}</span>
      </div>
      <div class="hp">${hp}</div>
      <div class="meta">手牌 ${p.hand.length}${equips ? ' · ' + equips : ''}</div>
      <div class="judge">${judge}</div>
    </div>`;
  }).join('');
}

function renderMe() {
  const me = state.players[0];
  const hp = '❤'.repeat(Math.max(0, me.hp)) + '·'.repeat(Math.max(0, me.maxHp - me.hp));
  const equips = Object.entries(me.equips).filter(([, c]) => c)
    .map(([, c]) => `<span class="eq">${c.name}</span>`).join('');
  $('#mebar').innerHTML = `
    <div class="me-left"><b>${me.name}</b><span class="role">主公</span></div>
    <div class="hp">${hp}</div>
    <div class="me-right">${equips}${me.judgeZone.map(c => `<span class="jz">${c.name}</span>`).join('')}</div>`;
}

function renderLog() {
  const box = $('#logbox');
  const near = box.scrollHeight - box.scrollTop - box.clientHeight < 60;
  box.innerHTML = state.log.slice(-60).map(t => `<div>${t}</div>`).join('');
  if (near) box.scrollTop = box.scrollHeight;
}

function allowedCards() {
  if (!req) return new Set();
  if (req.kind === 'play') return new Set(req.actions.map(a => a.cardId));
  if (req.kind === 'respond') return new Set(req.actions.filter(a => a.type === 'play').map(a => a.cardId));
  if (req.kind === 'discard') return new Set(req.cards);
  return new Set();
}

function renderHand() {
  const me = state.players[0];
  const allowed = allowedCards();
  $('#hand').innerHTML = me.hand.map(c => {
    const cls = allowed.has(c.uid) ? 'usable' : 'dim';
    const sel = (selected === c.uid || multi.has(c.uid)) ? 'sel' : '';
    const long = c.name.length >= 4 ? 'long' : '';
    return cardEl(c, `${cls} ${sel} ${long}`);
  }).join('') || '<div class="empty">手牌已空</div>';

  $('#hand').querySelectorAll('.card').forEach(el => {
    el.onclick = () => onCardClick(Number(el.dataset.uid));
  });
}

function onCardClick(uid) {
  if (!req) return;
  const allowed = allowedCards();
  if (!allowed.has(uid)) return;

  if (req.kind === 'discard') {
    if (multi.has(uid)) multi.delete(uid); else multi.add(uid);
    if (multi.size === req.count) {
      const ids = [...multi];
      multi.clear();
      human.submit({ type: 'discard', cardIds: ids });
      return;
    }
    render();
    return;
  }
  selected = selected === uid ? null : uid;
  render();
}

function renderActions() {
  const bar = $('#actions');
  if (!req) {
    bar.innerHTML = state.finished ? '' : `<span class="tip">等待其他玩家行动…</span>`;
    return;
  }
  if (state.finished) { bar.innerHTML = ''; return; }

  if (req.kind === 'play') {
    const card = req.actions.find(a => a.cardId === selected);
    const targets = card ? [...new Set(req.actions.filter(a => a.cardId === selected).flatMap(a => a.targets))] : [];
    const name = game.me.hand.find(c => c.uid === selected)?.name;
    let html = `<span class="tip">出牌阶段：点手牌→再点目标</span>`;
    if (selected && targets.length === 0) {
      html += `<button class="ok" id="use">使用【${name}】</button>`;
    } else if (selected) {
      for (const tid of targets) {
        html += `<button class="tgt" data-t="${tid}">→ ${state.players[tid].name}</button>`;
      }
    }
    if (selected) html += `<button class="ghost" id="cancel">取消</button>`;
    html += `<button class="primary" id="end">结束出牌</button>`;
    bar.innerHTML = html;

    bar.querySelector('#use')?.addEventListener('click', () => {
      const uid = selected; selected = null;
      human.submit({ type: 'play', cardId: uid, targets: [] });
    });
    bar.querySelectorAll('.tgt').forEach(b => b.addEventListener('click', () => {
      const uid = selected, tid = Number(b.dataset.t);
      selected = null;
      human.submit({ type: 'play', cardId: uid, targets: [tid] });
    }));
    bar.querySelector('#cancel')?.addEventListener('click', () => { selected = null; render(); });
    bar.querySelector('#end')?.addEventListener('click', () => human.submit({ type: 'end' }));
    return;
  }

  if (req.kind === 'respond') {
    const bagua = req.actions.find(a => a.type === 'bagua');
    const card = req.actions.find(a => a.type === 'play' && a.cardId === selected);
    let html = `<span class="tip">${req.reason}${req.need ? `（需要【${req.need}】）` : ''}</span>`;
    if (card) html += `<button class="ok" id="use">打出【${req.need}】</button>`;
    if (bagua) html += `<button class="ghost" id="bagua">发动【八卦阵】判定</button>`;
    html += `<button class="ghost" id="pass">放弃</button>`;
    bar.innerHTML = html;

    bar.querySelector('#use')?.addEventListener('click', () => {
      const uid = selected; selected = null;
      human.submit({ type: 'play', cardId: uid });
    });
    bar.querySelector('#bagua')?.addEventListener('click', () => { selected = null; human.submit({ type: 'bagua' }); });
    bar.querySelector('#pass')?.addEventListener('click', () => { selected = null; human.submit({ type: 'pass' }); });
    return;
  }

  if (req.kind === 'discard') {
    bar.innerHTML = `<span class="tip">手牌上限 ${state.players[0].hp}，请弃 ${req.count} 张（已选 ${multi.size}）</span>`;
    return;
  }

  if (req.kind === 'pick') {
    let html = `<span class="tip">${req.prompt}</span>`;
    for (const o of req.options) html += `<button class="tgt" data-o="${o.id}">${o.label}</button>`;
    bar.innerHTML = html;
    bar.querySelectorAll('[data-o]').forEach(b => b.addEventListener('click', () => {
      human.submit({ type: 'pick', optionId: b.dataset.o });
    }));
  }
}

function renderOverlay() {
  if (!state.finished) { $('#overlay').classList.add('hide'); return; }
  const win = state.winner === 'lord';
  $('#overlay').classList.remove('hide');
  $('#overlay').innerHTML = `
    <div class="panel">
      <h2 class="${win ? 'win' : 'lose'}">${win ? '胜利' : '失败'}</h2>
      <p>${state.winnerText}</p>
      <p class="small">种子 ${state.seed} · 共 ${state.turn} 个回合</p>
      <button class="primary" id="again">再来一局</button>
    </div>`;
  $('#overlay').querySelector('#again').addEventListener('click', () => newGame());
}

function render() {
  if (!state || !game) return;
  // 以「是否有待处理的请求」为准，避免人类操作已提交但界面还留着旧按钮
  req = human.pending ? human.pending.req : null;
  renderTop(); renderTable(); renderMe(); renderLog(); renderHand(); renderActions(); renderOverlay();
}

newGame();