CREATE TABLE users (
  id           text PRIMARY KEY,
  username     text NOT NULL,
  username_key text NOT NULL UNIQUE,
  email        text NOT NULL UNIQUE,
  password     text NOT NULL,
  settings     jsonb NOT NULL DEFAULT '{}',
  bio          text NOT NULL DEFAULT '',
  avatar       bytea,
  avatar_type  text,
  avatar_rev   integer NOT NULL DEFAULT 0,
  plan         text NOT NULL DEFAULT 'free',
  plan_until   timestamptz,
  stripe_customer text,
  created_at   timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE sessions (
  token_hash text PRIMARY KEY,
  user_id    text NOT NULL REFERENCES users ON DELETE CASCADE,
  expires_at timestamptz NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX sessions_user ON sessions (user_id);

CREATE TABLE ratings (
  user_id  text NOT NULL REFERENCES users ON DELETE CASCADE,
  category text NOT NULL,
  rating   double precision NOT NULL,
  rd       double precision NOT NULL,
  vol      double precision NOT NULL,
  games    integer NOT NULL DEFAULT 0,
  wins     integer NOT NULL DEFAULT 0,
  losses   integer NOT NULL DEFAULT 0,
  draws    integer NOT NULL DEFAULT 0,
  updated_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (user_id, category)
);
CREATE INDEX ratings_board ON ratings (category, rating DESC) WHERE games >= 10;

CREATE TABLE games (
  id           text PRIMARY KEY,
  mode         text NOT NULL CHECK (mode IN ('ranked','casual','bot','import')),
  status       text NOT NULL CHECK (status IN ('active','finished','aborted')),
  category     text,
  base         integer,
  inc          integer,
  white_id     text REFERENCES users ON DELETE SET NULL,
  black_id     text REFERENCES users ON DELETE SET NULL,
  white_name   text NOT NULL,
  black_name   text NOT NULL,
  white_rating integer,
  black_rating integer,
  white_diff   integer,
  black_diff   integer,
  owner_id     text REFERENCES users ON DELETE CASCADE,
  owner_color  text,
  bot          jsonb,
  start_fen    text,
  moves        text NOT NULL DEFAULT '',
  sans         text NOT NULL DEFAULT '',
  clocks       jsonb NOT NULL DEFAULT '[]',
  plies        integer NOT NULL DEFAULT 0,
  result       text,
  reason       text,
  eco          text,
  opening      text,
  shared       boolean NOT NULL DEFAULT false,
  fair_checked boolean NOT NULL DEFAULT false,
  created_at   timestamptz NOT NULL DEFAULT now(),
  ended_at     timestamptz
);
CREATE INDEX games_white ON games (white_id, created_at DESC);
CREATE INDEX games_black ON games (black_id, created_at DESC);
CREATE INDEX games_owner ON games (owner_id, created_at DESC);
CREATE INDEX games_active ON games (status) WHERE status = 'active';
CREATE INDEX games_unchecked ON games (ended_at) WHERE mode = 'ranked' AND status = 'finished' AND NOT fair_checked;

CREATE TABLE rating_history (
  user_id  text NOT NULL REFERENCES users ON DELETE CASCADE,
  category text NOT NULL,
  rating   integer NOT NULL,
  game_id  text REFERENCES games ON DELETE SET NULL,
  at       timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX rating_history_user ON rating_history (user_id, category, at);

CREATE TABLE reviews (
  game_id  text NOT NULL REFERENCES games ON DELETE CASCADE,
  user_id  text NOT NULL REFERENCES users ON DELETE CASCADE,
  color    text NOT NULL,
  mode     text NOT NULL,
  accuracy real,
  acpl     integer,
  facts    jsonb NOT NULL,
  evals    jsonb NOT NULL,
  updated_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (game_id, user_id)
);
CREATE INDEX reviews_user ON reviews (user_id, updated_at DESC);

CREATE TABLE puzzle_attempts (
  id        text PRIMARY KEY,
  user_id   text REFERENCES users ON DELETE CASCADE,
  puzzle_id text NOT NULL,
  kind      text NOT NULL,
  progress  integer NOT NULL DEFAULT 1,
  mistakes  integer NOT NULL DEFAULT 0,
  hints     integer NOT NULL DEFAULT 0,
  score     real,
  done      boolean NOT NULL DEFAULT false,
  rating_before integer,
  rating_after  integer,
  daily     date,
  started_at timestamptz NOT NULL DEFAULT now(),
  ended_at   timestamptz
);
CREATE INDEX attempts_user ON puzzle_attempts (user_id, started_at DESC);

CREATE TABLE practice (
  id       text PRIMARY KEY,
  user_id  text NOT NULL REFERENCES users ON DELETE CASCADE,
  game_id  text NOT NULL REFERENCES games ON DELETE CASCADE,
  ply      integer NOT NULL,
  fen      text NOT NULL,
  line     jsonb NOT NULL,
  best     text NOT NULL,
  played   text NOT NULL,
  theme    text,
  box      integer NOT NULL DEFAULT 0,
  due_at   timestamptz NOT NULL DEFAULT now(),
  last_at  timestamptz,
  UNIQUE (user_id, game_id, ply)
);
CREATE INDEX practice_due ON practice (user_id, due_at);

CREATE TABLE repertoires (
  id       text PRIMARY KEY,
  user_id  text NOT NULL REFERENCES users ON DELETE CASCADE,
  name     text NOT NULL,
  color    text NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE repertoire_moves (
  repertoire_id text NOT NULL REFERENCES repertoires ON DELETE CASCADE,
  epd   text NOT NULL,
  uci   text NOT NULL,
  san   text NOT NULL,
  seen  integer NOT NULL DEFAULT 0,
  known integer NOT NULL DEFAULT 0,
  PRIMARY KEY (repertoire_id, epd, uci)
);

CREATE TABLE fairplay_reports (
  game_id  text NOT NULL REFERENCES games ON DELETE CASCADE,
  user_id  text NOT NULL REFERENCES users ON DELETE CASCADE,
  moves    integer NOT NULL,
  top1     real NOT NULL,
  acpl     real NOT NULL,
  time_cv  real,
  score    real NOT NULL,
  at       timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (game_id, user_id)
);
CREATE TABLE fairplay_events (
  user_id text NOT NULL REFERENCES users ON DELETE CASCADE,
  game_id text,
  kind    text NOT NULL,
  detail  text NOT NULL,
  at      timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX fairplay_events_user ON fairplay_events (user_id, at DESC);
