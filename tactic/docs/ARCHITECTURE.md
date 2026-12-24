# How TACTIC works

```
Browser                                           Server (one Node.js process)
├─ React screens                                  ├─ REST: accounts, games, reviews, puzzles, openings
├─ Stockfish workers (review, analysis, bots)     ├─ WebSocket hub: matchmaking, moves, clocks, signaling
├─ WebRTC data channel ◄── other browser          ├─ Fair play worker (Stockfish, finished ranked games)
└─ IndexedDB cache of engine results              └─ PostgreSQL, or the embedded one
```

| Folder | Contents |
|---|---|
| `shared/` | Chess logic with no browser or server dependencies: UCI, tactics, explanations, review, ratings, game rules, bots, learning profile |
| `server/` | API, live games, database migrations, opening and puzzle data |
| `web/` | The React app |
| `scripts/` | Data builders, bot calibration, browser test |

`shared/` is used by both sides, so a rule such as "is this move legal" or "is this a draw" exists once.

## Game review

1. **Sweep.** Every position is analysed at depth 10 by several single-threaded engines at once. Classifications appear as positions arrive.
2. **Key moments.** Positions where the evaluation moved are searched deeper with more lines (depth 15, 18 or 21 for Quick, Deep and Maximum).
3. **Whole game.** Deep and Maximum then search every position again, at depth 16 or 20.

Finished reviews are stored with the game and reopen immediately.

**Classification** uses the loss in expected score, not centipawns, because half a pawn matters in an equal position and hardly at all when a rook ahead. The conversion is the one Lichess fitted to rated games.

| Class | Rule, in percentage points of winning chances |
|---|---|
| Brilliant | A sound sacrifice that is clearly best or close to it, in a position that was not already won |
| Great | The only good move: the second best is at least 12 points worse, and it is not an obvious recapture |
| Best, Excellent, Good | The top move or as good; below 2; below 5 |
| Inaccuracy, Mistake, Blunder | Below 10; below 20; 20 and more |
| Missed tactic | At least 8 points lost by passing up a tactic, without handing the opponent anything new |
| Missed win | A winning position (80 or more) given away |

**Tactics** are found on the engine's own lines. `tactics.ts` detects motifs geometrically (forks, pins, deflections and so on) and only reports one if the line wins material or mates. **Explanations** are assembled from these facts. There is no language model, so a sentence cannot mention something that was not checked on the board. The cost is that quiet strategic moves get plainer explanations than tactical ones.

## Live games

The server decides everything: legality, clocks, results, ratings. When both players allow direct connections, a WebRTC channel also carries each move straight to the opponent so it appears sooner. The receiving side shows that move provisionally and the server confirms or removes it. If the channel fails, the game continues over the WebSocket without a visible change.

A direct connection reveals IP addresses, so it needs consent from both players. With only a TURN server configured, WebRTC is relayed and reveals nothing.

- **Matchmaking** starts within 50 rating points and widens by 25 every three seconds, up to 200, or 400 if the player asks for it. Provisional ratings and casual games start at 150.
- **Clocks** run on the server. Up to 100 ms of measured network delay is given back per move.
- **Disconnects** give 15 seconds in bullet to 120 in classical to come back before the game is lost.
- **Ratings** use Glicko-2, separately for bullet, blitz, rapid, classical and puzzles. The first ten games are placement games. A `?` marks a rating that is still uncertain.
- **Fair play.** After a ranked game the server compares both players with Stockfish, skipping book, forced and decided positions, and stores how often they matched and how even their timing was. `npm run fairplay -w server` lists accounts that stand out over several games.

## Bots

A bot asks Stockfish for its candidate moves and then chooses among them. Weaker levels look less far, pick less strictly, and sometimes judge a move only by what it does at once, which is how beginners miss replies. A style adds a small bonus to moves that fit it, only among moves of similar strength.

The ratings come from `scripts/calibrate-bots.ts`: 265 games between neighbouring levels and against Stockfish's own strength limiter (`UCI_Elo`), from twelve openings with both colours, fitted by maximum likelihood with the limiter held at its stated rating.

| Level | Shown | Measured | Margin (two standard errors) |
| --- | --- | --- | --- |
| Beginner | 550 | 531 | ± 356 |
| Casual | 1000 | 1021 | ± 141 |
| Intermediate | 1250 | 1245 | ± 130 |
| Advanced | 1850 | 1836 | ± 138 |
| Expert | 2350 | 2331 | ± 144 |
| Master | 2800 | 2786 | ± 133 |
| Grandmaster | 3100 | 3099 | ± 136 |
| Maximum | full strength | not measured | |

- This is an engine scale, played at 0.1 to 0.25 seconds a move for the limiter. It does not translate to FIDE or to online ratings.
- Beginner is a rough estimate: the limiter starts at 1320, and Beginner lost all 22 games against it, so its rating rests on one win in 15 games against Casual.
- Maximum is unrestricted Stockfish. Games it plays are stored with a nominal 3200, just above the limiter's top setting of 3190.
- Only the Balanced style was measured. Other styles choose among moves of similar strength, so they should be close, but that is not tested.

Results add up in a file, so running `npm run calibrate -- 300 results.json` several times narrows the margins. Start a new file after changing a level.

## Learning profile

A weakness needs at least three games and a repeated pattern, and always links to the moves behind it. "Improving" and "getting worse" compare the older and newer half of the reviewed games.
"Practice" repeats your own mistakes at growing intervals.

## Security

- Passwords are hashed with scrypt. Session tokens are stored only as hashes and sent in `HttpOnly` cookies.
- The server accepts no result, rating or puzzle outcome from a client. Bot games are replayed for legality and marked as unrated.
- WebSocket and API requests must come from the site's own origin, and are rate limited.
