# TACTIC

**Precision above all.** A chess platform for playing, reviewing your games with Stockfish, and training on the mistakes you actually make.

![Home screen](docs/home.png)

## Start it

You need [Node.js](https://nodejs.org) 22.18 or newer. Nothing else.

```sh
cd tactic
npm install
npm run build
npm start
```

Open <http://127.0.0.1:8787>. Accounts, games and ratings are stored in an embedded PostgreSQL in `tactic/.data`.

To try a ranked game alone, register two accounts in two different browsers (or one normal and one private window) and search for the same time control in both.

For development, `npm run dev` starts the server and Vite with live reload on <http://127.0.0.1:5173>.

## What is in it

| | |
|---|---|
| **Game review** | Every move classified, explained in a sentence, and expandable into the full reasoning. Results appear while the game is still being analysed. |
| **Play** | Ranked and casual games in ten time controls, friend links, rematches, reconnects. |
| **Bots** | Eight levels and six styles, all driven by Stockfish. |
| **Puzzles** | 16,057 positions from real games, chosen by your rating and your weak themes. |
| **Learn** | Recurring weaknesses with the moves that prove them, a weekly plan, and your own mistakes as exercises. |
| **Opening explorer** | 93,365 master games and 221,502 rated games, repertoires and drills. |
| **Analysis** | Free board with variations, engine lines, threats, position editor, PGN and FEN. |
| **Statistics** | Ratings, accuracy, results by colour, opening and time control. |

The engine runs in the visitor's browser. The server never needs to analyse a game for a review.

## Put it online

Copy `.env.example` to `.env` and fill in what you need.

1. **HTTPS.** Run the server behind a reverse proxy such as Caddy or nginx that terminates HTTPS and forwards WebSockets on `/ws`. Set `NODE_ENV=production` and `PUBLIC_ORIGIN`. HTTPS is required: browsers only allow the multi-threaded engine and WebRTC on secure pages. The proxy must keep the `Cross-Origin-*` response headers.
2. **Database.** Create a PostgreSQL database and set `DATABASE_URL`. Tables are created at the first start. Back this database up; everything lives there.
3. **Peer-to-peer (optional).** Set `ICE_SERVERS` to a STUN server, and to a TURN server such as [coturn](https://github.com/coturn/coturn) if you want relayed connections. Games work without either, through the server.
4. **Payments (optional).** In Stripe, create a recurring price and a webhook to `https://your-site/api/premium/webhook`, then set the three `STRIPE_` variables. Until then the Premium page says that payments are not available. To grant Premium by hand: `npm run premium -w server -- <username> [days|off]`.

Run one server process. Live games are held in its memory, so a second process would not know about them. Running games survive a restart; the downtime is not charged to either clock.

## Commands

| Command | |
|---|---|
| `npm test` | Unit and server tests. Set `TEST_DATABASE_URL` to run the server tests on a real PostgreSQL. |
| `npm run typecheck` | TypeScript over all three packages. |
| `npm run e2e` | Drives the built app in Chromium. Needs Playwright: `npm install --no-save playwright && npx playwright install chromium`. |
| `npm run calibrate` | Plays the bots against each other and against Stockfish's strength limiter, and prints fitted ratings. |
| `npm run password -w server -- <username>` | Gives a user a new password. |
| `npm run fairplay -w server` | Lists accounts whose ranked games deserve a human look. |

[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) explains how the pieces fit together and what the numbers mean.

With the embedded database, stop the server before you run the `-w server` commands. Only one process can use it at a time.

## Limits worth knowing

- **Bot ratings are engine ratings.** They were measured in games against Stockfish's strength limiter. They order the bots correctly but do not translate directly to FIDE or to other sites.
- **Fair play checks produce evidence, not verdicts.** Nobody is banned automatically.
- **Stripe has not been tested against a live account.** The code follows Stripe's checkout, portal and signed webhook flow; try it with test keys first.
- **WebRTC was tested between browsers on one machine**, not across home routers or through a TURN server.
- **There is no email.** Someone who forgets their password has to ask you, and you reset it with the command above.

## Licences

TACTIC is licensed under the [GNU GPL, version 3 or later](LICENSE), because it includes Stockfish.

| Part | Source | Licence |
|---|---|---|
| Engine | [Stockfish](https://stockfishchess.org) through [stockfish.js](https://github.com/nmrugg/stockfish.js) | GPL-3.0 |
| Master games | [Lichess broadcast archive](https://database.lichess.org/#broadcasts), counted per position | CC BY-SA 4.0, which also covers the derived statistics in `server/data/openings.json.gz` |
| Rated games, puzzles | [Lichess database](https://database.lichess.org) | CC0 |
| Opening names | [lichess-org/chess-openings](https://github.com/lichess-org/chess-openings) | CC0 |
| Pieces | chessnut, by Alexis Luengas | Apache 2.0 |
| Settings icon | Material Icons, Google | Apache 2.0 |
| Fonts | Inter, Marcellus | SIL OFL 1.1 |
