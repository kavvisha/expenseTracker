// Bug-report relay for SMS Expense Tracker (Cloudflare Worker).
//
// The app POSTs a report here; the Worker creates the GitHub issue with a
// token kept as an encrypted Worker secret, so no GitHub token ships in the APK.
//
// Request:  POST /report   header X-App-Key: <APP_KEY>
//           {"title": "...", "body": "...", "labels": ["bug"]}
// Response: 201 {"number": 12, "url": "https://github.com/..."}
//           4xx/5xx {"error": "..."}
//
// Secrets (wrangler secret put): GITHUB_TOKEN, APP_KEY
// Vars (wrangler.toml):          GITHUB_REPO = "owner/name"
// Optional binding:              LIMITER (Workers rate limiting)

export const MAX_TITLE = 200;
export const MAX_BODY = 8000;
const MAX_REQUEST_BYTES = 20_000;
const ALLOWED_LABELS = new Set(['bug', 'enhancement', 'question']);

function json(data, status) {
  return new Response(JSON.stringify(data), { status, headers: { 'Content-Type': 'application/json' } });
}

/** Constant-time comparison so the key cannot be guessed byte by byte. */
function sameKey(a, b) {
  const enc = new TextEncoder();
  const x = enc.encode(a ?? '');
  const y = enc.encode(b ?? '');
  let diff = x.length ^ y.length;
  for (let i = 0; i < Math.max(x.length, y.length); i++) diff |= (x[i] ?? 0) ^ (y[i] ?? 0);
  return diff === 0;
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (url.pathname !== '/report') return json({ error: 'Not found' }, 404);
    if (request.method !== 'POST') return json({ error: 'Use POST' }, 405);
    if (!env.APP_KEY || !env.GITHUB_TOKEN || !env.GITHUB_REPO) return json({ error: 'Relay is not configured' }, 500);
    if (!sameKey(request.headers.get('X-App-Key'), env.APP_KEY)) return json({ error: 'Unauthorized' }, 401);

    if (env.LIMITER) {
      const who = request.headers.get('CF-Connecting-IP') || 'unknown';
      const { success } = await env.LIMITER.limit({ key: who });
      if (!success) return json({ error: 'Too many reports' }, 429);
    }

    const raw = await request.text();
    if (raw.length > MAX_REQUEST_BYTES) return json({ error: 'Report too large' }, 413);
    let data;
    try {
      data = JSON.parse(raw);
    } catch {
      return json({ error: 'Invalid JSON' }, 400);
    }

    const title = String(data?.title ?? '').trim().slice(0, MAX_TITLE) || 'Bug report';
    const body = String(data?.body ?? '').trim();
    if (!body) return json({ error: 'Empty report' }, 400);
    if (body.length > MAX_BODY) return json({ error: 'Report too large' }, 413);
    const requested = Array.isArray(data?.labels) ? data.labels : ['bug'];
    const labels = requested.filter((l) => ALLOWED_LABELS.has(l));

    const gh = await fetch(`https://api.github.com/repos/${env.GITHUB_REPO}/issues`, {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${env.GITHUB_TOKEN}`,
        Accept: 'application/vnd.github+json',
        'X-GitHub-Api-Version': '2022-11-28',
        'User-Agent': 'sms-expense-bug-relay',
        'Content-Type': 'application/json',
      },
      body: JSON.stringify({ title, body: `${body}\n\n_Sent with the in-app bug reporter._`, labels }),
    });

    if (gh.status === 201) {
      const issue = await gh.json();
      return json({ number: issue.number, url: issue.html_url }, 201);
    }
    // Details stay in the Worker logs (wrangler tail); the app only learns that GitHub refused.
    console.log('GitHub error', gh.status, (await gh.text()).slice(0, 500));
    return json({ error: `GitHub refused the report (${gh.status})` }, 502);
  },
};
