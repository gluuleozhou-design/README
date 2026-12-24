/** Glicko-2 (Glickman, 2013), applied after every game with time-based RD growth between games. */
export interface Rating { rating: number; rd: number; vol: number }

export const DEFAULT_RATING: Rating = { rating: 1200, rd: 350, vol: 0.06 };
export const PLACEMENT_GAMES = 10;
export const PROVISIONAL_RD = 110;
const TAU = 0.5;
const SCALE = 173.7178;
const MIN_RD = 45;
const MAX_RD = 350;
/** Days for a rating period: a settled player drifts back to "uncertain" over roughly a year of inactivity. */
const PERIOD_DAYS = 4.6;

export const isProvisional = (r: { rd: number; games: number }) => r.games < PLACEMENT_GAMES || r.rd > PROVISIONAL_RD;

export function decay(r: Rating, daysIdle: number): Rating {
  const phi = r.rd / SCALE;
  const rd = Math.sqrt(phi * phi + r.vol * r.vol * Math.max(0, daysIdle / PERIOD_DAYS)) * SCALE;
  return { ...r, rd: Math.min(MAX_RD, rd) };
}

const g = (phi: number) => 1 / Math.sqrt(1 + (3 * phi * phi) / (Math.PI * Math.PI));

export function expectedScore(a: Rating, b: Rating): number {
  const phi = Math.sqrt((a.rd / SCALE) ** 2 + (b.rd / SCALE) ** 2);
  return 1 / (1 + Math.exp((-g(phi) * (a.rating - b.rating)) / SCALE));
}

export function update(player: Rating, results: { opponent: Rating; score: number }[]): Rating {
  const mu = (player.rating - 1500) / SCALE;
  const phi = player.rd / SCALE;
  if (!results.length) return { ...player, rd: Math.min(MAX_RD, Math.sqrt(phi * phi + player.vol ** 2) * SCALE) };
  let vInv = 0;
  let sum = 0;
  for (const { opponent, score } of results) {
    const gj = g(opponent.rd / SCALE);
    const e = 1 / (1 + Math.exp(-gj * (mu - (opponent.rating - 1500) / SCALE)));
    vInv += gj * gj * e * (1 - e);
    sum += gj * (score - e);
  }
  const v = 1 / vInv;
  const delta = v * sum;
  // Illinois root finding for the new volatility (step 5 of the paper).
  const a = Math.log(player.vol ** 2);
  const f = (x: number) => {
    const ex = Math.exp(x);
    return (ex * (delta * delta - phi * phi - v - ex)) / (2 * (phi * phi + v + ex) ** 2) - (x - a) / (TAU * TAU);
  };
  let A = a;
  let B: number;
  if (delta * delta > phi * phi + v) B = Math.log(delta * delta - phi * phi - v);
  else {
    let k = 1;
    while (f(a - k * TAU) < 0) k++;
    B = a - k * TAU;
  }
  let fA = f(A);
  let fB = f(B);
  for (let i = 0; Math.abs(B - A) > 1e-6 && i < 100; i++) {
    const C = A + ((A - B) * fA) / (fB - fA);
    const fC = f(C);
    if (fC * fB <= 0) { A = B; fA = fB; } else fA /= 2;
    B = C;
    fB = fC;
  }
  const vol = Math.exp(A / 2);
  const star = Math.sqrt(phi * phi + vol * vol);
  const phiN = 1 / Math.sqrt(1 / (star * star) + vInv);
  return {
    rating: Math.max(100, SCALE * (mu + phiN * phiN * sum) + 1500),
    rd: Math.max(MIN_RD, Math.min(MAX_RD, phiN * SCALE)),
    vol,
  };
}
