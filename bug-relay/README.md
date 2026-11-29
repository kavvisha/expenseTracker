# Bug relay (Cloudflare Worker)

Receives bug reports from the app and creates GitHub issues. The GitHub token lives here as an encrypted Worker
secret, so it never ships inside the APK. The app holds only this Worker's address and an app key, which can file
reports and nothing else.

```
App ──POST /report (X-App-Key)──▶ Worker ──GitHub REST API (token)──▶ issue in GITHUB_REPO
```

Free: Cloudflare's Workers Free plan needs no credit card and allows 100,000 requests a day.

## One-time setup (about 10 minutes)

1. **Cloudflare account.** Sign up at <https://dash.cloudflare.com/sign-up> with an email address.
2. **GitHub token.** On GitHub go to **Settings → Developer settings → Personal access tokens → Fine-grained
   tokens → Generate new token**:
   - **Repository access:** Only select repositories, and pick the issues repo (`GITHUB_REPO` in `wrangler.toml`).
   - **Permissions:** Repository permissions → **Issues: Read and write**. Nothing else.
   - **Expiration:** set a reminder to rotate it (step 6) before it expires.
3. **App key.** Make a random key:

   ```bash
   node -e "console.log(require('crypto').randomBytes(24).toString('base64url'))"
   ```

4. **Deploy** from this folder. `wrangler login` opens your browser to sign in to Cloudflare. Paste the token and
   the key when asked; they are not echoed or saved in any file.

   ```bash
   npx wrangler@4 login
   ```

   ```bash
   npx wrangler@4 secret put GITHUB_TOKEN
   ```

   ```bash
   npx wrangler@4 secret put APP_KEY
   ```

   ```bash
   npx wrangler@4 deploy
   ```

   The last command prints the Worker's address, for example `https://sms-expense-bug-relay.<you>.workers.dev`.

5. **Point the app at it.** Add both lines to `local.properties` in the project root (git-ignored), then rebuild:

   ```properties
   bugRelayUrl=https://sms-expense-bug-relay.<you>.workers.dev
   bugRelayKey=<the same app key as step 3>
   ```

6. **Rotating:** `npx wrangler@4 secret put GITHUB_TOKEN` with a new token; nothing in the app changes. A leaked
   app key only lets someone send reports: replace it with `secret put APP_KEY` and rebuild the app.

## Optional: rate limit

Uncomment the `[[ratelimits]]` block in `wrangler.toml` to allow 5 reports a minute per IP address, then deploy
again. The Worker uses it automatically when the binding exists. Check that your plan offers Workers rate limiting.

## Test

```bash
npm test
```

The tests run the Worker's `fetch` handler in Node with GitHub's API mocked: issue creation, the app-key check, input
validation, hidden GitHub error details, and the rate limiter. Live logs: `npx wrangler@4 tail`.
