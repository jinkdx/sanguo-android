// 牌堆定义：M1 精简牌堆（90 张），无武将技能
export const S = 'spade', H = 'heart', C = 'club', D = 'diamond';

export const SUIT_TEXT = { spade: '♠', heart: '♥', club: '♣', diamond: '♦' };
export const isRed = (suit) => suit === H || suit === D;

// 牌面元数据：type 基本/锦囊/延时锦囊/装备
export const META = {
  '杀': { type: 'basic' },
  '闪': { type: 'basic' },
  '桃': { type: 'basic' },
  '决斗': { type: 'trick' },
  '过河拆桥': { type: 'trick' },
  '顺手牵羊': { type: 'trick' },
  '无中生有': { type: 'trick' },
  '南蛮入侵': { type: 'trick' },
  '万箭齐发': { type: 'trick' },
  '桃园结义': { type: 'trick' },
  '乐不思蜀': { type: 'delayed' },
  '闪电': { type: 'delayed' },
  '诸葛连弩': { type: 'equip', slot: 'weapon', range: 1, effect: 'unlimited' },
  '青釭剑': { type: 'equip', slot: 'weapon', range: 2, effect: 'ignoreArmor' },
  '八卦阵': { type: 'equip', slot: 'armor', effect: 'bagua' },
  '的卢': { type: 'equip', slot: 'plusHorse' },
  '赤兔': { type: 'equip', slot: 'minusHorse' },
};

// [牌名, 张数]，花色点数按下表顺序循环分配
const PLAN = [
  ['杀', 30], ['闪', 15], ['桃', 8],
  ['决斗', 3], ['过河拆桥', 6], ['顺手牵羊', 5], ['无中生有', 4],
  ['南蛮入侵', 3], ['万箭齐发', 1], ['桃园结义', 1],
  ['乐不思蜀', 3], ['闪电', 2],
  ['诸葛连弩', 2], ['青釭剑', 1], ['八卦阵', 2],
  ['的卢', 2], ['赤兔', 2],
];

const SUIT_BIAS = {
  '杀': [S, C, H, D], '闪': [D, H, S, D], '桃': [H, D, H, D],
  '决斗': [S, C, D], '过河拆桥': [S, C, H, D], '顺手牵羊': [S, D],
  '无中生有': [H], '南蛮入侵': [S, C], '万箭齐发': [H], '桃园结义': [H],
  '乐不思蜀': [S, C, H], '闪电': [S, H],
  '诸葛连弩': [C, S], '青釭剑': [S], '八卦阵': [S, C],
  '的卢': [C, S], '赤兔': [H, S],
};

export function buildDeck() {
  const deck = [];
  let uid = 0;
  for (const [name, count] of PLAN) {
    const suits = SUIT_BIAS[name] || [S, H, C, D];
    for (let i = 0; i < count; i++) {
      deck.push({
        uid: ++uid,
        name,
        suit: suits[i % suits.length],
        rank: ((i * 5 + 1) % 13) + 1, // 点数轮转，保证 2~9 分布均匀
      });
    }
  }
  return deck;
}

export function mulberry32(a) {
  return function () {
    a |= 0; a = (a + 0x6D2B79F5) | 0;
    let t = Math.imul(a ^ (a >>> 15), 1 | a);
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

export function shuffle(arr, rng) {
  const a = [...arr];
  for (let i = a.length - 1; i > 0; i--) {
    const j = Math.floor(rng() * (i + 1));
    [a[i], a[j]] = [a[j], a[i]];
  }
  return a;
}

export const suitText = (c) => SUIT_TEXT[c.suit];
export const rankText = (c) => {
  const map = { 1: 'A', 11: 'J', 12: 'Q', 13: 'K' };
  return map[c.rank] || String(c.rank);
};
export const cardLabel = (c) => (c ? `${c.name}${SUIT_TEXT[c.suit]}${rankText(c)}` : '—');