import type { FastifyInstance } from 'fastify';
import Stripe from 'stripe';
import { requireUser } from '../auth.ts';
import type { Config } from '../config.ts';
import type { Db } from '../db.ts';

export async function setPlan(db: Db, where: 'id' | 'stripe_customer' | 'username_key', value: string, until: Date | null | 'off') {
  return db.q(`UPDATE users SET plan=$2, plan_until=$3 WHERE ${where}=$1 RETURNING username`, [value, until === 'off' ? 'free' : 'premium', until === 'off' ? null : until]);
}

/**
 * Membership payments through Stripe Checkout. Without Stripe keys the routes say
 * so plainly; `npm run premium -w server` can grant a membership by hand.
 */
export function premiumRoutes(app: FastifyInstance, db: Db, config: Config, origin: (h: { host?: string }) => string) {
  const stripe = config.stripe ? new Stripe(config.stripe.secret) : null;
  let price: { amount: number | null; currency: string; interval: string } | null = null;

  app.get('/api/premium', async (req) => {
    if (stripe && !price) {
      const p = await stripe.prices.retrieve(config.stripe!.price).catch(() => null);
      if (p) price = { amount: p.unit_amount, currency: p.currency, interval: p.recurring?.interval ?? 'month' };
    }
    return { available: !!stripe, price, active: req.user?.plan === 'premium' };
  });

  app.post('/api/premium/checkout', async (req, reply) => {
    const u = requireUser(req, reply);
    if (!u) return reply;
    if (!stripe) return reply.code(503).send({ error: 'Payments are not set up on this server yet.' });
    if (u.plan === 'premium') return reply.code(409).send({ error: 'You are already a member.' });
    const base = origin(req.headers);
    const [row] = await db.q('SELECT stripe_customer FROM users WHERE id=$1', [u.id]);
    const s = await stripe.checkout.sessions.create({
      mode: 'subscription', line_items: [{ price: config.stripe!.price, quantity: 1 }], client_reference_id: u.id,
      ...(row.stripe_customer ? { customer: row.stripe_customer } : { customer_email: u.email }),
      success_url: `${base}/premium?done=1`, cancel_url: `${base}/premium`,
    });
    return { url: s.url };
  });

  app.post('/api/premium/portal', async (req, reply) => {
    const u = requireUser(req, reply);
    if (!u) return reply;
    const [row] = await db.q('SELECT stripe_customer FROM users WHERE id=$1', [u.id]);
    if (!stripe || !row.stripe_customer) return reply.code(404).send({ error: 'There is no subscription to manage.' });
    const s = await stripe.billingPortal.sessions.create({ customer: row.stripe_customer, return_url: `${origin(req.headers)}/premium` });
    return { url: s.url };
  });

  app.post('/api/premium/webhook', { config: { rawBody: true } }, async (req, reply) => {
    if (!stripe) return reply.code(404).send({ error: 'Not configured.' });
    let event: Stripe.Event;
    try {
      event = stripe.webhooks.constructEvent(req.rawBody!, String(req.headers['stripe-signature']), config.stripe!.webhook);
    } catch {
      return reply.code(400).send({ error: 'Invalid signature.' });
    }
    const id = (c: string | { id: string } | null) => (typeof c === 'string' ? c : c?.id ?? null);
    if (event.type === 'checkout.session.completed') {
      const s = event.data.object;
      if (s.client_reference_id && s.customer) {
        await db.q('UPDATE users SET stripe_customer=$2 WHERE id=$1', [s.client_reference_id, id(s.customer)]);
        if (s.payment_status !== 'unpaid') await setPlan(db, 'id', s.client_reference_id, null);
      }
    } else if (event.type === 'customer.subscription.updated' || event.type === 'customer.subscription.deleted') {
      const s = event.data.object;
      // past_due keeps access while Stripe retries the payment.
      const active = event.type !== 'customer.subscription.deleted' && ['active', 'trialing', 'past_due'].includes(s.status);
      await setPlan(db, 'stripe_customer', id(s.customer)!, active ? null : 'off');
    }
    return { received: true };
  });
}
