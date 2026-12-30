import { Chess } from '../node_modules/chess.js/dist/esm/chess.js';

const $ = (id) => document.getElementById(id);
const game = new Chess();
let human = 'w';
let selected = null;
let thinking = false;
let turnId = 0; // invalidates answers that arrive after a new game or take back

const history = () => game.history({ verbose: true });
const uci = (m) => m.from + m.to + (m.promotion || '');
const image = (color, type) => {
  const img = document.createElement('img');
  img.src = `pieces/${color}${type}.svg`;
  img.alt = '';
  return img;
};
const NAMES = { p: 'pawn', n: 'knight', b: 'bishop', r: 'rook', q: 'queen', k: 'king' };

function draw() {
  const files = [...'abcdefgh'], ranks = [...'87654321'];
  if (human === 'b') files.reverse(), ranks.reverse();
  const last = history().at(-1);
  const targets = selected ? game.moves({ square: selected, verbose: true }) : [];
  const focused = document.activeElement?.dataset?.square;
  const squares = [];
  for (const r of ranks) for (const f of files) {
    const sq = f + r, piece = game.get(sq), el = document.createElement('button');
    el.className = 'sq';
    el.dataset.square = sq;
    if ((f.charCodeAt(0) + Number(r)) % 2 === 0) el.classList.add('dark');
    if (last && (last.from === sq || last.to === sq)) el.classList.add('last');
    if (sq === selected) el.classList.add('selected');
    if (piece) el.append(image(piece.color, piece.type));
    if (piece?.type === 'k' && piece.color === game.turn() && game.isCheck()) el.classList.add('check');
    if (targets.some((m) => m.to === sq)) el.classList.add('target', ...(piece ? ['capture'] : []));
    el.setAttribute('aria-label', sq + (piece ? ` ${piece.color === 'w' ? 'white' : 'black'} ${NAMES[piece.type]}` : ''));
    if (f === files[0]) el.append(Object.assign(document.createElement('span'), { className: 'rank', textContent: r }));
    if (r === ranks[7]) el.append(Object.assign(document.createElement('span'), { className: 'file', textContent: f }));
    squares.push(el);
  }
  $('board').replaceChildren(...squares);
  if (focused) $('board').querySelector(`[data-square=${focused}]`).focus();

  const cells = [];
  game.history().forEach((san, i) => {
    if (i % 2 === 0) cells.push(Object.assign(document.createElement('li'), { className: 'n', textContent: `${i / 2 + 1}.` }));
    cells.push(Object.assign(document.createElement('li'), { textContent: san }));
  });
  $('moves').replaceChildren(...cells);
  $('moves').scrollTop = $('moves').scrollHeight;
  $('undo').disabled = !history().some((m) => m.color === human);
}

function say(text, isError = false) {
  $('status').textContent = text;
  $('status').classList.toggle('error', isError);
}

function outcome() {
  if (game.isCheckmate()) return game.turn() === human ? 'Checkmate. Nova wins.' : 'Checkmate. You win!';
  if (game.isStalemate()) return 'Draw by stalemate.';
  if (game.isThreefoldRepetition()) return 'Draw by repetition.';
  if (game.isInsufficientMaterial()) return 'Draw: not enough material to mate.';
  if (game.isDraw()) return 'Draw by the fifty-move rule.';
  return null;
}

async function next() {
  selected = null;
  draw();
  const over = outcome();
  if (over) return say(over);
  if (game.turn() === human) return say(game.isCheck() ? 'Your move. You are in check.' : 'Your move.');
  thinking = true;
  say('Nova is thinking…');
  const id = ++turnId;
  const answer = await window.engine.search(history().map(uci), Number($('time').value));
  if (id !== turnId) return;
  thinking = false;
  if (!answer.ok) return say(answer.error, true);
  if (!answer.value) return;
  game.move({ from: answer.value.slice(0, 2), to: answer.value.slice(2, 4), promotion: answer.value[4] });
  next();
}

function choosePromotion() {
  return new Promise((resolve) => {
    const dialog = $('promotion');
    dialog.replaceChildren(...['q', 'r', 'b', 'n'].map((t) => {
      const b = document.createElement('button');
      b.append(image(human, t));
      b.setAttribute('aria-label', NAMES[t]);
      b.onclick = () => dialog.close(t);
      return b;
    }));
    dialog.returnValue = '';
    dialog.onclose = () => resolve(dialog.returnValue || null);
    dialog.showModal();
  });
}

async function tryMove(from, to) {
  const options = game.moves({ square: from, verbose: true }).filter((m) => m.to === to);
  if (!options.length) return false;
  const promotion = options[0].promotion ? await choosePromotion() : undefined;
  if (promotion === null) return true;
  game.move({ from, to, promotion });
  next();
  return true;
}

const canMove = () => !thinking && !game.isGameOver() && game.turn() === human;
let dragFrom = null;
$('board').addEventListener('pointerdown', async (e) => {
  const sq = e.target.closest('.sq')?.dataset.square;
  if (!sq || e.button || !canMove()) return;
  if (selected && selected !== sq && (await tryMove(selected, sq))) return;
  const own = game.get(sq)?.color === human;
  selected = own ? sq : null;
  dragFrom = selected;
  draw();
});
window.addEventListener('pointerup', (e) => {
  const from = dragFrom;
  dragFrom = null;
  const sq = document.elementFromPoint(e.clientX, e.clientY)?.closest('.sq')?.dataset.square;
  if (from && sq && sq !== from && canMove()) tryMove(from, sq);
});
$('board').addEventListener('keydown', async (e) => { // keyboard play: Enter or Space to pick and place
  const sq = e.target.dataset?.square;
  if (!sq || (e.key !== 'Enter' && e.key !== ' ') || !canMove()) return;
  e.preventDefault();
  if (selected && selected !== sq && (await tryMove(selected, sq))) return;
  selected = game.get(sq)?.color === human ? sq : null;
  draw();
});

async function newGame(color) {
  turnId++;
  thinking = false;
  await window.engine.cancel();
  human = color;
  game.reset();
  for (const id of ['score', 'nodes']) $(id).textContent = '–';
  next();
}
$('white').onclick = () => newGame('w');
$('black').onclick = () => newGame('b');
$('undo').onclick = async () => {
  turnId++;
  thinking = false;
  await window.engine.cancel();
  do game.undo(); while (game.turn() !== human);
  next();
};

window.engine.onInfo((i) => {
  // The engine reports from its own side; show the usual White-is-positive score.
  const sign = human === 'w' ? -1 : 1;
  if (i.mate) $('score').textContent = `${sign * i.mate > 0 ? 'White' : 'Black'} mates in ${Math.abs(i.mate)}`;
  else if (i.cp !== null) $('score').textContent = ((sign * i.cp) / 100).toLocaleString('en', { minimumFractionDigits: 2, signDisplay: 'exceptZero' });
  $('nodes').textContent = i.nodes.toLocaleString('en');
});

draw();
const started = await window.engine.start();
if (started.ok) {
  $('device').textContent = started.value.startsWith('DirectML') ? 'Graphics card' : 'Processor';
  next();
} else {
  say(started.error, true);
}
