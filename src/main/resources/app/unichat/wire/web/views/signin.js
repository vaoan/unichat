// The first screen: sign in through the core's welcome, to this computer's own server, one's own, or the demo.
import { html } from '../ui.js';

export function SignIn({ t, local, progress, error, busy, onLogin, onLocal, onDemo }) {
  const submit = e => {
    e.preventDefault();
    const f = e.currentTarget;
    onLogin(f.server.value.trim(), f.user.value.trim(), f.password.value);
  };
  return html`<main class="signin">
    <h1>${t['login.welcome']}</h1>
    <p>${t['login.subtitle']}</p>
    ${local && html`<button type="button" class="primary" id="use-local" disabled=${busy} onClick=${onLocal}>${t['login.useLocal']}</button>
      <p role="status" id="local-status">${progress || t['login.localInfo']}</p>
      <p>${t['login.orOwnServer']}</p>`}
    <form id="own-server" onSubmit=${submit}>
      <label>${t['login.server.prompt']}<input name="server" required autocomplete="url"/></label>
      <label>${t['login.user.prompt']}<input name="user" required autocomplete="username"/></label>
      <label>${t['login.password.prompt']}<input name="password" type="password" required autocomplete="current-password"/></label>
      <button type="submit" class=${local ? '' : 'primary'} disabled=${busy}>${t['login.signIn']}</button>
    </form>
    ${error && html`<p role="alert" class="error" id="error">${error}</p>`}
    <p>${t['login.or']}</p>
    <button type="button" id="demo" disabled=${busy} onClick=${onDemo}>${t['login.tryDemo']}</button>
  </main>`;
}
