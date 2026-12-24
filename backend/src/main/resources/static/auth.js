/* Signing in with Keycloak (OpenID Connect authorization code flow with PKCE) and
   calling the API. Tokens live in this tab's sessionStorage; Keycloak's own session
   cookie signs the user back in without a password when a new tab opens. */
const Auth = (() => {
  let cfg, tokens, refreshing = null;
  const KEY = 'tikmetok:tokens', FLOW = 'tikmetok:login';
  const read = k => { try { return JSON.parse(sessionStorage.getItem(k)) } catch { return null } };
  const write = (k, v) => { try { v == null ? sessionStorage.removeItem(k) : sessionStorage.setItem(k, JSON.stringify(v)) } catch {} };
  const b64url = bytes => btoa(String.fromCharCode(...new Uint8Array(bytes))).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
  const random = n => b64url(crypto.getRandomValues(new Uint8Array(n)));
  const endpoint = p => `${cfg.authUrl}/protocol/openid-connect/${p}`;
  const here = () => location.origin + location.pathname;
  const claims = t => JSON.parse(new TextDecoder().decode(Uint8Array.from(atob(t.split('.')[1].replace(/-/g, '+').replace(/_/g, '/')), c => c.charCodeAt(0))));

  /* SHA-256 for the PKCE challenge. Browsers offer crypto.subtle only on HTTPS and
     localhost, so on a plain-HTTP address (http://192.168.x.x:8080 from a phone) the
     small fallback below does the same job. */
  const sha256 = bytes => crypto.subtle ? crypto.subtle.digest('SHA-256', bytes) : Promise.resolve(sha256js(bytes));
  function sha256js(data) {
    const K = [0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5, 0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3,
      0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174, 0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
      0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967, 0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13,
      0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85, 0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
      0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3, 0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208,
      0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2];
    const H = [0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a, 0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19];
    const n = Math.ceil((data.length + 9) / 64) * 64, m = new Uint8Array(n), v = new DataView(m.buffer), w = new Uint32Array(64);
    m.set(data); m[data.length] = 0x80; v.setUint32(n - 4, data.length * 8);
    const r = (x, k) => (x >>> k) | (x << (32 - k));
    for (let o = 0; o < n; o += 64) {
      for (let i = 0; i < 16; i++) w[i] = v.getUint32(o + i * 4);
      for (let i = 16; i < 64; i++)
        w[i] = (w[i - 16] + (r(w[i - 15], 7) ^ r(w[i - 15], 18) ^ (w[i - 15] >>> 3)) + w[i - 7] + (r(w[i - 2], 17) ^ r(w[i - 2], 19) ^ (w[i - 2] >>> 10))) | 0;
      let [a, b, c, d, e, f, g, h] = H;
      for (let i = 0; i < 64; i++) {
        const t1 = (h + (r(e, 6) ^ r(e, 11) ^ r(e, 25)) + ((e & f) ^ (~e & g)) + K[i] + w[i]) | 0;
        const t2 = ((r(a, 2) ^ r(a, 13) ^ r(a, 22)) + ((a & b) ^ (a & c) ^ (b & c))) | 0;
        h = g; g = f; f = e; e = (d + t1) | 0; d = c; c = b; b = a; a = (t1 + t2) | 0;
      }
      [a, b, c, d, e, f, g, h].forEach((x, i) => H[i] = (H[i] + x) | 0);
    }
    const out = new DataView(new ArrayBuffer(32)); H.forEach((x, i) => out.setUint32(i * 4, x)); return out.buffer;
  }

  async function token(body) {
    const r = await fetch(endpoint('token'), {method: 'POST', headers: {'Content-Type': 'application/x-www-form-urlencoded'},
      body: new URLSearchParams({client_id: cfg.clientId, ...body})});
    if (!r.ok) throw Error('Sign-in failed: ' + r.status);
    const t = await r.json();
    tokens = {access: t.access_token, refresh: t.refresh_token, id: t.id_token ?? tokens?.id, expires: Date.now() + t.expires_in * 1000};
    write(KEY, tokens);
  }

  /** Leaves the page for Keycloak's login form; it comes back with ?code=… */
  async function login() {
    const verifier = random(48), state = random(16);
    write(FLOW, {verifier, state, back: location.search + location.hash});
    const challenge = b64url(await sha256(new TextEncoder().encode(verifier)));
    location.assign(endpoint('auth') + '?' + new URLSearchParams({client_id: cfg.clientId, redirect_uri: here(),
      response_type: 'code', scope: 'openid', state, code_challenge: challenge, code_challenge_method: 'S256'}));
    return new Promise(() => {});
  }

  /** Signs in if needed. Resolves with the user once there is a valid token. */
  async function init() {
    cfg = await (await fetch('/api/config')).json();
    const q = new URLSearchParams(location.search), flow = read(FLOW);
    if (q.has('code') && flow) {
      write(FLOW, null);
      history.replaceState(null, '', location.pathname + (flow.back || ''));
      if (flow.state === q.get('state'))
        await token({grant_type: 'authorization_code', code: q.get('code'), redirect_uri: here(), code_verifier: flow.verifier}).catch(() => {});
    } else tokens = read(KEY);
    if (!tokens) return login();
    return user();
  }

  function user() {
    const c = claims(tokens.access);
    return {name: c.preferred_username || c.name || '', roles: c.realm_access?.roles || []};
  }

  /** A token valid for at least 30 more seconds. */
  async function fresh() {
    if (tokens.expires - Date.now() > 30000) return tokens.access;
    refreshing ??= token({grant_type: 'refresh_token', refresh_token: tokens.refresh}).finally(() => refreshing = null);
    try { await refreshing } catch { write(KEY, null); return login() }
    return tokens.access;
  }

  /** fetch() with the token. JSON in and out; API errors become one readable Error. */
  async function api(path, {method = 'GET', body, form, retry = true} = {}) {
    const headers = {Authorization: 'Bearer ' + await fresh()};
    if (body !== undefined) headers['Content-Type'] = 'application/json';
    const r = await fetch(path, {method, headers, body: form ?? (body === undefined ? undefined : JSON.stringify(body))});
    if (r.status === 401 && retry) { tokens.expires = 0; return api(path, {method, body, form, retry: false}) }
    const data = r.status === 204 ? null : await r.json().catch(() => null);
    if (!r.ok) throw Object.assign(Error(data?.errors?.join('\n') || `${method} ${path}: ${r.status}`), {status: r.status, errors: data?.errors});
    return data;
  }

  function logout() {
    const id = tokens?.id; write(KEY, null);
    location.assign(endpoint('logout') + '?' + new URLSearchParams({client_id: cfg.clientId, post_logout_redirect_uri: location.origin + '/', ...(id ? {id_token_hint: id} : {})}));
  }

  return {init, api, logout, token: fresh};
})();
