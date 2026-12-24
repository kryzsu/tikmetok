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
    const challenge = b64url(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(verifier)));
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
