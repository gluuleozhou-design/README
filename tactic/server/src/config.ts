import { fileURLToPath } from 'node:url';

export interface IceServer { urls: string | string[]; username?: string; credential?: string }

export interface Config {
  port: number;
  host: string;
  origin: string | null;
  databaseUrl: string | null;
  dataDir: string;
  production: boolean;
  ice: IceServer[];
  fairPlay: boolean;
  stripe: { secret: string; price: string; webhook: string } | null;
}

export function loadConfig(env: NodeJS.ProcessEnv = process.env): Config {
  let ice: IceServer[] = [];
  if (env.ICE_SERVERS) {
    ice = JSON.parse(env.ICE_SERVERS) as IceServer[];
    if (!Array.isArray(ice)) throw new Error('ICE_SERVERS must be a JSON array');
  }
  const { STRIPE_SECRET_KEY: secret, STRIPE_PRICE_ID: price, STRIPE_WEBHOOK_SECRET: webhook } = env;
  return {
    port: Number(env.PORT ?? 8787),
    host: env.HOST ?? '127.0.0.1',
    origin: env.PUBLIC_ORIGIN ?? null,
    databaseUrl: env.DATABASE_URL ?? null,
    dataDir: env.DATA_DIR ?? fileURLToPath(new URL('../../.data', import.meta.url)),
    production: env.NODE_ENV === 'production',
    ice,
    fairPlay: env.FAIRPLAY !== 'off',
    stripe: secret && price && webhook ? { secret, price, webhook } : null,
  };
}
